package com.bodyfitness.app.llm

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.bodyfitness.app.core.SettingsStore
import com.bodyfitness.app.core.formatBytes
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Downloads one model: a catalog entry or a file chosen on Hugging Face. Resumable: bytes
 * accumulate in a `.part` file and a retry continues from where the last attempt stopped. The file
 * only becomes a usable model after its SHA-256 matches the catalog or the one Hugging Face published.
 */
@HiltWorker
class ModelDownloadWorker
@AssistedInject
constructor(
  @Assisted appContext: Context,
  @Assisted params: WorkerParameters,
  private val sources: ModelSources,
  private val store: ModelStore,
  private val settings: SettingsStore,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val model = inputData.getString(KEY_MODEL_ID)?.let { sources.find(it) } ?: return failure("Unknown model")
    val target = store.fileFor(model)
    val part = store.partFileFor(model)

    if (target.exists() && target.length() == model.sizeBytes) return finish(model)

    goForeground(model, bytes = part.length(), verifying = false)
    return try {
      download(model, part)
      goForeground(model, bytes = model.sizeBytes, verifying = true)
      setProgress(progress(model.sizeBytes, model.sizeBytes, verifying = true))
      val actual = withContext(Dispatchers.IO) { sha256(part) }
      if (!actual.equals(model.sha256, ignoreCase = true)) {
        part.delete()
        return failure("The downloaded file was damaged. Please download it again.")
      }
      withContext(Dispatchers.IO) {
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) throw IOException("Could not save the model file")
      }
      finish(model)
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (error: NotEnoughSpaceException) {
      failure(error.message ?: "Not enough free storage")
    } catch (error: IOException) {
      Log.w(TAG, "Download of ${model.id} interrupted (attempt $runAttemptCount)", error)
      // Flaky networks are the normal case for multi-gigabyte files: keep the partial file and retry.
      if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else failure(error.message ?: "The download failed")
    }
  }

  private suspend fun finish(model: DownloadableModel): Result {
    store.refresh()
    // First model on the device becomes the coach's model without an extra tap.
    if (settings.current().activeModelId == null) settings.setActiveModel(model.id)
    return Result.success()
  }

  private fun failure(message: String): Result = Result.failure(workDataOf(KEY_ERROR to message))

  private suspend fun download(model: DownloadableModel, part: File) =
    withContext(Dispatchers.IO) {
      var have = if (part.exists()) part.length() else 0L
      if (have > model.sizeBytes) {
        part.delete()
        have = 0L
      }
      if (have == model.sizeBytes) return@withContext

      // The rest of the download, plus the runtime's cache that is built on first load.
      val needed = (model.storageBytes - have) + SPACE_MARGIN_BYTES
      val free = store.freeBytes()
      if (free < needed) {
        throw NotEnoughSpaceException("Not enough free storage. Free up about ${formatBytes(needed - free)} and try again.")
      }

      val connection = URL(model.url).openConnection() as HttpURLConnection
      try {
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "BodyFitness-Android")
        if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")

        val append =
          when (val code = connection.responseCode) {
            HttpURLConnection.HTTP_PARTIAL -> true
            // The server ignored the range and is sending the whole file: start over.
            HttpURLConnection.HTTP_OK -> false
            HTTP_RANGE_NOT_SATISFIABLE -> {
              part.delete()
              throw IOException("The download could not be resumed")
            }
            else -> throw IOException("The model server answered with HTTP $code")
          }
        if (!append) have = 0L

        connection.inputStream.use { input ->
          FileOutputStream(part, append).use { output ->
            val buffer = ByteArray(BUFFER_BYTES)
            var lastReport = 0L
            while (true) {
              ensureActive()
              val read = input.read(buffer)
              if (read < 0) break
              output.write(buffer, 0, read)
              have += read
              val now = SystemClock.elapsedRealtime()
              if (now - lastReport >= REPORT_INTERVAL_MS) {
                lastReport = now
                setProgress(progress(have, model.sizeBytes, verifying = false))
                goForeground(model, have, verifying = false)
              }
            }
          }
        }
      } finally {
        connection.disconnect()
      }
      if (part.length() != model.sizeBytes) throw IOException("The download ended early")
    }

  private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buffer = ByteArray(1 shl 20)
      while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        digest.update(buffer, 0, read)
      }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
  }

  private fun progress(bytes: Long, total: Long, verifying: Boolean) =
    workDataOf(KEY_BYTES to bytes, KEY_TOTAL to total, KEY_VERIFYING to verifying)

  /** Keeps the download alive while the app is in the background. */
  private suspend fun goForeground(model: DownloadableModel, bytes: Long, verifying: Boolean) {
    val manager = NotificationManagerCompat.from(applicationContext)
    manager.createNotificationChannel(
      NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
        .setName("Model downloads")
        .build()
    )
    val percent = if (model.sizeBytes > 0) ((bytes * 100) / model.sizeBytes).toInt().coerceIn(0, 100) else 0
    val notification =
      NotificationCompat.Builder(applicationContext, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(if (verifying) "Checking ${model.name}" else "Downloading ${model.name}")
        .setContentText(if (verifying) null else "$percent%")
        .setProgress(100, percent, verifying)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .addAction(
          android.R.drawable.ic_menu_close_clear_cancel,
          "Cancel",
          WorkManager.getInstance(applicationContext).createCancelPendingIntent(id),
        )
        .build()
    val info =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
      } else {
        ForegroundInfo(NOTIFICATION_ID, notification)
      }
    try {
      setForeground(info)
    } catch (error: IllegalStateException) {
      // Android refuses to start a foreground service from the background (a retry after the app
      // was closed). The download still runs, just without the guarantee of staying alive.
      Log.w(TAG, "Could not run in the foreground", error)
    }
  }

  private class NotEnoughSpaceException(message: String) : IOException(message)

  companion object {
    const val KEY_MODEL_ID = "model_id"
    const val KEY_BYTES = "bytes"
    const val KEY_TOTAL = "total"
    const val KEY_VERIFYING = "verifying"
    const val KEY_ERROR = "error"

    private const val TAG = "ModelDownload"
    private const val CHANNEL_ID = "model_downloads"
    private const val NOTIFICATION_ID = 4101
    private const val MAX_ATTEMPTS = 8
    private const val CONNECT_TIMEOUT_MS = 30_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val BUFFER_BYTES = 256 * 1024
    private const val REPORT_INTERVAL_MS = 500L
    private const val HTTP_RANGE_NOT_SATISFIABLE = 416
    /** Headroom left on the device after the model is stored. */
    private const val SPACE_MARGIN_BYTES = 300L * 1024 * 1024
  }
}
