package com.bodyfitness.app.data

import com.bodyfitness.app.BuildConfig
import com.bodyfitness.app.domain.WebQuery
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A page an answer drew on, for the user to open. */
data class WebLink(val title: String, val url: String)

/** One thing a search found. [text] is what the model reads; keep it short. */
data class WebResult(val source: String, val title: String, val url: String, val text: String) {
  val link: WebLink
    get() = WebLink("$source: $title", url)
}

/**
 * What a search for [words] found.
 *
 * @property unreachable the sources that could not be asked, when others could.
 */
data class WebFindings(val words: List<String>, val results: List<WebResult>, val unreachable: List<String> = emptyList())

/** No source could be asked. [message] is for the user. */
class WebSearchException(message: String) : Exception(message)

/** Looks things up on the web for the coach, when the user asks for it. */
interface WebSearch {
  /** The sources searched, as the user is told about them. */
  val sources: String

  /**
   * Searches for [words], as [WebQuery.words] makes them from a message.
   *
   * @throws WebSearchException if no source could be reached.
   */
  suspend fun search(words: List<String>): WebFindings
}

/** Fetches a web address as text. */
fun interface WebPages {
  /** @throws IOException if it cannot be fetched, [HttpStatusException] if the server said no. */
  suspend fun get(url: String): String
}

class HttpStatusException(val code: Int) : IOException("HTTP $code")

/**
 * Searches sources that need no account or key: Wikipedia for what things are, and Open Food
 * Facts for what is on packaged food labels. A search engine would need a key, and this app's
 * code is public, so none could be kept in it.
 *
 * Neither source is asked about the user: only the words of the message are sent.
 */
@Singleton
class FreeWebSearch @Inject constructor(private val pages: WebPages) : WebSearch {

  override val sources = "$WIKIPEDIA and $FOOD_FACTS"

  override suspend fun search(words: List<String>): WebFindings {
    require(words.isNotEmpty()) { "Nothing to search for" }
    return withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
      coroutineScope {
        // Food labels only for what is in a food, and only by the food's own name.
        val food = WebQuery.foodWords(words).takeIf { WebQuery.aboutNutrition(words) && it.isNotEmpty() }
        val wiki = async { attempt { wikipedia(words) } }
        val labels = food?.let { async { attempt { foodFacts(it) } } }
        val asked = listOfNotNull(WIKIPEDIA to wiki.await(), labels?.let { FOOD_FACTS to it.await() })
        val failed = asked.filter { it.second.isFailure }
        if (failed.size == asked.size) {
          val offline = failed.any { it.second.exceptionOrNull() !is HttpStatusException && it.second.exceptionOrNull() !is SerializationException }
          throw WebSearchException(if (offline) OFFLINE else "${failed.joinToString(" and ") { it.first }} did not answer. Try again in a minute.")
        }
        WebFindings(words, asked.flatMap { it.second.getOrDefault(emptyList()) }, failed.map { it.first })
      }
    } ?: throw WebSearchException("The search took too long. Check your connection and try again.")
  }

  private suspend fun attempt(block: suspend () -> List<WebResult>): Result<List<WebResult>> =
    try {
      Result.success(block())
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (error: IOException) {
      Result.failure(error)
    } catch (error: SerializationException) {
      // An answer that is not what the API promises, such as an error page.
      Result.failure(error)
    } catch (error: IllegalArgumentException) {
      Result.failure(error)
    }

  /**
   * Wikipedia only finds pages with every word on them. When none has, it tries again without
   * the nutrition words, then with any of the words. Only pages about the topic are kept (see
   * [relevant]).
   */
  private suspend fun wikipedia(words: List<String>): List<WebResult> {
    val topic = WebQuery.foodWords(words).ifEmpty { words }
    val queries = buildList {
      add(words.joinToString(" "))
      if (topic.size < words.size) add(topic.joinToString(" "))
      if (words.size > 1) add(words.joinToString(" OR "))
    }
    for (query in queries) {
      val found = relevant(parseWikipedia(pages.get(wikipediaUrl(query))), topic, anyWord = " OR " in query)
      if (found.isNotEmpty()) return found
    }
    return emptyList()
  }

  /** Packaged foods named by [words]. With three words or more, one of them may be missing from the name. */
  private suspend fun foodFacts(words: List<String>): List<WebResult> {
    parseFoodFacts(pages.get(foodFactsUrl(words.joinToString(" ")))).takeIf { it.isNotEmpty() }?.let { return it.take(FOOD_RESULTS) }
    if (words.size < 3) return emptyList()
    return parseFoodFacts(pages.get(foodFactsUrl(words.joinToString(" OR "))))
      .filter { product -> words.count { it in product.title.lowercase(Locale.ROOT) } >= words.size - 1 }
      .take(FOOD_RESULTS)
  }

  companion object {
    const val WIKIPEDIA = "Wikipedia"
    const val FOOD_FACTS = "Open Food Facts"
    const val OFFLINE = "Could not reach the internet. Check your connection and try again."

    private const val WIKI_RESULTS = 2
    private const val FOOD_RESULTS = 3
    private const val TOTAL_TIMEOUT_MS = 20_000L
    private const val INTRO_CHARS = 320
    private const val SNIPPET_CHARS = 260

    private val json = Json { ignoreUnknownKeys = true }

    /** Brackets with no letter or digit left in them: "( or )", "(; )". */
    private val EMPTY_BRACKETS = Regex("\\s*\\((?:[^\\p{L}\\p{N})]|\\bor\\b)*\\)")

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    /**
     * One request for both what matched (the passage around the words) and how each page
     * begins (what the thing is).
     */
    fun wikipediaUrl(query: String): String {
      val q = encode(query)
      return "https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&utf8=1" +
        "&list=search&srsearch=$q&srlimit=3&srprop=snippet" +
        "&generator=search&gsrsearch=$q&gsrlimit=3" +
        "&prop=extracts%7Cinfo%7Cpageprops&ppprop=disambiguation&exintro=1&explaintext=1&exsentences=2&exlimit=3&inprop=url"
    }

    fun foodFactsUrl(query: String): String =
      "https://search.openfoodfacts.org/search?q=${encode(query)}&page_size=10&langs=en" +
        "&fields=code,product_name,product_name_en,brands,nutriments"

    /**
     * The pages of [found] that are about [topic], at most [WIKI_RESULTS]. Wikipedia ranks a page
     * high for having the words anywhere, and a small model repeats whatever it is handed: a
     * question about Haldiram's bhujia brought back Panipuri, which names Haldiram's once.
     *
     * A page must show at least half the words in its title, opening or matched passage. Any
     * page after the first must also be named after one of them, or show them all; so must
     * every page when [anyWord] was searched for, as then pages match far too loosely.
     */
    internal fun relevant(found: List<WebResult>, topic: List<String>, anyWord: Boolean = false): List<WebResult> {
      // From the start of a word, so plurals count; a letter or two only as a word of its own ("vitamin d").
      val patterns = topic.map { Regex("\\b" + Regex.escape(it) + if (it.length <= 2) "\\b" else "", RegexOption.IGNORE_CASE) }
      val needed = (topic.size + 1) / 2
      val kept = mutableListOf<WebResult>()
      for (page in found) {
        val shown = patterns.count { it.containsMatchIn(page.title + " " + page.text) }
        val named = patterns.any { it.containsMatchIn(page.title) }
        val firm = named || shown == topic.size
        if (shown >= needed && (firm || (kept.isEmpty() && !anyWord))) kept += page
        if (kept.size == WIKI_RESULTS) break
      }
      return kept
    }

    /** Pages in Wikipedia's order, without "may refer to" pages. */
    fun parseWikipedia(text: String): List<WebResult> {
      val query = json.parseToJsonElement(text).jsonObject["query"]?.jsonObject ?: return emptyList()
      val snippets = query["search"].array().associate { hit -> hit.obj().string("title").orEmpty() to plain(hit.obj().string("snippet").orEmpty()) }
      return query["pages"]
        .array()
        .map { it.obj() }
        .filter { it["pageprops"]?.jsonObject?.containsKey("disambiguation") != true }
        .sortedBy { it["index"]?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE }
        .mapNotNull { page ->
          val title = page.string("title") ?: return@mapNotNull null
          val url = page.string("fullurl") ?: "https://en.wikipedia.org/wiki/" + encode(title.replace(' ', '_'))
          // Pronunciations are taken out of the opening, leaving "( or )" behind.
          val intro = page.string("extract").orEmpty().replace(EMPTY_BRACKETS, "").replace(Regex("\\s+"), " ").trim().clip(INTRO_CHARS)
          val snippet = snippets[title].orEmpty().clip(SNIPPET_CHARS)
          // The passage that matched, unless it is the opening already given.
          val passage = snippet.takeIf { it.isNotEmpty() && !squash(intro).contains(squash(it).take(40)) }
          val said = listOfNotNull(intro.takeIf { it.isNotEmpty() }, passage?.let { "… $it …" }).joinToString(" ")
          if (said.isEmpty()) null else WebResult(WIKIPEDIA, title, url, said)
        }
    }

    /** Products in the order found, only those whose label adds up, one of each. */
    fun parseFoodFacts(text: String): List<WebResult> {
      val hits = json.parseToJsonElement(text).jsonObject["hits"].array()
      val seen = mutableSetOf<String>()
      return hits.mapNotNull { element ->
        val hit = element.obj()
        val name = (hit.string("product_name") ?: hit.string("product_name_en"))?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val brand = brand(hit["brands"])
        val per100 = hit["nutriments"] as? JsonObject ?: return@mapNotNull null
        val kcal = per100.number("energy-kcal_100g")
        val protein = per100.number("proteins_100g")
        val carbs = per100.number("carbohydrates_100g")
        val fat = per100.number("fat_100g")
        if (kcal == null || protein == null || carbs == null || fat == null || !believable(kcal, protein, carbs, fat)) return@mapNotNull null
        val title = if (brand == null || name.contains(brand, ignoreCase = true)) name else "$name ($brand)"
        if (!seen.add(title.lowercase(Locale.ROOT))) return@mapNotNull null
        val code = hit.string("code") ?: return@mapNotNull null
        // No pack size: given "pack 20g" after the figures per 100 g, the model read them as per pack.
        WebResult(
          FOOD_FACTS,
          title,
          "https://world.openfoodfacts.org/product/${encode(code)}",
          "per 100 g: ${kcal.roundToInt()} kcal, protein ${grams(protein)} g, carbs ${grams(carbs)} g, fat ${grams(fat)} g",
        )
      }
    }

    /**
     * Whether a label's calories fit its protein, carbs and fat. Labels are typed in by
     * volunteers, and one Parle-G entry claims 3.4 kcal per 100 g: better left out than repeated.
     */
    internal fun believable(kcal: Double, protein: Double, carbs: Double, fat: Double): Boolean {
      if (listOf(kcal, protein, carbs, fat).any { it < 0 } || protein + carbs + fat > 101 || kcal > 950) return false
      val worked = 4 * protein + 4 * carbs + 9 * fat
      return abs(kcal - worked) <= max(30.0, 0.25 * max(kcal, worked))
    }

    /** Open Food Facts gives brands as "A, B" or as a list tagged by language ("xx:Amul"). The first one. */
    private fun brand(value: JsonElement?): String? {
      val first =
        when (value) {
          is JsonArray -> value.firstOrNull()?.let { (it as? JsonPrimitive)?.content }
          is JsonPrimitive -> value.content.split(',').firstOrNull()
          else -> null
        }
      return first?.replace(Regex("^[a-z]{2}:"), "")?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
    }

    /** Search snippets come as HTML: tags out, the common entities back to characters. */
    internal fun plain(html: String): String =
      html
        .replace(Regex("<[^>]*>"), "")
        .replace(Regex("&#(\\d+);")) { match -> match.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: "" }
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun String.clip(limit: Int): String = if (length <= limit) this else take(limit).substringBeforeLast(' ').trimEnd(',', ';', ':') + "…"

    private fun squash(text: String) = text.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    private fun grams(value: Double): String = String.format(Locale.US, "%.1f", value).removeSuffix(".0")

    private fun Double.roundToInt(): Int = Math.round(this).toInt()

    private fun JsonElement?.array(): List<JsonElement> = (this as? JsonArray).orEmpty()

    private fun JsonElement.obj(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }
  }
}

/** Plain HTTPS GETs, with a name the services can tell the app by. Nothing about the user is sent. */
class HttpWebPages @Inject constructor() : WebPages {
  override suspend fun get(url: String): String =
    runInterruptible(Dispatchers.IO) {
      val connection = URL(url).openConnection() as HttpURLConnection
      try {
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.setRequestProperty("User-Agent", "BodyFitness-Android/${BuildConfig.VERSION_NAME}")
        connection.setRequestProperty("Accept", "application/json")
        val code = connection.responseCode
        if (code != HttpURLConnection.HTTP_OK) throw HttpStatusException(code)
        connection.inputStream.bufferedReader().use { reader ->
          val text = CharArray(MAX_CHARS + 1).let { buffer -> String(buffer, 0, reader.readFully(buffer)) }
          if (text.length > MAX_CHARS) throw IOException("The answer was too long")
          text
        }
      } catch (missing: UnknownHostException) {
        throw IOException("No connection", missing)
      } finally {
        connection.disconnect()
      }
    }

  private fun java.io.Reader.readFully(buffer: CharArray): Int {
    var total = 0
    while (total < buffer.size) {
      val read = read(buffer, total, buffer.size - total)
      if (read < 0) break
      total += read
    }
    return total
  }

  private companion object {
    const val TIMEOUT_MS = 8_000
    /** A search answer is a few kilobytes; anything far bigger is not one. */
    const val MAX_CHARS = 512 * 1024
  }
}
