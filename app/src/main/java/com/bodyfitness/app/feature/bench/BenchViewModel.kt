package com.bodyfitness.app.feature.bench

import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.core.ProcessMemory
import com.bodyfitness.app.core.formatBytes
import com.bodyfitness.app.llm.DeviceInfo
import com.bodyfitness.app.llm.EngineState
import com.bodyfitness.app.llm.LlmController
import com.bodyfitness.app.llm.LlmEngine
import com.bodyfitness.app.llm.LlmEvent
import com.bodyfitness.app.llm.LlmException
import com.bodyfitness.app.llm.ModelStatus
import com.bodyfitness.app.llm.ParamType
import com.bodyfitness.app.llm.SessionConfig
import com.bodyfitness.app.llm.ToolArgs
import com.bodyfitness.app.llm.ToolCallRequest
import com.bodyfitness.app.llm.ToolParam
import com.bodyfitness.app.llm.ToolResult
import com.bodyfitness.app.llm.ToolSpec
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BenchStep(val title: String, val detail: String, val status: Status) {
  enum class Status { RUNNING, PASS, FAIL, INFO }
}

data class BenchUiState(
  val running: Boolean = false,
  val steps: List<BenchStep> = emptyList(),
  /** Context size to load the model with; null uses what the app picks for this device. */
  val contextTokens: Int? = null,
)

/**
 * Measures what the chosen model can actually do on this device: how long it takes to load, how
 * fast it writes, how much memory it holds, and whether it calls tools correctly. These numbers
 * decide which model a class of phone gets by default.
 */
@HiltViewModel
class BenchViewModel
@Inject
constructor(
  private val controller: LlmController,
  private val engine: LlmEngine,
  private val device: DeviceInfo,
) : ViewModel() {

  private val _uiState = MutableStateFlow(BenchUiState())
  val uiState: StateFlow<BenchUiState> = _uiState.asStateFlow()

  fun setContextTokens(tokens: Int?) {
    if (!_uiState.value.running) _uiState.update { it.copy(contextTokens = tokens) }
  }

  fun run() {
    if (_uiState.value.running) return
    _uiState.update { BenchUiState(running = true, contextTokens = it.contextTokens) }
    viewModelScope.launch {
      try {
        runAll()
      } catch (error: LlmException) {
        add("Stopped", error.message ?: "The model failed", BenchStep.Status.FAIL)
      } finally {
        _uiState.update { it.copy(running = false) }
      }
    }
  }

  /** The results as plain text, for pasting into a message or an issue. */
  fun report(): String =
    _uiState.value.steps.joinToString("\n") { "[${it.status}] ${it.title}: ${it.detail.replace("\n", " ")}" }

  private suspend fun runAll() {
    add(
      "Device",
      "${Build.MANUFACTURER} ${Build.MODEL} · ${chipset()} · Android ${Build.VERSION.RELEASE}\n" +
        "${device.nominalRamGb} GB memory, ${formatBytes(device.availableRamBytes())} available now",
      BenchStep.Status.INFO,
    )

    // Unload first so the load time is a cold load, not a cached no-op.
    running("Load model")
    controller.unload()
    val ready =
      when (val status = controller.ensureLoaded(force = true, contextTokens = _uiState.value.contextTokens)) {
        is ModelStatus.Ready -> status.state
        is ModelStatus.Failed -> return finish(status.message, BenchStep.Status.FAIL)
        ModelStatus.NoModel -> return finish("No model is installed. Download one first.", BenchStep.Status.FAIL)
      }
    finish(
      "${ready.model.displayName} on ${ready.backend}" +
        (if (ready.gpuFallback) " (graphics chip unavailable)" else "") +
        String.format(Locale.US, " · %.1f s", ready.loadMillis / 1000.0) +
        " · context ${ready.maxTokens ?: "default"} tokens" +
        (if (_uiState.value.contextTokens == null) " (automatic)" else "") +
        " · tools ${if (ready.supportsTools) "supported" else "not supported"}",
      BenchStep.Status.PASS,
    )
    memory("Memory after load")

    writingSpeed(ready)
    if (ready.supportsTools) {
      toolWithoutArguments(ready)
      toolWithArguments(ready)
    } else {
      add("Tool calling", "This model file cannot call tools; the coach will be advice-only.", BenchStep.Status.INFO)
    }
    memory("Peak memory")
  }

  private suspend fun writingSpeed(ready: EngineState.Ready) {
    running("Writing speed")
    val session = engine.openSession(SessionConfig(systemPrompt = "You are a concise fitness coach.", sampler = sampler(ready), maxOutputTokens = 200))
    session.use {
      val started = SystemClock.elapsedRealtime()
      val reply = collect(it.send("Explain progressive overload in three sentences."))
      val seconds = (SystemClock.elapsedRealtime() - started) / 1000.0
      val stats = it.lastStats()
      val speed =
        if (stats != null) {
          String.format(
            Locale.US,
            "%.1f tokens/s writing (%d tokens) · %.0f tokens/s reading · first word after %.1f s · %.1f s in total",
            stats.outputTokensPerSecond,
            stats.outputTokens,
            stats.promptTokensPerSecond,
            stats.timeToFirstTokenSeconds,
            seconds,
          )
        } else {
          String.format(Locale.US, "%.1f s in total (the runtime reported no speed figures)", seconds)
        }
      finish("$speed\n“${reply.text.trim().take(REPLY_PREVIEW)}”", if (reply.text.isBlank()) BenchStep.Status.FAIL else BenchStep.Status.PASS)
    }
  }

  /** The simplest round trip: notice a tool is needed, call it, use the result. */
  private suspend fun toolWithoutArguments(ready: EngineState.Ready) {
    running("Tool call: read a value")
    val tool = ToolSpec("get_step_count", "Get how many steps the user has walked today.")
    val session = engine.openSession(SessionConfig(systemPrompt = TOOL_PROMPT, tools = listOf(tool), sampler = sampler(ready), maxOutputTokens = 200))
    session.use {
      val first = collect(it.send("How many steps have I walked today?"))
      val call = first.calls.firstOrNull { call -> call.name == tool.name }
      if (call == null) {
        return finish("The model answered without calling the tool: “${first.text.trim().take(REPLY_PREVIEW)}”", BenchStep.Status.FAIL)
      }
      val second = collect(it.sendToolResults(listOf(ToolResult(tool.name, mapOf("steps" to STEPS)))))
      val quoted = second.text.replace(",", "").contains(STEPS.toString())
      finish(
        "Called ${call.name}, then said: “${second.text.trim().take(REPLY_PREVIEW)}”",
        if (quoted) BenchStep.Status.PASS else BenchStep.Status.FAIL,
      )
    }
  }

  /** Harder: pull a number out of a sentence and put it in the right argument. */
  private suspend fun toolWithArguments(ready: EngineState.Ready) {
    running("Tool call: fill in a value")
    val tool =
      ToolSpec(
        "log_weight",
        "Save the user's body weight.",
        listOf(ToolParam("weight_kg", ParamType.NUMBER, "Body weight in kilograms")),
      )
    val session = engine.openSession(SessionConfig(systemPrompt = TOOL_PROMPT, tools = listOf(tool), sampler = sampler(ready), maxOutputTokens = 200))
    session.use {
      val first = collect(it.send("I weighed 72.5 kg this morning, please log it."))
      val call = first.calls.firstOrNull { call -> call.name == tool.name }
      if (call == null) {
        return finish("The model answered without calling the tool: “${first.text.trim().take(REPLY_PREVIEW)}”", BenchStep.Status.FAIL)
      }
      val weight = ToolArgs(call.arguments).double("weight_kg")
      val correct = weight != null && abs(weight - WEIGHT) < 0.01
      val second = collect(it.sendToolResults(listOf(ToolResult(tool.name, mapOf("saved" to true)))))
      finish(
        "Called ${call.name}(${call.arguments}), then said: “${second.text.trim().take(REPLY_PREVIEW)}”",
        if (correct) BenchStep.Status.PASS else BenchStep.Status.FAIL,
      )
    }
  }

  private class Reply(val text: String, val calls: List<ToolCallRequest>)

  private suspend fun collect(events: Flow<LlmEvent>): Reply {
    val text = StringBuilder()
    val calls = mutableListOf<ToolCallRequest>()
    events.collect { event ->
      when (event) {
        is LlmEvent.Text -> text.append(event.delta)
        is LlmEvent.ToolCalls -> calls += event.calls
        is LlmEvent.Done -> Unit
      }
    }
    return Reply(text.toString(), calls)
  }

  private fun sampler(ready: EngineState.Ready) = ready.model.catalog?.sampler?.toSettings()

  private fun memory(title: String) {
    val memory = ProcessMemory.read()
    add(
      title,
      if (memory == null) "Not available on this device"
      else "${formatBytes(memory.residentBytes)} in use, ${formatBytes(memory.peakResidentBytes)} at peak · ${formatBytes(device.availableRamBytes())} left on the phone",
      BenchStep.Status.INFO,
    )
  }

  private fun add(title: String, detail: String, status: BenchStep.Status) {
    _uiState.update { it.copy(steps = it.steps + BenchStep(title, detail, status)) }
  }

  private fun running(title: String) = add(title, "Running…", BenchStep.Status.RUNNING)

  /** Completes the step most recently started with [running]. */
  private fun finish(detail: String, status: BenchStep.Status) {
    _uiState.update { state ->
      val index = state.steps.indexOfLast { it.status == BenchStep.Status.RUNNING }
      if (index < 0) state else state.copy(steps = state.steps.toMutableList().also { it[index] = it[index].copy(detail = detail, status = status) })
    }
  }

  private fun chipset(): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else Build.HARDWARE

  private companion object {
    const val TOOL_PROMPT = "You are a fitness coach inside an app. Use the available tools to read or save the user's data. Never guess a value a tool can give you."
    const val STEPS = 7421
    const val WEIGHT = 72.5
    const val REPLY_PREVIEW = 220
  }
}
