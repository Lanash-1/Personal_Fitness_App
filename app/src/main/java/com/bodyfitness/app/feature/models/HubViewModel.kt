package com.bodyfitness.app.feature.models

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.core.SettingsStore
import com.bodyfitness.app.llm.DeviceInfo
import com.bodyfitness.app.llm.DownloadState
import com.bodyfitness.app.llm.HubClient
import com.bodyfitness.app.llm.HubException
import com.bodyfitness.app.llm.HubFile
import com.bodyfitness.app.llm.HubLink
import com.bodyfitness.app.llm.HubModel
import com.bodyfitness.app.llm.HubModelStore
import com.bodyfitness.app.llm.HubRepo
import com.bodyfitness.app.llm.HubRepoDetails
import com.bodyfitness.app.llm.HubRules
import com.bodyfitness.app.llm.InstalledModel
import com.bodyfitness.app.llm.ModelCatalog
import com.bodyfitness.app.llm.ModelDownloader
import com.bodyfitness.app.llm.ModelSources
import com.bodyfitness.app.llm.ModelStore
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.SerializationException

/** Something fetched from Hugging Face: on its way, failed with a message for the user, or here. */
sealed interface Load<out T> {
  data object Loading : Load<Nothing>

  data class Failed(val message: String) : Load<Nothing>

  data class Done<T>(val value: T) : Load<T>
}

/** One downloadable file of a repository, and what this phone has of it. */
data class HubFileRow(
  val path: String,
  val fileName: String,
  val sizeBytes: Long,
  val tooHeavy: Boolean,
  /** False for a build made for one chip family. */
  val generic: Boolean,
  /** The app's own model that is this exact file, if any: it is downloaded from the main list. */
  val sameAs: String?,
  /** Set once a download of this file has started. */
  val modelId: String?,
  val installed: Boolean,
  val active: Boolean,
  val download: DownloadState,
)

data class HubCard(
  val repoId: String,
  /** True for the repository opened from a link, which may be at another commit than the list's. */
  val fromLink: Boolean,
  val name: String,
  val owner: String,
  /** Null when not known (a repository opened from a link). */
  val downloads: Long?,
  val license: String?,
  val files: Load<List<HubFileRow>>,
)

data class HubUiState(
  val query: String = "",
  /** What the query means when it is a Hugging Face link or repository id. */
  val link: HubLink? = null,
  /** The repository the user opened from a link. */
  val opened: Load<HubCard>? = null,
  val list: Load<List<HubCard>> = Load.Loading,
  /** Models of the community page left out of the list, and why, for the note under it. */
  val hiddenCount: Int = 0,
  val deviceRamGb: Int = 0,
  val wifiOnly: Boolean = true,
  /** A one-off message for the user; cleared with [HubViewModel.dismissNotice]. */
  val notice: String? = null,
)

private data class OpenedLink(val link: HubLink, val result: Load<HubRepoDetails>)

private data class Browse(
  val list: Load<List<HubRepo>>,
  val details: Map<String, Load<HubRepoDetails>>,
  val query: String,
  val opened: OpenedLink?,
  val notice: String?,
)

private data class OnPhone(
  val hubModels: List<HubModel>,
  val installed: List<InstalledModel>,
  val activeModelId: String?,
  val wifiOnly: Boolean,
  val downloads: Map<String, DownloadState>,
)

/** Browses the LiteRT community's models on Hugging Face, and opens repositories from pasted links. */
@HiltViewModel
class HubViewModel
@Inject
constructor(
  private val client: HubClient,
  catalog: ModelCatalog,
  private val hub: HubModelStore,
  store: ModelStore,
  private val sources: ModelSources,
  private val downloader: ModelDownloader,
  private val settings: SettingsStore,
  private val device: DeviceInfo,
) : ViewModel() {

  private val list = MutableStateFlow<Load<List<HubRepo>>>(Load.Loading)
  private val details = MutableStateFlow<Map<String, Load<HubRepoDetails>>>(emptyMap())
  private val query = MutableStateFlow("")
  private val opened = MutableStateFlow<OpenedLink?>(null)
  private val notice = MutableStateFlow<String?>(null)

  /** File lists load as their cards scroll into view; a few at a time keeps Hugging Face happy. */
  private val fetchSlots = Semaphore(FETCHES_AT_ONCE)

  private val catalogFileNames = catalog.models.map { it.fileName }.toSet()
  private val catalogNameBySha = catalog.models.associate { it.sha256.lowercase() to it.name }

  private val browse = combine(list, details, query, opened, notice, ::Browse)

  @OptIn(ExperimentalCoroutinesApi::class)
  private val onPhone =
    combine(hub.models, store.installed, settings.settings) { hubModels, installed, prefs -> Triple(hubModels, installed, prefs) }
      .flatMapLatest { (hubModels, installed, prefs) ->
        downloader.observeAll(hubModels.map { it.id }).map { OnPhone(hubModels, installed, prefs.activeModelId, prefs.wifiOnlyDownloads, it) }
      }
      .distinctUntilChanged()

  val uiState: StateFlow<HubUiState> =
    combine(browse, onPhone, ::build).flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HubUiState())

  init {
    loadList()
    viewModelScope.launch { store.refresh() }
  }

  fun loadList() {
    list.value = Load.Loading
    viewModelScope.launch { list.value = fetch { client.communityModels() } }
  }

  /** Fetches the file list of a repository in the browse list, once. */
  fun loadDetails(repoId: String) {
    val current = details.value[repoId]
    if (current is Load.Loading || current is Load.Done) return
    val repo = (list.value as? Load.Done)?.value?.firstOrNull { it.id == repoId } ?: return
    details.update { it + (repoId to Load.Loading) }
    viewModelScope.launch {
      val result = fetchSlots.withPermit { fetch { client.details(repo.id, repo.revision) } }
      details.update { it + (repoId to result) }
    }
  }

  fun retryDetails(repoId: String) {
    details.update { it - repoId }
    loadDetails(repoId)
  }

  /** What the search field holds: a search of the list, or a link to open with [openLink]. */
  fun setQuery(text: String) {
    query.value = text
  }

  /** Opens the repository [text] links to. */
  fun openLink(text: String) {
    val link = HubRules.parseLink(text) ?: return
    opened.value = OpenedLink(link, Load.Loading)
    viewModelScope.launch {
      val result = fetch { client.details(link.repo, link.revision) }
      // Only if the user has not opened something else meanwhile.
      opened.update { if (it?.link == link) OpenedLink(link, result) else it }
    }
  }

  fun closeLink() {
    opened.value = null
  }

  /** Downloads [path] of [repoId] as the card the user tapped shows it: the opened link's, or the list's. */
  fun download(repoId: String, path: String, fromLink: Boolean) {
    val repo =
      if (fromLink) (opened.value?.result as? Load.Done)?.value?.takeIf { it.id == repoId } ?: return
      else (details.value[repoId] as? Load.Done)?.value ?: return
    val file = repo.files.firstOrNull { it.path == path } ?: return
    viewModelScope.launch {
      try {
        val model = sources.addHub(repo, file)
        downloader.start(model, wifiOnly = settings.current().wifiOnlyDownloads)
      } catch (error: HubException) {
        notice.value = error.message
      }
    }
  }

  fun cancel(modelId: String) {
    viewModelScope.launch { sources.cancel(modelId) }
  }

  fun use(modelId: String) {
    viewModelScope.launch {
      settings.setActiveModel(modelId)
      notice.value = "The coach now uses this model."
    }
  }

  fun dismissNotice() {
    notice.value = null
  }

  private suspend fun <T> fetch(block: suspend () -> T): Load<T> =
    try {
      Load.Done(block())
    } catch (error: HubException) {
      Load.Failed(error.message ?: "Hugging Face could not be reached.")
    } catch (error: IOException) {
      Load.Failed("Could not reach Hugging Face. Check the internet connection and try again.")
    } catch (error: SerializationException) {
      Load.Failed("Hugging Face sent an answer the app could not read.")
    }

  private fun build(browse: Browse, phone: OnPhone): HubUiState {
    val ramGb = device.nominalRamGb
    val link = HubRules.parseLink(browse.query)
    val recorded = phone.hubModels.associateBy { it.repo to it.path }
    val installedIds = phone.installed.map { it.id }.toSet()

    fun row(repo: HubRepoDetails, file: HubFile): HubFileRow {
      val model = recorded[repo.id to file.path]
      return HubFileRow(
        path = file.path,
        fileName = file.fileName,
        sizeBytes = file.sizeBytes,
        tooHeavy = HubRules.isTooHeavy(file.sizeBytes, ramGb),
        generic = file.generic,
        sameAs = catalogNameBySha[file.sha256],
        modelId = model?.id,
        installed = model != null && model.id in installedIds,
        active = model != null && model.id == phone.activeModelId,
        download = model?.let { phone.downloads[it.id] } ?: DownloadState.Idle,
      )
    }

    val listState: Load<List<HubCard>>
    var hidden = 0
    when (val loaded = browse.list) {
      is Load.Loading -> listState = Load.Loading
      is Load.Failed -> listState = loaded
      is Load.Done -> {
        val withModels = loaded.value.filter { it.modelPaths.isNotEmpty() }
        val browsable = withModels.filter { HubRules.browsable(it, catalogFileNames, ramGb) }
        hidden = withModels.size - browsable.size
        // A link is opened, not searched for.
        val search = browse.query.trim().takeIf { link == null && it.isNotEmpty() }
        listState =
          Load.Done(
            browsable
              .filter { search == null || it.id.contains(search, ignoreCase = true) }
              .map { repo ->
                val files =
                  when (val fetched = browse.details[repo.id]) {
                    null,
                    is Load.Loading -> Load.Loading
                    is Load.Failed -> fetched
                    is Load.Done ->
                      Load.Done(
                        fetched.value.files
                          .filter { HubRules.offered(it.path, catalogFileNames) && catalogNameBySha[it.sha256] == null }
                          // Smallest first: the version most likely to run well on a phone leads.
                          .sortedBy { it.sizeBytes }
                          .map { row(fetched.value, it) }
                      )
                  }
                HubCard(repo.id, fromLink = false, repo.name, repo.owner, repo.downloads, repo.license, files)
              }
              // Rare: every file turned out to lack a checksum, so there is nothing to offer.
              .filterNot { it.files is Load.Done && it.files.value.isEmpty() }
          )
      }
    }

    val openedState =
      browse.opened?.let { open ->
        when (val result = open.result) {
          is Load.Loading -> Load.Loading
          is Load.Failed -> result
          is Load.Done -> openedCard(open.link, result.value, ::row)
        }
      }

    return HubUiState(
      query = browse.query,
      link = link,
      opened = openedState,
      list = listState,
      hiddenCount = hidden,
      deviceRamGb = ramGb,
      wifiOnly = phone.wifiOnly,
      notice = browse.notice,
    )
  }

  /**
   * A repository opened from a link shows all its model files: the ones to download from here first
   * (smallest leading), then builds for one chip, then copies of the app's own models.
   */
  private fun openedCard(link: HubLink, repo: HubRepoDetails, row: (HubRepoDetails, HubFile) -> HubFileRow): Load<HubCard> {
    if (repo.gated) {
      return Load.Failed("${repo.id} needs a Hugging Face account and accepting its terms before downloading. The app cannot sign in to Hugging Face.")
    }
    val files = repo.files.filter { link.path == null || it.path == link.path }
    if (files.isEmpty()) {
      return Load.Failed(
        if (link.path != null) "${link.path} is not a model file this app can download. It runs .litertlm files only."
        else "${repo.id} has no .litertlm files. This app can only run models in the LiteRT-LM format."
      )
    }
    val rows = files.map { row(repo, it) }.sortedWith(compareBy({ it.sameAs != null }, { !it.generic }, { it.sizeBytes }))
    return Load.Done(HubCard(repo.id, fromLink = true, repo.name, repo.owner, downloads = null, license = repo.license, files = Load.Done(rows)))
  }

  private companion object {
    const val FETCHES_AT_ONCE = 4
  }
}
