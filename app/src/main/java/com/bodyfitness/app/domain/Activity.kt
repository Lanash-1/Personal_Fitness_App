package com.bodyfitness.app.domain

import java.util.Locale
import java.time.LocalDate

/** What the phone and watch recorded for one day. A null field was not recorded, which is not zero. */
data class DayActivity(
  val date: LocalDate,
  val steps: Long? = null,
  /** Sleep that ended on this day: last night's, for today. */
  val sleepMinutes: Int? = null,
  val restingHeartRate: Int? = null,
  val exerciseMinutes: Int? = null,
  val activeKcal: Int? = null,
) {
  val empty: Boolean
    get() = steps == null && sleepMinutes == null && restingHeartRate == null && exerciseMinutes == null && activeKcal == null
}

/** The last week at a glance. Averages are over the days that have a value, never padded with zeros. */
data class ActivitySummary(
  val stepsToday: Long?,
  /** Average over complete days: today is left out, because it is not over. */
  val stepsDaily: Int?,
  val sleepLastNightMinutes: Int?,
  val sleepNightlyMinutes: Int?,
  val restingHeartRate: Int?,
  val exerciseMinutesThisWeek: Int?,
  /** Complete days with a step count, so a thin average is not mistaken for a habit. */
  val daysWithSteps: Int,
)

object ActivityEngine {
  const val WEEK = 7L
  /** Fewer days than this say little about how active someone usually is. */
  const val DAYS_FOR_A_HABIT = 5

  fun summarise(days: List<DayActivity>, today: LocalDate): ActivitySummary {
    val week = days.filter { !it.date.isBefore(today.minusDays(WEEK)) && !it.date.isAfter(today) }
    val complete = week.filter { it.date.isBefore(today) }
    val steps = complete.mapNotNull { it.steps }
    // Sleep ends in the morning, so today's night is already whole.
    val nights = week.mapNotNull { it.sleepMinutes }.filter { it > 0 }
    val heart = week.sortedByDescending { it.date }.firstNotNullOfOrNull { it.restingHeartRate }
    val exercise = week.mapNotNull { it.exerciseMinutes }
    return ActivitySummary(
      stepsToday = week.firstOrNull { it.date == today }?.steps,
      stepsDaily = if (steps.isEmpty()) null else steps.average().toInt(),
      sleepLastNightMinutes = week.firstOrNull { it.date == today }?.sleepMinutes?.takeIf { it > 0 },
      sleepNightlyMinutes = if (nights.isEmpty()) null else nights.average().toInt(),
      restingHeartRate = heart,
      exerciseMinutesThisWeek = if (exercise.isEmpty()) null else exercise.sum(),
      daysWithSteps = steps.size,
    )
  }

  /**
   * The everyday activity level a step count points to, apart from workouts. Null when there
   * are too few days to call it a habit. Offered to the user as a suggestion: their own answer
   * is never changed behind their back, because it moves their calorie target.
   */
  fun levelFromSteps(summary: ActivitySummary): ActivityLevel? {
    val steps = summary.stepsDaily ?: return null
    if (summary.daysWithSteps < DAYS_FOR_A_HABIT) return null
    // The step bands of Tudor-Locke and Bassett (2004): sedentary, low active, somewhat
    // active, active.
    return when {
      steps < 5_000 -> ActivityLevel.SEDENTARY
      steps < 7_500 -> ActivityLevel.LIGHT
      steps < 10_000 -> ActivityLevel.MODERATE
      else -> ActivityLevel.ACTIVE
    }
  }
}

/** 425 -> "7 h 5 min", 480 -> "8 h", 45 -> "45 min". */
fun formatMinutes(minutes: Int): String =
  when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
  }

/** 8214 -> "8,214". */
fun formatCount(value: Long): String = String.format(Locale.US, "%,d", value)
