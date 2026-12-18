package com.bodyfitness.app.llm

import java.io.File
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow

/** What the fake model does for one request (a user message or a batch of tool results). */
sealed interface Step {
  /** Streams [text] in two pieces, then asks for [calls] if any. */
  data class Reply(val text: String = "", val calls: List<ToolCallRequest> = emptyList()) : Step

  /** Streams [textBefore], then fails the way a native error would. */
  data class Fail(val message: String, val textBefore: String = "") : Step

  /** Streams [textBefore], then never finishes: used to test stopping a reply. */
  data class Hang(val textBefore: String = "") : Step
}

/** A scripted [LlmEngine] so the coach can be tested without a model or a device. */
class FakeLlmEngine : LlmEngine {
  private val _state = MutableStateFlow<EngineState>(EngineState.Unloaded)
  override val state: StateFlow<EngineState> = _state

  /** Consumed in order, across sessions. */
  val script = ArrayDeque<Step>()
  val sessions = mutableListOf<FakeSession>()
  val configs = mutableListOf<SessionConfig>()

  /** Reported by every session's [LlmSession.tokenCount]. */
  var tokensInContext: Int? = null

  fun makeReady(
    toolProfile: ToolProfile = ToolProfile.FULL,
    maxTokens: Int? = 4096,
    supportsTools: Boolean = true,
    modelId: String = "test-model",
    supportsImages: Boolean = false,
  ) {
    _state.value =
      EngineState.Ready(
        model = testModel(modelId, toolProfile),
        backend = BackendPref.CPU,
        gpuFallback = false,
        loadMillis = 1,
        maxTokens = maxTokens,
        supportsTools = supportsTools,
        supportsImages = supportsImages,
      )
  }

  override suspend fun load(model: InstalledModel, options: LoadOptions): EngineState {
    makeReady(modelId = model.id)
    return _state.value
  }

  override suspend fun unload() {
    sessions.forEach { it.close() }
    _state.value = EngineState.Unloaded
  }

  override suspend fun openSession(config: SessionConfig): LlmSession {
    if (_state.value !is EngineState.Ready) throw LlmException("No model is loaded")
    sessions.lastOrNull()?.close()
    configs += config
    return FakeSession().also { sessions += it }
  }

  inner class FakeSession : LlmSession {
    val userMessages = mutableListOf<String>()
    val toolModes = mutableListOf<ToolMode>()
    /** The image sent with each user message, null where there was none. */
    val images = mutableListOf<ByteArray?>()
    val toolResults = mutableListOf<List<ToolResult>>()
    var closed = false
      private set

    override val isOpen: Boolean
      get() = !closed

    override fun send(userText: String, toolMode: ToolMode, image: ByteArray?): Flow<LlmEvent> {
      userMessages += userText
      toolModes += toolMode
      images += image
      return play()
    }

    override fun sendToolResults(results: List<ToolResult>): Flow<LlmEvent> {
      toolResults += results
      return play()
    }

    private fun play(): Flow<LlmEvent> = flow {
      if (closed) throw LlmException("This conversation is closed")
      when (val step = script.removeFirstOrNull() ?: error("The fake model has no scripted reply left")) {
        is Step.Reply -> {
          // Two deltas, so tests notice code that keeps only the last piece.
          val half = step.text.length / 2
          if (half > 0) emit(LlmEvent.Text(step.text.substring(0, half)))
          if (step.text.length > half) emit(LlmEvent.Text(step.text.substring(half)))
          if (step.calls.isNotEmpty()) emit(LlmEvent.ToolCalls(step.calls))
          emit(LlmEvent.Done())
        }
        is Step.Fail -> {
          if (step.textBefore.isNotEmpty()) emit(LlmEvent.Text(step.textBefore))
          throw LlmException(step.message)
        }
        is Step.Hang -> {
          if (step.textBefore.isNotEmpty()) emit(LlmEvent.Text(step.textBefore))
          awaitCancellation()
        }
      }
    }

    override fun cancel() = Unit

    override fun tokenCount(): Int? = tokensInContext

    override fun lastStats(): GenerationStats? = null

    override fun close() {
      closed = true
    }
  }

  companion object {
    fun testModel(id: String = "test-model", toolProfile: ToolProfile = ToolProfile.FULL) =
      InstalledModel(
        id = id,
        displayName = "Test model",
        file = File("$id.litertlm"),
        sizeBytes = 1,
        catalog =
          CatalogModel(
            id = id,
            name = "Test model",
            summary = "",
            url = "https://example.invalid/$id.litertlm",
            fileName = "$id.litertlm",
            sizeBytes = 1,
            sha256 = "00",
            license = "Apache-2.0",
            minRamGb = 1,
            toolProfile = toolProfile,
          ),
      )
  }
}
