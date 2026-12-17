package com.bodyfitness.app.coach.tools

import com.bodyfitness.app.coach.CoachTool
import com.bodyfitness.app.coach.ToolOutcome
import com.bodyfitness.app.coach.ToolRisk
import com.bodyfitness.app.coach.UndoResult
import com.bodyfitness.app.data.ExerciseRepository
import com.bodyfitness.app.data.InvalidEntryException
import com.bodyfitness.app.data.ProfileRepository
import com.bodyfitness.app.data.TrainingRepository
import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.domain.ExerciseIndex
import com.bodyfitness.app.domain.ExerciseKind
import com.bodyfitness.app.domain.Gear
import com.bodyfitness.app.domain.Place
import com.bodyfitness.app.domain.ProgressionEngine
import com.bodyfitness.app.domain.SetsPhrase
import com.bodyfitness.app.domain.WorkoutItem
import com.bodyfitness.app.domain.WorkoutSession
import com.bodyfitness.app.domain.defaultTarget
import com.bodyfitness.app.domain.gearAt
import com.bodyfitness.app.domain.places
import com.bodyfitness.app.llm.Heard
import com.bodyfitness.app.llm.ParamType
import com.bodyfitness.app.llm.ToolArgs
import com.bodyfitness.app.llm.ToolParam
import com.bodyfitness.app.llm.ToolProfile
import com.bodyfitness.app.llm.ToolSpec
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs

/** Saves sets the user describes in chat: "I did 3 sets of 10 squats at 60". */
class LogSetsTool
@Inject
constructor(
  private val training: TrainingRepository,
  private val exercises: ExerciseRepository,
  private val profiles: ProfileRepository,
  private val clock: Clock,
) : CoachTool {

  override val spec =
    ToolSpec(
      name = "log_sets",
      description = "Save strength exercise sets the user says they did, for example 3 sets of 10 squats at 60 kg.",
      parameters =
        listOf(
          ToolParam("exercise", ParamType.STRING, "Name of the exercise, with the equipment if the user said it, for example dumbbell squat or push-up"),
          ToolParam("sets", ParamType.INTEGER, "Number of sets"),
          ToolParam("reps", ParamType.INTEGER, "Repetitions in each set. For holds like plank, the seconds held."),
          ToolParam("weight_kg", ParamType.NUMBER, "Weight used, in kilograms. Leave out for bodyweight exercises.", required = false),
          ToolParam("date", ParamType.STRING, "Day it was done as YYYY-MM-DD. Leave out for today.", required = false),
        ),
    )

  override val risk = ToolRisk.WRITE_LOW
  override val profile = ToolProfile.LITE
  override val label = "Saving your sets"

  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val name = args.string("exercise") ?: return ToolOutcome.error("exercise is required: the name of the exercise.")
    val amount = args.int("reps") ?: return ToolOutcome.error("reps is required: how many repetitions were done in each set.")
    // "I did 20 push-ups" is one set.
    val sets = args.int("sets") ?: 1
    val weightGiven = args.double("weight_kg")?.takeIf { it > 0 }
    val heard = args.heard
    val date =
      // A model often leaves the day out even when the user said "yesterday".
      when (val parsed = ToolDates.entryDate(args.string("date") ?: "yesterday".takeIf { heard?.userMessage?.let(YESTERDAY::containsMatchIn) == true }, LocalDate.now(clock))) {
        is ToolDates.EntryDate.Ok -> parsed.date
        is ToolDates.EntryDate.Rejected -> return ToolOutcome.error(parsed.message)
      }

    val exercise = resolve(name, weightGiven != null) ?: return ToolOutcome.error("No exercise called \"$name\" is known. Ask the user what the exercise is usually called.")

    // The model decides that sets were reported; what they were has to be in the user's words.
    var weight = weightGiven
    if (heard != null) {
      unheard(heard, name, exercise, sets.takeIf { args.has("sets") && it != 1 }, amount)?.let { return ToolOutcome.error(it) }
      if (weightGiven != null) {
        weight =
          inKilograms(weightGiven, heard)
            ?: return ToolOutcome.error("Not saved: the user did not say ${ProgressionEngine.kg(weightGiven)} kg. Ask them what weight they used.")
      }
    }

    // A number far above anything done before is more likely misheard, or in pounds, than real.
    if (weight != null) {
      val before = training.suggestion(exercise, exercise.defaultTarget(), exceptSessionId = NO_SESSION).takeIf { it.lastTime != null }?.weightKg
      if (before != null && weight > before * MAX_JUMP_FACTOR + MAX_JUMP_EXTRA_KG) {
        return ToolOutcome.error(
          "Not saved: ${ProgressionEngine.kg(weight)} kg is far more than the user's usual ${exercise.name} (around ${ProgressionEngine.kg(before)} kg). " +
            "Check the number with the user.",
          account =
            "I did not save that: ${ProgressionEngine.kg(weight)} kg is far more than your usual ${exercise.name} (around ${ProgressionEngine.kg(before)} kg). " +
              "If it is right, log it on the Train tab.",
        )
      }
    }

    val profile = profiles.current()
    val place = profile?.places?.firstOrNull { exercise.doableWith(profile.gearAt(it)) } ?: profile?.places?.firstOrNull() ?: Place.GYM
    val logged =
      try {
        training.logSets(
          exercise = exercise,
          count = sets,
          reps = amount.takeUnless { exercise.timed },
          weightKg = weight,
          seconds = amount.takeIf { exercise.timed },
          date = date,
          place = place,
          source = EntrySource.COACH,
        )
      } catch (invalid: InvalidEntryException) {
        return ToolOutcome.error(invalid.message ?: "Those sets could not be saved.", account = invalid.message?.let { "I did not save that. $it" })
      }

    val payload = linkedMapOf<String, Any?>("saved" to true, "exercise" to exercise.name, "sets" to logged.added)
    payload[if (exercise.timed) "seconds" else "reps"] = amount
    weight?.let { payload["weight_kg"] = it }
    payload["date"] = date.toString()
    if (logged.totalSets > logged.added) payload["sets_of_this_exercise_that_day"] = logged.totalSets

    val today = LocalDate.now(clock)
    val account = StringBuilder("Saved ${logged.added} ${if (logged.added == 1) "set" else "sets"} of ${exercise.name}")
    account.append(
      when (date) {
        today -> ""
        today.minusDays(1) -> " for yesterday"
        else -> " for ${date.format(SHORT_DATE)}"
      }
    )
    account.append(": ")
    account.append(if (exercise.timed) "$amount seconds" else "$amount ${if (amount == 1) "rep" else "reps"}")
    weight?.let { account.append(" at ${ProgressionEngine.kg(it)} kg") }
    account.append(if (logged.added > 1 && exercise.timed) " each." else ".")
    if (logged.totalSets > logged.added) account.append(" That makes ${logged.totalSets} sets of it that day.")
    val receipt = listOf(logged.session.id, if (logged.newWorkout) 1 else 0, logged.itemId, if (logged.newItem) 1 else 0, logged.setIds.joinToString(",")).joinToString("|")
    return ToolOutcome(payload, account = account.toString(), receipt = receipt)
  }

  override suspend fun undo(receipt: String): UndoResult {
    val parts = receipt.split('|')
    val sessionId = parts.getOrNull(0)?.toLongOrNull()
    val itemId = parts.getOrNull(2)?.toLongOrNull()
    if (sessionId == null || itemId == null) return UndoResult(false, "That can no longer be undone.")
    val setIds = parts.getOrNull(4).orEmpty().split(',').mapNotNull { it.toLongOrNull() }
    val removed = training.removeLoggedSets(sessionId, itemId, setIds, createdItem = parts.getOrNull(3) == "1", createdWorkout = parts.getOrNull(1) == "1")
    return when (removed) {
      0 -> UndoResult(false, "Those sets were already gone from your workout log.")
      1 -> UndoResult(true, "Removed that set from your workout log.")
      else -> UndoResult(true, "Removed those $removed sets from your workout log.")
    }
  }

  /** What the model passed that the user never said, as a message for the model; null if all of it was said. */
  private fun unheard(heard: Heard, name: String, exercise: Exercise, sets: Int?, amount: Int): String? {
    val words = ExerciseIndex.tokens(heard.recent).toSet()
    val known = ExerciseIndex.tokens(name) + ExerciseIndex.tokens(exercise.name) + exercise.aliases.split(',').flatMap { ExerciseIndex.tokens(it) }
    if (known.none { it in words && it !in SAYS_LITTLE }) return "Not saved: the user did not mention $name. Ask them which exercise they did."
    if (!Said.has(heard.recent, amount.toDouble())) {
      return "Not saved: the user did not say $amount ${if (exercise.timed) "seconds" else "repetitions"}. Ask them how many they did."
    }
    if (sets != null && !Said.has(heard.recent, sets.toDouble())) return "Not saved: the user did not say $sets sets. Ask them how many sets they did."
    return null
  }

  /** [given] in kilograms, going by the user's own words: pounds are converted whether or not the model noticed them. Null if it was never said. */
  private fun inKilograms(given: Double, heard: Heard): Double? {
    val said = NUMBER_WITH_UNIT.findAll(heard.recent.lowercase()).mapNotNull { match -> match.groupValues[1].replace(',', '.').toDoubleOrNull()?.let { it to match.groupValues[2] } }.toList()
    val exact = said.lastOrNull { abs(it.first - given) < SAME_NUMBER }
    return when {
      exact != null -> if (POUND_WORD.matches(exact.second)) Math.round(given * KG_PER_POUND * 10) / 10.0 else given
      // The pounds were already turned into kilograms, by the model or by the app reading the message.
      said.any { POUND_WORD.matches(it.second) && abs(it.first * KG_PER_POUND - given) < SAME_AFTER_CONVERTING } -> given
      Said.has(heard.recent, given) -> given
      else -> null
    }
  }

  /** Only a plain report whose exercise is named outright is saved without the model. */
  override suspend fun direct(said: String): Map<String, Any?>? {
    val report = SetsPhrase.parse(said) ?: return null
    val exercise = resolve(report.exercise, report.weightKg != null) ?: return null
    if (!namedBy(exercise, report.exercise)) return null
    // "A 60 second squat" is something else than a set of squats.
    if (report.timed && !exercise.timed) return null
    return buildMap {
      put("exercise", report.exercise)
      put("sets", report.sets)
      put("reps", report.amount)
      report.weightKg?.let { put("weight_kg", it) }
      if (report.yesterday) put("date", "yesterday")
    }
  }

  /**
   * True if [text] is one of the exercise's names, give or take the equipment and position:
   * "squats" names the Barbell Squat, but "chest" does not name the Chest Press.
   */
  private fun namedBy(exercise: Exercise, text: String): Boolean {
    val words = ExerciseIndex.tokens(text).filter { it !in FILLER }
    if (words.isEmpty()) return false
    val names = (listOf(exercise.name) + exercise.aliases.split(',')).map { ExerciseIndex.tokens(it) }.filter { it.isNotEmpty() }
    return names.any { name -> words.all { it in name } && name.filter { it !in SAYS_LITTLE }.all { it in words } }
  }

  /**
   * The exercise the user most likely means. A name given exactly is taken at its word. A loose
   * one ("squats") means the squat this user actually does: the one their plan has for the place
   * they are training in, then anywhere in their plan, then one they did recently, and only
   * then the textbook default. A stated weight rules out exercises that take none.
   */
  private suspend fun resolve(name: String, hasWeight: Boolean): Exercise? {
    val index = exercises.index()
    val strength = { exercise: Exercise -> exercise.kind == ExerciseKind.STRENGTH || exercise.kind == ExerciseKind.PLYO }
    val candidates =
      index.search(name, CANDIDATES, filter = { strength(it) && (!hasWeight || it.weighted) }).ifEmpty { index.search(name, CANDIDATES, filter = strength) }
    val best = candidates.firstOrNull() ?: return null
    if (ExerciseIndex.isNamed(best, name)) return best

    val recent = training.finishedNow(RECENT_WORKOUTS)
    val place = training.inProgress()?.place ?: recent.firstOrNull()?.place
    val slots = training.plan()?.days.orEmpty().flatMap { it.slots }
    val planHere = if (place == null) emptySet() else slots.mapNotNull { it.exercise(place)?.id }.toSet()
    val planAnywhere = slots.flatMap { listOfNotNull(it.gym?.id, it.home?.id) }.toSet()
    val done = recent.flatMap { session -> session.items.map { it.exercise.id } }.toSet()
    return candidates.firstOrNull { it.id in planHere }
      ?: candidates.firstOrNull { it.id in planAnywhere }
      ?: candidates.firstOrNull { it.id in done }
      ?: best
  }

  private companion object {
    const val NO_SESSION = -1L
    const val RECENT_WORKOUTS = 10
    const val CANDIDATES = 25
    const val MAX_JUMP_FACTOR = 1.5
    const val MAX_JUMP_EXTRA_KG = 20.0
    const val KG_PER_POUND = 0.45359237
    const val SAME_NUMBER = 0.011
    const val SAME_AFTER_CONVERTING = 0.3
    val YESTERDAY = Regex("\\byesterday\\b", RegexOption.IGNORE_CASE)
    val POUND_WORD = Regex("lb|lbs|pounds?")
    val NUMBER_WITH_UNIT = Regex("(\\d{1,3}(?:[.,]\\d{1,2})?)\\s*(kg|kgs|kilos?|kilograms?|lbs?|pounds?)?(?![a-z0-9])")
    val FILLER = setOf("the", "a", "an", "with", "on", "of", "and", "for", "my", "some")

    /** Words in an exercise's name that do not tell one exercise from another. */
    val SAYS_LITTLE = setOf("barbell", "dumbbell", "machine", "cable", "band", "kettlebell", "bodyweight", "seated", "standing", "lying", "incline", "decline", "one", "single", "arm", "leg", "the", "a", "with", "to")
    val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
  }
}

/** The training plan, so the coach can say what is coming and explain it. */
class PlanTool @Inject constructor(private val training: TrainingRepository) : CoachTool {

  override val spec =
    ToolSpec(
      name = "get_plan",
      description = "Get the user's training plan: every workout with its exercises, sets and repetitions, and which workout is next.",
      parameters = listOf(ToolParam("place", ParamType.STRING, "Where the user will train. Leave out if unknown.", required = false, allowed = listOf("gym", "home"))),
    )

  override val risk = ToolRisk.READ
  override val profile = ToolProfile.FULL
  override val label = "Looking at your plan"

  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val plan = training.plan() ?: return ToolOutcome.error("The user has no training plan yet. They can create one on the Train tab.")
    val asked =
      when (args.string("place")?.lowercase()) {
        "gym" -> Place.GYM
        "home" -> Place.HOME
        else -> null
      }
    val place = asked ?: training.finishedNow(1).firstOrNull()?.place ?: Place.GYM
    val payload = linkedMapOf<String, Any?>("plan" to plan.name)
    training.nextDay()?.let { payload["next_workout"] = it.name }
    payload["workouts"] =
      plan.days.map { day ->
        mapOf(
          "name" to day.name,
          "exercises" to
            day.slots.mapNotNull { slot ->
              // If this movement has no version for the place asked about, show the other one.
              val exercise = slot.exercise(place) ?: slot.gym ?: slot.home
              // Plain ASCII: small models read "3x8-12" more reliably than typographic signs.
              exercise?.let { "${it.name} ${slot.target.describe(it.timed).replace(" × ", "x").replace('–', '-')}" }
            },
        )
      }
    plan.note?.let { payload["note"] = it }
    return ToolOutcome(payload)
  }
}

/** What the user actually did in their recent workouts. */
class WorkoutHistoryTool @Inject constructor(private val training: TrainingRepository) : CoachTool {

  override val spec =
    ToolSpec(
      name = "get_workout_history",
      description = "Get the user's most recent workouts with the exercises, weights and repetitions they did.",
      parameters = listOf(ToolParam("workouts", ParamType.INTEGER, "How many recent workouts to return, 1 to 8. Default 3.", required = false)),
    )

  override val risk = ToolRisk.READ
  override val profile = ToolProfile.FULL
  override val label = "Looking at your workouts"

  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val count = (args.int("workouts") ?: DEFAULT_WORKOUTS).coerceIn(1, MAX_WORKOUTS)
    val sessions = training.finishedNow(count)
    val payload = linkedMapOf<String, Any?>()
    training.inProgress()?.let { payload["in_progress"] = describe(it) }
    payload["workouts"] = sessions.map(::describe)
    if (sessions.isEmpty()) payload["note"] = "No finished workouts yet."
    return ToolOutcome(payload)
  }

  private fun describe(session: WorkoutSession): Map<String, Any?> =
    mapOf("date" to session.date.toString(), "name" to session.name, "exercises" to session.items.filter { it.done.isNotEmpty() }.map(::describe))

  private fun describe(item: WorkoutItem): String {
    val sets = item.done
    val text =
      when {
        item.exercise.timed -> sets.joinToString(", ") { "${it.seconds ?: 0}" } + " s"
        sets.all { it.weightKg == null } -> sets.joinToString(", ") { "${it.reps ?: 0}" } + " reps"
        sets.map { it.weightKg }.distinct().size == 1 -> "${ProgressionEngine.kg(sets[0].weightKg!!)} kg x ${sets.joinToString(", ") { "${it.reps ?: 0}" }}"
        else -> sets.joinToString(", ") { set -> set.weightKg?.let { "${ProgressionEngine.kg(it)} kg x ${set.reps ?: 0}" } ?: "${set.reps ?: 0}" }
      }
    return "${item.exercise.name}: $text"
  }

  private companion object {
    const val DEFAULT_WORKOUTS = 3
    const val MAX_WORKOUTS = 8
  }
}

/** Looks an exercise up, so the coach explains the real thing instead of improvising. */
class SearchExerciseTool @Inject constructor(private val exercises: ExerciseRepository) : CoachTool {

  override val spec =
    ToolSpec(
      name = "search_exercise",
      description = "Look up exercises by name, muscle or equipment. Returns matches with the muscles worked, and how to do the best match.",
      parameters = listOf(ToolParam("query", ParamType.STRING, "What to look for, for example goblet squat, chest dumbbell or hamstrings")),
    )

  override val risk = ToolRisk.READ
  override val profile = ToolProfile.FULL
  override val label = "Looking up an exercise"

  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val query = args.string("query") ?: return ToolOutcome.error("query is required: the exercise, muscle or equipment to look for.")
    val matches = exercises.index().search(query, limit = MAX_RESULTS)
    if (matches.isEmpty()) return ToolOutcome.error("Nothing matches \"$query\". Try a simpler name.")
    val payload = linkedMapOf<String, Any?>()
    payload["matches"] =
      matches.map { exercise ->
        mapOf(
          "name" to exercise.name,
          "equipment" to if (exercise.gear.isEmpty()) "none" else exercise.gear.joinToString(", ") { gearName(it) },
          "muscles" to exercise.muscles.joinToString(", "),
        )
      }
    payload["how_to_do_${ExerciseKeys.snake(matches.first().name)}"] = matches.first().instructions.take(MAX_STEPS)
    return ToolOutcome(payload)
  }

  private fun gearName(gear: Gear) = gear.name.lowercase().replace('_', ' ')

  private companion object {
    const val MAX_RESULTS = 4
    const val MAX_STEPS = 5
  }
}

internal object ExerciseKeys {
  private val NOT_WORD = Regex("[^a-z0-9]+")

  /** "Push-Up" -> "push_up". */
  fun snake(name: String): String = name.lowercase().replace(NOT_WORD, "_").trim('_')
}
