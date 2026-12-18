package com.bodyfitness.app.data

import java.io.IOException
import java.net.URLDecoder
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeWebSearchTest {

  /** Answers by the search words in the address; records every address asked for. */
  private class Pages(private val answers: (host: String, query: String) -> String) : WebPages {
    val asked = mutableListOf<Pair<String, String>>()

    override suspend fun get(url: String): String {
      val host = url.substringAfter("://").substringBefore('/')
      val key = if ("wikipedia" in host) "srsearch" else "q"
      val query = URLDecoder.decode(url.substringAfter("$key=").substringBefore('&'), "UTF-8")
      asked += host to query
      return answers(host, query)
    }
  }

  private fun wikipedia(vararg pages: String) = """{"batchcomplete":true,"query":{"search":[${pages.map { it.substringBefore('|') }.joinToString(",")}],"pages":[${pages.map { it.substringAfter('|') }.joinToString(",")}]}}"""

  /** A search hit and its page, as Wikipedia gives them, joined by '|' for [wikipedia]. */
  private fun page(index: Int, title: String, snippet: String, extract: String, disambiguation: Boolean = false): String {
    val props = if (disambiguation) ""","pageprops":{"disambiguation":""}""" else ""
    val url = "https://en.wikipedia.org/wiki/" + title.replace(' ', '_')
    return """{"ns":0,"title":"$title","pageid":$index,"snippet":"$snippet"}|{"pageid":$index,"ns":0,"title":"$title","index":$index,"extract":"$extract","fullurl":"$url"$props}"""
  }

  private val nothingOnWikipedia = """{"batchcomplete":true}"""

  private fun foodFacts(vararg hits: String) = """{"hits":[${hits.joinToString(",")}],"count":${hits.size},"page":1}"""

  private fun product(code: String, name: String, brands: String, kcal: Double, protein: Double, carbs: Double, fat: Double, quantity: String? = null) =
    """{"code":"$code","product_name":"$name","brands":$brands,${quantity?.let { "\"quantity\":\"$it\"," }.orEmpty()}"nutriments":{"energy-kcal_100g":$kcal,"proteins_100g":$protein,"carbohydrates_100g":$carbs,"fat_100g":$fat}}"""

  @Test
  fun `wikipedia pages come in its own order, with the passage that matched`() = runTest {
    val pages =
      Pages { _, _ ->
        wikipedia(
          page(3, "Rhabdomyolysis", "harmful to the <span class=\\\"searchmatch\\\">kidneys</span>", "Rhabdomyolysis is a condition in which damaged skeletal muscle breaks down rapidly."),
          page(1, "Creatine", "synthesized in the liver and <span class=\\\"searchmatch\\\">kidneys</span>. Creatine is not an essential nutrient", "Creatine is an organic compound. It is a popular dietary supplement."),
          page(2, "Creatine kinase", "Creatine kinase (CK) is an enzyme", "Creatine kinase (CK) is an enzyme expressed by various tissues."),
        )
      }

    val found = FreeWebSearch(pages).search(listOf("creatine", "kidneys"))

    // Only the first two: the third is rarely about the question.
    assertEquals(listOf("Creatine", "Creatine kinase"), found.results.map { it.title })
    assertEquals(
      "Creatine is an organic compound. It is a popular dietary supplement. … synthesized in the liver and kidneys. Creatine is not an essential nutrient …",
      found.results[0].text,
    )
    // A passage that only repeats the opening is not given twice.
    assertEquals("Creatine kinase (CK) is an enzyme expressed by various tissues.", found.results[1].text)
    assertEquals(WebLink("Wikipedia: Creatine", "https://en.wikipedia.org/wiki/Creatine"), found.results[0].link)
    // No food question, so food labels were not asked.
    assertEquals(listOf("en.wikipedia.org" to "creatine kidneys"), pages.asked)
  }

  @Test
  fun `a may-refer-to page is left out`() = runTest {
    val pages =
      Pages { _, _ ->
        wikipedia(
          page(1, "Ragi", "Ragi may refer to", "Ragi may refer to:", disambiguation = true),
          page(2, "Ragi mudde", "Ragi mudde, ragi sangati or ragi kali", "Ragi mudde is a finger millet dish."),
        )
      }

    assertEquals(listOf("Ragi mudde"), FreeWebSearch(pages).search(listOf("ragi")).results.map { it.title })
  }

  @Test
  fun `when no page has every word, it tries any word but keeps only pages named after one`() = runTest {
    val pages =
      Pages { _, query ->
        if (" OR " !in query) nothingOnWikipedia
        else
          wikipedia(
            page(1, "Glycemic index", "The glycemic index is a number", "The glycemic index (GI) is a number from 0 to 100 assigned to a food."),
            page(2, "Montignac diet", "low glycemic load", "The Montignac diet is a high-protein low-carbohydrate diet."),
          )
      }

    val found = FreeWebSearch(pages).search(listOf("glycemic", "index", "ragi"))

    assertEquals(listOf("Glycemic index"), found.results.map { it.title })
    assertEquals(listOf("glycemic index ragi", "glycemic OR index OR ragi"), pages.asked.map { it.second })
  }

  @Test
  fun `a food question also asks food labels, by the food's name only`() = runTest {
    val pages =
      Pages { host, _ ->
        if ("wikipedia" in host) nothingOnWikipedia
        else
          foodFacts(
            product("8904004400731", "Aloo Bhujia Sev", """"Haldiram's"""", 569.0, 8.97, 47.71, 37.48, quantity = "200 gm"),
            // Typed in wrong: 3.4 kcal cannot be right for those grams.
            product("8901719134852", "Aloo Bhujia", """["xx:Haldiram's"]""", 3.4, 6.9, 77.3, 13.0),
            product("8904063218124", "Haldiram's ALOO BHUJIA", """["xx:Haldiram's"]""", 562.0, 8.68, 46.1, 38.12),
          )
      }

    val found = FreeWebSearch(pages).search(listOf("calories", "haldiram", "aloo", "bhujia"))

    assertEquals(
      listOf(
        WebResult(FreeWebSearch.FOOD_FACTS, "Aloo Bhujia Sev (Haldiram's)", "https://world.openfoodfacts.org/product/8904004400731", "per 100 g: 569 kcal, protein 9 g, carbs 47.7 g, fat 37.5 g"),
        // The brand is in the name already, so it is not said twice.
        WebResult(FreeWebSearch.FOOD_FACTS, "Haldiram's ALOO BHUJIA", "https://world.openfoodfacts.org/product/8904063218124", "per 100 g: 562 kcal, protein 8.7 g, carbs 46.1 g, fat 38.1 g"),
      ),
      found.results,
    )
    assertTrue("search.openfoodfacts.org" to "haldiram aloo bhujia" in pages.asked)
    // Wikipedia was asked with the nutrition word, then without it.
    assertEquals(listOf("calories haldiram aloo bhujia", "haldiram aloo bhujia", "calories OR haldiram OR aloo OR bhujia"), pages.asked.filter { "wikipedia" in it.first }.map { it.second })
  }

  @Test
  fun `a label search with no match tries again allowing one word to be missing from the name`() = runTest {
    val pages =
      Pages { host, query ->
        when {
          "wikipedia" in host -> nothingOnWikipedia
          " OR " !in query -> foodFacts()
          else ->
            foodFacts(
              product("1", "Amul Malai Paneer", """["xx:Amul"]""", 312.0, 20.0, 4.0, 24.0),
              product("2", "High Protein Paneer", """["xx:Milky Mist"]""", 189.8, 25.0, 6.7, 7.0),
              product("3", "Amul Butter", """["xx:Amul"]""", 722.0, 0.5, 0.5, 80.0),
            )
        }
      }

    val found = FreeWebSearch(pages).search(listOf("protein", "amul", "high", "paneer"))

    // The brand is only added where the name lacks it.
    assertEquals(listOf("Amul Malai Paneer", "High Protein Paneer (Milky Mist)"), found.results.map { it.title })
  }

  @Test
  fun `one source failing still gives the other's findings`() = runTest {
    val pages =
      Pages { host, _ ->
        if ("wikipedia" in host) throw HttpStatusException(503)
        foodFacts(product("1", "Amul Malai Paneer", """["xx:Amul"]""", 312.0, 20.0, 4.0, 24.0))
      }

    val found = FreeWebSearch(pages).search(listOf("protein", "amul", "paneer"))

    assertEquals(listOf("Amul Malai Paneer"), found.results.map { it.title })
    assertEquals(listOf(FreeWebSearch.WIKIPEDIA), found.unreachable)
  }

  @Test
  fun `no connection at all is said plainly`() = runTest {
    val search = FreeWebSearch { throw IOException("No connection") }

    val failure = assertThrows(WebSearchException::class.java) { kotlinx.coroutines.runBlocking { search.search(listOf("creatine")) } }

    assertEquals(FreeWebSearch.OFFLINE, failure.message)
  }

  @Test
  fun `an error page instead of an answer counts as the source not answering`() = runTest {
    val search = FreeWebSearch { "<!DOCTYPE html><html>Busy</html>" }

    val failure = assertThrows(WebSearchException::class.java) { kotlinx.coroutines.runBlocking { search.search(listOf("creatine")) } }

    // Only Wikipedia was asked: no food question.
    assertEquals("Wikipedia did not answer. Try again in a minute.", failure.message)
  }

  private fun wiki(title: String, text: String) = WebResult(FreeWebSearch.WIKIPEDIA, title, "https://en.wikipedia.org/wiki/$title", text)

  @Test
  fun `only pages about the topic are kept`() {
    // Found for "benefits of jowar": a town where jowar is grown is not about jowar.
    val sorghum = wiki("Sorghum", "Sorghum bicolor, also known as great millet, Indian millet, jowar, or milo, is a species in the grass genus.")
    val hukeri = wiki("Hukeri", "Hukkeri is a town in Karnataka. … Major Kharif crops are maize, bajra, jowar, tur …")
    assertEquals(listOf(sorghum), FreeWebSearch.relevant(listOf(sorghum, hukeri), listOf("benefits", "jowar")))

    // Found for Haldiram's aloo bhujia: a page that names the brand once is not about the snack.
    val panipuri = wiki("Panipuri", "Panipuri is a snack. … the fast food chain Haldiram's serves the dish …")
    assertEquals(emptyList<WebResult>(), FreeWebSearch.relevant(listOf(panipuri), listOf("haldiram", "aloo", "bhujia")))

    // A later page with every word is kept though not named after one.
    val deadlift = wiki("Deadlift", "The deadlift is a strength training exercise. … popularized by Romanian weightlifters …")
    val vlad = wiki("Nicu Vlad", "Nicu Vlad is a weightlifter. … the exercise got dubbed the Romanian deadlift …")
    assertEquals(listOf(deadlift, vlad), FreeWebSearch.relevant(listOf(deadlift, vlad), listOf("romanian", "deadlift")))
  }

  @Test
  fun `words match from the start of a word, and a single letter only as a word of its own`() {
    val topic = listOf("vitamin", "d", "sources")
    // "Vitamins" counts for "vitamin"; the d of "daily" is not vitamin D.
    val general = wiki("Vitamin", "Vitamins are needed daily in small amounts.")
    assertEquals(emptyList<WebResult>(), FreeWebSearch.relevant(listOf(general), topic))
    val sunshine = wiki("Vitamin D", "Vitamin D is a group of fat-soluble secosteroids.")
    assertEquals(listOf(sunshine), FreeWebSearch.relevant(listOf(sunshine), topic))
  }

  @Test
  fun `the gaps pronunciations leave in an opening are closed`() = runTest {
    val pages = Pages { _, _ -> wikipedia(page(1, "Creatine", "Creatine is", "Creatine ( or ) is an organic compound (GI; ) used ().")) }

    assertEquals("Creatine is an organic compound (GI; ) used.", FreeWebSearch(pages).search(listOf("creatine")).results.single().text)
  }

  @Test
  fun `labels whose calories do not fit their protein, carbs and fat are not believed`() {
    assertTrue(FreeWebSearch.believable(312.0, 20.0, 4.0, 24.0))
    // Fibre and rounding make small differences.
    assertTrue(FreeWebSearch.believable(448.0, 7.0, 78.4, 11.8))
    assertTrue(FreeWebSearch.believable(20.0, 0.5, 3.0, 0.1))
    assertFalse(FreeWebSearch.believable(3.4, 6.9, 77.3, 13.0))
    assertFalse(FreeWebSearch.believable(500.0, 60.0, 50.0, 10.0))
    assertFalse(FreeWebSearch.believable(100.0, -1.0, 20.0, 1.0))
  }

  @Test
  fun `search snippets lose their markup`() {
    assertEquals("which means 'lump' or \"ball\" & more", FreeWebSearch.plain("which means &#039;lump&#039; or &quot;ball&quot; &amp; <span class=\"searchmatch\">more</span>"))
  }
}
