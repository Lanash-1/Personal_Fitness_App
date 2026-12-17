package com.bodyfitness.app.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendEngineTest {
  private val today = LocalDate.of(2026, 12, 15)

  /** Weigh-ins every [step] days ending today, moving by [perWeek] kg a week, with [noise] alternating around it. */
  private fun series(days: Int, perWeek: Double, start: Double = 80.0, step: Int = 1, noise: Double = 0.0): List<Reading> =
    (0..days step step).map { day ->
      val wobble = if ((day / step) % 2 == 0) noise else -noise
      Reading(today.minusDays((days - day).toLong()), start + perWeek * day / 7 + wobble)
    }

  @Test
  fun `the trend starts at the first weigh-in and follows slowly`() {
    val points = TrendEngine.smooth(listOf(Reading(today.minusDays(2), 80.0), Reading(today.minusDays(1), 81.0), Reading(today, 81.0)))
    assertEquals(80.0, points[0].trend, 1e-9)
    // A kilo up overnight is water: the trend moves a tenth of the way.
    assertEquals(80.1, points[1].trend, 1e-9)
    assertEquals(80.19, points[2].trend, 1e-9)
    assertEquals(listOf(80.0, 81.0, 81.0), points.map { it.value })
  }

  @Test
  fun `a reading after a gap counts for the days it stands for`() {
    val daily = TrendEngine.smooth(listOf(Reading(today.minusDays(1), 80.0), Reading(today, 79.0))).last().trend
    val afterAWeek = TrendEngine.smooth(listOf(Reading(today.minusDays(7), 80.0), Reading(today, 79.0))).last().trend
    assertEquals(79.9, daily, 1e-9)
    assertEquals(80.0 - (1 - Math.pow(0.9, 7.0)), afterAWeek, 1e-9)
    assertTrue(afterAWeek < daily)
  }

  @Test
  fun `the trend is steadier than the scale`() {
    val readings = series(days = 28, perWeek = -0.5, noise = 0.6)
    val points = TrendEngine.smooth(readings)
    val scaleJumps = readings.zipWithNext { a, b -> Math.abs(b.value - a.value) }.max()
    val trendJumps = points.zipWithNext { a, b -> Math.abs(b.trend - a.trend) }.max()
    assertTrue(scaleJumps > 1.0)
    assertTrue("trend moved $trendJumps in a day", trendJumps < 0.2)
    assertTrue(TrendEngine.smooth(emptyList()).isEmpty())
  }

  @Test
  fun `the weekly rate is read through the noise`() {
    assertEquals(-0.5, TrendEngine.weeklyChange(series(28, -0.5), today)!!, 1e-9)
    assertEquals(0.25, TrendEngine.weeklyChange(series(28, 0.25), today)!!, 1e-9)
    assertEquals(-0.5, TrendEngine.weeklyChange(series(28, -0.5, noise = 0.6), today)!!, 0.1)
    // Twice a week is enough.
    assertEquals(-0.5, TrendEngine.weeklyChange(series(28, -0.5, step = 4), today)!!, 1e-9)
    // Only the last four weeks count: an old loss does not hide a recent stall.
    val stalled = series(60, -1.0).filter { it.date.isBefore(today.minusDays(28)) } + series(28, 0.0, start = 75.0)
    assertEquals(0.0, TrendEngine.weeklyChange(stalled, today)!!, 1e-9)
  }

  @Test
  fun `no rate is claimed from too little`() {
    assertNull(TrendEngine.weeklyChange(emptyList(), today))
    assertNull(TrendEngine.weeklyChange(series(1, -0.5), today))
    // A week of daily weigh-ins is mostly water.
    assertNull(TrendEngine.weeklyChange(series(7, -0.5), today))
    assertNull(TrendEngine.weeklyChange(listOf(Reading(today.minusDays(20), 80.0), Reading(today, 79.0)), today))
    assertNull("old weigh-ins say nothing about now", TrendEngine.weeklyChange(series(28, -0.5).map { it.copy(date = it.date.minusDays(40)) }, today))
    assertEquals(-0.5, TrendEngine.weeklyChange(series(10, -0.5), today)!!, 1e-9)
  }

  @Test
  fun `losing is judged against the plan and against what is safe`() {
    fun verdict(actual: Double?, planned: Double = -0.5, kg: Double = 80.0) = TrendEngine.assess(planned, actual, kg)
    assertEquals(TrendVerdict.NOT_ENOUGH_DATA, verdict(null))
    assertEquals(TrendVerdict.ON_TRACK, verdict(-0.5))
    assertEquals(TrendVerdict.ON_TRACK, verdict(-0.3))
    assertEquals(TrendVerdict.ON_TRACK, verdict(-0.7))
    assertEquals(TrendVerdict.TOO_SLOW, verdict(-0.2))
    assertEquals(TrendVerdict.TOO_SLOW, verdict(0.1))
    assertEquals(TrendVerdict.WRONG_WAY, verdict(0.3))
    // 1% of body weight a week is the ceiling, whatever was planned.
    assertEquals(TrendVerdict.TOO_FAST, verdict(-0.9))
    assertEquals(TrendVerdict.ON_TRACK, verdict(-0.9, planned = -0.75, kg = 110.0))
    assertEquals(TrendVerdict.TOO_FAST, verdict(-1.3, planned = -0.75, kg = 110.0))
  }

  @Test
  fun `gaining and holding are judged the same way`() {
    assertEquals(TrendVerdict.ON_TRACK, TrendEngine.assess(0.25, 0.25, 70.0))
    assertEquals(TrendVerdict.TOO_SLOW, TrendEngine.assess(0.25, 0.05, 70.0))
    assertEquals(TrendVerdict.TOO_FAST, TrendEngine.assess(0.25, 0.6, 70.0))
    assertEquals(TrendVerdict.WRONG_WAY, TrendEngine.assess(0.25, -0.3, 70.0))

    assertEquals(TrendVerdict.ON_TRACK, TrendEngine.assess(0.0, 0.1, 70.0))
    assertEquals(TrendVerdict.ON_TRACK, TrendEngine.assess(0.0, -0.15, 70.0))
    assertEquals(TrendVerdict.WRONG_WAY, TrendEngine.assess(0.0, 0.4, 70.0))
    assertEquals(TrendVerdict.WRONG_WAY, TrendEngine.assess(0.0, -0.4, 70.0))
  }

  @Test
  fun `the whole picture comes from the weigh-ins and the plan`() {
    val trend = TrendEngine.weightTrend(series(28, -0.5, noise = 0.3), plannedWeeklyKg = -0.5, today = today)
    assertEquals(29, trend.points.size)
    assertEquals(-0.5, trend.weeklyChangeKg!!, 0.1)
    assertEquals(TrendVerdict.ON_TRACK, trend.verdict)
    // The smoothed weight lags a falling scale a little, and stays close to it.
    assertEquals(78.0, trend.current!!, 1.0)

    val empty = TrendEngine.weightTrend(emptyList(), -0.5, today)
    assertNull(empty.current)
    assertEquals(TrendVerdict.NOT_ENOUGH_DATA, empty.verdict)
    assertEquals(TrendVerdict.NOT_ENOUGH_DATA, TrendEngine.weightTrend(series(28, -0.5), plannedWeeklyKg = null, today = today).verdict)
  }

  @Test
  fun `advice says what is happening and what to do about it`() {
    assertNull(TrendEngine.advice(TrendVerdict.NOT_ENOUGH_DATA, -0.5, null))
    assertEquals("On track: down 0.5 kg a week.", TrendEngine.advice(TrendVerdict.ON_TRACK, -0.5, -0.5))
    assertEquals("On track: holding steady.", TrendEngine.advice(TrendVerdict.ON_TRACK, 0.0, 0.02))
    assertTrue(TrendEngine.advice(TrendVerdict.TOO_FAST, -0.5, -1.1)!!.startsWith("Losing faster than planned: down 1.1 kg a week against 0.5 kg a week."))
    assertTrue(TrendEngine.advice(TrendVerdict.TOO_SLOW, 0.25, 0.05)!!.startsWith("Slower than planned: up 0.05 kg a week against 0.25 kg a week."))
    assertTrue(TrendEngine.advice(TrendVerdict.WRONG_WAY, -0.5, 0.3)!!.startsWith("Weight is going up, not down: up 0.3 kg a week."))
    assertEquals("Weight is drifting: up 0.4 kg a week, and the plan is holding your weight.", TrendEngine.advice(TrendVerdict.WRONG_WAY, 0.0, 0.4))
  }
}
