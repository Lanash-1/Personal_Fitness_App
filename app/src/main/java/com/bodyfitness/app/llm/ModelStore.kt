package com.bodyfitness.app.llm

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * The model files on this device. They live in the app's external files directory so a model can
 * also be pushed over USB during development; the runtime needs a real file path to memory-map.
 */
@Singleton
class ModelStore
@Inject
constructor(
  @ApplicationContext private val context: Context,
  private val catalog: ModelCatalog,
  private val hub: HubModelStore,
) {
  val modelsDir: File by lazy {
    val base = context.getExternalFilesDir(null) ?: context.filesDir
    File(base, "models").apply { mkdirs() }
  }

  /**
   * Where the runtime keeps data it derives from a model (prepared weights, compiled shaders) to
   * make later loads fast. Can be as large as the model itself; safe to delete at any time.
   */
  val runtimeCacheDir: File by lazy { File(context.cacheDir, "litertlm").apply { mkdirs() } }

  private val _installed = MutableStateFlow<List<InstalledModel>>(emptyList())
  val installed: StateFlow<List<InstalledModel>> = _installed.asStateFlow()

  fun fileFor(model: DownloadableModel): File = File(modelsDir, model.fileName)

  /** Where an unfinished download of [model] accumulates. */
  fun partFileFor(model: DownloadableModel): File = File(modelsDir, model.fileName + PART_SUFFIX)

  /** Model file names in use in the models folder, counting unfinished downloads and imports. */
  fun takenFileNames(): Set<String> =
    modelsDir.list().orEmpty().map { it.removeSuffix(PART_SUFFIX).removeSuffix(IMPORT_SUFFIX) }.toSet()

  fun freeBytes(): Long = modelsDir.usableSpace

  suspend fun refresh(): List<InstalledModel> =
    withContext(Dispatchers.IO) {
      val fromHub = hub.all().associateBy { it.fileName }
      val found =
        modelsDir
          .listFiles { file -> file.isFile && file.name.endsWith(MODEL_SUFFIX) }
          .orEmpty()
          .map { file ->
            val entry = catalog.byFileName(file.name)
            val hubModel = if (entry == null) fromHub[file.name] else null
            InstalledModel(
              id = entry?.id ?: hubModel?.id ?: (InstalledModel.IMPORT_PREFIX + file.name),
              displayName = entry?.name ?: hubModel?.name ?: file.name.removeSuffix(MODEL_SUFFIX),
              file = file,
              sizeBytes = file.length(),
              catalog = entry,
              hub = hubModel,
            )
          }
          .sortedBy { it.displayName.lowercase() }
      // Runtime caches are named after the model file: drop those whose model is gone.
      val names = found.map { it.file.name }
      runtimeCacheDir.listFiles().orEmpty().filter { cache -> names.none { cache.name.startsWith(it) } }.forEach { it.deleteRecursively() }
      _installed.value = found
      found
    }

  suspend fun find(id: String): InstalledModel? =
    _installed.value.firstOrNull { it.id == id } ?: refresh().firstOrNull { it.id == id }

  /**
   * Deletes the model file, and forgets where a Hugging Face model came from; [refresh] then
   * clears the runtime cache that belonged to it.
   */
  suspend fun delete(model: InstalledModel) {
    withContext(Dispatchers.IO) { model.file.delete() }
    if (model.hub != null) hub.remove(model.id)
    refresh()
  }

  /**
   * Copies a model file the user picked into the store.
   *
   * @param onProgress bytes copied so far, and the total when the provider reports it.
   * @throws IOException if the file is not a `.litertlm` model or cannot be read.
   */
  suspend fun import(uri: Uri, onProgress: (copied: Long, total: Long?) -> Unit): InstalledModel {
    val target =
      withContext(Dispatchers.IO) {
        val (name, total) = describe(uri)
        if (!name.endsWith(MODEL_SUFFIX)) {
          throw IOException("\"$name\" is not a $MODEL_SUFFIX model file")
        }
        // Replacing it would leave its download, its record and the coach's choice pointing at the wrong file.
        hub.byFileName(name)?.let {
          throw IOException("A model from Hugging Face (${it.repo}) already uses the name \"$name\". Delete it first, or rename your file.")
        }
        val target = File(modelsDir, name)
        val temp = File(modelsDir, name + IMPORT_SUFFIX)
        try {
          val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open the selected file")
          input.use { source ->
            temp.outputStream().use { sink ->
              val buffer = ByteArray(1 shl 20)
              var copied = 0L
              while (true) {
                ensureActive()
                val read = source.read(buffer)
                if (read < 0) break
                sink.write(buffer, 0, read)
                copied += read
                onProgress(copied, total)
              }
            }
          }
          if (target.exists()) target.delete()
          if (!temp.renameTo(target)) throw IOException("Could not save the model file")
        } finally {
          temp.delete()
        }
        target
      }
    return refresh().first { it.file == target }
  }

  private fun describe(uri: Uri): Pair<String, Long?> {
    var name: String? = null
    var size: Long? = null
    context.contentResolver
      .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
      ?.use { cursor ->
        if (cursor.moveToFirst()) {
          val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
          val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
          if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
          if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
        }
      }
    val raw = name ?: uri.lastPathSegment ?: throw IOException("The selected file has no name")
    // Keep only the last path segment: a provider-supplied name must not escape the models folder.
    val safe = raw.substringAfterLast('/').substringAfterLast('\\').trim()
    if (safe.isEmpty() || safe.startsWith(".")) throw IOException("The selected file has no usable name")
    return safe to size?.takeIf { it > 0 }
  }

  companion object {
    const val MODEL_SUFFIX = ".litertlm"
    const val PART_SUFFIX = ".part"
    private const val IMPORT_SUFFIX = ".importing"
  }
}
