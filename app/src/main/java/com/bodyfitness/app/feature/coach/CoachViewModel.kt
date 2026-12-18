package com.bodyfitness.app.feature.coach

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.coach.CoachMessage
import com.bodyfitness.app.coach.CoachOrchestrator
import com.bodyfitness.app.core.LaunchRequests
import com.bodyfitness.app.core.SettingsStore
import com.bodyfitness.app.data.CoachPhotos
import java.io.File
import com.bodyfitness.app.llm.BackendPref
import com.bodyfitness.app.llm.EngineState
import com.bodyfitness.app.llm.LlmController
import com.bodyfitness.app.llm.ModelStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface CoachStatus {
  /** Working out whether a model is available; shown for a moment at most. */
  data object Checking : CoachStatus

  data object NoModel : CoachStatus

  data object Loading : CoachStatus

  data class Ready(
    val modelName: String,
    val backend: BackendPref,
    val gpuFallback: Boolean,
    /** Whether the model can look at a photo. */
    val seesPhotos: Boolean = false,
  ) : CoachStatus

  data class Failed(val message: String) : CoachStatus
}

data class CoachUiState(
  val status: CoachStatus = CoachStatus.Checking,
  val messages: List<CoachMessage> = emptyList(),
  val generating: Boolean = false,
  /** The photo waiting to go with the next message. */
  val attached: PhotoDraft = PhotoDraft.None,
)

sealed interface PhotoDraft {
  data object None : PhotoDraft

  /** Being copied in and shrunk. */
  data object Preparing : PhotoDraft

  data class Ready(val name: String) : PhotoDraft

  data class Failed(val message: String) : PhotoDraft
}

@HiltViewModel
class CoachViewModel
@Inject
constructor(
  private val controller: LlmController,
  private val orchestrator: CoachOrchestrator,
  private val settings: SettingsStore,
  private val launches: LaunchRequests,
  private val photos: CoachPhotos,
) : ViewModel() {

  /** True once the user has agreed to voice typing going through the phone's speech service. */
  val voiceServiceAccepted: StateFlow<Boolean> =
    settings.settings.map { it.voiceServiceAccepted }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

  fun acceptVoiceService() {
    viewModelScope.launch { settings.setVoiceServiceAccepted(true) }
  }

  private val status = MutableStateFlow<CoachStatus>(CoachStatus.Checking)
  private val generating = MutableStateFlow(false)
  private val attached = MutableStateFlow<PhotoDraft>(PhotoDraft.None)

  val uiState: StateFlow<CoachUiState> =
    combine(status, orchestrator.transcript, generating, attached, ::CoachUiState)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CoachUiState())

  private var loadJob: Job? = null
  private var replyJob: Job? = null

  init {
    // The conversation from last time, before anything new is said. Photos of messages that
    // were trimmed off its old end go.
    viewModelScope.launch {
      orchestrator.open()
      photos.prune(orchestrator.transcript.value.mapNotNull { it.photo }.toSet() + listOfNotNull((attached.value as? PhotoDraft.Ready)?.name))
    }
    // The daily check-in was tapped: its question is asked once the coach can answer.
    viewModelScope.launch {
      combine(launches.question, status) { question, status -> question.takeIf { status is CoachStatus.Ready } }
        .filterNotNull()
        .collect { question ->
          launches.questionAsked()
          send(question)
        }
    }
    viewModelScope.launch {
      controller.engineState.collect { engine ->
        when (engine) {
          is EngineState.Loading -> status.value = CoachStatus.Loading
          // The model was released (the app sat in the background): it reloads on next show.
          is EngineState.Unloaded -> if (status.value is CoachStatus.Ready) status.value = CoachStatus.Checking
          else -> Unit
        }
      }
    }
  }

  /** Call every time the screen comes to the front. */
  fun onShown() = load(force = false)

  fun retry() = load(force = true)

  private fun load(force: Boolean) {
    if (loadJob?.isActive == true) return
    loadJob =
      viewModelScope.launch {
        status.value =
          when (val result = controller.ensureLoaded(force)) {
            ModelStatus.NoModel -> CoachStatus.NoModel
            is ModelStatus.Failed -> CoachStatus.Failed(result.message)
            is ModelStatus.Ready ->
              CoachStatus.Ready(
                modelName = result.state.model.displayName,
                backend = result.state.backend,
                gpuFallback = result.state.gpuFallback,
                seesPhotos = result.state.supportsImages,
              )
          }
      }
  }

  fun send(text: String) {
    val photo = (attached.value as? PhotoDraft.Ready)?.name
    if (generating.value || status.value !is CoachStatus.Ready || (text.isBlank() && photo == null)) return
    if (attached.value == PhotoDraft.Preparing) return
    generating.value = true
    attached.value = PhotoDraft.None
    replyJob =
      viewModelScope.launch {
        try {
          val jpeg = photo?.let { photos.bytes(it) }
          if (photo != null && jpeg == null) {
            attached.value = PhotoDraft.Failed("That photo is no longer on the phone. Add it again.")
            return@launch
          }
          orchestrator.send(text, if (photo != null && jpeg != null) CoachOrchestrator.Photo(photo, jpeg) else null)
        } finally {
          generating.value = false
        }
      }
  }

  /** Where the camera should put a new photo. */
  fun cameraTarget(): Uri = photos.cameraTarget()

  /** Takes the photo at [uri] to go with the next message. */
  fun attach(uri: Uri) {
    if (attached.value == PhotoDraft.Preparing) return
    attached.value = PhotoDraft.Preparing
    viewModelScope.launch {
      attached.value = photos.import(uri)?.let { PhotoDraft.Ready(it) } ?: PhotoDraft.Failed("That photo could not be opened. Try another one.")
    }
  }

  fun detach() {
    attached.value = PhotoDraft.None
  }

  fun photoFile(name: String): File = photos.file(name)

  /** Stops the reply being written; what has arrived so far stays. */
  fun stop() {
    replyJob?.cancel()
  }

  fun newChat() {
    if (generating.value) return
    viewModelScope.launch {
      orchestrator.clear()
      photos.prune(setOfNotNull((attached.value as? PhotoDraft.Ready)?.name))
    }
  }

  /** Takes back something the coach saved. */
  fun undo(actionId: Long) {
    if (generating.value) return
    viewModelScope.launch { orchestrator.undo(actionId) }
  }

  /** Answers a change the coach proposed and is waiting on. */
  fun decide(messageId: Long, toolName: String, accept: Boolean) {
    if (generating.value) return
    viewModelScope.launch { orchestrator.decide(messageId, toolName, accept) }
  }
}
