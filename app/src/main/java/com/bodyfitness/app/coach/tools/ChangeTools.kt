package com.bodyfitness.app.coach.tools

import com.bodyfitness.app.coach.CoachTool
import com.bodyfitness.app.coach.ToolOutcome
import com.bodyfitness.app.coach.ToolRisk
import com.bodyfitness.app.coach.UndoResult
import com.bodyfitness.app.data.BodyRepository
import com.bodyfitness.app.data.PlanKeeper
import com.bodyfitness.app.data.ProfileRepository
import com.bodyfitness.app.domain.Goal
import com.bodyfitness.app.domain.NutritionCalculator
import com.bodyfitness.app.domain.Pace
import com.bodyfitness.app.domain.PlanGenerator
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.TargetLimit
import com.bodyfitness.app.domain.Targets
import com.bodyfitness.app.domain.formatAmount
import com.bodyfitness.app.domain.formatCount
import com.bodyfitness.app.llm.ParamType
import com.bodyfitness.app.llm.ToolArgs
import com.bodyfitness.app.llm.ToolParam
import com.bodyfitness.app.llm.ToolProfile
import com.bodyfitness.app.llm.ToolSpec
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.abs

// The tools here replace something substantial, so the app never runs them on a model's word
// alone: the user is shown exactly what would change ([CoachTool.preview]) and decides. That
// card, not a check of the model's arguments against the chat, is what keeps a misreading out.

/** Replaces the training plan with one built for a different week. */
class CreatePlanTool @Inject constructor(private val plans: PlanKeeper, private val profiles: ProfileRepository) : CoachTool {

  override val spec =
    ToolSpec(
      name = "create_plan",
      description =
        "Make the user a new training plan when they ask for one, or when they want to train on a different number of days " +
          "or for a different length of time. The user is shown the plan and decides.",
      parameters =
        listOf(
          ToolParam("days", ParamType.INTEGER, "Workouts a week, 1 to 6. Leave out to keep the current number.", required = false),
          ToolParam("minutes", ParamType.INTEGER, "Length of one workout in minutes. Leave out to keep the current length.", required = false),
        ),
    )

  override val risk = ToolRisk.WRITE_HIGH
  override val profile = ToolProfile.FULL

  // A plain "make me a new plan" needs no model, and the user confirms the result either way.
  override val directForAnyModel = true
  override val label = "Preparing a new plan"

  /**
   * "Make me a new plan", "a 4-day plan with 30 minute workouts", "I want to train 5 days a
   * week from now on". Not a question about the plan, a meal plan, or days given for one
   * muscle ("train legs 2 days a week").
   */
  override suspend fun direct(said: String): Map<String, Any?>? {
    var text = said.trim().lowercase().replace('\u2019', '\'').replace(SPACES, " ").trimEnd('.', '!').trim()
    if (text.endsWith("?")) {
      // "Can you make me a new plan?" asks for one; "is 5 days a week too much?" asks about one.
      if (!POLITE.containsMatchIn(text)) return null
      text = text.trimEnd('?').trim()
    }
    if ('?' in text) return null
    val days = DAYS.find(text)
    val minutes = MINUTES.find(text)
    var rest = text
    for (found in listOfNotNull(days, minutes).sortedByDescending { it.range.first }) rest = rest.removeRange(found.range)
    rest = rest.replace(SPACES, " ").trim().replace(DANGLING, "").trim()
    if (!PLAN_REQUEST.matches(rest) && !(days != null && WEEK_CHANGE.matches(rest))) return null
    return buildMap {
      days?.let { put("days", it.groupValues[1].toInt()) }
      minutes?.let { put("minutes", it.groupValues[1].toInt()) }
    }
  }

  private sealed interface Asked {
    class Change(val before: Profile, val after: Profile) : Asked

    class Refused(val outcome: ToolOutcome) : Asked
  }

  private suspend fun asked(args: ToolArgs): Asked {
    val before =
      profiles.current() ?: return Asked.Refused(ToolOutcome.error("The user has not finished setting up the app, so there is nothing to plan from yet."))
    val days = args.int("days")
    if (days != null && days !in 1..PlanGenerator.MAX_TRAINING_DAYS) {
      return Asked.Refused(
        ToolOutcome.error(
          "days must be between 1 and ${PlanGenerator.MAX_TRAINING_DAYS}. Ask the user how many days a week they want to train.",
          account = "A plan can have 1 to ${PlanGenerator.MAX_TRAINING_DAYS} workouts a week, with at least one day of rest. How many would you like?",
        )
      )
    }
    val minutes = args.int("minutes")
    if (minutes != null && minutes !in WORKOUT_MINUTES) {
      return Asked.Refused(
        ToolOutcome.error(
          "minutes must be between ${WORKOUT_MINUTES.first} and ${WORKOUT_MINUTES.last}. Ask the user how long a workout should be.",
          account = "A workout can be planned for ${WORKOUT_MINUTES.first} to ${WORKOUT_MINUTES.last} minutes. How long would you like yours?",
        )
      )
    }
    // Plans are written for a few lengths; the nearest one is what "about 40 minutes" means.
    val length = minutes?.let { wanted -> Profile.SESSION_MINUTES_OPTIONS.minBy { abs(it - wanted) } }
    return Asked.Change(before, before.copy(trainingDays = days ?: before.trainingDays, sessionMinutes = length ?: before.sessionMinutes))
  }

  override suspend fun preview(args: ToolArgs): ToolOutcome {
    val change =
      when (val asked = asked(args)) {
        is Asked.Refused -> return asked.outcome
        is Asked.Change -> asked
      }
    val draft = plans.draftPlan(change.after)
    val current = plans.plan()
    val workouts = draft.days.map { it.name }
    val text = StringBuilder("A new training plan: ${draft.name}. Workouts of about ${change.after.sessionMinutes} minutes: ${listed(workouts)}.")
    if (current != null) text.append(" It replaces your current plan (${current.name}). The workouts you have logged are kept.")
    if (change.after.trainingDays != change.before.trainingDays) {
      text.append(" Your profile changes from ${change.before.trainingDays} to ${change.after.trainingDays} training days a week, which also moves your calorie target a little.")
    }
    return ToolOutcome(mapOf("plan" to draft.name, "workouts" to workouts, "minutes" to change.after.sessionMinutes), account = text.toString())
  }

  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val change =
      when (val asked = asked(args)) {
        is Asked.Refused -> return asked.outcome
        is Asked.Change -> asked
      }
    val previous = plans.plan()
    if (change.after != change.before) profiles.save(change.after)
    val plan = plans.createPlan(change.after)
    val first = plan.days.firstOrNull()?.name
    return ToolOutcome(
      mapOf("saved" to true, "plan" to plan.name, "first_workout" to first),
      account = "Your new plan is in place: ${plan.name}.${first?.let { " It starts with $it." }.orEmpty()} You will find it on the Train tab.",
      receipt =
        listOf(previous?.id ?: NO_PLAN, plan.id, change.before.trainingDays, change.before.sessionMinutes, change.after.trainingDays, change.after.sessionMinutes)
          .joinToString("|"),
    )
  }

  override suspend fun undo(receipt: String): UndoResult {
    val parts = receipt.split('|').map { it.toLongOrNull() ?: return UndoResult(false, "That can no longer be undone.") }
    if (parts.size != RECEIPT_PARTS) return UndoResult(false, "That can no longer be undone.")
    val (previousId, newId) = parts
    val (daysBefore, minutesBefore, daysAfter, minutesAfter) = parts.drop(2).map { it.toInt() }
    if (plans.plan()?.id != newId) return UndoResult(false, "Your plan has changed since, so it was left as it is.")

    if (previousId == NO_PLAN || !plans.reactivate(previousId)) plans.retire(newId)
    // The profile goes back with it, unless the user has changed it themselves meanwhile.
    val now = profiles.current()
    if (now != null && now.trainingDays == daysAfter && now.sessionMinutes == minutesAfter && (daysBefore != daysAfter || minutesBefore != minutesAfter)) {
      profiles.save(now.copy(trainingDays = daysBefore, sessionMinutes = minutesBefore))
    }
    val back = plans.plan()
    return UndoResult(true, if (back != null) "Your earlier plan is back: ${back.name}." else "The new plan was removed. You have no plan now; you can make one on the Train tab.")
  }

  private fun listed(names: List<String>): String = if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString() + " and " + names.last()

  private companion object {
    const val NO_PLAN = 0L
    const val RECEIPT_PARTS = 6
    val WORKOUT_MINUTES = 15..120
    val SPACES = Regex("\\s+")
    val POLITE = Regex("^(?:please )?(?:can|could|will|would) you\\b")

    /** "5 days a week", "4 times per week", "3x a week", "a 4-day (plan)". */
    val DAYS = Regex("\\b([1-7])(?:[- ]?(?:days?|times?|workouts?|sessions?)(?: (?:a|per|each) week)?|x (?:a|per) week)(?![a-z])")
    val MINUTES = Regex("\\b(\\d{2,3})[- ]?(?:minutes?|mins?)(?: (?:workouts?|sessions?|each|long))?(?![a-z])")

    /** Words left hanging once the days and minutes are taken out: "… plan with [ ] and [ ]". */
    val DANGLING = Regex("(?:[ ,]*(?:\\b(?:with|for|of|and|at|to)\\b|,))+$")

    private const val PLAN = "(?:training |workout |gym |exercise )?(?:plan|programme|program|routine)"

    /** Asking for a plan outright: a verb that makes one, or at least the word "new". */
    val PLAN_REQUEST =
      Regex(
        "(?:please )?(?:(?:can|could|will|would) you )?(?:please )?" +
          "(?:(?:(?:i (?:want|need|would like|'d like)|give me|make me|get me|make|create|build|write|generate|set up)(?: me)? (?:a |an |my )?(?:new |fresh |different |another )?)" +
          "|(?:(?:a |my )?(?:new|fresh|different|another) ))" +
          PLAN +
          "(?: please)?"
      )

    /** A different week, said as a wish: only together with a number of days. */
    val WEEK_CHANGE =
      Regex(
        "(?:please )?(?:(?:i|we) (?:want to|would like to|'d like to|need to|can|can only|will|'ll) (?:train|work out|workout|exercise|go to the gym)" +
          // "to" may already be gone with the days it led up to.
          "|(?:change|switch|move)(?: (?:my |the )?$PLAN)?(?: to)?|let's (?:do|train))" +
          "(?: (?:from now on|now|instead|going forward))?(?: please)?"
      )
  }
}

/** Changes what the user is working towards, and with it what they should eat each day. */
class SetGoalTool @Inject constructor(private val profiles: ProfileRepository, private val body: BodyRepository, private val clock: Clock) : CoachTool {

  override val spec =
    ToolSpec(
      name = "set_goal",
      description = "Change what the user is working towards, or how fast, when they ask to. The user is shown the new daily targets and decides.",
      parameters =
        listOf(
          ToolParam("goal", ParamType.STRING, "The new goal. Leave out to keep the current one.", required = false, allowed = listOf("lose_fat", "maintain", "build_muscle")),
          ToolParam("pace", ParamType.STRING, "How fast to go. Leave out to keep the current pace.", required = false, allowed = listOf("gentle", "steady", "fast")),
        ),
    )

  override val risk = ToolRisk.WRITE_HIGH
  override val profile = ToolProfile.FULL

  // "Change my goal to building muscle" needs no model, and the user confirms it either way.
  override val directForAnyModel = true
  override val label = "Preparing a change of goal"

  /**
   * Only a change asked for in so many words: "change my goal to build muscle", "switch to
   * maintenance", "set my pace to fast". A wish dropped in passing ("I want to lose weight") is
   * left to the conversation.
   */
  override suspend fun direct(said: String): Map<String, Any?>? {
    var text = said.trim().lowercase().replace('\u2019', '\'').replace(SPACES, " ").trimEnd('.', '!').trim()
    if (text.endsWith("?")) {
      if (!POLITE.containsMatchIn(text)) return null
      text = text.trimEnd('?').trim()
    }
    if ('?' in text) return null
    PACE_CHANGE.matchEntire(text)?.let { return mapOf("pace" to SPOKEN_PACES.getValue(it.groupValues[1]).name.lowercase()) }
    val match = GOAL_CHANGE.matchEntire(text) ?: SWITCH.matchEntire(text) ?: return null
    val goal = SPOKEN_GOALS.entries.first { (words, _) -> match.groupValues[1] in words }.value
    return buildMap {
      put("goal", goal.name.lowercase())
      match.groupValues.getOrNull(2)?.takeIf { it.isNotEmpty() }?.let { put("pace", SPOKEN_PACES.getValue(it).name.lowercase()) }
    }
  }

  private sealed interface Asked {
    class Change(val before: Profile, val after: Profile) : Asked

    class Refused(val outcome: ToolOutcome) : Asked
  }

  private suspend fun asked(args: ToolArgs): Asked {
    val before = profiles.current() ?: return Asked.Refused(ToolOutcome.error("The user has not finished setting up the app, so there is no goal to change yet."))
    val goalGiven = args.string("goal")?.let(::key)
    val paceGiven = args.string("pace")?.let(::key)
    if (goalGiven == null && paceGiven == null) return Asked.Refused(ToolOutcome.error("Say which goal or pace to change to."))
    val goal = goalGiven?.let { GOALS[it] ?: return Asked.Refused(ToolOutcome.error("goal must be one of lose_fat, maintain, build_muscle.")) }
    val pace = paceGiven?.let { PACES[it] ?: return Asked.Refused(ToolOutcome.error("pace must be one of gentle, steady, fast.")) }
    val after = before.copy(goal = goal ?: before.goal, pace = pace ?: before.pace)
    // Holding a weight has no pace, so a different pace alone changes nothing there.
    if (after.goal == before.goal && (after.goal == Goal.MAINTAIN || after.pace == before.pace)) {
      return Asked.Refused(
        ToolOutcome.error(
          "That is already the user's goal and pace, so there is nothing to change.",
          account = "You are already working on ${phrase(before)}, so there is nothing to change.",
        )
      )
    }
    return Asked.Change(before, after)
  }

  override suspend fun preview(args: ToolArgs): ToolOutcome {
    val change =
      when (val asked = asked(args)) {
        is Asked.Refused -> return asked.outcome
        is Asked.Change -> asked
      }
    val text = StringBuilder("Change your goal from ${phrase(change.before)} to ${phrase(change.after)}.")
    val payload = linkedMapOf<String, Any?>("goal" to change.after.goal.name.lowercase(), "pace" to change.after.pace.name.lowercase())
    val weight = body.latestWeight()
    if (weight == null) {
      text.append(" Log a weigh-in to get daily targets for it.")
    } else {
      val today = LocalDate.now(clock)
      val now = NutritionCalculator.targets(change.before, weight.kg, today)
      val then = NutritionCalculator.targets(change.after, weight.kg, today)
      text.append(" Your daily targets would go from ${energy(now)} to ${energy(then)}, ${rate(then)}.${limited(then)}")
      payload["calories"] = then.calories
      payload["protein_g"] = then.proteinG
    }
    text.append(" Your training plan stays as it is.")
    return ToolOutcome(payload, account = text.toString())
  }

  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val change =
      when (val asked = asked(args)) {
        is Asked.Refused -> return asked.outcome
        is Asked.Change -> asked
      }
    profiles.save(change.after)
    val text = StringBuilder("Done: you are now working on ${phrase(change.after)}.")
    val payload = linkedMapOf<String, Any?>("saved" to true, "goal" to change.after.goal.name.lowercase(), "pace" to change.after.pace.name.lowercase())
    body.latestWeight()?.let { weight ->
      val targets = NutritionCalculator.targets(change.after, weight.kg, LocalDate.now(clock))
      text.append(" Daily targets: ${formatCount(targets.calories.toLong())} kcal, ${targets.proteinG} g protein, ${targets.carbsG} g carbs, ${targets.fatG} g fat.")
      payload["calories"] = targets.calories
      payload["protein_g"] = targets.proteinG
    }
    return ToolOutcome(
      payload,
      account = text.toString(),
      receipt = listOf(change.before.goal, change.before.pace, change.after.goal, change.after.pace).joinToString("|"),
    )
  }

  override suspend fun undo(receipt: String): UndoResult {
    val parts = receipt.split('|')
    val goals = listOf(parts.getOrNull(0), parts.getOrNull(2)).map { name -> Goal.entries.firstOrNull { it.name == name } }
    val paces = listOf(parts.getOrNull(1), parts.getOrNull(3)).map { name -> Pace.entries.firstOrNull { it.name == name } }
    val goalBefore = goals[0]
    val goalAfter = goals[1]
    val paceBefore = paces[0]
    val paceAfter = paces[1]
    val now = profiles.current()
    if (goalBefore == null || goalAfter == null || paceBefore == null || paceAfter == null || now == null) return UndoResult(false, "That can no longer be undone.")
    if (now.goal != goalAfter || now.pace != paceAfter) return UndoResult(false, "Your goal has been changed since, so it was left as it is.")
    val back = now.copy(goal = goalBefore, pace = paceBefore)
    profiles.save(back)
    return UndoResult(true, "Your goal is back to ${phrase(back)}.")
  }

  private fun key(value: String): String = value.trim().lowercase().replace(Regex("[^a-z]+"), "_").trim('_')

  private fun phrase(profile: Profile): String {
    val pace = profile.pace.name.lowercase()
    return when (profile.goal) {
      Goal.LOSE_FAT -> "losing fat at a $pace pace"
      Goal.MAINTAIN -> "getting fitter at your current weight"
      Goal.BUILD_MUSCLE -> "building muscle at a $pace pace"
    }
  }

  private fun energy(targets: Targets): String = "${formatCount(targets.calories.toLong())} kcal and ${targets.proteinG} g protein"

  private fun rate(targets: Targets): String {
    val perWeek = Math.round(abs(targets.weeklyChangeKg) * 20) / 20.0
    return when {
      perWeek < SMALLEST_RATE -> "which should hold your weight about where it is"
      targets.weeklyChangeKg < 0 -> "which should lose about ${formatAmount(perWeek)} kg a week"
      else -> "which should gain about ${formatAmount(perWeek)} kg a week"
    }
  }

  private fun limited(targets: Targets): String =
    when (targets.limit) {
      TargetLimit.CALORIE_FLOOR -> " That is slower than the pace asks for: your intake is kept above a safe minimum."
      TargetLimit.DEFICIT_CAP -> " That is slower than the pace asks for: the deficit is capped at a quarter of what you burn."
      TargetLimit.MINOR -> " Under 18, the app sets no calorie deficit."
      null -> ""
    }

  private companion object {
    const val SMALLEST_RATE = 0.05
    val SPACES = Regex("\\s+")
    val POLITE = Regex("^(?:please )?(?:can|could|will|would) you\\b")

    /** The ways people name each goal when they ask for it. */
    val SPOKEN_GOALS =
      mapOf(
        setOf("lose fat", "losing fat", "lose weight", "losing weight", "fat loss", "weight loss", "cut", "cutting", "a cut") to Goal.LOSE_FAT,
        setOf("maintain", "maintaining", "maintenance", "maintain my weight", "maintaining my weight", "keep my weight", "keeping my weight", "get fitter", "getting fitter") to Goal.MAINTAIN,
        setOf("build muscle", "building muscle", "gain muscle", "gaining muscle", "muscle gain", "bulk", "bulking", "a bulk") to Goal.BUILD_MUSCLE,
      )
    val SPOKEN_PACES = mapOf("gentle" to Pace.GENTLE, "slow" to Pace.GENTLE, "steady" to Pace.STEADY, "moderate" to Pace.STEADY, "fast" to Pace.FAST, "quick" to Pace.FAST)
    private val GOAL_WORDS = SPOKEN_GOALS.keys.flatten().sortedByDescending { it.length }.joinToString("|")
    private val PACE_WORDS = SPOKEN_PACES.keys.joinToString("|")
    private const val ASK = "(?:please )?(?:(?:can|could|will|would) you )?(?:please )?"

    /** Group 1: the goal as said. Group 2: the pace, if one was given. */
    val GOAL_CHANGE =
      Regex("$ASK(?:(?:change|switch|set|update|make) my goal (?:to|into)|my (?:new )?goal is now|my new goal is)(?: to)? ($GOAL_WORDS)(?: (?:at|with) an? ($PACE_WORDS) pace)?(?: now| instead| from now on)?(?: please)?")
    val SWITCH = Regex("$ASK(?:(?:i want to|i'd like to|i would like to|let's) )?switch(?: me)?(?: over)? to ($GOAL_WORDS)(?: now| instead| from now on)?(?: please)?")
    val PACE_CHANGE = Regex("$ASK(?:change|switch|set|update|make) my pace(?: to)? ($PACE_WORDS)(?: please)?")
    val GOALS =
      mapOf(
        "lose_fat" to Goal.LOSE_FAT, "lose_weight" to Goal.LOSE_FAT, "fat_loss" to Goal.LOSE_FAT, "weight_loss" to Goal.LOSE_FAT, "cut" to Goal.LOSE_FAT,
        "maintain" to Goal.MAINTAIN, "maintenance" to Goal.MAINTAIN, "get_fitter" to Goal.MAINTAIN, "maintain_weight" to Goal.MAINTAIN,
        "build_muscle" to Goal.BUILD_MUSCLE, "gain_muscle" to Goal.BUILD_MUSCLE, "muscle_gain" to Goal.BUILD_MUSCLE, "bulk" to Goal.BUILD_MUSCLE,
      )
    val PACES =
      mapOf(
        "gentle" to Pace.GENTLE, "slow" to Pace.GENTLE, "steady" to Pace.STEADY, "moderate" to Pace.STEADY, "normal" to Pace.STEADY,
        "fast" to Pace.FAST, "quick" to Pace.FAST, "aggressive" to Pace.FAST,
      )
  }
}
