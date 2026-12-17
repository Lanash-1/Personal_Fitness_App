package com.bodyfitness.app.llm

import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.bodyfitness.app.core.SettingsStore
import com.bodyfitness.app.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the coach can tell the user about its model right now. */
sealed interface ModelStatus {
  /** No model is installed or selected yet. */
  data object NoModel : ModelStatus

  data class Ready(val state: EngineState.Ready) : ModelStatus

  /** [canRetry] is false only when retrying cannot help (for example the file is gone). */
  data class Failed(val message: String, val canRetry: Boolean = true) : ModelStatus
}

/**
 * Decides which model is loaded and when: loads the user's chosen model on demand, and gives its
 * memory back after the app has been in the background for a while.
 */
@Singleton
class LlmController
@Inject
constructor(
  @ApplicationContext private val context: Context,
  private val engine: LlmEngine,
  private val store: ModelStore,
  private val settings: SettingsStore,
  private val device: DeviceInfo,
  @ApplicationScope private val scope: CoroutineScope,
) : DefaultLifecycleObserver {

  val engineState: StateFlow<EngineState> = engine.state

  private val mutex = Mutex()
  private var unloadJob: Job? = null

  /** What the loaded model was asked to load with. Guarded by [mutex]. */
  private var loadedWith: LoadOptions? = null
  private val guard = context.getSharedPreferences("llm_guard", Context.MODE_PRIVATE)

  /** Call once from the Application. */
  fun attach() {
    ProcessLifecycleOwner.get().lifecycle.addObserver(this)
  }

  /**
   * Makes sure the user's chosen model is loaded.
   *
   * @param force load even if the last attempt to load this model killed the app.
   * @param contextTokens overrides the context size chosen for this device (benchmarking only).
   */
  suspend fun ensureLoaded(force: Boolean = false, contextTokens: Int? = null): ModelStatus =
    mutex.withLock {
      val chosen = settings.current()
      val installed = store.refresh()
      val model =
        installed.firstOrNull { it.id == chosen.activeModelId }
          // The chosen file is gone (deleted, storage cleared): fall back to any installed model.
          ?: installed.firstOrNull()?.also { settings.setActiveModel(it.id) }
          ?: return@withLock ModelStatus.NoModel

      val options =
        LoadOptions(
          backend = chosen.backend,
          maxTokens = contextTokens ?: DeviceTier.contextTokens(device.totalRamBytes, model.catalog?.maxTokens),
        )
      val current = engine.state.value
      // Compared with what was asked for, not what was obtained: a graphics-chip request that
      // fell back to the processor would fall back again.
      if (current is EngineState.Ready && current.modelId == model.id && loadedWith == options) {
        return@withLock ModelStatus.Ready(current)
      }

      if (!force && guard.getString(KEY_LOADING, null) == model.id) {
        // A model too big for the device does not fail politely: Android kills the process.
        return@withLock ModelStatus.Failed(
          "${model.displayName} did not finish loading last time and the app closed. " +
            "It may need more memory than this phone has free. Try again, or choose a smaller model."
        )
      }

      // commit(), not apply(): the marker must reach disk before a possible native crash.
      withContext(Dispatchers.IO) { guard.edit().putString(KEY_LOADING, model.id).commit() }
      val result = engine.load(model, options)
      withContext(Dispatchers.IO) { guard.edit().remove(KEY_LOADING).commit() }
      loadedWith = options.takeIf { result is EngineState.Ready }

      when (result) {
        is EngineState.Ready -> ModelStatus.Ready(result)
        is EngineState.Failed -> ModelStatus.Failed("${model.displayName} could not be loaded: ${result.message}")
        else -> ModelStatus.Failed("${model.displayName} could not be loaded")
      }
    }

  suspend fun unload() {
    mutex.withLock { engine.unload() }
  }

  override fun onStart(owner: LifecycleOwner) {
    unloadJob?.cancel()
    unloadJob = null
  }

  override fun onStop(owner: LifecycleOwner) {
    // A loaded model holds 1-3 GB. Keep it for quick returns, then give the memory back.
    unloadJob?.cancel()
    unloadJob =
      scope.launch {
        delay(UNLOAD_AFTER_BACKGROUND_MS)
        unload()
      }
  }

  private companion object {
    const val KEY_LOADING = "loading_model"
    const val UNLOAD_AFTER_BACKGROUND_MS = 3 * 60 * 1000L
  }
}
