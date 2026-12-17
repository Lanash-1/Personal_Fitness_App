package com.bodyfitness.app.feature.coach

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** How speech can be turned into text on this phone. */
enum class VoiceMode {
  /** Recognised on the phone itself; what is said does not leave it. */
  ON_DEVICE,

  /** Recognised by the phone's speech service, which may send what is said to its provider. */
  SERVICE,

  /** The phone has no speech recognition. */
  NONE,
}

sealed interface VoiceState {
  data object Idle : VoiceState

  /** [heard] is what has been made out so far. */
  data class Listening(val heard: String) : VoiceState

  data class Failed(val message: String) : VoiceState
}

object Voice {

  /** The most private way this phone offers. */
  fun mode(context: Context): VoiceMode =
    when {
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context) -> VoiceMode.ON_DEVICE
      SpeechRecognizer.isRecognitionAvailable(context) -> VoiceMode.SERVICE
      else -> VoiceMode.NONE
    }

  const val NEEDS_MICROPHONE = "Voice typing needs the microphone. You can allow it for BodyFitness in the phone's settings."

  /** What to tell the user about a recogniser error; null where nothing needs saying. */
  fun problem(error: Int): String? =
    when (error) {
      // Raised when listening is cancelled, which only the user's own tap does.
      SpeechRecognizer.ERROR_CLIENT -> null
      SpeechRecognizer.ERROR_NO_MATCH,
      SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I did not catch that. Tap the microphone to try again."
      SpeechRecognizer.ERROR_AUDIO -> "The microphone could not be used. Is another app using it?"
      SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> NEEDS_MICROPHONE
      SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice typing is busy. Try again in a moment."
      SpeechRecognizer.ERROR_NETWORK,
      SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
      SpeechRecognizer.ERROR_SERVER,
      ERROR_SERVER_DISCONNECTED -> "Your phone's voice service cannot be reached right now. You can type instead."
      ERROR_LANGUAGE_NOT_SUPPORTED,
      ERROR_LANGUAGE_UNAVAILABLE -> "Voice typing is not set up for your language on this phone. You can type instead."
      else -> "Voice typing did not work this time. You can type instead."
    }

  // Named in SpeechRecognizer from API 31 and 33; the numbers are what older code would see too.
  private const val ERROR_SERVER_DISCONNECTED = 11
  private const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
  private const val ERROR_LANGUAGE_UNAVAILABLE = 13

  /** The Material "mic" glyph. Drawn here because the core icon set does not carry it. */
  val MicIcon: ImageVector by lazy {
    ImageVector.Builder(name = "Mic", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
      .addPath(
        pathData =
          PathParser()
            .parsePathString(
              "M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3z" +
                "M17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11L5,11c0,3.41 2.72,6.23 6,6.72L11,21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z"
            )
            .toNodes(),
        fill = SolidColor(Color.Black),
      )
      .build()
  }
}

/**
 * One go at the microphone at a time. Like the platform recogniser it wraps, it must be used
 * from the main thread. What is heard is handed back as text for the user to read and send:
 * the coach acts on messages, so a misheard one should never send itself.
 */
class VoiceListener(private val context: Context, private val mode: VoiceMode) {

  private var recognizer: SpeechRecognizer? = null

  var state: VoiceState by mutableStateOf(VoiceState.Idle)
    private set

  val listening: Boolean
    get() = state is VoiceState.Listening

  fun start(onText: (String) -> Unit) {
    release()
    val created =
      try {
        if (mode == VoiceMode.ON_DEVICE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
          SpeechRecognizer.createSpeechRecognizer(context)
        }
      } catch (unavailable: RuntimeException) {
        // The speech service was removed or disabled after the screen was drawn.
        state = VoiceState.Failed("Voice typing is not available on this phone right now. You can type instead.")
        return
      }
    recognizer = created
    created.setRecognitionListener(
      object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() = Unit

        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
          if (recognizer !== created) return
          best(partialResults)?.let { state = VoiceState.Listening(it) }
        }

        override fun onResults(results: Bundle?) {
          if (recognizer !== created) return
          release()
          val text = best(results)
          if (text == null) {
            state = VoiceState.Failed(problem(SpeechRecognizer.ERROR_NO_MATCH) ?: "")
          } else {
            state = VoiceState.Idle
            onText(text)
          }
        }

        override fun onError(error: Int) {
          // A recogniser that was already let go still reports its own cancellation.
          if (recognizer !== created) return
          release()
          state = problem(error)?.let { VoiceState.Failed(it) } ?: VoiceState.Idle
        }
      }
    )
    state = VoiceState.Listening("")
    created.startListening(
      Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        // Asks even a networked speech service to stay on the phone where it can.
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
    )
  }

  /** The user is done speaking: what was heard so far arrives as the result. */
  fun finish() {
    recognizer?.stopListening()
  }

  /** Stops without a result. */
  fun cancel() {
    release()
    state = VoiceState.Idle
  }

  fun fail(message: String) {
    release()
    state = VoiceState.Failed(message)
  }

  fun dismissProblem() {
    if (state is VoiceState.Failed) state = VoiceState.Idle
  }

  private fun release() {
    recognizer?.let { held ->
      recognizer = null
      held.cancel()
      held.destroy()
    }
  }

  private fun best(results: Bundle?): String? =
    results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

  private fun problem(error: Int): String? = Voice.problem(error)
}
