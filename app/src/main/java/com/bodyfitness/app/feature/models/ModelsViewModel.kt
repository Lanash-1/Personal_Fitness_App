package com.bodyfitness.app.feature.models

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.core.SettingsStore
import com.bodyfitness.app.llm.BackendPref
import com.bodyfitness.app.llm.DeviceInfo
import com.bodyfitness.app.llm.DeviceTier
import com.bodyfitness.app.llm.DownloadState
import com.bodyfitness.app.llm.LlmController
import com.bodyfitness.app.llm.ModelCatalog
import com.bodyfitness.app.llm.ModelDownloader
import com.bodyfitness.app.llm.ModelStore
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ModelRow(
  val id: String,
  val name: String,
  val summary: String?,
  val sizeBytes: Long,
  /** Storage taken once the model is in use (file plus runtime cache). */
  val storageBytes: Long,
  val license: String?,
  /** False for files the user imported. */
  val inCatalog: Boolean,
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
  private val downloader: ModelDownloader,
  private val settings: SettingsStore,
  private val controller: LlmController,
  private val device: DeviceInfo,
) : ViewModel() {

  private val importing = MutableStateFlow<ImportProgress?>(null)
  private val notice = MutableStateFlow<String?>(null)

  private val downloads: Flow<Map<String, DownloadState>> =
    combine(catalog.models.map { model -> downloader.observe(model.id).map { model.id to it } }) { it.toMap() }

  val uiState: StateFlow<ModelsUiState> =
    combine(store.installed, settings.settings, downloads, importing, notice) { installed, prefs, downloadStates, importProgress, message ->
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
              inCatalog = true,
              installed = installed.any { it.id == model.id },
              active = prefs.activeModelId == model.id,
              recommended = model.id == recommendedId,
              tooHeavy = DeviceTier.isTooHeavy(model, device.totalRamBytes),
              download = downloadStates[model.id] ?: DownloadState.Idle,
            )
          }
        val importedRows =
          installed
            .filter { it.catalog == null }
            .map { model ->
              ModelRow(
                id = model.id,
                name = model.displayName,
                summary = "Imported file",
                sizeBytes = model.sizeBytes,
                storageBytes = model.sizeBytes * 2,
                license = null,
                inCatalog = false,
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
          rows = catalogRows.sortedWith(compareByDescending<ModelRow> { it.recommended }.thenBy { it.sizeBytes }) + importedRows,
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
    val model = catalog.byId(id) ?: return
    viewModelScope.launch { downloader.start(model, wifiOnly = settings.current().wifiOnlyDownloads) }
  }

  fun cancelDownload(id: String) {
    val model = catalog.byId(id) ?: return
    downloader.cancel(id)
    // The user gave up on it: do not leave gigabytes of partial file behind.
    viewModelScope.launch(Dispatchers.IO) { store.partFileFor(model).delete() }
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
        .mapNotNull { catalog.byId(it.id) }
        .forEach { downloader.start(it, wifiOnly, replace = true) }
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
