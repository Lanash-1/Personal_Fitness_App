package com.bodyfitness.app.llm

import android.os.SystemClock
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.BackendType
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.LlmCapability
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.Modality
import com.google.ai.edge.litertlm.ModelInfo
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.ai.edge.litertlm.ToolChoice
import com.google.ai.edge.litertlm.tool
import java.io.File
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** [LlmEngine] backed by Google's LiteRT-LM runtime, running `.litertlm` models on-device. */
@Singleton
class LiteRtLmEngine @Inject constructor(private val store: ModelStore) : LlmEngine {

  private val mutex = Mutex()
  private val _state = MutableStateFlow<EngineState>(EngineState.Unloaded)
  override val state: StateFlow<EngineState> = _state.asStateFlow()

  // Guarded by [mutex].
  private var engine: Engine? = null
  private var session: Session? = null
  private var capabilities = Capabilities()

  override suspend fun load(model: InstalledModel, options: LoadOptions): EngineState =
    mutex.withLock {
      withContext(Dispatchers.IO) {
        releaseLocked()
        _state.value = EngineState.Loading(model.id)
        val started = SystemClock.elapsedRealtime()
        val metadata = inspect(model.file)
        // The metadata flag is missing from many converted model files that do call tools, so
        // for catalog models the catalog (checked by the benchmark) decides. Imported files
        // have nothing else to go by.
        val tools = model.catalog?.let { it.toolProfile != ToolProfile.NONE } ?: metadata.functionCalling
        capabilities = metadata.copy(functionCalling = tools)
        // Never ask for more than the file supports; null lets the model use its own size.
        val contextTokens = options.maxTokens?.let { wanted -> metadata.maxContextTokens?.let { minOf(it, wanted) } ?: wanted }
        Log.i(TAG, "Loading ${model.id} on ${options.backend}: metadata=$metadata, tools=$tools, context=$contextTokens")

        var backend = options.backend
        var vision = metadata.vision
        var loaded = runCatching { createEngine(model.file, backend, contextTokens, vision) }
        if (loaded.isFailure && backend == BackendPref.GPU) {
          // GPU delegates are missing or broken on plenty of chipsets; CPU works everywhere.
          Log.w(TAG, "GPU backend failed for ${model.id}, falling back to CPU", loaded.exceptionOrNull())
          backend = BackendPref.CPU
          loaded = runCatching { createEngine(model.file, backend, contextTokens, vision) }
        }
        if (loaded.isFailure && vision) {
          // Chat matters more than photos: without its image part the model still talks.
          Log.w(TAG, "Loading ${model.id} with its image part failed, loading it without", loaded.exceptionOrNull())
          vision = false
          loaded = runCatching { createEngine(model.file, backend, contextTokens, vision) }
        }

        val newState =
          loaded.fold(
            onSuccess = { created ->
              engine = created
              EngineState.Ready(
                model = model,
                backend = backend,
                gpuFallback = backend != options.backend,
                loadMillis = SystemClock.elapsedRealtime() - started,
                maxTokens = contextTokens ?: capabilities.maxContextTokens,
                supportsTools = capabilities.functionCalling,
                supportsImages = vision,
              )
            },
            onFailure = { error ->
              Log.e(TAG, "Failed to load ${model.id}", error)
              EngineState.Failed(model.id, error.message ?: error.javaClass.simpleName)
            },
          )
        _state.value = newState
        newState
      }
    }

  override suspend fun unload() {
    mutex.withLock {
      withContext(Dispatchers.IO) {
        releaseLocked()
        _state.value = EngineState.Unloaded
      }
    }
  }

  override suspend fun openSession(config: SessionConfig): LlmSession =
    mutex.withLock {
      withContext(Dispatchers.IO) {
        val current = engine ?: throw LlmException("No model is loaded")
        session?.close()
        session = null
        val conversation =
          try {
            createConversation(current, config)
          } catch (error: Throwable) {
            throw LlmException("Could not start a conversation: ${error.message}", error)
          }
        Session(conversation.first, constrained = conversation.second).also { session = it }
      }
    }

  private fun releaseLocked() {
    session?.close()
    session = null
    engine?.let { runCatching { it.close() }.onFailure { e -> Log.w(TAG, "Engine close failed", e) } }
    engine = null
  }

  @OptIn(ExperimentalApi::class)
  private fun createEngine(file: File, backend: BackendPref, maxTokens: Int?, vision: Boolean): Engine {
    // Needed for Conversation.getBenchmarkInfo(), which feeds the speed figures.
    ExperimentalFlags.enableBenchmark = true
    val config =
      EngineConfig(
        modelPath = file.absolutePath,
        backend = backend.toRuntime(),
        // The image part runs where the text part does, unless the file says it cannot run there.
        visionBackend = if (vision) visionBackend(backend).toRuntime() else null,
        maxNumTokens = maxTokens,
        maxNumImages = if (vision) MAX_IMAGES_PER_SESSION else null,
        cacheDir = store.runtimeCacheDir.absolutePath,
      )
    val created = Engine(config)
    try {
      created.initialize()
    } catch (error: Throwable) {
      runCatching { created.close() }
      throw error
    }
    return created
  }

  private fun BackendPref.toRuntime(): Backend =
    when (this) {
      BackendPref.CPU -> Backend.CPU()
      BackendPref.GPU -> Backend.GPU()
    }

  private fun visionBackend(text: BackendPref): BackendPref {
    val allowed = capabilities.visionBackends
    val wanted = if (text == BackendPref.GPU) BackendType.GPU else BackendType.CPU
    return when {
      allowed.isEmpty() || wanted in allowed -> text
      BackendType.CPU in allowed -> BackendPref.CPU
      else -> BackendPref.GPU
    }
  }

  /** Returns the conversation and whether constrained tool decoding is active for it. */
  @OptIn(ExperimentalApi::class)
  private fun createConversation(engine: Engine, config: SessionConfig): Pair<Conversation, Boolean> {
    val tools = if (capabilities.functionCalling) config.tools.map { tool(DeclaredTool(it)) } else emptyList()

    fun build(constrained: Boolean): Conversation {
      // Constrained decoding forces tool calls to be well-formed and enables [ToolMode].
      ExperimentalFlags.enableConversationConstrainedDecoding = constrained
      return engine.createConversation(
        ConversationConfig(
          systemInstruction = Contents.of(config.systemPrompt),
          initialMessages =
            config.history.map { turn ->
              when (turn.role) {
                ChatRole.USER -> Message.user(turn.text)
                ChatRole.ASSISTANT -> Message.model(turn.text)
              }
            },
          tools = tools,
          samplerConfig =
            config.sampler?.let { SamplerConfig(topK = it.topK, topP = it.topP, temperature = it.temperature) },
          // The app runs tools itself so it can show, confirm and undo what the coach does.
          automaticToolCalling = false,
          maxOutputToken = config.maxOutputTokens,
          // Always explicit: reasoning models think by default, which costs many hidden tokens.
          // Templates without a thinking switch ignore it.
          thinkingConfig = ThinkingConfig(enableThinking = config.thinking && capabilities.thinking),
        )
      )
    }

    if (tools.isEmpty()) return build(constrained = false) to false
    return try {
      build(constrained = true) to true
    } catch (error: Throwable) {
      Log.w(TAG, "Constrained tool decoding unavailable, continuing without it", error)
      build(constrained = false) to false
    }
  }

  private fun inspect(file: File): Capabilities =
    try {
      ModelInfo.from(file.absolutePath).use { info ->
        val llm = info as? LlmCapability
        val vision = runCatching { info.inputModalities().vision }.getOrDefault(false)
        Capabilities(
          functionCalling = llm?.supportsFunctionCalling() ?: false,
          thinking = llm?.supportsThinking() ?: false,
          maxContextTokens = info.maxContextTokens().takeIf { it > 0 },
          dynamicContext = llm?.isDynamicContext() ?: false,
          vision = vision,
          visionBackends = if (vision) runCatching { info.supportedBackends(Modality.VISION) }.getOrDefault(emptyList()) else emptyList(),
          visionTokens = if (vision) runCatching { info.maxVisionTokenBudget() }.getOrNull()?.takeIf { it > 0 } else null,
        )
      }
    } catch (error: Throwable) {
      // Older model files carry no metadata. Assume the common case and let the runtime decide.
      Log.w(TAG, "Could not read model metadata from ${file.name}", error)
      Capabilities(functionCalling = true)
    }

  private data class Capabilities(
    val functionCalling: Boolean = false,
    val thinking: Boolean = false,
    val maxContextTokens: Int? = null,
    /** Whether the context size can be chosen at load time (logged for diagnosis only). */
    val dynamicContext: Boolean = false,
    /** Whether the file has an image part. */
    val vision: Boolean = false,
    /** Where the image part can run; empty when the file does not say. */
    val visionBackends: List<BackendType> = emptyList(),
    /** Most tokens one image may take (logged for diagnosis only). */
    val visionTokens: Int? = null,
  )

  /** Declares a tool to the model. Execution happens in the app, never through this object. */
  private class DeclaredTool(private val spec: ToolSpec) : OpenApiTool {
    override fun getToolDescriptionJsonString(): String = spec.toOpenApi().toString()

    override fun execute(paramsJsonString: String): String = "{}"
  }

  private class Session(private val conversation: Conversation, private val constrained: Boolean) : LlmSession {

    /** Held while a reply is being generated, so [close] can wait for native code to finish. */
    private val busy = Semaphore(1)
    @Volatile private var closed = false
    /**
     * Whether the runtime takes a tool choice other than "auto". Builds of LiteRT-LM without
     * LLGuidance accept constrained decoding but refuse "none" and "required" when a message
     * is sent, so that is found out on first use.
     */
    @Volatile private var toolChoices = constrained

    override fun send(userText: String, toolMode: ToolMode, image: ByteArray?): Flow<LlmEvent> =
      stream(
        // The image goes first: Gemma's instructions read better after it has seen the picture.
        if (image == null) Message.user(userText) else Message.user(Contents.of(Content.ImageBytes(image), Content.Text(userText))),
        toolMode.toChoice(),
      )

    override fun sendToolResults(results: List<ToolResult>): Flow<LlmEvent> =
      stream(Message.tool(Contents.of(results.map { Content.ToolResponse(it.name, it.payload) })), null)

    private fun ToolMode.toChoice(): ToolChoice? =
      if (!toolChoices) {
        null
      } else {
        when (this) {
          ToolMode.AUTO -> null
          ToolMode.NONE -> ToolChoice.None
          ToolMode.REQUIRED -> ToolChoice.Required
        }
      }

    private fun stream(message: Message, toolChoice: ToolChoice?): Flow<LlmEvent> =
      callbackFlow {
          if (closed) throw LlmException("This conversation is closed")
          if (!busy.tryAcquire()) throw LlmException("A reply is already being generated")
          // Flipped from the native callback thread and read when the collector goes away.
          val finished = AtomicBoolean(false)
          fun finish() {
            if (finished.compareAndSet(false, true)) busy.release()
          }

          val callback =
            object : MessageCallback {
              override fun onMessage(message: Message) {
                val text = buildString {
                  for (content in message.contents.contents) if (content is Content.Text) append(content.text)
                }
                if (text.isNotEmpty()) trySend(LlmEvent.Text(text))
                if (message.toolCalls.isNotEmpty()) {
                  trySend(LlmEvent.ToolCalls(message.toolCalls.map { ToolCallRequest(it.name, it.arguments) }))
                }
              }

              override fun onDone() {
                finish()
                trySend(LlmEvent.Done())
                close()
              }

              override fun onError(throwable: Throwable) {
                finish()
                if (throwable is CancellationException) {
                  trySend(LlmEvent.Done(cancelled = true))
                  close()
                } else {
                  close(LlmException(throwable.message ?: "The model stopped unexpectedly", throwable))
                }
              }
            }

          try {
            try {
              conversation.sendMessageAsync(message, callback, toolChoice = toolChoice)
            } catch (refused: Throwable) {
              // Refused before anything was sent: the same message goes again with the model
              // left to choose, which is what every other turn does anyway.
              if (toolChoice == null || refused.message?.contains(TOOL_CHOICE_REFUSED) != true) throw refused
              Log.w(TAG, "This runtime does not take tool choices; sending without one", refused)
              toolChoices = false
              conversation.sendMessageAsync(message, callback, toolChoice = null)
            }
          } catch (error: Throwable) {
            finish()
            throw LlmException(error.message ?: "The model could not start a reply", error)
          }

          // Reached when the reply ends or the collector goes away; in the second case stop the model.
          awaitClose { if (!finished.get()) runCatching { conversation.cancelProcess() } }
        }
        // Tokens arrive on a native thread that must never block or drop them.
        .buffer(Channel.UNLIMITED)

    override val isOpen: Boolean
      get() = !closed

    override fun cancel() {
      if (!closed) runCatching { conversation.cancelProcess() }
    }

    override fun tokenCount(): Int? = if (closed) null else runCatching { conversation.getTokenCount() }.getOrNull()

    @OptIn(ExperimentalApi::class)
    override fun lastStats(): GenerationStats? {
      if (closed) return null
      return runCatching {
          val info = conversation.getBenchmarkInfo()
          GenerationStats(
            promptTokens = info.lastPrefillTokenCount,
            outputTokens = info.lastDecodeTokenCount,
            promptTokensPerSecond = info.lastPrefillTokensPerSecond,
            outputTokensPerSecond = info.lastDecodeTokensPerSecond,
            timeToFirstTokenSeconds = info.timeToFirstTokenInSecond,
          )
        }
        .getOrNull()
    }

    override fun close() {
      if (closed) return
      closed = true
      runCatching { conversation.cancelProcess() }
      // Closing while native code is still decoding crashes the process: wait for it to stop.
      val idle = busy.tryAcquire(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
      if (!idle) Log.w(TAG, "Closing a conversation that is still generating")
      runCatching { conversation.close() }.onFailure { Log.w(TAG, "Conversation close failed", it) }
    }
  }

  private companion object {
    const val TAG = "LiteRtLmEngine"
    const val CLOSE_TIMEOUT_SECONDS = 5L
    /** How the runtime words its refusal of a tool choice it cannot enforce. */
    const val TOOL_CHOICE_REFUSED = "tool_choice other than"
  }
}
