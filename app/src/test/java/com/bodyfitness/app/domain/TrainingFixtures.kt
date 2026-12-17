package com.bodyfitness.app.domain

import com.bodyfitness.app.data.seed.ExerciseSeed
import java.io.File

/** The real exercise list shipped with the app, so tests exercise the data users will get. */
object Catalogue {
  /** Unit tests run with the module directory as the working directory. */
  val seedFile = File("src/main/assets/seed/exercises.json")

  val seed: ExerciseSeed by lazy { ExerciseSeed.parse(seedFile.readText()) }
  val index: ExerciseIndex by lazy { ExerciseIndex(seed.exercises) }

  fun named(name: String): Exercise = seed.exercises.single { it.name == name }
}
