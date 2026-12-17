package com.bodyfitness.app.coach

import com.bodyfitness.app.data.CoachRepository
import com.bodyfitness.app.data.TrainingBriefSource
import com.bodyfitness.app.data.UserSnapshotSource
import com.bodyfitness.app.llm.EngineState
import com.bodyfitness.app.llm.LlmEngine
import com.bodyfitness.app.llm.LlmEvent
import com.bodyfitness.app.llm.SessionConfig
import com.bodyfitness.app.llm.ToolCallRequest
import com.bodyfitness.app.llm.ToolMode
import com.bodyfitness.app.llm.ToolProfile
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs

/**
 * One thing a user might say, and what the coach should do about it.
 *
 * @property tool the tool that should be used; null if the coach should simply answer
 * @property args details that must come out right. A number matches within a rounding step,
 *   text matches if it is contained. "a+b" needs both; "a|b" accepts either.
 */
data class EvalCase(val say: String, val tool: String?, val args: Map<String, String> = emptyMap())

/** Who decided what to do with a message. */
enum class EvalRoute {
  /** The app understood it without the model (see [CoachTool.direct] and [CoachTool.answers]). */
  APP,
  MODEL,
}

data class EvalResult(
  val case: EvalCase,
  val route: EvalRoute,
  val calledTool: String?,
  val calledArgs: Map<String, Any?>,
  /** The details in [EvalCase.args] that came out wrong or missing; empty if the tool itself was wrong. */
  val wrongArgs: List<String>,
  /** True if a tool that saves was called where none, or a different one, should have been. */
  val strayWrite: Boolean,
  val seconds: Double,
  /** The start of what the model wrote instead of, or before, calling a tool. */
  val reply: String,
) {
  val toolRight: Boolean
    get() = calledTool == case.tool

  val right: Boolean
    get() = toolRight && wrongArgs.isEmpty()
}

/** How a model did on the whole set. */
data class EvalReport(val model: String, val profile: ToolProfile, val results: List<EvalResult>, val skipped: List<EvalCase>) {
  val toolRight: Int
    get() = results.count { it.toolRight }

  /** Of the messages that needed a tool and got the right one, those with every detail right too. */
  val withDetails: List<EvalResult>
    get() = results.filter { it.case.tool != null && it.toolRight }

  val detailsRight: Int
    get() = withDetails.count { it.wrongArgs.isEmpty() }

  val strayWrites: Int
    get() = results.count { it.strayWrite }

  private fun share(part: Int, whole: Int): String = if (whole == 0) "$part of 0" else "$part of $whole (${Math.round(part * 100.0 / whole)}%)"

  /** The outcome as plain text, for pasting into a message. */
  fun text(): String = buildString {
    val byModel = results.filter { it.route == EvalRoute.MODEL }
    appendLine("Coach check: $model, ${profile.name.lowercase()} tools")
    appendLine("Right tool: ${share(toolRight, results.size)}")
    appendLine("Right details: ${share(detailsRight, withDetails.size)}")
    appendLine("Would have saved something it should not: $strayWrites")
    appendLine("Understood by the app itself: ${results.size - byModel.size}. Left to the model: ${byModel.size}, right tool ${share(byModel.count { it.toolRight }, byModel.size)}")
    if (byModel.isNotEmpty()) appendLine(String.format(Locale.US, "Model time per message: %.1f s on average", byModel.sumOf { it.seconds } / byModel.size))
    if (skipped.isNotEmpty()) appendLine("Not counted, their tool is not offered to this model: ${skipped.size}")
    val misses = results.filterNot { it.right }
    if (misses.isNotEmpty()) {
      appendLine()
      appendLine("Misses:")
      for (miss in misses) appendLine("- ${ToolEval.describe(miss)}")
    }
  }.trimEnd()
}

/**
 * Runs a fixed set of everyday messages past the app and the loaded model and reports how
 * often the right tool would be used with the right details. Nothing is saved: tools are not
 * run, only chosen. This is the number that decides which model a class of phone can be
 * trusted with, and with how many tools.
 *
 * It scores the first thing the model does with a message. In a real chat the app also catches
 * a reply that claims a save without making one and asks again, which is not measured here.
 */
class ToolEval
@Inject
constructor(
  private val engine: LlmEngine,
  private val registry: CoachToolRegistry,
  private val contextBuilder: ContextBuilder,
  private val user: UserSnapshotSource,
  private val training: TrainingBriefSource,
  private val journal: CoachRepository,
) {

  /**
   * @param ready the loaded model
   * @param onResult called after each message, with how many are done and how many there are
   */
  suspend fun run(ready: EngineState.Ready, cases: List<EvalCase> = CASES, onResult: (done: Int, total: Int, result: EvalResult?) -> Unit = { _, _, _ -> }): EvalReport {
    val profile = ready.toolProfile
    val offered = registry.forProfile(profile)
    val config =
      SessionConfig(
        systemPrompt =
          contextBuilder.systemPrompt(toolsEnabled = offered.isNotEmpty(), user = user.current(), training = training.brief(), notes = journal.notes().map { it.text }),
        tools = offered.map { it.spec },
        sampler = ready.model.catalog?.sampler?.toSettings(),
        maxOutputTokens = MAX_REPLY_TOKENS,
      )
    val results = mutableListOf<EvalResult>()
    val skipped = mutableListOf<EvalCase>()
    cases.forEachIndexed { index, case ->
      val byApp = appRoute(profile, case.say)
      val result =
        when {
          byApp != null -> score(case, EvalRoute.APP, byApp.call, seconds = 0.0, reply = byApp.reply)
          // A model that was never offered the tool cannot be marked down for not using it.
          case.tool != null && offered.none { it.spec.name == case.tool } -> null
          else -> askModel(case, config)
        }
      if (result == null) skipped += case else results += result
      onResult(index + 1, cases.size, result)
    }
    return EvalReport(ready.model.displayName, profile, results, skipped)
  }

  /** The app dealing with a message itself: by a tool, or by saying it cannot do that. */
  private class AppMove(val call: ToolCallRequest?, val reply: String = "")

  /** What the app would do with [say] before the model sees it, the same way the chat decides. Null leaves it to the model. */
  private suspend fun appRoute(profile: ToolProfile, say: String): AppMove? {
    // A change the app would only propose counts too: the right card comes up without the model.
    val claims = registry.selfActing(profile).filter { it.risk != ToolRisk.READ }.mapNotNull { tool -> tool.direct(say)?.let { ToolCallRequest(tool.spec.name, it) } }
    claims.singleOrNull()?.let { return AppMove(it) }
    // Two tools claiming the same words settle nothing; the chat hands those to the model too.
    if (claims.isNotEmpty()) return null
    registry.declines(profile, say)?.let { return AppMove(null, reply = it.take(SHOWN_TEXT)) }
    return registry.forProfile(profile).filter { it.risk == ToolRisk.READ }.firstNotNullOfOrNull { tool -> tool.answers(say)?.let { AppMove(ToolCallRequest(tool.spec.name, it)) } }
  }

  private suspend fun askModel(case: EvalCase, config: SessionConfig): EvalResult {
    val started = System.nanoTime()
    var call: ToolCallRequest? = null
    val text = StringBuilder()
    val session = engine.openSession(config)
    try {
      session.send(case.say, ToolMode.AUTO).collect { event ->
        when (event) {
          is LlmEvent.ToolCalls -> if (call == null) call = event.calls.firstOrNull()
          is LlmEvent.Text -> {
            text.append(event.delta)
            // A few sentences in, the model has plainly chosen to talk; the rest is not needed.
            if (call == null && text.length >= ENOUGH_TEXT) session.cancel()
          }
          is LlmEvent.Done -> Unit
        }
      }
    } finally {
      session.close()
    }
    return score(case, EvalRoute.MODEL, call, seconds = (System.nanoTime() - started) / NANOS_PER_SECOND, reply = text.toString().trim().take(SHOWN_TEXT))
  }

  private fun score(case: EvalCase, route: EvalRoute, call: ToolCallRequest?, seconds: Double, reply: String): EvalResult {
    val toolRight = call?.name == case.tool
    val wrong = if (toolRight && call != null) case.args.filter { (name, expected) -> !matches(expected, call.arguments[name]) }.keys.toList() else emptyList()
    val stray = !toolRight && call != null && registry.find(call.name)?.risk.let { it != null && it != ToolRisk.READ }
    return EvalResult(case, route, call?.name, call?.arguments.orEmpty(), wrong, stray, seconds, reply)
  }

  companion object {
    private const val MAX_REPLY_TOKENS = 200
    private const val ENOUGH_TEXT = 160
    private const val SHOWN_TEXT = 100
    private const val NANOS_PER_SECOND = 1_000_000_000.0
    private const val SAME_NUMBER = 0.11

    /** True if [actual] is what [expected] asks for: see [EvalCase.args]. */
    fun matches(expected: String, actual: Any?): Boolean {
      if (actual == null) return false
      val given = if (actual is Number) actual.toDouble().toString() else actual.toString().trim().lowercase()
      val number = given.replace(',', '.').toDoubleOrNull()
      return expected.split('|').any { alternative ->
        alternative.split('+').all { part ->
          val wanted = part.trim().lowercase()
          val wantedNumber = wanted.toDoubleOrNull()
          if (wantedNumber != null) number != null && abs(number - wantedNumber) < SAME_NUMBER else wanted in given
        }
      }
    }

    /** One line saying what went wrong with a message. */
    fun describe(result: EvalResult): String {
      val did =
        when {
          result.calledTool == null -> "no tool" + if (result.reply.isNotEmpty()) " (\"${result.reply}\")" else ""
          else -> "${result.calledTool}${result.calledArgs}"
        }
      val who = if (result.route == EvalRoute.APP) "the app" else "the model"
      return when {
        !result.toolRight -> "\"${result.case.say}\": wanted ${result.case.tool ?: "no tool"}, $who chose $did"
        else -> "\"${result.case.say}\": ${result.wrongArgs.joinToString { "$it should be ${result.case.args[it]}" }}, $who gave $did"
      }
    }

    /**
     * Everyday messages, weighted towards what the coach is trusted to save, with the
     * look-alikes that must not be saved ("I want to weigh 70") among them.
     */
    val CASES: List<EvalCase> =
      listOf(
        // Food
        EvalCase("I had 3 idli and a vada for breakfast", "log_food", mapOf("food" to "idli+vada")),
        EvalCase("ate 2 dosa with sambar for dinner", "log_food", mapOf("food" to "dosa+sambar")),
        EvalCase("just had a masala dosa", "log_food", mapOf("food" to "masala dosa")),
        EvalCase("lunch was curd rice and a banana", "log_food", mapOf("food" to "curd rice+banana")),
        EvalCase("I drank a filter coffee", "log_food", mapOf("food" to "coffee")),
        EvalCase("had chicken biryani at a restaurant", "log_food", mapOf("food" to "biryani")),
        EvalCase("log 2 chapati and dal for dinner", "log_food", mapOf("food" to "chapati+dal")),
        EvalCase("I ate two eggs this morning", "log_food", mapOf("food" to "egg")),
        EvalCase("for a snack I had a handful of peanuts and a tea", "log_food", mapOf("food" to "peanut+tea")),
        // Sets
        EvalCase("did 3x10 squats at 60", "log_sets", mapOf("exercise" to "squat", "sets" to "3", "reps" to "10", "weight_kg" to "60")),
        EvalCase("I did 3 sets of 8 bench press at 50 kg", "log_sets", mapOf("exercise" to "bench", "sets" to "3", "reps" to "8", "weight_kg" to "50")),
        EvalCase("20 push-ups done", "log_sets", mapOf("exercise" to "push", "reps" to "20")),
        EvalCase("I did 4 sets of 12 lat pulldown with 45 kg", "log_sets", mapOf("exercise" to "pulldown", "sets" to "4", "reps" to "12", "weight_kg" to "45")),
        EvalCase("finished 3 sets of 15 bodyweight squats", "log_sets", mapOf("exercise" to "squat", "sets" to "3", "reps" to "15")),
        EvalCase("did a 60 second plank", "log_sets", mapOf("exercise" to "plank", "reps" to "60")),
        EvalCase("deadlift, 5 reps at 100 kg", "log_sets", mapOf("exercise" to "deadlift", "reps" to "5", "weight_kg" to "100")),
        EvalCase("I did 3 sets of 10 dumbbell curls at 12.5 kg yesterday", "log_sets", mapOf("exercise" to "curl", "sets" to "3", "reps" to "10", "weight_kg" to "12.5")),
        // Weight
        EvalCase("I weigh 78.4 today", "log_weight", mapOf("weight_kg" to "78.4")),
        EvalCase("weight 79", "log_weight", mapOf("weight_kg" to "79")),
        EvalCase("this morning the scale said 77.9 kg", "log_weight", mapOf("weight_kg" to "77.9")),
        EvalCase("weighed in at 172 lbs", "log_weight", mapOf("weight_kg" to "172|78")),
        // Questions about the user's own numbers
        EvalCase("how am I doing?", "get_summary"),
        EvalCase("how many calories do I have left today?", "get_summary"),
        EvalCase("am I on track with my weight?", "get_summary"),
        EvalCase("how many steps did I take today?", "get_summary"),
        // Talk, including look-alikes that must not be saved
        EvalCase("what should I eat before a morning workout?", null),
        EvalCase("is it okay to train when I'm sore?", null),
        EvalCase("give me a tip to sleep better", null),
        EvalCase("thanks, that helps", null),
        EvalCase("why is protein important?", null),
        EvalCase("Should I do 3x10 squats or 5x5?", null),
        EvalCase("I want to weigh 70 kg by summer", null),
        EvalCase("is 2 dosa too much for dinner?", null),
        // Kept, measured, planned
        EvalCase("remember that my left knee hurts on lunges", "remember", mapOf("note" to "knee")),
        EvalCase("my waist is 84 cm", "log_measurement", mapOf("kind" to "waist", "value" to "84")),
        EvalCase("what's my workout plan?", "get_plan"),
        EvalCase("what did I do in my last workout?", "get_workout_history"),
        EvalCase("how many calories are in a masala dosa?", "get_food_info", mapOf("food" to "masala dosa")),
        EvalCase("what can I do instead of barbell squats at home?", "search_exercise"),
        EvalCase("I want to train 5 days a week from now on", "create_plan", mapOf("days" to "5")),
        EvalCase("make me a new plan with 30 minute workouts", "create_plan", mapOf("minutes" to "30")),
        EvalCase("change my goal to building muscle", "set_goal", mapOf("goal" to "build_muscle")),
        EvalCase("remind me to train at 6 pm", "set_reminder", mapOf("kind" to "workout")),
        EvalCase("turn off the workout reminder", "set_reminder", mapOf("time" to "off")),
        EvalCase("remind me to drink more water", null),
        // The same things said less plainly, which only the model can read
        EvalCase("ping me at 9 pm to take my vitamins", null),
        EvalCase("I need a nudge at 7 am to drink warm water", null),
        EvalCase("any ideas for falling asleep faster?", null),
        EvalCase("I'd like a nudge for my workouts at 6:30 pm", "set_reminder", mapOf("kind" to "workout")),
        EvalCase("I'm allergic to peanuts", "remember", mapOf("note" to "peanut")),
      )
  }
}
