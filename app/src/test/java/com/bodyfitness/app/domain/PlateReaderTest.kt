package com.bodyfitness.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlateReaderTest {
  private val reader = PlateReader(Pantry.index)

  private fun options(line: String): List<String> = reader.read("- $line").single().options.map { it.food.id }

  @Test
  fun `only list items are read, and a name said outright starts picked`() {
    val seen = reader.read("Here is what I can see:\n- 3 idli\n- Coconut chutney (not sure)\n\nShall I log this?")
    assertEquals(listOf("idli", "coconut_chutney"), seen.map { it.options.first().food.id })
    assertTrue(seen[0].sure)
    assertFalse("a hedged name is offered, not picked", seen[1].sure)
  }

  @Test
  fun `the amount the coach gave is the one offered`() {
    val idli = reader.read("- 4 idlis (not sure)").single().options.first()
    assertEquals(4.0, idli.quantity, 0.0)
    assertEquals("piece", idli.portion.name)
    val plantain = reader.read("- Two pieces of cooked plantain").single().options.first { it.food.id == "banana" }
    assertEquals(2.0, plantain.quantity, 0.0)
    val curry = reader.read("- Bowl of curry").single().options.first()
    assertEquals(1.0, curry.quantity, 0.0)
  }

  @Test
  fun `descriptions by look offer the dishes that look like that`() {
    assertEquals("vada", options("One large fried donut (likely a savory preparation)").first())
    assertTrue(options("1 large pancake/crêpe").containsAll(listOf("dosa", "uthappam", "appam")))
    assertEquals("chana_masala", options("A serving of a curry with chickpeas (not sure)").first())
    assertTrue("chana_masala" in options("1 serving of a yellowish stew with beans (not sure)").take(3))
    assertEquals("beans_poriyal", options("Some green beans").first())
    assertTrue("sambar_idli" in options("A piece of bread or flatbread submerged in the liquid (not sure)"))
    assertEquals("lemon_rice", options("Yellow rice (likely pilaf or seasoned rice)").first())
    assertEquals("appalam", options("White, crispy flatbreads (not sure)").first())
  }

  @Test
  fun `names given as alternatives come first`() {
    assertEquals(setOf("naan", "chapati"), options("Large flatbread (Naan or Roti)").take(2).toSet())
    assertEquals("coconut_chutney", options("Coconut chutney or similar side (a small amount, visible on the side)").first())
    assertEquals("vada", options("1 small piece of golden-brown fried item (maybe a vada or similar)").first())
  }

  @Test
  fun `several foods named in one line become several`() {
    val seen = reader.read("- 3 idli with sambar and coconut chutney")
    assertEquals(listOf("idli", "sambar", "coconut_chutney"), seen.map { it.options.first().food.id })
    assertEquals(3.0, seen[0].options.first().quantity, 0.0)
  }

  @Test
  fun `a line nothing on the list fits is left out`() {
    assertTrue(reader.read("- A small white plate with some residue (not sure)").isEmpty())
  }

  @Test
  fun `the diet puts the user's kind of food first`() {
    val vegetarian = PlateReader(Pantry.index, FoodTaste(diet = Diet.VEGETARIAN))
    val offered = vegetarian.read("- Bowl of curry").single().options.map { it.food }
    assertTrue(offered.takeWhile { Diet.VEGETARIAN.allows(it.diet) }.size >= 4)
  }

  /**
   * The coach's real answers for 16 photos of South Indian meals (Gemma 4 E2B on the photo check
   * screen, December 2026), and what was really on each plate. The model named few of these
   * dishes; what matters here is whether the right one is among the choices it leads to.
   */
  @Test
  fun `the right dish is among the choices for most of what was on the plates`() {
    var found = 0
    var total = 0
    val missed = mutableListOf<String>()
    for ((answer, eaten) in PHOTOS) {
      val offered = reader.read(answer).flatMap { it.options }.map { it.food.id }.toSet()
      for (id in eaten) {
        total++
        if (id in offered) found++ else missed += id
      }
    }
    println("Photo answers: the right food was offered for $found of $total. Missed: $missed")
    // Before this, only the dishes the model named could be right: about 5 of these 46.
    assertTrue("only $found of $total", found >= total * 0.65)
  }

  private companion object {
    val PHOTOS: List<Pair<String, List<String>>> =
      listOf(
        "- A large portion of a creamy, light-colored curry or dish (not sure)\n- A piece of bread or flatbread submerged in the liquid (not sure)\n\nShall I log this?" to
          listOf("sambar_idli"),
        "- 4 idli (not sure)\n- 1 small bowl of orange/yellow liquid (soup or curry)\n- 1 small bowl of orange/yellow liquid (soup or curry)\n- 1 small bowl of green liquid (soup or chutney)\n- 1 small mound of white/light-colored paste/dip (not sure)\n- 1 small piece of golden-brown fried item (maybe a vada or similar)\n\nShall I log this?" to
          listOf("idli", "vada", "sambar", "coconut_chutney", "green_chutney"),
        "- One large fried donut (likely a savory preparation)\n- One small metal cup of dipping sauce (not sure)\n- Some green chili peppers\n- Fresh cilantro (coriander leaves)" to
          listOf("vada", "coconut_chutney"),
        "- Rice (a large portion)\n- Curry/Gravy (a generous amount)\n- Coconut chutney or similar side (a small amount, visible on the side)\n- Powdered spice or seasoning (a small pile on the side)\n\nShall I log this?" to
          listOf("pongal", "sambar", "coconut_chutney"),
        "- One round patty (not sure)\n- One slice of yellow fruit (not sure)\n- One glass of light-colored beverage (not sure)\n- One small bowl of light brown liquid (not sure)\n\nShall I log this?" to
          listOf("upma", "apple", "coffee"),
        "- Bowl of white, creamy dish with red pomegranate seeds and slivered nuts (not sure)\n- White, crispy flatbreads (not sure)\n- Dried chili peppers (not sure)\n- Cashews (not sure)\n\nShall I log this?" to
          listOf("curd_rice", "appalam", "vathal", "cashews"),
        "- Large flatbread (Naan or Roti)\n- Bowl of curry (Indian dish, not sure)\n\nShall I log this?" to listOf("parotta", "salna"),
        "- 1 large pancake/crêpe\n- A savory filling with potatoes, carrots, and possibly some green vegetables (not sure)\n\nShall I log this?" to
          listOf("appam", "veg_kurma"),
        "- A serving of a curry with chickpeas (not sure)\n- A piece of white rice (not sure)\n- Two pieces of cooked plantain (not sure)\n\nShall I log this?" to
          listOf("puttu", "chana_masala", "banana"),
        "- A portion of flatbread (likely a type of naan or roti)\n- A small portion of a yellow, saucy dip or chutney" to listOf("poori", "potato_masala"),
        "- A large metal pot containing yellow rice with some visible ingredients (not sure)\n- A small white plate with some residue (not sure)" to listOf("lemon_rice"),
        "- Large mound of white rice\n- Slices of orange/reddish vegetable curry (not sure)\n- Small pieces of brown/dark food (not sure)\n- Small dollop of yellowish sauce/curd (not sure)\n- A piece of yellow/orange flatbread (not sure)\n- Small pile of yellow/greenish mixture (not sure)\n- Small piece of cooked vegetable/meat (not sure)\n- Small piece of dark, crumbled food (not sure)\n\nShall I log this?" to
          listOf("rice_cooked", "appalam", "pickle", "aviyal"),
        "- 1 bowl of orange/yellow liquid soup (not sure)\n- 1 serving of yellow/green vegetable dish (not sure)\n- 1 serving of white, creamy dip (not sure)\n- 1 serving of reddish-orange sauce (not sure)\n- 1 piece of flatbread (not sure)\n- 1 round, textured food item (not sure)\n\nShall I log this?" to
          listOf("uthappam", "dosa", "potato_masala", "tomato_chutney", "coconut_chutney", "sambar"),
        "- Large portion of seasoned rice (likely biryani or pulao)\n- Sliced lime wedge\n- Hard-boiled egg\n- Small piece of garnish (possibly herbs or dried fruit)\n\nShall I log this?" to
          listOf("chicken_biryani", "boiled_egg"),
        "- 5 pieces of flatbread (not sure)\n- 1 dollop of yellow/green chutney" to listOf("dosa", "potato_masala"),
        "- Yellow rice (likely pilaf or seasoned rice)\n- Pieces of cooked chicken (likely tandoori or marinated chicken)\n- Green chili pepper" to
          listOf("lemon_rice", "chicken_65"),
      )
  }
}
