package com.bodyfitness.app.data.seed

import com.bodyfitness.app.domain.Diet
import com.bodyfitness.app.domain.Food
import com.bodyfitness.app.domain.FoodBasis
import com.bodyfitness.app.domain.FoodCategory
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Portion
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonPrimitive

/** Supplies the text of the bundled food list; a seam so tests need no Android assets. */
fun interface FoodSeedSource {
  fun read(): String
}

/**
 * The food list shipped with the app (`assets/seed/foods.json`), produced by
 * `tools/build_food_seed.py`. [version] goes up whenever that file changes, which is what tells
 * an installed app to load it again.
 */
class FoodSeed(val version: Int, val source: String, val foods: List<Food>) {
  @Serializable private class File(val version: Int, val source: String = "", val foods: List<Row>)

  @Serializable
  private class Row(
    val id: String,
    val name: String,
    val aka: String = "",
    val cat: FoodCategory,
    val kcal: Double,
    val p: Double,
    val c: Double,
    val f: Double,
    val fib: Double = 0.0,
    /** Pairs of [name, grams]. */
    val portions: List<JsonArray>,
    val diet: Diet = Diet.VEGAN,
    val basis: FoodBasis = FoodBasis.RECIPE,
    val rank: Int? = null,
  )

  companion object {
    const val ASSET_PATH = "seed/foods.json"

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): FoodSeed {
      val file = json.decodeFromString<File>(text)
      return FoodSeed(
        file.version,
        file.source,
        file.foods.map {
          Food(
            id = it.id,
            name = it.name,
            aliases = it.aka,
            category = it.cat,
            per100g = Nutrients(it.kcal, it.p, it.c, it.f, it.fib),
            portions = it.portions.map { pair -> Portion(pair[0].jsonPrimitive.content, pair[1].jsonPrimitive.content.toDouble()) },
            diet = it.diet,
            basis = it.basis,
            rank = it.rank,
          )
        },
      )
    }
  }
}
