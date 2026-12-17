package com.bodyfitness.app.llm

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A model file the user chose on Hugging Face: where it comes from, pinned to one commit, and the
 * checksum Hugging Face published for it. Recorded when its download starts.
 */
@Serializable
data class HubModel(
  /** `owner/name`. */
  val repo: String,
  /** The commit the file is downloaded from, so the bytes cannot change under the checksum. */
  val revision: String,
  /** The file's path in the repository. */
  val path: String,
  override val fileName: String,
  override val sizeBytes: Long,
  override val sha256: String,
  val license: String? = null,
) : DownloadableModel {
  override val id: String
    get() = InstalledModel.HUB_PREFIX + fileName

  override val name: String
    get() = repo.substringAfter('/')

  override val url: String
    get() = HubRules.downloadUrl(repo, revision, path)
}

@Serializable private data class HubModelsFile(val version: Int, val models: List<HubModel>)

/** The Hugging Face models the user has downloaded or is downloading, kept in a small JSON file. */
@Singleton
class HubModelStore @Inject constructor(@ApplicationContext context: Context) {

  private val file = File(context.filesDir, "hub_models.json")
  private val mutex = Mutex()
  private val state = MutableStateFlow<List<HubModel>?>(null)

  val models: Flow<List<HubModel>> = flow {
    all()
    emitAll(state.filterNotNull())
  }

  suspend fun all(): List<HubModel> = state.value ?: mutex.withLock { state.value ?: load().also { state.value = it } }

  suspend fun byId(id: String): HubModel? = all().firstOrNull { it.id == id }

  suspend fun byFileName(fileName: String): HubModel? = all().firstOrNull { it.fileName == fileName }

  suspend fun add(model: HubModel) = update { list -> list.filterNot { it.fileName == model.fileName } + model }

  suspend fun remove(id: String) = update { list -> list.filterNot { it.id == id } }

  /**
   * Changes the list. If the file cannot be written (a full disk, most likely), the change still
   * holds until the app closes, and the file catches up at the next write that succeeds.
   */
  private suspend fun update(change: (List<HubModel>) -> List<HubModel>) {
    mutex.withLock {
      val next = change(state.value ?: load())
      try {
        save(next)
      } catch (error: IOException) {
        Log.w(TAG, "Could not save the list of Hugging Face models", error)
      }
      state.value = next
    }
  }

  private suspend fun load(): List<HubModel> =
    withContext(Dispatchers.IO) {
      if (!file.exists()) return@withContext emptyList()
      runCatching { json.decodeFromString<HubModelsFile>(file.readText()).models }
        .getOrElse { error ->
          Log.w(TAG, "Unreadable list of Hugging Face models; starting a new one", error)
          emptyList()
        }
    }

  private suspend fun save(models: List<HubModel>) =
    withContext(Dispatchers.IO) {
      // Write a copy and swap it in, so a crash mid-write cannot leave half a file.
      val temp = File(file.path + ".tmp")
      temp.writeText(json.encodeToString(HubModelsFile.serializer(), HubModelsFile(VERSION, models)))
      if (!temp.renameTo(file)) {
        file.delete()
        temp.renameTo(file)
      }
    }

  private companion object {
    const val TAG = "HubModelStore"
    const val VERSION = 1
    val json = Json { ignoreUnknownKeys = true }
  }
}

/** Finds any downloadable model by id, and starts and stops downloads from Hugging Face. */
@Singleton
class ModelSources
@Inject
constructor(
  private val catalog: ModelCatalog,
  private val hub: HubModelStore,
  private val store: ModelStore,
  private val downloader: ModelDownloader,
) {

  /** Choosing a free file name and recording it must not interleave, or two downloads could get one name. */
  private val adding = Mutex()

  suspend fun find(id: String): DownloadableModel? = catalog.byId(id) ?: hub.byId(id)

  /**
   * Records [file] of [repo] as a model to download and returns it. A file already recorded is
   * returned as it was, unless it never finished downloading and Hugging Face now has a different
   * version of it: then the record moves to that version, so trying again fetches what exists now.
   *
   * @throws HubException if the file is one of the app's own models or is already on the phone.
   */
  suspend fun addHub(repo: HubRepoDetails, file: HubFile): HubModel =
    adding.withLock {
      val existing = hub.all().firstOrNull { it.repo == repo.id && it.path == file.path }
      if (existing != null) {
        val sameVersion = existing.revision == repo.revision && existing.sha256.equals(file.sha256, ignoreCase = true)
        if (sameVersion || store.find(existing.id) != null) return@withLock existing
        downloader.cancel(existing.id)
        withContext(Dispatchers.IO) { store.partFileFor(existing).delete() }
        val updated = existing.copy(revision = repo.revision, sizeBytes = file.sizeBytes, sha256 = file.sha256, license = repo.license)
        hub.add(updated)
        return@withLock updated
      }
      catalog.models.firstOrNull { it.sha256.equals(file.sha256, ignoreCase = true) }?.let {
        throw HubException("This file is ${it.name}, which is already in the list of models.")
      }
      val taken = catalog.models.map { it.fileName }.toSet() + hub.all().map { it.fileName } + store.takenFileNames()
      val fileName = HubRules.localFileName(repo.id, file.path, taken) ?: throw HubException("A file named ${file.fileName} is already on this phone.")
      val model = HubModel(repo.id, repo.revision, file.path, fileName, file.sizeBytes, file.sha256, repo.license)
      hub.add(model)
      model
    }

  /** Stops the download of [id] and deletes what it fetched. A Hugging Face model not on the phone is forgotten. */
  suspend fun cancel(id: String) {
    val model = find(id) ?: return
    downloader.cancel(id)
    withContext(Dispatchers.IO) { store.partFileFor(model).delete() }
    if (model is HubModel && store.find(id) == null) hub.remove(id)
  }
}
