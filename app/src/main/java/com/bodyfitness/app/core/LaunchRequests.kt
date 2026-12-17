package com.bodyfitness.app.core

import android.content.Context
import android.content.Intent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Where a tap from outside the app (a reminder, the widget) wants to land. The activity posts
 * the request; the screens that can honour it pick it up and clear it.
 */
@Singleton
class LaunchRequests @Inject constructor() {

  private val _section = MutableStateFlow<String?>(null)
  /** The name of the section to show (see the tabs of the main screen), or null. */
  val section: StateFlow<String?> = _section.asStateFlow()

  private val _question = MutableStateFlow<String?>(null)
  /** A question to put to the coach as soon as it is ready, or null. */
  val question: StateFlow<String?> = _question.asStateFlow()

  /** Reads what [intent] asks for, if it is one of the app's own. */
  fun post(intent: Intent?) {
    val section = intent?.getStringExtra(EXTRA_SECTION) ?: return
    _section.value = section
    // Only ever one of the app's own fixed questions: an intent cannot make the coach say or save anything else.
    _question.value = intent.getStringExtra(EXTRA_QUESTION)?.takeIf { it in QUESTIONS }
  }

  fun sectionShown() {
    _section.value = null
  }

  fun questionAsked() {
    _question.value = null
  }

  companion object {
    const val SECTION_TRAIN = "TRAIN"
    const val SECTION_COACH = "COACH"
    const val SECTION_TODAY = "TODAY"
    private const val EXTRA_SECTION = "com.bodyfitness.app.SECTION"
    private const val EXTRA_QUESTION = "com.bodyfitness.app.QUESTION"

    /** What a tap on the daily check-in asks the coach. Worded so the app can answer it from the day's numbers. */
    const val CHECK_IN_QUESTION = "How am I doing today?"

    /** The questions a notification may put to the coach. */
    val QUESTIONS = setOf(CHECK_IN_QUESTION)

    /** An intent that opens the app at [section], asking the coach [question] if given. */
    fun intent(context: Context, section: String, question: String? = null): Intent =
      Intent(Intent.ACTION_MAIN)
        .setClassName(context, "com.bodyfitness.app.MainActivity")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(EXTRA_SECTION, section)
        .apply { if (question != null) putExtra(EXTRA_QUESTION, question) }
  }
}
