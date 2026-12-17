package com.bodyfitness.app.feature.models

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.core.SettingsStore
import com.bodyfitness.app.llm.BackendPref
import com.bodyfitness.app.llm.DeviceInfo
import com.bodyfitness.app.llm.DeviceTier
import com.bodyfitness.app.llm.DownloadState
import com.bodyfitness.app.llm.HubModelStore
import com.bodyfitness.app.llm.HubRules
import com.bodyfitness.app.llm.LlmController
import com.bodyfitness.app.llm.ModelCatalog
import com.bodyfitness.app.llm.ModelDownloader
import com.bodyfitness.app.llm.ModelSources
import com.bodyfitness.app.llm.ModelStore
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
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

/** Where a model in the list comes from. */
enum class ModelSource {
  /** The app's own list, tested with the coach. */
  CATALOG,
  /** Chosen on Hugging Face; not tested with the coach. */
  HUGGING_FACE,
  /** A file the user copied in from the phone. */
  IMPORTED,
}

data class ModelRow(
  val id: String,
  val name: String,
  val summary: String?,
  val sizeBytes: Long,
  /** Storage taken once the model is in use (file plus runtime cache). */
  val storageBytes: Long,
  val license: String?,
  val source: ModelSource,
  val installed: Boolean,
  /** The model the coach currently uses. */
  val active: Boolean,
  val recommended: Boolean,
  /** Needs more memory than this phone has. */
  val tooHeavy: Boolean,
  val download: DownloadState,
)

data class ImportProgress(val copiedBytes: Long, val totalBytes: Long?)

data class ModelsUiState(
  val loading: Boolean = true,
  val rows: List<ModelRow> = emptyList(),
  val deviceRamGb: Int = 0,
  val freeStorageBytes: Long = 0,
  val wifiOnly: Boolean = true,
  val useGpu: Boolean = false,
  val importing: ImportProgress? = null,
  /** A one-off message for the user; cleared with [ModelsViewModel.dismissNotice]. */
  val notice: String? = null,
)

@HiltViewModel
class ModelsViewModel
@Inject
constructor(
  private val catalog: ModelCatalog,
  private val store: ModelStore,
  private val hub: HubModelStore,
  private val sources: ModelSources,
  private val downloader: ModelDownloader,
  private val settings: SettingsStore,
  private val controller: LlmController,
  private val device: DeviceInfo,
) : ViewModel() {

  private val importing = MutableStateFlow<ImportProgress?>(null)
  private val notice = MutableStateFlow<String?>(null)

  @OptIn(ExperimentalCoroutinesApi::class)
  private val downloads: Flow<Map<String, DownloadState>> =
    hub.models
      .map { hubModels -> catalog.models.map { it.id } + hubModels.map { it.id } }
      .distinctUntilChanged()
      .flatMapLatest { downloader.observeAll(it) }

  private val models = combine(store.installed, hub.models, ::Pair)

  val uiState: StateFlow<ModelsUiState> =
    combine(models, settings.settings, downloads, importing, notice) { (installed, hubModels), prefs, downloadStates, importProgress, message ->
        val recommendedId = DeviceTier.recommend(catalog.models, device.totalRamBytes)?.id
        val catalogRows =
          catalog.models.map { model ->
            ModelRow(
              id = model.id,
              name = model.name,
              summary = model.summary,
              sizeBytes = model.sizeBytes,
              storageBytes = model.storageBytes,
              license = model.license,
              source = ModelSource.CATALOG,
              installed = installed.any { it.id == model.id },
              active = prefs.activeModelId == model.id,
              recommended = model.id == recommendedId,
              tooHeavy = DeviceTier.isTooHeavy(model, device.totalRamBytes),
              download = downloadStates[model.id] ?: DownloadState.Idle,
            )
          }
        // Recorded when its download starts, so this also covers downloads under way or failed.
        val hubRows =
          hubModels.map { model ->
            ModelRow(
              id = model.id,
              name = model.name,
              summary = "From Hugging Face: ${model.repo}, file ${model.path}. Not tested with the coach, so it gets the basic logging tools at most.",
              sizeBytes = model.sizeBytes,
              storageBytes = model.storageBytes,
              license = model.license,
              source = ModelSource.HUGGING_FACE,
              installed = installed.any { it.id == model.id },
              active = prefs.activeModelId == model.id,
              recommended = false,
              tooHeavy = HubRules.isTooHeavy(model.sizeBytes, device.nominalRamGb),
              download = downloadStates[model.id] ?: DownloadState.Idle,
            )
          }
        val importedRows =
          installed
            .filter { it.catalog == null && it.hub == null }
            .map { model ->
              ModelRow(
                id = model.id,
                name = model.displayName,
                summary = "Imported file",
                sizeBytes = model.sizeBytes,
                storageBytes = model.sizeBytes * 2,
                license = null,
                source = ModelSource.IMPORTED,
                installed = true,
                active = prefs.activeModelId == model.id,
                recommended = false,
                tooHeavy = false,
                download = DownloadState.Idle,
              )
            }
        ModelsUiState(
          loading = false,
          // Recommended first, then lightest to heaviest.
          rows = catalogRows.sortedWith(compareByDescending<ModelRow> { it.recommended }.thenBy { it.sizeBytes }) + hubRows + importedRows,
          deviceRamGb = device.nominalRamGb,
          freeStorageBytes = store.freeBytes(),
          wifiOnly = prefs.wifiOnlyDownloads,
          useGpu = prefs.backend == BackendPref.GPU,
          importing = importProgress,
          notice = message,
        )
      }
      .flowOn(Dispatchers.IO)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModelsUiState())

  init {
    viewModelScope.launch { store.refresh() }
  }

  fun download(id: String) {
    viewModelScope.launch {
      val model = sources.find(id) ?: return@launch
      downloader.start(model, wifiOnly = settings.current().wifiOnlyDownloads)
    }
  }

  /**
   * Stops a download and deletes the partial file: the user gave up on it, so gigabytes should not
   * stay behind. Also removes a Hugging Face model that is not on the phone from the list.
   */
  fun cancelDownload(id: String) {
    viewModelScope.launch { sources.cancel(id) }
  }

  fun use(id: String) {
    viewModelScope.launch { settings.setActiveModel(id) }
  }

  fun delete(id: String) {
    viewModelScope.launch {
      val model = store.find(id) ?: return@launch
      if (settings.current().activeModelId == id) {
        // The runtime memory-maps the file: release it before the file goes away.
        controller.unload()
        settings.setActiveModel(null)
      }
      store.delete(model)
    }
  }

  fun import(uri: Uri) {
    if (importing.value != null) return
    importing.value = ImportProgress(0, null)
    viewModelScope.launch {
      try {
        var lastShown = 0L
        val model =
          store.import(uri) { copied, total ->
            // Called once per megabyte; refresh the screen every 16 MB.
            if (copied - lastShown >= IMPORT_REPORT_BYTES) {
              lastShown = copied
              importing.value = ImportProgress(copied, total)
            }
          }
        if (settings.current().activeModelId == null) settings.setActiveModel(model.id)
        notice.value = "${model.displayName} is ready to use."
      } catch (error: IOException) {
        notice.value = error.message ?: "The file could not be imported."
      } finally {
        importing.value = null
      }
    }
  }

  fun setWifiOnly(wifiOnly: Boolean) {
    viewModelScope.launch {
      settings.setWifiOnlyDownloads(wifiOnly)
      // Downloads already queued keep the network rule they were started with: restart them.
      uiState.value.rows
        .filter { it.download is DownloadState.Waiting || it.download is DownloadState.Running }
        .forEach { row -> sources.find(row.id)?.let { downloader.start(it, wifiOnly, replace = true) } }
    }
  }

  fun setUseGpu(useGpu: Boolean) {
    viewModelScope.launch { settings.setBackend(if (useGpu) BackendPref.GPU else BackendPref.CPU) }
  }

  fun dismissNotice() {
    notice.update { null }
  }

  private companion object {
    const val IMPORT_REPORT_BYTES = 16L * 1024 * 1024
  }
}
