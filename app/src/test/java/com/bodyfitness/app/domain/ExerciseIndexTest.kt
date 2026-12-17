package com.bodyfitness.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseIndexTest {

  private val index = Catalogue.index

  private fun top(query: String): String? = index.search(query).firstOrNull()?.name

  @Test
  fun `the plain name of a lift finds that lift first`() {
    val expected =
      mapOf(
        "squat" to "Barbell Squat",
        "squats" to "Barbell Squat",
        "bench press" to "Barbell Bench Press",
        "bench" to "Barbell Bench Press",
        "deadlift" to "Deadlift",
        "deadlifts" to "Deadlift",
        "overhead press" to "Overhead Press",
        "lat pulldown" to "Lat Pulldown",
        "plank" to "Plank",
        "leg press" to "Leg Press",
        "lateral raise" to "Lateral Raise",
        "curl" to "Dumbbell Curl",
        "row" to "Barbell Row",
        "hammer curls" to "Hammer Curl",
      )
    for ((query, name) in expected) assertEquals(query, name, top(query))
  }

  @Test
  fun `spelling and spacing variations of the same exercise agree`() {
    for (query in listOf("pushups", "push ups", "Push-Up", "push up", "press ups", "pushup")) assertEquals(query, "Push-Up", top(query))
    for (query in listOf("pull ups", "pullups", "pull-up")) assertEquals(query, "Pull-Up", top(query))
    for (query in listOf("chin ups", "chinups")) assertEquals(query, "Chin-Up", top(query))
  }

  @Test
  fun `gym shorthand is understood`() {
    assertEquals("Romanian Deadlift", top("rdl"))
    assertEquals("Overhead Press", top("ohp"))
    assertEquals("Dumbbell Curl", top("db curl"))
    assertEquals("Dumbbell Bench Press", top("db bench"))
    assertEquals("Kettlebell Swing", top("kb swing"))
  }

  @Test
  fun `equipment in the query narrows the choice`() {
    assertEquals("Dumbbell Squat", top("dumbbell squat"))
    assertEquals("Dumbbell Shoulder Press", top("dumbbell shoulder press"))
    assertEquals("Bodyweight Squat", top("bodyweight squat"))
    assertTrue(top("dumbbell row")!!.contains("Dumbbell Row"))
    assertTrue(index.search("band").take(5).all { Gear.BANDS in it.gear })
  }

  @Test
  fun `every word has to match`() {
    assertTrue(index.search("xyzzy").isEmpty())
    assertTrue(index.search("barbell plank").none { it.name == "Plank" })
  }

  @Test
  fun `the start of a word is enough while typing`() {
    assertTrue(index.search("dumb ben pre").any { it.name == "Dumbbell Bench Press" })
    assertEquals("Barbell Squat", top("squ"))
  }

  @Test
  fun `filler words are ignored`() {
    assertEquals("Barbell Squat", top("the squat"))
    assertEquals("Push-Up", top("some push ups"))
  }

  @Test
  fun `an empty query lists the shortlisted exercises first, best first`() {
    val squats = index.search("", filter = { it.pattern == MovementPattern.SQUAT })
    assertEquals("Barbell Squat", squats.first().name)
    assertTrue(squats.takeWhile { it.rank != null }.size >= 5)

    val everything = index.search("", limit = 2000)
    assertEquals(index.exercises.size, everything.size)
    assertTrue(everything.first().rank != null)
  }

  @Test
  fun `a filter is applied before the limit`() {
    val home = index.search("squat", limit = 3, filter = { it.gear.isEmpty() })
    assertEquals(3, home.size)
    assertTrue(home.all { it.gear.isEmpty() })
    assertEquals("Bodyweight Squat", home.first().name)
  }

  @Test
  fun `a boost puts the user's own exercise ahead of the usual favourite`() {
    val goblet = Catalogue.named("Goblet Squat")
    assertEquals("Goblet Squat", index.search("squat", boost = { if (it.id == goblet.id) 60.0 else 0.0 }).first().name)
  }

  @Test
  fun `a query can be recognised as an exercise's own name`() {
    val deadlift = Catalogue.named("Deadlift")
    assertTrue(ExerciseIndex.isNamed(deadlift, "deadlifts"))
    assertTrue(ExerciseIndex.isNamed(deadlift, "the Deadlift"))
    assertTrue(ExerciseIndex.isNamed(Catalogue.named("Push-Up"), "push ups"))
    assertTrue(!ExerciseIndex.isNamed(Catalogue.named("Barbell Squat"), "squat"))
    assertTrue(!ExerciseIndex.isNamed(deadlift, "romanian deadlift"))
  }

  @Test
  fun `words are split and plurals folded`() {
    assertEquals(listOf("push", "up"), ExerciseIndex.tokens("Push-Ups"))
    assertEquals(listOf("press"), ExerciseIndex.tokens("presses"))
    assertEquals(listOf("press"), ExerciseIndex.tokens("Press"))
    assertEquals(listOf("crunch"), ExerciseIndex.tokens("crunches"))
    assertEquals(listOf("tricep", "extension"), ExerciseIndex.tokens("Triceps  Extensions"))
  }
}
