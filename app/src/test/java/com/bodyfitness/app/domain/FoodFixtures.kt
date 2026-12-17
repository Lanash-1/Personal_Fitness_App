package com.bodyfitness.app.domain

import com.bodyfitness.app.data.seed.FoodSeed
import java.io.File

/** The real food list shipped with the app, so tests exercise the data users will get. */
object Pantry {
  /** Unit tests run with the module directory as the working directory. */
  val seedFile = File("src/main/assets/seed/foods.json")
  val seed: FoodSeed by lazy { FoodSeed.parse(seedFile.readText()) }
  val index: FoodIndex by lazy { FoodIndex(seed.foods) }

  fun named(name: String): Food = seed.foods.single { it.name == name }
}
