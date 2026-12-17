package com.bodyfitness.app.coach.tools

import com.bodyfitness.app.coach.CoachTool
import com.bodyfitness.app.coach.ToolOutcome
import com.bodyfitness.app.coach.ToolRisk
import com.bodyfitness.app.data.IntakeSource
import com.bodyfitness.app.data.ProgressBrief
import com.bodyfitness.app.data.ProgressSource
import com.bodyfitness.app.data.UserSnapshot
import com.bodyfitness.app.data.UserSnapshotSource
import com.bodyfitness.app.domain.ActivitySummary
import com.bodyfitness.app.domain.Targets
import com.bodyfitness.app.domain.formatAmount
import com.bodyfitness.app.domain.formatCount
import com.bodyfitness.app.domain.formatMinutes
import com.bodyfitness.app.llm.ToolArgs
import com.bodyfitness.app.llm.ToolProfile
import com.bodyfitness.app.llm.ToolSpec
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt

/** The user's current standing: goal, targets, weight and progress. */
class SummaryTool
@Inject
constructor(
  private val user: UserSnapshotSource,
  private val intake: IntakeSource,
  private val progress: ProgressSource,
  private val clock: Clock,
) : CoachTool {

  override val spec =
    ToolSpec(
      name = "get_summary",
      description =
        "Get the user's goal, daily calorie and protein targets, what they have eaten today, latest weight, " +
          "whether their weight is on track, and their steps and sleep.",
    )

  override val risk = ToolRisk.READ
  override val profile = ToolProfile.LITE
  override val label = "Looking at your progress"

  /**
   * The whole summary, or only the parts named in "about" (food, weight, activity; separated
   * by commas). The model is not told about "about": it is how the app narrows what it looks
   * up for a question, see [answers].
   */
  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val snapshot = user.current() ?: return ToolOutcome.error("The user has not set up their profile yet.")
    val wanted = args.string("about").orEmpty().split(',').map { it.trim() }.filter { it in PARTS }.ifEmpty { PARTS }
    val today = LocalDate.now(clock)
    val said = mutableListOf<String>()
    val payload = linkedMapOf<String, Any?>()
    payload["goal"] = snapshot.profile.goal.name.lowercase().replace('_', ' ')

    if (FOOD in wanted) {
      snapshot.targets?.let {
        payload["daily_targets"] = mapOf("calories" to it.calories, "protein_g" to it.proteinG, "carbs_g" to it.carbsG, "fat_g" to it.fatG)
        payload["maintenance_calories"] = it.maintenanceCalories
      }
      val eaten = intake.eatenOn(today)
      said += food(snapshot.targets, eaten.kcal.roundToInt(), eaten.proteinG.roundToInt())
      payload["eaten_today"] = mapOf("calories" to eaten.kcal.roundToInt(), "protein_g" to eaten.proteinG.roundToInt())
      snapshot.targets?.let {
        payload["left_today"] = mapOf("calories" to it.calories - eaten.kcal.roundToInt(), "protein_g" to it.proteinG - eaten.proteinG.roundToInt())
      }
    }

    val brief = if (WEIGHT in wanted || ACTIVITY in wanted) progress.brief() else null
    if (WEIGHT in wanted) {
      snapshot.weight?.let {
        payload["weight_kg"] = it.kg
        payload["weighed_on"] = it.date.toString()
      }
      val start = snapshot.startWeight
      val change = snapshot.changeKg
      if (start != null && change != null) {
        payload["start_weight_kg"] = start.kg
        payload["started_on"] = start.date.toString()
        payload["change_kg"] = Math.round(change * 10) / 10.0
      }
      brief?.weeklyChangeKg?.let { rate ->
        val trend = linkedMapOf<String, Any?>("kg_per_week" to Math.round(rate * 100) / 100.0)
        brief.plannedWeeklyKg?.let { trend["planned_kg_per_week"] = Math.round(it * 100) / 100.0 }
        // The verdict in words: a small model reads a sentence far better than it compares numbers.
        brief.advice?.let { trend["verdict"] = it }
        payload["weight_trend"] = trend
      }
      // Weight leads when it is part of the answer: it is what "how am I doing" is mostly about.
      said.add(0, weight(snapshot, brief, today))
    }
    if (ACTIVITY in wanted) {
      brief?.activity?.let { activity ->
        val seen = linkedMapOf<String, Any?>()
        activity.stepsToday?.let { seen["steps_today"] = it }
        activity.stepsDaily?.let { seen["steps_daily_average"] = it }
        activity.sleepLastNightMinutes?.let { seen["sleep_last_night_hours"] = hours(it) }
        activity.sleepNightlyMinutes?.let { seen["sleep_average_hours"] = hours(it) }
        activity.restingHeartRate?.let { seen["resting_heart_rate"] = it }
        activity.exerciseMinutesThisWeek?.let { seen["exercise_minutes_this_week"] = it }
        if (seen.isNotEmpty()) payload["activity"] = seen
      }
      said += activity(brief?.activity)
    }
    return ToolOutcome(payload, account = said.joinToString("\n"))
  }

  private fun food(targets: Targets?, kcal: Int, proteinG: Int): String {
    if (targets == null) return "Food today: ${formatCount(kcal.toLong())} kcal so far."
    val left = targets.calories - kcal
    val room = if (left >= 0) "${formatCount(left.toLong())} left" else "${formatCount(-left.toLong())} over"
    return "Food today: ${formatCount(kcal.toLong())} of ${formatCount(targets.calories.toLong())} kcal, $room. Protein: $proteinG of ${targets.proteinG} g."
  }

  private fun weight(snapshot: UserSnapshot, brief: ProgressBrief?, today: LocalDate): String {
    val latest = snapshot.weight ?: return "Weight: no weigh-in yet."
    val day =
      when (latest.date) {
        today -> "today"
        today.minusDays(1) -> "yesterday"
        else -> "on ${latest.date.format(SHORT_DATE)}"
      }
    val line = StringBuilder("Weight: ${formatAmount(latest.kg)} kg $day")
    val start = snapshot.startWeight
    val change = snapshot.changeKg
    if (start != null && change != null && start.date != latest.date && abs(change) >= 0.05) {
      line.append(", ${if (change > 0) "up" else "down"} ${formatAmount(Math.round(abs(change) * 10) / 10.0)} kg since ${start.date.format(SHORT_DATE)}")
    }
    line.append('.')
    line.append(' ').append(brief?.advice ?: "It takes a few weigh-ins over ten days or so to tell which way it is moving.")
    return line.toString()
  }

  private fun activity(seen: ActivitySummary?): String {
    val parts = mutableListOf<String>()
    if (seen != null) {
      // An average to the nearest hundred: nobody walks "7,433 steps a day".
      val usual = seen.stepsDaily?.let { "about ${formatCount(it / 100 * 100L)} steps a day lately" }
      seen.stepsToday?.let { parts += "${formatCount(it)} steps today" }
      usual?.let { parts += it }
      seen.sleepLastNightMinutes?.let { night ->
        parts += "slept ${formatMinutes(night)} last night" + seen.sleepNightlyMinutes?.let { " (${formatMinutes(it)} a night lately)" }.orEmpty()
      }
      seen.restingHeartRate?.let { parts += "resting heart rate $it bpm" }
      seen.exerciseMinutesThisWeek?.takeIf { it > 0 }?.let { parts += "${formatMinutes(it)} of exercise in the last 7 days" }
    }
    if (parts.isEmpty()) return "Activity: no steps or sleep to go on. Connect Health Connect under Settings to bring them in."
    return "Activity: ${parts.joinToString("; ")}."
  }

  /**
   * Questions about where the user stands: "how am I doing?", "am I on track?", "how many
   * calories do I have left?", "how did I sleep?". Not statements ("my weight is 78"), which
   * are for the tools that save, and not general questions ("how many calories in a dosa?").
   */
  override fun answers(said: String): Map<String, Any?>? {
    val text = said.lowercase().replace('\u2019', '\'')
    if (!ASKING.containsMatchIn(text) || !PERSONAL.containsMatchIn(text)) return null
    // "How many calories should I eat?" wants advice, not a reading of today's numbers.
    if (ADVICE.containsMatchIn(text)) return null
    // Only what was asked about: handed the lot, a small model answers "how many calories are
    // left?" with the weight trend, because that came first.
    val about = TOPICS.filterValues { it.containsMatchIn(text) }.keys
    return when {
      about.isNotEmpty() -> mapOf("about" to about.joinToString(","))
      GENERAL.containsMatchIn(text) -> emptyMap()
      else -> null
    }
  }

  private fun hours(minutes: Int): Double = Math.round(minutes / 6.0) / 10.0

  private companion object {
    val ASKING = Regex("\\?|^\\s*(?:how|what|whats|what's|am i|is my|are my|did i|do i|have i|show|tell me|can you tell|can you show|give me)\\b")
    val PERSONAL = Regex("\\b(?:i|i'm|i've|im|my|me|left|so far|today|on track)\\b")
    const val FOOD = "food"
    const val WEIGHT = "weight"
    const val ACTIVITY = "activity"
    val PARTS = listOf(FOOD, WEIGHT, ACTIVITY)

    /** Words that show which part of the summary a question is about. */
    val TOPICS =
      linkedMapOf(
        FOOD to Regex("\\b(?:calories?|kcal|protein|carbs|macros|eaten|eat|ate|food|left|targets?)\\b"),
        WEIGHT to Regex("\\b(?:weight|weigh|trend|on track|kilos?|kg|losing|gaining|lost|gained)\\b"),
        ACTIVITY to Regex("\\b(?:steps?|walk|walked|walking|sleep|slept|sleeping|active|activity|heart rate|pulse)\\b"),
      )

    /** Signs that the user wants to know what to do, which the numbers alone do not answer. */
    val ADVICE =
      Regex("\\b(?:should|shall|could|would|can i|how (?:do|can|to)|why|what if|if i|instead|best|better|faster|slower|recommend|suggest|advice|tips?|help me)\\b")
    val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

    /** Questions about everything at once. */
    val GENERAL = Regex("\\b(?:doing|progress|goal|summary|so far)\\b")
  }
}
