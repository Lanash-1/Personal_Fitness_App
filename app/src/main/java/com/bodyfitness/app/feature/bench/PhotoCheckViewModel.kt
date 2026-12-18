package com.bodyfitness.app.feature.bench

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.coach.CoachOrchestrator
import com.bodyfitness.app.coach.CoachToolRegistry
import com.bodyfitness.app.coach.ContextBuilder
import com.bodyfitness.app.core.ProcessMemory
import com.bodyfitness.app.core.formatBytes
import com.bodyfitness.app.data.CoachPhotos
import com.bodyfitness.app.data.TrainingBriefSource
import com.bodyfitness.app.data.UserSnapshotSource
import com.bodyfitness.app.llm.DeviceInfo
import com.bodyfitness.app.llm.EngineState
import com.bodyfitness.app.llm.LlmController
import com.bodyfitness.app.llm.LlmEngine
import com.bodyfitness.app.llm.LlmEvent
import com.bodyfitness.app.llm.LlmException
import com.bodyfitness.app.llm.ModelStatus
import com.bodyfitness.app.llm.SessionConfig
import com.bodyfitness.app.llm.ToolMode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How the model did on one photo. */
data class PhotoResult(
  val file: File,
  /** What is really in the photo, from a text file beside it; null if there is none. */
  val expected: String?,
  val answer: String,
  val size: String,
  val seconds: Double,
  val firstWordSeconds: Double?,
  val promptTokens: Int?,
  val writingSpeed: Double?,
  val residentBytes: Long?,
  val peakBytes: Long?,
  val error: String? = null,
)

data class PhotoCheckUiState(
  val running: Boolean = false,
  val folder: String = "",
  val done: Int = 0,
  val total: Int = 0,
  /** The model, its backend and the memory it held before the first photo. */
  val setup: String? = null,
  val results: List<PhotoResult> = emptyList(),
  val problem: String? = null,
)

/**
 * Shows each photo in a folder to the chosen model the way the coach chat does, and measures
 * how long it takes and how much memory it needs. A debug tool for deciding whether photos of
 * meals are worth offering, and on which phones.
 */
@HiltViewModel
class PhotoCheckViewModel
@Inject
constructor(
  @ApplicationContext private val context: Context,
  private val controller: LlmController,
  private val engine: LlmEngine,
  private val photos: CoachPhotos,
  private val contextBuilder: ContextBuilder,
  private val device: DeviceInfo,
  private val registry: CoachToolRegistry,
  private val user: UserSnapshotSource,
  private val training: TrainingBriefSource,
) : ViewModel() {

  private val folder: File
    get() = File(context.getExternalFilesDir(null), FOLDER).apply { mkdirs() }

  private val _uiState = MutableStateFlow(PhotoCheckUiState(folder = folder.absolutePath))
  val uiState: StateFlow<PhotoCheckUiState> = _uiState.asStateFlow()

  private var job: Job? = null

  fun run() {
    if (_uiState.value.running) return
    _uiState.value = PhotoCheckUiState(running = true, folder = folder.absolutePath)
    job =
      viewModelScope.launch {
        try {
          runAll()
        } catch (error: LlmException) {
          _uiState.update { it.copy(problem = error.message ?: "The model failed") }
        } finally {
          _uiState.update { it.copy(running = false) }
        }
      }
  }

  fun stop() {
    job?.cancel()
  }

  private suspend fun runAll() {
    val files = withContext(Dispatchers.IO) { folder.listFiles()?.filter { it.extension.lowercase() in PICTURES }?.sortedBy { it.name }.orEmpty() }
    if (files.isEmpty()) {
      _uiState.update { it.copy(problem = "No photos found. Put JPEG or PNG files in the folder above, with an optional .txt file of the same name saying what is in each.") }
      return
    }
    val ready =
      when (val status = controller.ensureLoaded()) {
        is ModelStatus.Ready -> status.state
        is ModelStatus.Failed -> throw LlmException(status.message)
        ModelStatus.NoModel -> throw LlmException("No model is installed. Download one first.")
      }
    if (!ready.supportsImages) throw LlmException("${ready.model.displayName} cannot look at photos.")
    // A prompt to try instead of the coach's own, without building the app again.
    val prompt =
      withContext(Dispatchers.IO) { File(folder, PROMPT_FILE).takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() } }
        ?: (CoachOrchestrator.PHOTO_NOTE + CoachOrchestrator.PHOTO_QUESTION)
    val before = ProcessMemory.read()
    val setup =
      "${ready.model.displayName} on ${ready.backend}" +
        (if (ready.gpuFallback) " (graphics chip unavailable)" else "") +
        " · ${device.nominalRamGb} GB phone · before the first photo: " +
        (before?.let { "${formatBytes(it.residentBytes)} in use, ${formatBytes(it.peakResidentBytes)} at peak" } ?: "memory not available") +
        (if (prompt == CoachOrchestrator.PHOTO_NOTE + CoachOrchestrator.PHOTO_QUESTION) "" else " · prompt from $PROMPT_FILE")
    Log.i(TAG, "setup: $setup")
    _uiState.update { it.copy(total = files.size, setup = setup) }

    for (file in files) {
      val result = check(file, ready, prompt)
      Log.i(TAG, line(result))
      _uiState.update { it.copy(done = it.done + 1, results = it.results + result) }
    }
    Log.i(TAG, "done: ${files.size} photos")
  }

  private suspend fun check(file: File, ready: EngineState.Ready, prompt: String): PhotoResult {
    val expected = withContext(Dispatchers.IO) { File(file.parentFile, file.nameWithoutExtension + ".txt").takeIf { it.isFile }?.readText()?.trim() }
    val jpeg =
      withContext(Dispatchers.IO) { photos.prepare { file.inputStream() } }
        ?: return PhotoResult(file, expected, "", "", 0.0, null, null, null, null, null, error = "Not a picture")
    // A new conversation each time, so one photo's answer cannot lean on the last one's. Set up
    // as the coach's is, tools and all, so the answers are the ones the chat would get.
    val tools = registry.forProfile(ready.toolProfile)
    val session =
      engine.openSession(
        SessionConfig(
          systemPrompt = contextBuilder.systemPrompt(toolsEnabled = tools.isNotEmpty(), user = user.current(), training = training.brief()),
          tools = tools.map { it.spec },
          sampler = ready.model.catalog?.sampler?.toSettings(),
          maxOutputTokens = CoachOrchestrator.MAX_REPLY_TOKENS,
        )
      )
    return session.use {
      val text = StringBuilder()
      val started = SystemClock.elapsedRealtime()
      val error =
        try {
          it.send(prompt, ToolMode.NONE, jpeg).collect { event ->
            when (event) {
              is LlmEvent.Text -> text.append(event.delta)
              // Not run: shown, so a model that reaches for tools after a photo is seen doing it.
              is LlmEvent.ToolCalls -> event.calls.forEach { call -> text.append("\n[would call ${call.name} ${call.arguments}]") }
              is LlmEvent.Done -> Unit
            }
          }
          null
        } catch (failure: LlmException) {
          failure.message ?: "The model failed"
        }
      val seconds = (SystemClock.elapsedRealtime() - started) / 1000.0
      val stats = it.lastStats()
      val memory = ProcessMemory.read()
      PhotoResult(
        file = file,
        expected = expected,
        answer = text.toString().trim(),
        size = photos.describe(jpeg),
        seconds = seconds,
        firstWordSeconds = stats?.timeToFirstTokenSeconds,
        promptTokens = stats?.promptTokens,
        writingSpeed = stats?.outputTokensPerSecond,
        residentBytes = memory?.residentBytes,
        peakBytes = memory?.peakResidentBytes,
        error = error,
      )
    }
  }

  /** The results as plain text, for pasting into a message. */
  fun report(): String = buildString {
    _uiState.value.setup?.let { appendLine(it) }
    _uiState.value.results.forEach { appendLine(); appendLine(line(it)) }
  }

  private fun line(result: PhotoResult): String =
    "${result.file.name} (${result.size}) · ${numbers(result)}\n" +
      "  expected: ${result.expected ?: "(not given)"}\n" +
      "  answer: ${result.error?.let { "FAILED: $it" } ?: result.answer.replace("\n", " / ")}"

  fun numbers(result: PhotoResult): String = buildList {
    add(String.format(Locale.US, "%.1f s", result.seconds))
    result.firstWordSeconds?.let { add(String.format(Locale.US, "first word %.1f s", it)) }
    result.promptTokens?.let { add("$it prompt tokens") }
    result.writingSpeed?.let { add(String.format(Locale.US, "%.1f tokens/s", it)) }
    if (result.residentBytes != null && result.peakBytes != null) add("${formatBytes(result.residentBytes)} in use, ${formatBytes(result.peakBytes)} at peak")
  }.joinToString(" · ")

  private companion object {
    const val TAG = "PhotoCheck"
    const val FOLDER = "photo-check"
    const val PROMPT_FILE = "prompt.txt"
    val PICTURES = setOf("jpg", "jpeg", "png", "webp")
  }
}
