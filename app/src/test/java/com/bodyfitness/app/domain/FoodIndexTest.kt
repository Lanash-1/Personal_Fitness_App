package com.bodyfitness.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodIndexTest {
  private val index = Pantry.index

  private fun top(query: String) = index.search(query).firstOrNull()?.name

  @Test
  fun `a plain word finds the everyday food`() {
    assertEquals("Idli", top("idli"))
    assertEquals("Plain dosa", top("dosa"))
    assertEquals("Cooked rice", top("rice"))
    assertEquals("Sambar", top("sambar"))
    assertEquals("Chapati", top("roti"))
    assertEquals("Boiled egg", top("egg"))
    assertEquals("Curd", top("curd"))
    assertEquals("Coffee with milk and sugar", top("coffee"))
    assertEquals("Tea with milk and sugar", top("tea"))
    assertEquals("Chicken biryani", top("biryani"))
    assertEquals("Milk", top("milk"))
    assertEquals("Banana", top("banana"))
  }

  @Test
  fun `regional names and loose spellings find the same food`() {
    for (spelling in listOf("idly", "iddli", "Idlis", "IDLIES")) assertEquals(spelling, "Idli", top(spelling))
    for (spelling in listOf("dosai", "thosai", "dose", "dosas")) assertEquals(spelling, "Plain dosa", top(spelling))
    for (spelling in listOf("sambhar", "saambar")) assertEquals(spelling, "Sambar", top(spelling))
    for (spelling in listOf("vadai", "wada", "ulundu vadai", "medhu vada")) assertEquals(spelling, "Medu vada", top(spelling))
    for (spelling in listOf("thayir sadam", "thayir saadham", "curd rice", "mosaranna")) assertEquals(spelling, "Curd rice", top(spelling))
    for (spelling in listOf("chapathi", "chappathi", "chapatis", "phulka")) assertEquals(spelling, "Chapati", top(spelling))
    for (spelling in listOf("kuzhambu", "kulambu")) assertTrue(spelling, index.search(spelling).any { it.name == "Vatha kuzhambu" })
    for (spelling in listOf("biriyani", "briyani", "biryani")) assertEquals(spelling, "Chicken biryani", top(spelling))
    assertEquals("Parotta", top("porotta"))
    assertEquals("Kootu", top("kuttu"))
    assertEquals("Poori", top("puri"))
    assertEquals("Buttermilk", top("mor"))
    assertEquals("Uthappam", top("uttapam"))
  }

  @Test
  fun `one wrong letter in a longer word is forgiven`() {
    assertEquals("Sambar", top("sambur"))
    assertEquals("Chapati", top("chapti"))
    assertEquals("Rava upma", top("upmaa"))
    assertEquals("Ven pongal", top("pongel"))
  }

  @Test
  fun `the exact dish wins over dishes that contain it`() {
    assertEquals("Masala dosa", top("masala dosa"))
    assertEquals("Egg curry", top("egg curry"))
    assertEquals("Fish fry", top("fish fry"))
    assertEquals("Chicken 65", top("chicken 65"))
    assertEquals("Paneer butter masala", top("paneer butter masala"))
    assertEquals("Lemon rice", top("lemon rice"))
    assertEquals("Half boil", top("half boil"))
  }

  @Test
  fun `every word must match`() {
    assertTrue(index.search("chocolate sambar").isEmpty())
    assertTrue(index.search("xyzzy").isEmpty())
    assertTrue(index.search("chicken").all { "chicken" in it.name.lowercase() || "chicken" in it.aliases })
  }

  @Test
  fun `an empty search offers the everyday foods first`() {
    val everyday = index.foods.count { it.rank == 1 }
    val listed = index.search("", limit = everyday + 5)
    assertTrue(listed.take(everyday).all { it.rank == 1 })
    assertTrue(listed.drop(everyday).none { it.rank == 1 })
    assertTrue(listed.any { it.name == "Idli" })
  }

  @Test
  fun `lookup is sure about a name and unsure about a vague word`() {
    val idli = index.lookup("2 idli".substringAfter(' '))
    assertEquals("Idli", idli.best?.name)
    assertTrue(idli.exact && idli.sure)

    val curry = index.lookup("curry")
    assertFalse("several curries fit", curry.sure)
    assertTrue(curry.options.size > 1)

    assertNull(index.lookup("unobtainium").best)
    assertNull(index.lookup("  ").best)
  }

  @Test
  fun `a general word means the dish the user's diet allows`() {
    assertEquals("Chicken biryani", index.lookup("biryani").best?.name)
    val vegetarian = index.lookup("biryani", FoodTaste(diet = Diet.VEGETARIAN))
    assertEquals("Vegetable biryani", vegetarian.best?.name)
    assertTrue(vegetarian.sure)
    // Someone who eats eggs could mean either, so that is asked rather than assumed.
    val eggetarian = index.lookup("biryani", FoodTaste(diet = Diet.EGGETARIAN))
    assertFalse(eggetarian.sure)
    assertEquals(setOf("Egg biryani", "Vegetable biryani"), eggetarian.options.map { it.name }.toSet())

    val vegan = FoodTaste(diet = Diet.VEGAN)
    assertEquals("Black coffee", index.lookup("coffee", vegan).best?.name)
    assertEquals("Black or green tea", index.lookup("tea", vegan).best?.name)
  }

  @Test
  fun `a food named outright is that food whatever the diet`() {
    val vegan = FoodTaste(diet = Diet.VEGAN)
    val vegetarian = FoodTaste(diet = Diet.VEGETARIAN)
    // None of these may slide to a look-alike the diet happens to allow.
    for ((said, food) in listOf("milk" to "Milk", "curd" to "Curd", "naan" to "Naan", "paneer" to "Paneer", "meals" to "South Indian meals (veg)", "egg" to "Boiled egg")) {
      val found = index.lookup(said, vegan)
      assertEquals(said, food, found.best?.name)
      assertTrue(said, found.exact && found.sure)
    }
    for ((said, food) in listOf("chicken biryani" to "Chicken biryani", "mutton" to "Mutton curry", "chicken" to "Chicken curry", "egg" to "Boiled egg", "chilli chicken" to "Chilli chicken", "burger" to "Veg burger")) {
      val found = index.lookup(said, vegetarian)
      assertEquals(said, food, found.best?.name)
      assertTrue(said, found.exact && found.sure)
    }
  }

  @Test
  fun `a loose match the diet leaves out is offered and never assumed`() {
    val found = index.lookup("chiken 65", FoodTaste(diet = Diet.VEGETARIAN))
    assertEquals("Chicken 65", found.best?.name)
    assertFalse(found.sure)
    assertTrue(index.lookup("chiken 65").sure)
  }

  @Test
  fun `what the user eats often comes first among equals`() {
    assertEquals("Chicken curry", index.search("curry").first().name)
    val taste = FoodTaste(recentIds = setOf(Pantry.named("Egg curry").id))
    assertEquals("Egg curry", index.search("curry", taste = taste).first().name)
    // In a list, what the diet leaves out goes last but stays findable.
    val listed = index.search("biryani", taste = FoodTaste(diet = Diet.VEGETARIAN)).map { it.name }
    assertEquals("Vegetable biryani", listed.first())
    assertTrue(listed.indexOf("Chicken biryani") > listed.indexOf("Kuska"))
  }

  @Test
  fun `a sentence can be checked for a food's name`() {
    val coffee = Pantry.named("Coffee with milk and sugar")
    assertTrue(index.names("I had 2 idlis and a coffee for breakfast", Pantry.named("Idli")))
    assertTrue(index.names("I had 2 idlis and a coffee for breakfast", coffee))
    assertTrue(index.names("a coffee with milk and sugar please", coffee))
    assertTrue(index.names("had thayir sadam", Pantry.named("Curd rice")))
    assertFalse(index.names("I had 2 idlis and a coffee for breakfast", Pantry.named("Sambar")))
    assertFalse("words must be together and in order", index.names("rice and then some curd", Pantry.named("Curd rice")))
    assertFalse(index.names("", coffee))
  }

  @Test
  fun `sounds are folded the same way whatever the spelling`() {
    assertEquals(FoodIndex.tokens("idly"), FoodIndex.tokens("Iddli"))
    assertEquals(FoodIndex.tokens("saadham"), FoodIndex.tokens("sadam"))
    assertEquals(FoodIndex.tokens("kuzhambu"), FoodIndex.tokens("kulambu"))
    assertEquals(FoodIndex.tokens("poori"), FoodIndex.tokens("puri"))
    assertEquals(listOf("65"), FoodIndex.tokens("65"))
    // Filler is dropped before sounds are folded, or "with" would never be recognised.
    assertEquals(FoodIndex.tokens("coffee milk"), FoodIndex.words("coffee with milk"))
  }
}
