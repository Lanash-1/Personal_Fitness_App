package com.bodyfitness.app.domain

import java.util.Collections

/**
 * What is known about the person looking for a food. It orders close matches and settles what
 * a general word means for them; it never hides a food or overrides one named outright.
 */
data class FoodTaste(val recentIds: Set<String> = emptySet(), val diet: Diet? = null) {
  fun allows(food: Food): Boolean = diet == null || diet.allows(food.diet)
}

/**
 * Finds foods by what people call them. Indian food names are spelled a dozen ways in English
 * (idli, idly, iddli; kuzhambu, kulambu), so words are compared by sound rather than by letter,
 * and one slip of the finger is forgiven in longer words.
 */
class FoodIndex(val foods: List<Food>) {
  private class Entry(val food: Food) {
    // Without filler words, like the queries they are compared with: "Coffee with milk and
    // sugar" has to equal what "coffee with milk and sugar" is reduced to.
    val nameTokens = words(food.name)
    val aliasPhrases = food.aliases.split(',').map { words(it) }.filter { it.isNotEmpty() }
    val aliasTokens = aliasPhrases.flatten().toSet()
  }

  /** What a spoken or typed name most likely refers to. */
  data class Lookup(
    /** Null when nothing matches at all. */
    val best: Food?,
    /** True when the name given is exactly this food's name or one of its other names. */
    val exact: Boolean,
    /** False when [best] is only one of several equally likely foods, listed in [options]. */
    val sure: Boolean,
    val options: List<Food>,
  )

  private val entries = foods.map(::Entry)
  private val byId = foods.associateBy { it.id }
  private val entryById = entries.associateBy { it.food.id }

  /** True if [text] names [food]: its name or one of its other names occurs in it, by sound. */
  fun names(text: String, food: Food): Boolean {
    val entry = entryById[food.id] ?: return false
    val said = words(text)
    return (entry.aliasPhrases + listOf(entry.nameTokens)).any { phrase -> phrase.isNotEmpty() && Collections.indexOfSubList(said, phrase) >= 0 }
  }

  operator fun get(id: String): Food? = byId[id]

  /**
   * @return the best matches first, with what the user eats often ahead and what their diet
   *   leaves out behind. Every word of [query] must match. An empty query lists the everyday
   *   foods first.
   */
  fun search(query: String, limit: Int = 30, taste: FoodTaste = FoodTaste()): List<Food> =
    ranked(query) { tilt(it, taste) + if (taste.allows(it)) 0.0 else OUTSIDE_DIET }.take(limit).map { it.first.food }

  /**
   * Resolves a name to one food, or says that it cannot tell which is meant.
   *
   * A food named outright is that food, whatever the user's diet: they know what they ate.
   * The diet decides only what a general word stands for ("biryani" for a vegetarian is the
   * vegetable one) and which loose matches are worth offering.
   */
  fun lookup(name: String, taste: FoodTaste = FoodTaste()): Lookup {
    val nothing = Lookup(null, exact = false, sure = false, options = emptyList())
    val words = words(name)
    if (words.isEmpty()) return nothing
    val hits = ranked(name) { tilt(it, taste) }
    val best = hits.firstOrNull() ?: return nothing
    val exact = best.first.nameTokens == words || best.first.aliasPhrases.any { it == words }

    if (exact && taste.allows(best.first.food)) return Lookup(best.first.food, exact = true, sure = true, options = options(hits))
    if (exact) {
      // The usual meaning of the word is off the user's diet. If the word is part of the name
      // of dishes they do eat, they mean one of those; if not, they mean what they said.
      val theirs = hits.filter { taste.allows(it.first.food) && it.first.nameTokens.containsAll(words) }
      if (theirs.isEmpty()) return Lookup(best.first.food, exact = true, sure = true, options = options(hits))
      val settled = clear(theirs)
      return Lookup(theirs.first().first.food, exact = settled, sure = settled, options = options(theirs))
    }

    // Only a loose match. One the diet leaves out is never assumed, only offered.
    val theirs = hits.filter { taste.allows(it.first.food) }
    if (theirs.isEmpty()) return Lookup(best.first.food, exact = false, sure = false, options = options(hits))
    return Lookup(theirs.first().first.food, exact = false, sure = clear(theirs), options = options(theirs + (hits - theirs.toSet())))
  }

  private fun clear(hits: List<Pair<Entry, Double>>): Boolean = hits.size == 1 || hits[0].second - hits[1].second >= CLEAR_LEAD

  private fun options(hits: List<Pair<Entry, Double>>): List<Food> = hits.take(OPTIONS).map { it.first.food }

  private fun tilt(food: Food, taste: FoodTaste): Double = if (food.id in taste.recentIds) EATEN_LATELY else 0.0

  private fun ranked(query: String, extra: (Food) -> Double): List<Pair<Entry, Double>> {
    val words = words(query)
    if (words.isEmpty()) {
      return entries.sortedWith(compareBy<Entry> { it.food.rank ?: Int.MAX_VALUE }.thenBy { it.food.name }).map { it to 0.0 }
    }
    return entries
      .mapNotNull { entry -> score(entry, words)?.let { entry to it + extra(entry.food) } }
      .sortedWith(compareByDescending<Pair<Entry, Double>> { it.second }.thenBy { it.first.food.name })
  }

  private fun score(entry: Entry, words: List<String>): Double? {
    var total = 0.0
    for (word in words) {
      val best = maxOf(matchIn(entry.nameTokens, word, exact = 10.0, prefix = 6.0, near = 4.0), matchIn(entry.aliasTokens, word, exact = 8.0, prefix = 4.0, near = 3.0))
      if (best == 0.0) return null
      total += best
    }
    // Being exactly what was typed beats everything else.
    if (entry.nameTokens == words) total += 60.0 else if (entry.aliasPhrases.any { it == words }) total += 45.0
    if (entry.food.rank == 1) total += 6.0
    // The user's own foods are few and were added on purpose.
    if (entry.food.custom) total += 3.0
    // Among equals, the plainer name: "Idli" before "Podi idli".
    total -= entry.nameTokens.size * 0.4
    return total
  }

  private fun matchIn(tokens: Collection<String>, word: String, exact: Double, prefix: Double, near: Double): Double =
    when {
      word in tokens -> exact
      word.length >= 2 && tokens.any { it.startsWith(word) } -> prefix
      word.length >= 5 && tokens.any { oneEditApart(it, word) } -> near
      else -> 0.0
    }

  companion object {
    /** In a list of results, enough to put any food the user's diet allows ahead of one it does not. */
    private const val OUTSIDE_DIET = -100.0
    /** More than the head start an everyday food gets: what this user eats beats what most people eat. */
    private const val EATEN_LATELY = 8.0

    /**
     * True if [name] is, word for word, what [food] is called. Stricter than [Lookup.exact],
     * which ignores filler: "vada and sambar" is not the dish called "vada sambar".
     */
    fun isCalled(food: Food, name: String): Boolean {
      val said = tokens(name)
      return tokens(food.name) == said || food.aliases.split(',').any { tokens(it) == said }
    }

    private const val CLEAR_LEAD = 5.0
    private const val OPTIONS = 4
    private val SEPARATORS = Regex("[^a-z0-9]+")
    private val FILLER = setOf("the", "a", "an", "of", "some", "my", "for", "with", "and")

    /** The words of a query that carry meaning. */
    fun words(query: String): List<String> = raw(query).let { all -> all.filter { it !in FILLER }.ifEmpty { all } }.map(::sound)

    /** Lower-case words reduced to how they sound: "Iddlies" and "idly" both give [idli]. */
    fun tokens(text: String): List<String> = raw(text).map(::sound)

    private fun raw(text: String): List<String> = text.lowercase().split(SEPARATORS).filter { it.isNotEmpty() }

    /**
     * Folds the spellings people use for the same sound. It only has to be consistent, not
     * correct: both the food names and what the user types go through it.
     */
    internal fun sound(word: String): String {
      if (word.all { it.isDigit() }) return word
      var text = word
      if (text.length > 3 && text.endsWith("ies")) text = text.dropLast(3) + "i"
      if (text.length >= 4 && text.endsWith("s") && !text.endsWith("ss") && !text.endsWith("us")) text = text.dropLast(1)
      text =
        text
          .replace("aa", "a")
          .replace("ee", "i")
          .replace("oo", "u")
          .replace("th", "t")
          .replace("dh", "d")
          .replace("bh", "b")
          .replace("kh", "k")
          .replace("gh", "g")
          .replace("zh", "l")
          .replace("sh", "s")
          .replace('w', 'v')
      if (text.length > 3 && text.endsWith("ai")) text = text.dropLast(1)
      if (text.length > 2 && text.endsWith("y")) text = text.dropLast(1) + "i"
      // Doubled letters: "chappathi" and "chapati".
      val folded = StringBuilder()
      for (char in text) if (folded.isEmpty() || folded.last() != char) folded.append(char)
      return folded.toString()
    }

    /** True if the words differ by one letter added, dropped or changed. */
    internal fun oneEditApart(first: String, second: String): Boolean {
      val (short, long) = if (first.length <= second.length) first to second else second to first
      if (long.length - short.length > 1 || short == long) return false
      var i = 0
      while (i < short.length && short[i] == long[i]) i++
      return if (short.length == long.length) short.substring(i + 1) == long.substring(i + 1) else short.substring(i) == long.substring(i + 1)
    }
  }
}
