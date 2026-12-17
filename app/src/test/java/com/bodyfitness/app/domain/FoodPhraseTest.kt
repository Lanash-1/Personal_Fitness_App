package com.bodyfitness.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodPhraseTest {
  private val matcher = FoodMatcher(Pantry.index)

  /** "2 Idli piece 80" per item: quantity, food, portion name, grams. */
  private fun read(text: String): List<String> =
    matcher.match(text).items.map { "${formatAmount(it.quantity)} ${it.food.name} ${it.portion.name} ${formatAmount(it.grams)}" }

  @Test
  fun `amounts in front of the food`() {
    assertEquals(FoodMention(2.0, null, "idli"), FoodPhrase.mention("2 idli"))
    assertEquals(FoodMention(1.5, "cup", "rice"), FoodPhrase.mention("1.5 cups of rice"))
    assertEquals(FoodMention(200.0, "g", "chicken curry"), FoodPhrase.mention("200g chicken curry"))
    assertEquals(FoodMention(200.0, "g", "rice"), FoodPhrase.mention("200 grams of rice"))
    assertEquals(FoodMention(1.0, "glass", "milk"), FoodPhrase.mention("a glass of milk"))
    assertEquals(FoodMention(0.5, "plate", "biryani"), FoodPhrase.mention("half plate biryani"))
    assertEquals(FoodMention(0.5, "cup", "curd"), FoodPhrase.mention("half a cup of curd"))
    assertEquals(FoodMention(0.5, null, "chapati"), FoodPhrase.mention("1/2 chapati"))
    assertEquals(FoodMention(2.0, null, "eggs"), FoodPhrase.mention("a couple of eggs"))
    assertEquals(FoodMention(3.0, null, "dosa"), FoodPhrase.mention("three dosa"))
    assertEquals(FoodMention(2.0, null, "idli"), FoodPhrase.mention("2x idli"))
    assertEquals(FoodMention(1.0, "large", "banana"), FoodPhrase.mention("1 large banana"))
    assertEquals(FoodMention(null, null, "sambar"), FoodPhrase.mention("sambar"))
    // "a" alone is not an amount of nothing.
    assertEquals(FoodMention(null, null, "a"), FoodPhrase.mention("a"))
  }

  @Test
  fun `amounts after the food`() {
    assertEquals(FoodMention(2.0, null, "idli"), FoodPhrase.amountLast(FoodPhrase.mention("idli 2")))
    assertEquals(FoodMention(200.0, "g", "rice"), FoodPhrase.amountLast(FoodPhrase.mention("rice 200g")))
    assertEquals(FoodMention(200.0, "g", "rice"), FoodPhrase.amountLast(FoodPhrase.mention("rice 200 g")))
    assertEquals(FoodMention(3.0, null, "idli"), FoodPhrase.amountLast(FoodPhrase.mention("idli x3")))
    assertNull(FoodPhrase.amountLast(FoodPhrase.mention("2 idli")))
    assertNull(FoodPhrase.amountLast(FoodPhrase.mention("sambar")))
  }

  @Test
  fun `a sentence is cut into its foods`() {
    assertEquals(listOf("2 idli", "a vada", "sambar"), FoodPhrase.parts("I had 2 idli, a vada, and sambar for breakfast."))
    assertEquals(listOf("3 chapati and dal"), FoodPhrase.parts("Just ate 3 chapati and dal"))
    assertEquals(listOf("1.5 cups rice"), FoodPhrase.parts("1.5 cups rice"))
    assertEquals(listOf("idli", "sambar"), FoodPhrase.split("idli with sambar"))
  }

  @Test
  fun `a plain report of eating is told from a question or a plan`() {
    for (plain in listOf("I had 2 idli and a coffee for breakfast", "had 3 chapati", "Just ate a banana", "I've had 2 dosa", "we ate biryani", "Yesterday I had 2 dosa", "log 2 idli", "Please add 1 cup rice", "drank a glass of milk")) {
      assertTrue(plain, FoodPhrase.statesEating(plain))
    }
    for (other in listOf(
      "Should I have 2 idli?", "I had 2 idli, is that enough?", "Can I eat biryani today", "I didn't have breakfast", "I have not had lunch", "I will have 2 dosa", "I want to eat pizza",
      "What if I had a banana", "I had idli or dosa, not sure", "I usually have 2 idli", "2 idli is how many calories", "idli", "I had no sugar today", "had 2 dosa 3 days ago", "I'm planning to have rice",
    )) {
      assertFalse(other, FoodPhrase.statesEating(other))
    }
  }

  @Test
  fun `the day a sentence names does not get in the way of its foods`() {
    assertEquals(listOf("2 Plain dosa piece 120"), read("2 dosa yesterday"))
    assertEquals(listOf("2 Plain dosa piece 120"), read("Yesterday I had 2 dosa"))
    assertTrue(FoodPhrase.saysYesterday("2 dosa yesterday"))
    assertFalse(FoodPhrase.saysYesterday("2 dosa"))
  }

  @Test
  fun `the meal is heard when it is said`() {
    assertEquals(MealType.BREAKFAST, FoodPhrase.mealIn("2 idli for breakfast"))
    assertEquals(MealType.LUNCH, FoodPhrase.mealIn("Had meals at lunch"))
    assertEquals(MealType.DINNER, FoodPhrase.mealIn("chapati tonight"))
    assertEquals(MealType.SNACK, FoodPhrase.mealIn("tea and biscuits in the evening"))
    assertNull(FoodPhrase.mealIn("2 idli"))
  }

  @Test
  fun `what people say becomes foods and amounts`() {
    assertEquals(listOf("2 Idli piece 80", "1 Sambar cup 150"), read("2 idli and sambar"))
    assertEquals(listOf("3 Idli piece 120", "1 Medu vada piece 45", "1 Coffee with milk and sugar cup 150"), read("I had 3 idlis, a vada and a cup of coffee for breakfast"))
    assertEquals(listOf("1 Chicken biryani plate 400"), read("a plate of chicken biryani"))
    assertEquals(listOf("0.5 Chicken biryani plate 200"), read("half plate biryani"))
    assertEquals(listOf("200 Cooked rice g 200", "1 Dal (plain paruppu) cup 150"), read("200 g rice with dal"))
    assertEquals(listOf("2 Chapati piece 80", "1 Chicken curry cup 150"), read("2 chapati, chicken curry"))
    assertEquals(listOf("1 Milk glass 200"), read("a glass of milk"))
    assertEquals(listOf("2 White bread slice 50"), read("2 slices of bread"))
    assertEquals(listOf("1 Banana large 130"), read("1 large banana"))
    assertEquals(listOf("2 Boiled egg piece 100"), read("two eggs"))
  }

  @Test
  fun `names with numbers and number words in them stay names`() {
    assertEquals(listOf("1 Chicken 65 plate 200"), read("chicken 65"))
    assertEquals(listOf("2 Chicken 65 plate 400"), read("2 chicken 65"))
    assertEquals(listOf("1 Half boil piece 50"), read("half boil"))
    assertEquals(listOf("2 Half boil piece 100"), read("2 half boil"))
    assertEquals(listOf("2 Omelette piece 116"), read("double omelette"))
  }

  @Test
  fun `the amount may come last`() {
    assertEquals(listOf("2 Idli piece 80"), read("idli 2"))
    assertEquals(listOf("150 Cooked rice g 150"), read("rice 150g"))
  }

  @Test
  fun `a measure the food does not list falls back sensibly`() {
    // Ghee lists teaspoons and tablespoons; rice has no "piece".
    assertEquals(listOf("1 Ghee tbsp 13"), read("a tablespoon of ghee"))
    assertEquals(listOf("2 Cooked rice cup 320"), read("2 pieces rice"))
    // A bowl of sambar is listed; a glass of it is not, so the usual glass is assumed.
    assertEquals(listOf("1 Sambar bowl 250"), read("1 bowl sambar"))
    assertEquals(listOf("1 Sambar glass 250"), read("1 glass sambar"))
    assertEquals(listOf("1.5 Milk l 1500"), read("1.5 litres of milk"))
  }

  @Test
  fun `one dish with and in its name is not split`() {
    // "bread and butter" is not a food, so it is two; "coffee with milk and sugar" is one.
    assertEquals(listOf("1 White bread slice 25", "1 Butter tsp 5"), read("bread and butter"))
    assertEquals(listOf("1 Coffee with milk and sugar cup 150"), read("coffee with milk and sugar"))
  }

  @Test
  fun `a dish is not made out of two foods joined by and`() {
    // "Vada sambar" is a dish; a vada and some sambar are a vada and some sambar.
    assertEquals(listOf("1 Sambar vada plate 240"), read("vada sambar"))
    assertEquals(listOf("1 Medu vada piece 45", "1 Sambar cup 150"), read("a vada and sambar"))
    assertEquals(listOf("3 Idli piece 120", "1 Medu vada piece 45", "1 Sambar cup 150"), read("3 idli, a vada and sambar"))
  }

  @Test
  fun `foods run together are cut at their amounts`() {
    assertEquals(listOf("2 Idli piece 80", "1 Medu vada piece 45"), read("2 idli 1 vada"))
    assertEquals(listOf("2 Idli piece 80", "1 Medu vada piece 45", "1 Coffee with milk and sugar cup 150"), read("2 idli 1 vada 1 coffee"))
    assertEquals(listOf("3 Chapati piece 120", "1 Dal (plain paruppu) cup 150"), read("3 chapati 1 cup dal"))
    assertEquals(listOf("2 Idli piece 80", "1 Medu vada piece 45"), read("two idli one vada"))
    assertEquals(listOf("2 Idli piece 80", "1 Medu vada piece 45"), read("idli 2 vada 1"))
    assertEquals(listOf("200 Cooked rice g 200", "1 Dal (plain paruppu) cup 150"), read("rice 200 g dal 1 cup"))
    // A number inside a name is not an amount.
    assertEquals(listOf("2 Parotta piece 160", "1 Chicken 65 plate 200"), read("2 parotta 1 chicken 65"))
    assertEquals(listOf("1 Chicken 65 plate 200", "2 Parotta piece 160"), read("chicken 65 2 parotta"))

    assertEquals(listOf(listOf("2 idli", "1 vada")), FoodPhrase.cuts("2 idli 1 vada"))
    assertEquals(listOf("2 idli", "1 vada", "1 coffee"), FoodPhrase.cuts("2 idli 1 vada 1 coffee").last())
    assertEquals(listOf(listOf("idli 2", "vada 1")), FoodPhrase.cuts("idli 2 vada 1"))
    assertTrue(FoodPhrase.cuts("2 idli").isEmpty())
    assertTrue(FoodPhrase.cuts("masala dosa").isEmpty())
  }

  @Test
  fun `a run with something unknown in it still places the rest`() {
    val match = matcher.match("2 idli 1 unobtainium 1 coffee")
    assertEquals(listOf("Idli", "Coffee with milk and sugar"), match.items.map { it.food.name })
    assertEquals(listOf("unobtainium"), match.unknown)
  }

  @Test
  fun `a main dish and its sides can be said in one breath`() {
    assertEquals(listOf("2 Idli piece 80", "1 Sambar cup 150"), read("2 idli sambar"))
    assertEquals(listOf("1 Idli piece 40", "1 Sambar cup 150", "1 Coconut chutney serving 30"), read("idli sambar chutney"))
    assertEquals(listOf("3 Chapati piece 120", "1 Vegetable kurma cup 150"), read("3 chapati kurma"))
    assertEquals(listOf("1 Cooked rice cup 160", "1 Rasam cup 150"), read("rice rasam"))
    // Dishes with their own names stay whole.
    assertEquals(listOf("1 Curd rice cup 200"), read("curd rice"))
    assertEquals(listOf("1 Sambar idli plate 280"), read("sambar idli"))
    assertEquals(listOf("1 Idli vada plate 320"), read("idli vada"))
  }

  @Test
  fun `a dish the list lacks is not built from its words`() {
    // Paneer and a dosa are not a paneer dosa; oats and an idli are not an oats idli.
    for (dish in listOf("paneer dosa", "oats idli", "bread upma")) {
      val match = matcher.match(dish)
      assertTrue("$dish gave ${match.items.map { it.food.name }}", match.items.size <= 1)
      assertTrue(dish, match.items.none { it.food.name in setOf("Paneer", "Idli", "White bread", "Plain dosa", "Rava upma") })
    }
  }

  @Test
  fun `the user's diet settles general words but not what they name`() {
    val vegetarian = FoodMatcher(Pantry.index, FoodTaste(diet = Diet.VEGETARIAN))
    assertEquals(listOf("Vegetable biryani"), vegetarian.match("1 plate biryani").items.map { it.food.name })
    assertEquals(listOf("Chicken biryani"), vegetarian.match("1 plate chicken biryani").items.map { it.food.name })
    assertEquals(listOf("Boiled egg"), vegetarian.match("2 eggs").items.map { it.food.name })
  }

  @Test
  fun `what cannot be placed is reported rather than guessed`() {
    val match = matcher.match("2 idli, unobtainium stew and curry")
    assertEquals(listOf("Idli"), match.items.map { it.food.name })
    assertEquals(listOf("unobtainium stew"), match.unknown)
    assertEquals(setOf("curry"), match.unclear.keys)
    assertTrue(match.unclear.getValue("curry").size > 1)
  }

  @Test
  fun `amounts are written the way people read them`() {
    assertEquals("2 pieces (80 g)", describeAmount(2.0, Portion("piece", 40.0)))
    assertEquals("1 cup (150 g)", describeAmount(1.0, Portion("cup", 150.0)))
    assertEquals("1.5 glasses (300 g)", describeAmount(1.5, Portion("glass", 200.0)))
    assertEquals("0.5 plate (200 g)", describeAmount(0.5, Portion("plate", 400.0)))
    assertEquals("2 tbsp (26 g)", describeAmount(2.0, Portion("tbsp", 13.0)))
    assertEquals("2 small bars (26 g)", describeAmount(2.0, Portion("small bar", 13.0)))
    assertEquals("200 g", describeAmount(200.0, Portion.GRAM))
    assertEquals("1.5 l", describeAmount(1.5, Portion("l", 1000.0)))
    // A serving of unknown weight is counted, and no weight is made up for it.
    assertEquals("1 serving", describeAmount(1.0, Portion("serving", 100.0, nominal = true)))
    assertEquals("2.5 servings", describeAmount(2.5, Portion("serving", 100.0, nominal = true)))
  }

  @Test
  fun `a food known only by the serving is counted and never weighed`() {
    val thali = Food(id = "custom_1", name = "Canteen thali", category = FoodCategory.OTHER, per100g = Nutrients(1200.0, 30.0, 180.0, 35.0), portions = listOf(Portion("serving", 100.0, nominal = true)), basis = FoodBasis.CUSTOM, custom = true)
    assertFalse(thali.weighable)
    assertTrue(Pantry.named("Idli").weighable)
    val mine = FoodMatcher(FoodIndex(Pantry.seed.foods + thali))

    val counted = mine.match("half canteen thali")
    assertEquals(600.0, counted.items.single().nutrients.kcal, 0.01)
    assertEquals("0.5 serving", describeAmount(counted.items.single().quantity, counted.items.single().portion))

    val weighed = mine.match("300 g canteen thali and 2 idli")
    assertEquals(listOf("Idli"), weighed.items.map { it.food.name })
    assertEquals(listOf("Canteen thali"), weighed.unweighed)
  }
}
