package com.bodyfitness.app.domain

/**
 * Finds exercises by what people call them. The catalogue is small enough (under a thousand
 * entries) that scoring every one in memory is instant and gives far better ordering than a
 * database text index: "squat" should offer the squat, not forty obscure variations first.
 */
class ExerciseIndex(val exercises: List<Exercise>) {

  private class Entry(val exercise: Exercise) {
    val nameTokens = tokens(exercise.name)
    val aliasPhrases = exercise.aliases.split(',').map { tokens(it) }.filter { it.isNotEmpty() }
    val aliasTokens = aliasPhrases.flatten().toSet()
    val muscleTokens = exercise.muscles.flatMap { tokens(it) }.toSet()
    val gearTokens = if (exercise.gear.isEmpty()) setOf("bodyweight") else exercise.gear.flatMap { tokens(it.name.replace('_', ' ')) }.toSet()
  }

  private val entries = exercises.map(::Entry)
  private val byId = exercises.associateBy { it.id }

  operator fun get(id: String): Exercise? = byId[id]

  /** Exercises shortlisted for generated plans. */
  val staples: List<Exercise> = exercises.filter { it.rank != null && it.pattern != null }

  /**
   * @param boost extra score for an exercise that already matches, used to prefer the ones in
   *   the user's plan.
   * @return the best matches first. Every word of [query] must match. An empty query lists
   *   everything that passes [filter], the shortlisted exercises first.
   */
  fun search(query: String, limit: Int = 30, filter: (Exercise) -> Boolean = { true }, boost: (Exercise) -> Double = { 0.0 }): List<Exercise> {
    val words = words(query)
    if (words.isEmpty()) {
      return exercises
        .filter(filter)
        .sortedWith(compareBy<Exercise> { it.rank == null }.thenBy { it.pattern?.ordinal ?: Int.MAX_VALUE }.thenBy { it.rank ?: 0 }.thenBy { it.name })
        .take(limit)
    }
    return entries
      .asSequence()
      .filter { filter(it.exercise) }
      .mapNotNull { entry -> score(entry, words)?.let { entry.exercise to it + boost(entry.exercise) } }
      .sortedWith(compareByDescending<Pair<Exercise, Double>> { it.second }.thenBy { it.first.name })
      .take(limit)
      .map { it.first }
      .toList()
  }

  private fun score(entry: Entry, words: List<String>): Double? {
    var total = 0.0
    for (word in words) {
      val best =
        maxOf(
          matchIn(entry.nameTokens, word, exact = 10.0, prefix = 6.0),
          matchIn(entry.aliasTokens, word, exact = 7.0, prefix = 4.0),
          matchIn(entry.gearTokens, word, exact = 3.0, prefix = 2.0),
          matchIn(entry.muscleTokens, word, exact = 3.0, prefix = 2.0),
        )
      if (best == 0.0) return null
      total += best
    }
    // Being exactly what was typed beats everything else.
    if (entry.nameTokens == words) total += 60.0 else if (entry.aliasPhrases.any { it == words }) total += 40.0
    entry.exercise.rank?.let { total += (4.0 - it * 0.2).coerceAtLeast(1.0) }
    // Among equals, the plainer name: "Barbell Curl" before "Barbell Curls Lying Against An Incline".
    total -= entry.nameTokens.size * 0.4
    return total
  }

  private fun matchIn(tokens: Collection<String>, word: String, exact: Double, prefix: Double): Double =
    when {
      word in tokens -> exact
      word.length >= 2 && tokens.any { it.startsWith(word) } -> prefix
      else -> 0.0
    }

  companion object {
    private val SEPARATORS = Regex("[^a-z0-9]+")
    private val FILLER = setOf("the", "a", "an", "with", "on", "of", "and", "for", "my", "some", "exercise")

    /** Whether [query] is this exercise's own name, give or take plurals, case and punctuation. */
    fun isNamed(exercise: Exercise, query: String): Boolean = tokens(exercise.name) == words(query)

    /** The words of a query that carry meaning. */
    private fun words(query: String): List<String> = tokens(query).let { all -> all.filter { it !in FILLER }.ifEmpty { all } }

    /** Lower-case words with plurals folded together: "Push-Ups" -> [push, up]. */
    fun tokens(text: String): List<String> = text.lowercase().split(SEPARATORS).filter { it.isNotEmpty() }.map(::singular)

    private fun singular(word: String): String =
      when {
        word.length > 4 && (word.endsWith("ches") || word.endsWith("shes") || word.endsWith("sses") || word.endsWith("xes")) -> word.dropLast(2)
        word.length >= 3 && word.endsWith("s") && !word.endsWith("ss") && !word.endsWith("us") -> word.dropLast(1)
        else -> word
      }
  }
}
