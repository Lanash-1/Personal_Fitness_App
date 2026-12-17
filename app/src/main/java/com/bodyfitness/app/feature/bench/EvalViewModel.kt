package com.bodyfitness.app.feature.bench

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.coach.EvalReport
import com.bodyfitness.app.coach.EvalResult
import com.bodyfitness.app.coach.ToolEval
import com.bodyfitness.app.llm.LlmController
import com.bodyfitness.app.llm.LlmException
import com.bodyfitness.app.llm.ModelStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EvalUiState(
  val running: Boolean = false,
  val done: Int = 0,
  val total: Int = 0,
  /** Messages that went wrong so far, newest last. */
  val misses: List<EvalResult> = emptyList(),
  val report: EvalReport? = null,
  val problem: String? = null,
)

/** Runs the coach check on the chosen model. A debug tool: it decides defaults, users never need it. */
@HiltViewModel
class EvalViewModel @Inject constructor(private val controller: LlmController, private val eval: ToolEval) : ViewModel() {

  private val _uiState = MutableStateFlow(EvalUiState())
  val uiState: StateFlow<EvalUiState> = _uiState.asStateFlow()

  private var job: Job? = null

  fun run() {
    if (_uiState.value.running) return
    _uiState.value = EvalUiState(running = true)
    job =
      viewModelScope.launch {
        try {
          val ready =
            when (val status = controller.ensureLoaded()) {
              is ModelStatus.Ready -> status.state
              is ModelStatus.Failed -> return@launch fail(status.message)
              ModelStatus.NoModel -> return@launch fail("No model is installed. Download one first.")
            }
          val report =
            eval.run(ready) { done, total, result ->
              _uiState.update { it.copy(done = done, total = total, misses = if (result != null && !result.right) it.misses + result else it.misses) }
            }
          _uiState.update { it.copy(report = report) }
        } catch (error: LlmException) {
          fail(error.message ?: "The model failed")
        } finally {
          _uiState.update { it.copy(running = false) }
        }
      }
  }

  fun stop() {
    job?.cancel()
  }

  /** The outcome as plain text, for pasting into a message. */
  fun report(): String = _uiState.value.report?.text().orEmpty()

  private fun fail(message: String) {
    _uiState.update { it.copy(problem = message) }
  }
}
