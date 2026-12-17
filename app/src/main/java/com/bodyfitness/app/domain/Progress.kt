package com.bodyfitness.app.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.pow

/** One measurement on one day. */
data class Reading(val date: LocalDate, val value: Double)

/** A reading together with the smoothed value for its day. */
data class TrendPoint(val date: LocalDate, val value: Double, val trend: Double)

/** How the weight is moving compared with what the targets were set to achieve. */
enum class TrendVerdict {
  /** Too few weigh-ins, or too close together, to say anything honest. */
  NOT_ENOUGH_DATA,
  ON_TRACK,
  /** Moving the planned way, but faster than is good for keeping muscle or avoiding fat. */
  TOO_FAST,
  /** Moving the planned way, but at less than half the planned rate. */
  TOO_SLOW,
  /** Moving away from the goal. */
  WRONG_WAY,
}

data class WeightTrend(
  val points: List<TrendPoint>,
  /** The smoothed weight on the day of the last weigh-in. */
  val current: Double?,
  /** Kilograms per week over the last few weeks, negative when losing. Null until it can be told. */
  val weeklyChangeKg: Double?,
  val verdict: TrendVerdict,
)

/**
 * Reads the direction out of body weight, which moves a kilogram either way from one morning
 * to the next with water, salt and the last meal. Decisions are made on the trend, never on a
 * single weigh-in.
 */
object TrendEngine {
  /** Share of a day's surprise that moves the trend. One weigh-in shifts it by a tenth. */
  private const val DAILY_WEIGHT = 0.1
  const val RATE_WINDOW_DAYS = 28L
  /** A rate from fewer days than this is mostly water. */
  private const val MIN_SPAN_DAYS = 10L
  private const val MIN_READINGS = 3
  /** Within this many kg a week of zero, weight is being held. */
  private const val HOLDING_KG_PER_WEEK = 0.15
  /** Losing more than this share of body weight a week costs muscle. */
  private const val MAX_LOSS_SHARE_PER_WEEK = 0.01
  private const val MAX_GAIN_KG_PER_WEEK = 0.5

  /**
   * An exponentially smoothed trend through [readings] (oldest first, one per day). Gaps are
   * allowed for: after a week without weighing, the next reading counts for a week's worth.
   */
  fun smooth(readings: List<Reading>): List<TrendPoint> {
    val points = ArrayList<TrendPoint>(readings.size)
    var trend = 0.0
    var previous: LocalDate? = null
    for (reading in readings) {
      trend =
        if (previous == null) reading.value
        else {
          val days = ChronoUnit.DAYS.between(previous, reading.date).coerceAtLeast(1)
          val weight = 1 - (1 - DAILY_WEIGHT).pow(days.toDouble())
          trend + weight * (reading.value - trend)
        }
      previous = reading.date
      points += TrendPoint(reading.date, reading.value, trend)
    }
    return points
  }

  /**
   * Kilograms per week over the [RATE_WINDOW_DAYS] up to [today], as the slope of a line fitted
   * through the weigh-ins. Null when there are too few of them or they are too close together.
   */
  fun weeklyChange(readings: List<Reading>, today: LocalDate): Double? {
    val recent = readings.filter { !it.date.isBefore(today.minusDays(RATE_WINDOW_DAYS)) && !it.date.isAfter(today) }
    if (recent.size < MIN_READINGS) return null
    val first = recent.first().date
    if (ChronoUnit.DAYS.between(first, recent.last().date) < MIN_SPAN_DAYS) return null
    val days = recent.map { ChronoUnit.DAYS.between(first, it.date).toDouble() }
    val meanDay = days.average()
    val meanValue = recent.map { it.value }.average()
    var covariance = 0.0
    var variance = 0.0
    for (index in recent.indices) {
      covariance += (days[index] - meanDay) * (recent[index].value - meanValue)
      variance += (days[index] - meanDay) * (days[index] - meanDay)
    }
    return if (variance == 0.0) null else covariance / variance * 7
  }

  /**
   * @param plannedWeeklyKg what the calorie target was set to achieve, negative for losing.
   * @param actualWeeklyKg what [weeklyChange] measured.
   */
  fun assess(plannedWeeklyKg: Double, actualWeeklyKg: Double?, weightKg: Double): TrendVerdict {
    val actual = actualWeeklyKg ?: return TrendVerdict.NOT_ENOUGH_DATA
    if (abs(plannedWeeklyKg) < 0.05) {
      return if (abs(actual) <= HOLDING_KG_PER_WEEK) TrendVerdict.ON_TRACK else TrendVerdict.WRONG_WAY
    }
    val losing = plannedWeeklyKg < 0
    val towards = if (losing) -actual else actual
    val planned = abs(plannedWeeklyKg)
    val safeLimit = if (losing) weightKg * MAX_LOSS_SHARE_PER_WEEK else MAX_GAIN_KG_PER_WEEK
    return when {
      towards < -HOLDING_KG_PER_WEEK -> TrendVerdict.WRONG_WAY
      towards > maxOf(planned * 1.5, safeLimit) -> TrendVerdict.TOO_FAST
      towards < planned * 0.5 -> TrendVerdict.TOO_SLOW
      else -> TrendVerdict.ON_TRACK
    }
  }

  fun weightTrend(readings: List<Reading>, plannedWeeklyKg: Double?, today: LocalDate): WeightTrend {
    val points = smooth(readings)
    val rate = weeklyChange(readings, today)
    val current = points.lastOrNull()?.trend
    val verdict = if (plannedWeeklyKg == null || current == null) TrendVerdict.NOT_ENOUGH_DATA else assess(plannedWeeklyKg, rate, current)
    return WeightTrend(points, current, rate, verdict)
  }

  /** A weekly rate to the nearest 0.05 kg, which is as finely as weigh-ins can tell it: 0.19 reads as 0.2. */
  private fun rate(kgPerWeek: Double): String = formatAmount(Math.round(abs(kgPerWeek) * 20) / 20.0)

  /** The verdict in words the user can act on. Null when there is nothing honest to say yet. */
  fun advice(verdict: TrendVerdict, plannedWeeklyKg: Double, actualWeeklyKg: Double?): String? {
    val actual = actualWeeklyKg ?: return null
    val moving =
      when {
        abs(actual) < 0.05 -> "holding steady"
        actual < 0 -> "down ${rate(actual)} kg a week"
        else -> "up ${rate(actual)} kg a week"
      }
    val plan = if (abs(plannedWeeklyKg) < 0.05) "holding your weight" else "${rate(plannedWeeklyKg)} kg a week"
    val losing = plannedWeeklyKg < -0.05
    val gaining = plannedWeeklyKg > 0.05
    return when (verdict) {
      TrendVerdict.NOT_ENOUGH_DATA -> null
      TrendVerdict.ON_TRACK -> "On track: $moving."
      TrendVerdict.TOO_FAST ->
        if (losing) "Losing faster than planned: $moving against $plan. Eat a little more, or muscle goes with the fat."
        else "Gaining faster than planned: $moving against $plan. The extra is mostly fat, so ease off a little."
      TrendVerdict.TOO_SLOW ->
        if (losing) "Slower than planned: $moving against $plan. Logging everything you eat for a week usually shows where the gap is."
        else "Slower than planned: $moving against $plan. You are probably eating less than the target; a snack a day closes it."
      TrendVerdict.WRONG_WAY ->
        when {
          losing -> "Weight is going up, not down: $moving. Check that what you log matches what you eat."
          gaining -> "Weight is going down, not up: $moving. You need to eat more to build."
          else -> "Weight is drifting: $moving, and the plan is $plan."
        }
    }
  }
}
