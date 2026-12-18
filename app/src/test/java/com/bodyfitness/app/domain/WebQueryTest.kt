package com.bodyfitness.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebQueryTest {

  @Test
  fun `a question keeps only its topic`() {
    assertEquals(listOf("creatine", "safe", "kidneys"), WebQuery.words("Is creatine safe for my kidneys?"))
    assertEquals(listOf("romanian", "deadlift"), WebQuery.words("How do I do a Romanian deadlift?"))
    assertEquals(listOf("benefits", "jowar"), WebQuery.words("what are the benefits of jowar"))
  }

  @Test
  fun `asking for a search is not itself searched for`() {
    assertEquals(listOf("glycemic", "index", "ragi"), WebQuery.words("Can you search the web and tell me the glycemic index of ragi please"))
    assertEquals(emptyList<String>(), WebQuery.words("search this on google"))
    assertEquals(emptyList<String>(), WebQuery.words("?? !!"))
  }

  @Test
  fun `amounts and units are dropped, a vitamin's letter is not`() {
    assertEquals(listOf("calories", "paneer"), WebQuery.words("calories in 100g paneer"))
    assertEquals(listOf("protein", "oats"), WebQuery.words("protein in 40 g of oats"))
    assertEquals(listOf("vitamin", "d", "sources"), WebQuery.words("vitamin D sources"))
  }

  @Test
  fun `possessives and contractions are cleaned up`() {
    assertEquals(listOf("calories", "haldiram", "aloo", "bhujia"), WebQuery.words("Calories in Haldiram\u2019s aloo bhujia?"))
    assertEquals(listOf("whey", "protein", "cause", "acne"), WebQuery.words("doesn't whey protein cause acne?"))
  }

  @Test
  fun `each word once, and no more than a handful`() {
    assertEquals(listOf("ragi", "dosa"), WebQuery.words("ragi dosa ragi DOSA"))
    assertEquals(WebQuery.MAX_WORDS, WebQuery.words("one two three four five six seven eight nine ten").size)
  }

  @Test
  fun `nutrition words decide whether food labels are searched, and are not part of the food's name`() {
    val words = WebQuery.words("how much protein in amul high protein paneer")
    assertTrue(WebQuery.aboutNutrition(words))
    assertEquals(listOf("amul", "high", "paneer"), WebQuery.foodWords(words))
    assertFalse(WebQuery.aboutNutrition(WebQuery.words("how to do a romanian deadlift")))
  }
}
