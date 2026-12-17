package com.bodyfitness.app.feature.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.coach.CoachMessage
import com.bodyfitness.app.coach.CoachOrchestrator
import com.bodyfitness.app.core.LaunchRequests
import com.bodyfitness.app.core.SettingsStore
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

  data class Ready(val modelName: String, val backend: BackendPref, val gpuFallback: Boolean) : CoachStatus

  data class Failed(val message: String) : CoachStatus
}

data class CoachUiState(
  val status: CoachStatus = CoachStatus.Checking,
  val messages: List<CoachMessage> = emptyList(),
  val generating: Boolean = false,
)

@HiltViewModel
class CoachViewModel
@Inject
constructor(
  private val controller: LlmController,
  private val orchestrator: CoachOrchestrator,
  private val settings: SettingsStore,
  private val launches: LaunchRequests,
) : ViewModel() {

  /** True once the user has agreed to voice typing going through the phone's speech service. */
  val voiceServiceAccepted: StateFlow<Boolean> =
    settings.settings.map { it.voiceServiceAccepted }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

  fun acceptVoiceService() {
    viewModelScope.launch { settings.setVoiceServiceAccepted(true) }
  }

  private val status = MutableStateFlow<CoachStatus>(CoachStatus.Checking)
  private val generating = MutableStateFlow(false)

  val uiState: StateFlow<CoachUiState> =
    combine(status, orchestrator.transcript, generating, ::CoachUiState)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CoachUiState())

  private var loadJob: Job? = null
  private var replyJob: Job? = null

  init {
    // The conversation from last time, before anything new is said.
    viewModelScope.launch { orchestrator.open() }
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
              )
          }
      }
  }

  fun send(text: String) {
    if (generating.value || status.value !is CoachStatus.Ready || text.isBlank()) return
    generating.value = true
    replyJob =
      viewModelScope.launch {
        try {
          orchestrator.send(text)
        } finally {
          generating.value = false
        }
      }
  }

  /** Stops the reply being written; what has arrived so far stays. */
  fun stop() {
    replyJob?.cancel()
  }

  fun newChat() {
    if (generating.value) return
    viewModelScope.launch { orchestrator.clear() }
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
