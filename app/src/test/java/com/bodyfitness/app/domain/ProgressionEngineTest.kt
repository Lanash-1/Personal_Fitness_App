package com.bodyfitness.app.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressionEngineTest {

  private val bench = Catalogue.named("Barbell Bench Press")
  private val squat = Catalogue.named("Barbell Squat")
  private val lateralRaise = Catalogue.named("Lateral Raise")
  private val pushUp = Catalogue.named("Push-Up")
  private val plank = Catalogue.named("Plank")

  private val threeByEightToTwelve = Prescription(sets = 3, repMin = 8, repMax = 12, holdSeconds = 30)
  private val day = LocalDate.of(2026, 12, 14)

  /** A workout of sets at one weight: `at(60.0, 8, 8, 7)`. */
  private fun at(kg: Double, vararg reps: Int, daysAgo: Long = 0) = PastWorkout(day.minusDays(daysAgo), reps.map { SetResult(reps = it, weightKg = kg) })

  private fun reps(vararg reps: Int) = PastWorkout(day, reps.map { SetResult(reps = it) })

  private fun held(vararg seconds: Int) = PastWorkout(day, seconds.map { SetResult(seconds = it) })

  @Test
  fun `with no history a loaded exercise gets no weight, only guidance`() {
    val suggestion = ProgressionEngine.suggest(bench, threeByEightToTwelve, emptyList())

    assertEquals(Suggestion.Kind.FIRST_TIME, suggestion.kind)
    assertNull(suggestion.weightKg)
    assertEquals(8, suggestion.reps)
    assertNull(suggestion.lastTime)
    assertTrue(suggestion.advice, suggestion.advice.contains("start light"))
  }

  @Test
  fun `below the top of the range the weight stays and the weakest set sets the aim`() {
    val suggestion = ProgressionEngine.suggest(bench, threeByEightToTwelve, listOf(at(60.0, 10, 9, 8)))

    assertEquals(Suggestion.Kind.ADD_REPS, suggestion.kind)
    assertEquals(60.0, suggestion.weightKg!!, 0.0)
    assertEquals(9, suggestion.reps)
    assertEquals("60 kg × 10, 9, 8", suggestion.lastTime)
    assertEquals(day, suggestion.lastDate)
  }

  @Test
  fun `the aim never drops below the bottom of the range`() {
    val suggestion = ProgressionEngine.suggest(bench, threeByEightToTwelve, listOf(at(60.0, 6, 5, 5)))

    assertEquals(Suggestion.Kind.ADD_REPS, suggestion.kind)
    assertEquals(8, suggestion.reps)
  }

  @Test
  fun `every set at the top of the range earns more weight, starting again from the bottom`() {
    val suggestion = ProgressionEngine.suggest(bench, threeByEightToTwelve, listOf(at(60.0, 12, 12, 12)))

    assertEquals(Suggestion.Kind.ADD_WEIGHT, suggestion.kind)
    assertEquals(62.5, suggestion.weightKg!!, 0.0)
    assertEquals(8, suggestion.reps)
    assertTrue(suggestion.advice, suggestion.advice.contains("62.5 kg"))
  }

  @Test
  fun `the jump fits the lift`() {
    val top = listOf(12, 12, 12).toIntArray()
    assertEquals(105.0, ProgressionEngine.suggest(squat, threeByEightToTwelve, listOf(at(100.0, *top))).weightKg!!, 0.0)
    assertEquals(62.5, ProgressionEngine.suggest(bench, threeByEightToTwelve, listOf(at(60.0, *top))).weightKg!!, 0.0)
    // Light dumbbells: two and a half kilos would be a third more.
    assertEquals(9.0, ProgressionEngine.suggest(lateralRaise, threeByEightToTwelve, listOf(at(8.0, *top))).weightKg!!, 0.0)
  }

  @Test
  fun `the top of the range on too few sets is not enough`() {
    val suggestion = ProgressionEngine.suggest(bench, threeByEightToTwelve, listOf(at(60.0, 12, 12)))

    assertEquals(Suggestion.Kind.ADD_REPS, suggestion.kind)
    assertEquals(60.0, suggestion.weightKg!!, 0.0)
    assertTrue(suggestion.advice, suggestion.advice.contains("all 3 sets"))
  }

  @Test
  fun `extra sets beyond the plan do not hold progress back`() {
    val suggestion = ProgressionEngine.suggest(bench, threeByEightToTwelve, listOf(at(60.0, 12, 12, 12, 9)))

    assertEquals(Suggestion.Kind.ADD_WEIGHT, suggestion.kind)
  }

  @Test
  fun `two sessions below the range bring the weight down by about a tenth`() {
    val history = listOf(at(60.0, 6, 5, 5), at(60.0, 7, 6, 5, daysAgo = 3))
    val suggestion = ProgressionEngine.suggest(bench, threeByEightToTwelve, history)

    assertEquals(Suggestion.Kind.REDUCE_WEIGHT, suggestion.kind)
    assertEquals(52.5, suggestion.weightKg!!, 0.0)
  }

  @Test
  fun `one bad session is not a reason to reduce`() {
    val history = listOf(at(60.0, 6, 5, 5), at(60.0, 9, 8, 8, daysAgo = 3))

    assertEquals(Suggestion.Kind.ADD_REPS, ProgressionEngine.suggest(bench, threeByEightToTwelve, history).kind)
  }

  @Test
  fun `three sessions without progress at one weight call for a lighter week`() {
    val history = listOf(at(60.0, 9, 9, 8), at(60.0, 9, 8, 8, daysAgo = 3), at(60.0, 9, 9, 8, daysAgo = 6))
    val suggestion = ProgressionEngine.suggest(bench, threeByEightToTwelve, history)

    assertEquals(Suggestion.Kind.REDUCE_WEIGHT, suggestion.kind)
    assertTrue(suggestion.weightKg!! < 60.0)
    assertTrue(suggestion.advice, suggestion.advice.contains("three sessions"))
  }

  @Test
  fun `steady progress over three sessions is left alone`() {
    val history = listOf(at(60.0, 10, 10, 9), at(60.0, 9, 9, 8, daysAgo = 3), at(60.0, 8, 8, 8, daysAgo = 6))

    assertEquals(Suggestion.Kind.ADD_REPS, ProgressionEngine.suggest(bench, threeByEightToTwelve, history).kind)
  }

  @Test
  fun `a stall is only counted at the current weight`() {
    val history = listOf(at(62.5, 8, 8, 8), at(60.0, 12, 12, 12, daysAgo = 3), at(60.0, 12, 12, 11, daysAgo = 6))

    assertEquals(Suggestion.Kind.ADD_REPS, ProgressionEngine.suggest(bench, threeByEightToTwelve, history).kind)
  }

  @Test
  fun `the working weight is the one most sets were done with`() {
    val warmUpThenWork =
      PastWorkout(day, listOf(SetResult(reps = 10, weightKg = 40.0), SetResult(reps = 9, weightKg = 60.0), SetResult(reps = 8, weightKg = 60.0), SetResult(reps = 8, weightKg = 60.0)))
    val suggestion = ProgressionEngine.suggest(bench, threeByEightToTwelve, listOf(warmUpThenWork))

    assertEquals(60.0, suggestion.weightKg!!, 0.0)
    assertEquals(9, suggestion.reps)
    assertEquals("40 kg × 10, 60 kg × 9, 60 kg × 8, 60 kg × 8", suggestion.lastTime)
  }

  @Test
  fun `the reduced weight is always lighter and never negative`() {
    for (kg in listOf(1.0, 2.5, 5.0, 9.0, 10.0, 12.5, 20.0, 100.0)) {
      val history = listOf(at(kg, 3, 3, 3), at(kg, 3, 3, 3, daysAgo = 3))
      val suggestion = ProgressionEngine.suggest(bench, threeByEightToTwelve, history)
      assertEquals("$kg", Suggestion.Kind.REDUCE_WEIGHT, suggestion.kind)
      assertTrue("$kg -> ${suggestion.weightKg}", suggestion.weightKg!! < kg && suggestion.weightKg >= 0.0)
    }
  }

  @Test
  fun `bodyweight exercises progress by repetitions`() {
    val suggestion = ProgressionEngine.suggest(pushUp, threeByEightToTwelve, listOf(reps(12, 10, 9)))

    assertEquals(Suggestion.Kind.ADD_REPS, suggestion.kind)
    assertNull(suggestion.weightKg)
    assertEquals(10, suggestion.reps)
    assertEquals("12, 10, 9 reps", suggestion.lastTime)
  }

  @Test
  fun `bodyweight exercises at the top of the range should get harder, not longer`() {
    val suggestion = ProgressionEngine.suggest(pushUp, threeByEightToTwelve, listOf(reps(15, 13, 12)))

    assertEquals(Suggestion.Kind.MAKE_HARDER, suggestion.kind)
    assertEquals(12, suggestion.reps)
  }

  @Test
  fun `a loaded exercise logged without a weight is treated by its repetitions`() {
    val suggestion = ProgressionEngine.suggest(bench, threeByEightToTwelve, listOf(reps(10, 9, 8)))

    assertEquals(Suggestion.Kind.ADD_REPS, suggestion.kind)
    assertNull(suggestion.weightKg)
    assertEquals(9, suggestion.reps)
  }

  @Test
  fun `holds start at the planned time`() {
    val suggestion = ProgressionEngine.suggest(plank, threeByEightToTwelve, emptyList())

    assertEquals(Suggestion.Kind.FIRST_TIME, suggestion.kind)
    assertEquals(30, suggestion.seconds)
    assertNull(suggestion.reps)
  }

  @Test
  fun `holds get longer once every set reaches the target`() {
    assertEquals(30, ProgressionEngine.suggest(plank, threeByEightToTwelve, listOf(held(30, 30, 25))).seconds)

    val longer = ProgressionEngine.suggest(plank, threeByEightToTwelve, listOf(held(30, 30, 30)))
    assertEquals(Suggestion.Kind.HOLD_LONGER, longer.kind)
    assertEquals(40, longer.seconds)
    assertEquals("30, 30, 30 s", longer.lastTime)

    assertEquals(55, ProgressionEngine.suggest(plank, threeByEightToTwelve, listOf(held(60, 50, 47))).seconds)
  }

  @Test
  fun `holds stop growing at two minutes`() {
    assertEquals(120, ProgressionEngine.suggest(plank, threeByEightToTwelve, listOf(held(115, 115, 115))).seconds)

    val enough = ProgressionEngine.suggest(plank, threeByEightToTwelve, listOf(held(120, 120, 130)))
    assertEquals(Suggestion.Kind.MAKE_HARDER, enough.kind)
    assertEquals(120, enough.seconds)
  }

  @Test
  fun `workouts with nothing logged are skipped`() {
    val suggestion = ProgressionEngine.suggest(bench, threeByEightToTwelve, listOf(PastWorkout(day, emptyList()), at(60.0, 9, 8, 8, daysAgo = 3)))

    assertEquals(60.0, suggestion.weightKg!!, 0.0)
    assertEquals(day.minusDays(3), suggestion.lastDate)
  }

  @Test
  fun `weights are written without needless decimals`() {
    assertEquals("60", ProgressionEngine.kg(60.0))
    assertEquals("62.5", ProgressionEngine.kg(62.5))
    assertEquals("7.25", ProgressionEngine.kg(7.25))
    assertEquals("0", ProgressionEngine.kg(0.0))
  }
}
