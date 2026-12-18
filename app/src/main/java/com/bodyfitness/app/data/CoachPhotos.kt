package com.bodyfitness.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The photos the user sends the coach. Each is shrunk, turned upright and kept as a JPEG in the
 * app's own storage, so the chat can show it again and nothing depends on the original staying
 * in the gallery. Nothing here leaves the phone.
 */
@Singleton
class CoachPhotos @Inject constructor(@ApplicationContext private val context: Context) {

  private val dir: File
    get() = File(context.filesDir, DIR).apply { mkdirs() }

  /** Where the camera writes a new photo before it is taken in by [import]. */
  fun cameraTarget(): Uri {
    val shot = File(File(context.cacheDir, CAMERA_DIR).apply { mkdirs() }, CAMERA_FILE)
    return FileProvider.getUriForFile(context, "${context.packageName}.files", shot)
  }

  /** Copies the photo at [uri] in. @return its name, or null if it could not be read as a picture. */
  suspend fun import(uri: Uri): String? =
    withContext(Dispatchers.IO) {
      try {
        val jpeg = prepare { context.contentResolver.openInputStream(uri) ?: throw IOException("Nothing at $uri") } ?: return@withContext null
        val name = "photo-${System.currentTimeMillis()}.jpg"
        File(dir, name).writeBytes(jpeg)
        name
      } catch (error: IOException) {
        Log.w(TAG, "Could not read the photo", error)
        null
      } catch (error: SecurityException) {
        Log.w(TAG, "Not allowed to read the photo", error)
        null
      }
    }

  fun file(name: String): File = File(dir, name)

  /** The saved photo's bytes, or null if it is gone. */
  suspend fun bytes(name: String): ByteArray? = withContext(Dispatchers.IO) { file(name).takeIf { it.isFile }?.readBytes() }

  /** Deletes every saved photo not named in [keep]: those of cleared or trimmed messages. */
  suspend fun prune(keep: Set<String>) {
    withContext(Dispatchers.IO) { dir.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() } }
  }

  /**
   * Reads a picture from [open] (called twice: once for the picture, once for its orientation)
   * and returns it upright, at most [MAX_SIDE] pixels on its longer side, as a JPEG. Null if
   * it is not a picture.
   */
  fun prepare(open: () -> InputStream): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    // Decode at the smallest power-of-two reduction that is still at least MAX_SIDE: a 12 MP
    // photo decoded in full takes about 48 MB.
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
    val decoded = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
    val orientation =
      runCatching { open().use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) } }
        .getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val scale = minOf(1f, MAX_SIDE.toFloat() / max(decoded.width, decoded.height))
    val matrix = Matrix().apply {
      postScale(scale, scale)
      when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
      }
    }
    val upright =
      if (matrix.isIdentity) decoded
      else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also { if (it !== decoded) decoded.recycle() }
    return try {
      ByteArrayOutputStream().use { out ->
        upright.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        out.toByteArray()
      }
    } finally {
      upright.recycle()
    }
  }

  /** Size of a prepared photo, for reports. */
  fun describe(jpeg: ByteArray): String {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
    return "${bounds.outWidth}×${bounds.outHeight}, ${(jpeg.size / 1024.0).roundToInt()} KB"
  }

  private companion object {
    const val TAG = "CoachPhotos"
    const val DIR = "coach-photos"
    const val CAMERA_DIR = "camera"
    const val CAMERA_FILE = "shot.jpg"
    /** Longer side in pixels. The model shrinks it further; more only costs memory and time. */
    const val MAX_SIDE = 1024
    const val QUALITY = 88
  }
}
