package com.bodyfitness.app.domain

import com.bodyfitness.app.data.ExerciseRepository
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseSeedTest {

  private val exercises = Catalogue.seed.exercises

  @Test
  fun `the bundled list parses and is the size expected`() {
    assertTrue("only ${exercises.size} exercises", exercises.size > 850)
  }

  @Test
  fun `the app, the file and the script agree on the seed version`() {
    val script = File("../tools/build_exercise_seed.py").readText()
    val scriptVersion = Regex("^SEED_VERSION = (\\d+)$", RegexOption.MULTILINE).find(script)!!.groupValues[1].toInt()

    assertEquals(scriptVersion, Catalogue.seed.version)
    assertEquals(ExerciseRepository.CURRENT_SEED_VERSION, Catalogue.seed.version)
  }

  @Test
  fun `ids and names are unique`() {
    assertEquals(exercises.size, exercises.map { it.id }.toSet().size)
    assertEquals(exercises.size, exercises.map { it.name.lowercase() }.toSet().size)
  }

  @Test
  fun `every exercise has a name, muscles and instructions`() {
    for (exercise in exercises) {
      assertTrue(exercise.id, exercise.name.isNotBlank())
      assertTrue(exercise.id, exercise.muscles.isNotEmpty())
      assertTrue(exercise.id, exercise.instructions.isNotEmpty())
    }
  }

  @Test
  fun `every movement has shortlisted exercises, and each of those is a strength exercise with a pattern`() {
    val staples = exercises.filter { it.rank != null }
    for (staple in staples) {
      assertTrue(staple.id, staple.pattern != null)
      assertEquals(staple.id, ExerciseKind.STRENGTH, staple.kind)
    }
    for (pattern in MovementPattern.entries) {
      assertTrue("no staple for $pattern", staples.any { it.pattern == pattern })
    }
  }

  @Test
  fun `the main movements can all be done by a beginner with no equipment`() {
    val needed = MovementPattern.entries.filter { it.compound } + MovementPattern.CORE
    for (pattern in needed) {
      val choice = PlanGenerator.pick(Catalogue.index.staples, pattern, gear = emptySet(), level = Experience.BEGINNER)
      assertTrue("nothing for $pattern", choice != null)
    }
  }
}
