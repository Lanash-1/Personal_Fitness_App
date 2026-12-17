package com.bodyfitness.app.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** One workout, in progress or finished. */
data class WorkoutSession(
  val id: Long,
  val date: LocalDate,
  val name: String,
  val place: Place,
  val planDayId: Long?,
  val startedAt: Instant,
  val finishedAt: Instant?,
  val items: List<WorkoutItem>,
) {
  val finished: Boolean
    get() = finishedAt != null

  val setCount: Int
    get() = items.sumOf { it.done.size }

  /** Total weight moved, the usual rough measure of how much work a session was. */
  val volumeKg: Double
    get() = items.sumOf { item -> item.done.sumOf { (it.weightKg ?: 0.0) * (it.reps ?: 0) } }

  val duration: Duration?
    get() = finishedAt?.let { Duration.between(startedAt, it) }
}

/** One exercise within a workout: what was planned and what was actually done. */
data class WorkoutItem(
  val id: Long,
  val exercise: Exercise,
  /** The plan slot this came from, if any, so a swap can be remembered for next time. */
  val planSlotId: Long?,
  val target: Prescription,
  val restSeconds: Int,
  val done: List<LoggedSet>,
)

data class LoggedSet(val id: Long, val reps: Int?, val weightKg: Double?, val seconds: Int?, val completedAt: Instant) {
  fun toResult() = SetResult(reps, weightKg, seconds)
}

/** What one set amounted to. Which fields are set depends on the exercise. */
data class SetResult(val reps: Int? = null, val weightKg: Double? = null, val seconds: Int? = null)

/** What was done for one exercise in one earlier workout. */
data class PastWorkout(val date: LocalDate, val sets: List<SetResult>)

/** Limits on what can be logged, shared by the screens and the coach. */
object SetLimits {
  val REPS = 1..200
  val SECONDS = 1..3600
  const val MAX_WEIGHT_KG = 600.0
  const val MAX_SETS_AT_ONCE = 12
}
