package com.bodyfitness.app.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActivityEngineTest {
  private val today = LocalDate.of(2026, 12, 15)

  private fun day(ago: Long, steps: Long? = null, sleep: Int? = null, heart: Int? = null, exercise: Int? = null) =
    DayActivity(today.minusDays(ago), steps = steps, sleepMinutes = sleep, restingHeartRate = heart, exerciseMinutes = exercise)

  @Test
  fun `today's steps are shown and left out of the average`() {
    val summary = ActivityEngine.summarise(listOf(day(3, steps = 8000), day(2, steps = 10000), day(1, steps = 6000), day(0, steps = 1200)), today)

    assertEquals(1200L, summary.stepsToday)
    // A morning's 1,200 steps would drag a real 8,000 down to 6,300.
    assertEquals(8000, summary.stepsDaily)
    assertEquals(3, summary.daysWithSteps)
  }

  @Test
  fun `a day without a value is not a day of zero`() {
    val summary =
      ActivityEngine.summarise(
        listOf(day(4, steps = 9000, sleep = 420), day(3, sleep = 480), day(2, steps = 7000), day(1, heart = 61, exercise = 45), day(0, sleep = 390, heart = 58, exercise = 30)),
        today,
      )

    assertEquals(8000, summary.stepsDaily)
    assertNull("nothing counted yet today", summary.stepsToday)
    assertEquals(390, summary.sleepLastNightMinutes)
    assertEquals(430, summary.sleepNightlyMinutes)
    assertEquals("the latest reading, not an average", 58, summary.restingHeartRate)
    assertEquals(75, summary.exerciseMinutesThisWeek)
  }

  @Test
  fun `only the last week counts`() {
    val summary = ActivityEngine.summarise(listOf(day(20, steps = 20000, sleep = 600, heart = 50, exercise = 300), day(8, steps = 20000), day(7, steps = 4000)), today)

    assertEquals(4000, summary.stepsDaily)
    assertEquals(1, summary.daysWithSteps)
    assertNull(summary.sleepNightlyMinutes)
    assertNull(summary.restingHeartRate)
    assertNull(summary.exerciseMinutesThisWeek)
  }

  @Test
  fun `nothing recorded gives nothing to say`() {
    val summary = ActivityEngine.summarise(emptyList(), today)

    assertNull(summary.stepsToday)
    assertNull(summary.stepsDaily)
    assertNull(summary.sleepLastNightMinutes)
    assertEquals(0, summary.daysWithSteps)
    assertNull(ActivityEngine.levelFromSteps(summary))
    // A night recorded as zero minutes is a watch left on the table, not a night without sleep.
    assertNull(ActivityEngine.summarise(listOf(day(0, sleep = 0)), today).sleepLastNightMinutes)
  }

  @Test
  fun `steps point to an activity level only once they are a habit`() {
    fun level(steps: Long, days: Int) = ActivityEngine.levelFromSteps(ActivityEngine.summarise((1..days).map { day(it.toLong(), steps = steps) }, today))

    assertNull("four days could be a holiday", level(12000, 4))
    assertEquals(ActivityLevel.SEDENTARY, level(3000, 5))
    assertEquals(ActivityLevel.SEDENTARY, level(4999, 7))
    assertEquals(ActivityLevel.LIGHT, level(5000, 7))
    assertEquals(ActivityLevel.LIGHT, level(7499, 7))
    assertEquals(ActivityLevel.MODERATE, level(7500, 7))
    assertEquals(ActivityLevel.MODERATE, level(9999, 7))
    assertEquals(ActivityLevel.ACTIVE, level(10000, 7))
    assertEquals(ActivityLevel.ACTIVE, level(18000, 7))
  }
}
