package com.bodyfitness.app.domain

import com.bodyfitness.app.data.FoodRepository
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks on the bundled food list itself: a bad row here is a wrong number in someone's diary. */
class FoodSeedTest {
  private val foods = Pantry.seed.foods

  @Test
  fun `the app expects the version the build script writes`() {
    val script = File("../tools/build_food_seed.py").readText()
    val scriptVersion = Regex("^SEED_VERSION = (\\d+)$", RegexOption.MULTILINE).find(script)!!.groupValues[1].toInt()
    assertEquals(scriptVersion, Pantry.seed.version)
    assertEquals(FoodRepository.CURRENT_SEED_VERSION, Pantry.seed.version)
  }

  @Test
  fun `the list is a useful size and says where its numbers come from`() {
    assertTrue("only ${foods.size} foods", foods.size >= 250)
    assertTrue(Pantry.seed.source.contains("FoodData Central"))
  }

  @Test
  fun `ids and names are unique`() {
    assertEquals(foods.size, foods.map { it.id }.toSet().size)
    assertEquals(foods.size, foods.map { it.name.lowercase() }.toSet().size)
  }

  @Test
  fun `every food has sensible portions and energy`() {
    for (food in foods) {
      assertTrue("${food.name} has no portions", food.portions.isNotEmpty())
      assertTrue("${food.name} has a portion without weight", food.portions.all { it.grams > 0 && it.name.isNotBlank() })
      assertEquals("${food.name} repeats a portion name", food.portions.size, food.portions.map { it.name }.toSet().size)
      assertTrue("${food.name}: ${food.per100g.kcal} kcal per 100 g", food.per100g.kcal > 0 && food.per100g.kcal <= FoodLimits.MAX_KCAL_PER_100G)
      val one = food.nutrients(1.0, food.defaultPortion).kcal
      assertTrue("one ${food.defaultPortion.name} of ${food.name} is $one kcal", one in 1.0..1300.0)
    }
  }

  @Test
  fun `energy agrees with the macronutrients`() {
    val alcohol = setOf("Beer", "Wine", "Whisky, rum, vodka or brandy")
    for (food in foods.filter { it.name !in alcohol && it.per100g.kcal > 15 }) {
      val n = food.per100g
      val fromMacros = 4 * n.proteinG + 4 * n.carbsG + 9 * n.fatG
      assertTrue("${food.name}: ${n.kcal} kcal but macros give $fromMacros", abs(fromMacros - n.kcal) <= maxOf(12.0, n.kcal * 0.2))
    }
  }

  @Test
  fun `everyday foods land where people expect them`() {
    fun kcal(name: String) = Pantry.named(name).let { it.nutrients(1.0, it.defaultPortion).kcal }
    // Wide bands around figures any Indian calorie chart gives; they catch a slipped decimal or
    // a recipe that forgot its water, not a 10% disagreement.
    assertTrue(kcal("Idli") in 40.0..75.0)
    assertTrue(kcal("Plain dosa") in 110.0..190.0)
    assertTrue(kcal("Chapati") in 80.0..130.0)
    assertTrue(kcal("Medu vada") in 100.0..170.0)
    assertTrue(kcal("Cooked rice") in 170.0..240.0)
    assertTrue(kcal("Sambar") in 60.0..130.0)
    assertTrue(kcal("Boiled egg") in 65.0..90.0)
    assertTrue(kcal("Chicken biryani") in 550.0..900.0)
    assertTrue(kcal("Parotta") in 230.0..360.0)
    assertTrue(kcal("Coffee with milk and sugar") in 70.0..130.0)
    assertTrue(kcal("Banana") in 70.0..110.0)
  }

  @Test
  fun `food is tagged with the diets that can eat it`() {
    assertEquals(Diet.VEGAN, Pantry.named("Idli").diet)
    assertEquals(Diet.VEGETARIAN, Pantry.named("Curd rice").diet)
    assertEquals(Diet.EGGETARIAN, Pantry.named("Omelette").diet)
    assertEquals(Diet.NON_VEGETARIAN, Pantry.named("Chicken biryani").diet)
    // A dish made from other dishes inherits what is in them.
    assertEquals(Diet.NON_VEGETARIAN, Pantry.named("Fish meals").diet)
    assertEquals(Diet.EGGETARIAN, Pantry.named("Kothu parotta").diet)
    assertTrue(Diet.VEGETARIAN.allows(Pantry.named("Paneer butter masala").diet))
    assertTrue(!Diet.VEGAN.allows(Pantry.named("Paneer butter masala").diet))
    assertTrue(!Diet.VEGETARIAN.allows(Pantry.named("Egg curry").diet))
    assertTrue(Diet.EGGETARIAN.allows(Pantry.named("Egg curry").diet))
  }

  @Test
  fun `restaurant food is marked as an estimate`() {
    assertEquals(FoodBasis.ESTIMATE, Pantry.named("Chicken biryani").basis)
    assertEquals(FoodBasis.ESTIMATE, Pantry.named("Parotta").basis)
    assertEquals(FoodBasis.RECIPE, Pantry.named("Sambar").basis)
    assertEquals(FoodBasis.MEASURED, Pantry.named("Banana").basis)
  }
}
