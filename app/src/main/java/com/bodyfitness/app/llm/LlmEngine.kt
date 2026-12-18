package com.bodyfitness.app.llm

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * The app's only view of a language model. Everything above this file is runtime-agnostic, so the
 * LiteRT-LM implementation can be swapped (AICore/Gemini Nano, a test fake) without touching the
 * coach or the UI.
 */
interface LlmEngine {
  val state: StateFlow<EngineState>

  /**
   * Loads [model], replacing whatever was loaded. Never throws for load failures: the outcome is
   * the returned state ([EngineState.Ready] or [EngineState.Failed]), also published on [state].
   */
  suspend fun load(model: InstalledModel, options: LoadOptions): EngineState

  /** Releases the model and its memory. Open sessions become unusable. */
  suspend fun unload()

  /**
   * Opens a conversation. Only one session is live at a time: opening a new one closes the
   * previous one.
   *
   * @throws LlmException if no model is loaded or the runtime rejects the configuration.
   */
  suspend fun openSession(config: SessionConfig): LlmSession
}

/** One conversation with the loaded model. Not thread-safe: one reply at a time. */
interface LlmSession : AutoCloseable {
  /**
   * Sends a user message and streams the reply. Collect to completion or cancel the collector.
   *
   * @param image a JPEG or PNG to go with the message. Only for a model loaded with
   *   [EngineState.Ready.supportsImages]; the runtime rejects it otherwise.
   */
  fun send(userText: String, toolMode: ToolMode = ToolMode.AUTO, image: ByteArray? = null): Flow<LlmEvent>

  /** Answers the tool calls from the previous reply and streams the model's follow-up. */
  fun sendToolResults(results: List<ToolResult>): Flow<LlmEvent>

  /** Stops the reply in progress, if any. The session should be discarded afterwards. */
  fun cancel()

  /** False once the session was closed, including by the engine unloading or reopening. */
  val isOpen: Boolean

  /** Tokens currently held in the context window, or null if the runtime cannot say. */
  fun tokenCount(): Int?

  /** Speed figures for the most recent reply, or null if unavailable. */
  fun lastStats(): GenerationStats?
}

/** Photos one conversation can hold. The coach opens a new conversation after each one. */
const val MAX_IMAGES_PER_SESSION = 1

enum class BackendPref { CPU, GPU }

data class LoadOptions(
  val backend: BackendPref = BackendPref.CPU,
  /** Context window in tokens (system prompt + history + reply). Null uses the model default. */
  val maxTokens: Int? = null,
)

sealed interface EngineState {
  data object Unloaded : EngineState

  data class Loading(val modelId: String) : EngineState

  data class Ready(
    val model: InstalledModel,
    val backend: BackendPref,
    /** True when GPU was requested but failed to initialise and CPU was used instead. */
    val gpuFallback: Boolean,
    val loadMillis: Long,
    /** Size of the context window in tokens, when known. */
    val maxTokens: Int?,
    /** False when the model file itself cannot do function calling. */
    val supportsTools: Boolean,
    /** True when the model file can look at photos and its image part loaded. */
    val supportsImages: Boolean = false,
  ) : EngineState {
    val modelId: String
      get() = model.id

    /** The tools the coach may offer this model. */
    val toolProfile: ToolProfile
      get() = if (supportsTools) model.toolProfile else ToolProfile.NONE
  }

  data class Failed(val modelId: String, val message: String) : EngineState
}

data class SamplerSettings(val topK: Int, val topP: Double, val temperature: Double)

enum class ChatRole { USER, ASSISTANT }

data class ChatTurn(val role: ChatRole, val text: String)

data class SessionConfig(
  val systemPrompt: String,
  val tools: List<ToolSpec> = emptyList(),
  /** Earlier turns to replay, used when a conversation is rebuilt. */
  val history: List<ChatTurn> = emptyList(),
  /** Null uses the model's own defaults. */
  val sampler: SamplerSettings? = null,
  val maxOutputTokens: Int? = null,
  /** Let reasoning-capable models think before answering. Slower; off by default. */
  val thinking: Boolean = false,
)

/** Whether the model may answer in text, must call a tool, or must not call one. */
enum class ToolMode { AUTO, NONE, REQUIRED }

sealed interface LlmEvent {
  /** A piece of the visible reply. Pieces are deltas: concatenate them. */
  data class Text(val delta: String) : LlmEvent

  /** The model wants these tools run. Reply with [LlmSession.sendToolResults]. */
  data class ToolCalls(val calls: List<ToolCallRequest>) : LlmEvent

  /** The reply ended. Always the last event. */
  data class Done(val cancelled: Boolean = false) : LlmEvent
}

data class ToolCallRequest(val name: String, val arguments: Map<String, Any?>)

/** [payload] must contain only maps, lists, strings, numbers, booleans and nulls. */
data class ToolResult(val name: String, val payload: Map<String, Any?>)

data class GenerationStats(
  val promptTokens: Int,
  val outputTokens: Int,
  val promptTokensPerSecond: Double,
  val outputTokensPerSecond: Double,
  val timeToFirstTokenSeconds: Double,
)

class LlmException(message: String, cause: Throwable? = null) : Exception(message, cause)
