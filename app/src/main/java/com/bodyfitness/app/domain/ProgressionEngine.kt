package com.bodyfitness.app.domain

import java.time.LocalDate
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

/** What to aim for the next time an exercise is done, and why. */
data class Suggestion(
  val kind: Kind,
  /** Load to use; null when the exercise is not loaded or nothing is known yet. */
  val weightKg: Double?,
  /** Repetitions to aim for on each set; null for timed exercises. */
  val reps: Int?,
  /** Seconds to aim for on each set; null unless the exercise is timed. */
  val seconds: Int?,
  /** The previous performance in words, e.g. "60 kg × 8, 8, 7". */
  val lastTime: String?,
  val lastDate: LocalDate?,
  val advice: String,
) {
  enum class Kind {
    FIRST_TIME,
    ADD_REPS,
    ADD_WEIGHT,
    REDUCE_WEIGHT,
    MAKE_HARDER,
    HOLD_LONGER,
  }
}

/**
 * Decides the next target for an exercise from what was done before, by double progression:
 * add repetitions at the same weight until every set reaches the top of the range, then add
 * weight and start again from the bottom. It is the simplest method that keeps working for
 * years, and it needs no percentages or tested maximums.
 */
object ProgressionEngine {

  private const val MAX_HOLD_SECONDS = 120

  /** @param history earlier workouts containing this exercise, most recent first. */
  fun suggest(exercise: Exercise, target: Prescription, history: List<PastWorkout>): Suggestion {
    val past = history.filter { it.sets.isNotEmpty() }
    val last = past.firstOrNull()
    return when {
      exercise.timed -> timed(target, last)
      last == null -> firstTime(exercise, target)
      exercise.weighted && last.sets.any { it.weightKg != null && it.reps != null } -> weighted(exercise, target, past)
      else -> bodyweight(target, last)
    }
  }

  private fun firstTime(exercise: Exercise, target: Prescription) =
    Suggestion(
      kind = Suggestion.Kind.FIRST_TIME,
      weightKg = null,
      reps = target.repMin,
      seconds = null,
      lastTime = null,
      lastDate = null,
      advice =
        if (exercise.weighted) "First time: start light. Pick a weight you could lift ${target.repMax + 2} times and stop at ${target.repMax}."
        else "First time: do ${target.repMin} to ${target.repMax} good repetitions and stop a couple short of your limit.",
    )

  private fun weighted(exercise: Exercise, target: Prescription, past: List<PastWorkout>): Suggestion {
    val last = past.first()
    val weight = workingWeight(last)!!
    val reps = repsAt(last, weight).take(target.sets)
    val lowest = reps.min()
    val description = describe(last)

    fun result(kind: Suggestion.Kind, kg: Double, aim: Int, advice: String) =
      Suggestion(kind, kg, aim, null, description, last.date, advice)

    if (reps.size >= target.sets && lowest >= target.repMax) {
      val heavier = weight + step(exercise, weight)
      return result(
        Suggestion.Kind.ADD_WEIGHT,
        heavier,
        target.repMin,
        "You reached ${target.repMax} on every set. Go up to ${kg(heavier)} kg and aim for ${target.repMin} or more.",
      )
    }

    val sameWeight = past.takeWhile { workingWeight(it) == weight }
    val belowRangeTwice = sameWeight.size >= 2 && sameWeight.take(2).all { workout -> repsAt(workout, weight).all { it < target.repMin } }
    val stalled = sameWeight.size >= 3 && repsAt(sameWeight[0], weight).sum() <= repsAt(sameWeight[2], weight).sum()
    if (belowRangeTwice || stalled) {
      val lighter = lighter(weight)
      return result(
        Suggestion.Kind.REDUCE_WEIGHT,
        lighter,
        target.repMax.coerceAtMost(target.repMin + 2),
        if (belowRangeTwice) "${kg(weight)} kg has been too heavy two sessions running. Drop to ${kg(lighter)} kg and build back up."
        else "No progress at ${kg(weight)} kg for three sessions. Drop to ${kg(lighter)} kg for a week, then climb again.",
      )
    }

    val aim = (lowest + 1).coerceIn(target.repMin, target.repMax)
    return result(
      Suggestion.Kind.ADD_REPS,
      weight,
      aim,
      if (reps.size < target.sets) "Same weight. Get all ${target.sets} sets in, $aim or more on each."
      else "Same weight. Aim for $aim or more on every set.",
    )
  }

  private fun bodyweight(target: Prescription, last: PastWorkout): Suggestion {
    val reps = last.sets.mapNotNull { it.reps }.take(target.sets)
    if (reps.isEmpty()) {
      return Suggestion(Suggestion.Kind.ADD_REPS, null, target.repMin, null, null, last.date, "Aim for ${target.repMin} to ${target.repMax} on every set.")
    }
    val lowest = reps.min()
    val description = reps.joinToString(", ") + " reps"
    return if (reps.size >= target.sets && lowest >= target.repMax) {
      Suggestion(
        Suggestion.Kind.MAKE_HARDER,
        null,
        target.repMax,
        null,
        description,
        last.date,
        "You reached ${target.repMax} on every set. Make it harder: lower for three seconds, pause at the bottom, or swap to a tougher version.",
      )
    } else {
      val aim = (lowest + 1).coerceIn(target.repMin, target.repMax)
      Suggestion(
        Suggestion.Kind.ADD_REPS,
        null,
        aim,
        null,
        description,
        last.date,
        if (reps.size < target.sets) "Get all ${target.sets} sets in, $aim or more on each." else "Aim for $aim or more on every set.",
      )
    }
  }

  private fun timed(target: Prescription, last: PastWorkout?): Suggestion {
    val held = last?.sets?.mapNotNull { it.seconds }?.take(target.sets).orEmpty()
    if (held.isEmpty()) {
      return Suggestion(
        Suggestion.Kind.FIRST_TIME,
        null,
        null,
        target.holdSeconds,
        null,
        null,
        "Hold for ${target.holdSeconds} seconds. Stop early if your form slips.",
      )
    }
    val shortest = held.min()
    val description = held.joinToString(", ") + " s"
    return when {
      held.size < target.sets || shortest < target.holdSeconds ->
        Suggestion(Suggestion.Kind.ADD_REPS, null, null, target.holdSeconds, description, last?.date, "Aim for ${target.holdSeconds} seconds on every set.")
      shortest >= MAX_HOLD_SECONDS ->
        Suggestion(
          Suggestion.Kind.MAKE_HARDER,
          null,
          null,
          MAX_HOLD_SECONDS,
          description,
          last?.date,
          "Two minutes is plenty. Swap to a harder version instead of holding longer.",
        )
      else -> {
        // Up in steps of ten seconds, on a round number.
        val longer = ((shortest + 10) / 5 * 5).coerceAtMost(MAX_HOLD_SECONDS)
        Suggestion(Suggestion.Kind.HOLD_LONGER, null, null, longer, description, last?.date, "You held every set. Aim for $longer seconds.")
      }
    }
  }

  /** The load most sets were done with; the heavier one when two are equally common. */
  private fun workingWeight(workout: PastWorkout): Double? =
    workout.sets
      .filter { it.weightKg != null && it.reps != null }
      .groupingBy { it.weightKg!! }
      .eachCount()
      .entries
      .maxWithOrNull(compareBy<Map.Entry<Double, Int>> { it.value }.thenBy { it.key })
      ?.key

  private fun repsAt(workout: PastWorkout, weight: Double): List<Int> = workout.sets.filter { it.weightKg == weight }.mapNotNull { it.reps }

  /** The smallest sensible jump: small plates for light loads, bigger ones for the big leg lifts. */
  fun step(exercise: Exercise, weightKg: Double): Double =
    when {
      weightKg < 10 -> 1.0
      exercise.pattern in BIG_LIFTS && (Gear.BARBELL in exercise.gear || Gear.MACHINE in exercise.gear) -> 5.0
      else -> 2.5
    }

  /** About a tenth off, on a weight that can actually be loaded, and always a real reduction. */
  private fun lighter(weightKg: Double): Double {
    val unit = if (weightKg < 10) 0.5 else 2.5
    val reduced = floor(weightKg * 0.9 / unit) * unit
    return if (reduced < weightKg) reduced.coerceAtLeast(0.0) else (weightKg - unit).coerceAtLeast(0.0)
  }

  private fun describe(workout: PastWorkout): String {
    val sets = workout.sets.filter { it.reps != null }
    val weights = sets.map { it.weightKg }.distinct()
    return if (weights.size == 1 && weights[0] != null) "${kg(weights[0]!!)} kg × ${sets.joinToString(", ") { it.reps.toString() }}"
    else sets.joinToString(", ") { set -> set.weightKg?.let { "${kg(it)} kg × ${set.reps}" } ?: "${set.reps}" }
  }

  /** 60.0 -> "60", 62.5 -> "62.5", 7.25 -> "7.25". */
  fun kg(value: Double): String {
    val hundredths = (value * 100).roundToInt()
    return when {
      hundredths % 100 == 0 -> (hundredths / 100).toString()
      hundredths % 10 == 0 -> String.format(Locale.US, "%.1f", hundredths / 100.0)
      else -> String.format(Locale.US, "%.2f", hundredths / 100.0)
    }
  }

  private val BIG_LIFTS = setOf(MovementPattern.SQUAT, MovementPattern.HINGE, MovementPattern.GLUTE)
}
