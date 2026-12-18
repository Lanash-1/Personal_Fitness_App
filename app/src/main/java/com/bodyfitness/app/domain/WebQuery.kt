package com.bodyfitness.app.domain

/**
 * Turns a chat message into the words a web search is run with.
 *
 * Only these words leave the phone, and the user is shown them, so they should be the topic and
 * nothing else: "is creatine safe for my kidneys?" becomes "creatine safe kidneys". Wikipedia
 * also only finds pages that contain every word searched, so filler would sink the search.
 */
object WebQuery {

  /** The words to search for, in the order they were said, at most [MAX_WORDS]. Empty if nothing is left to search. */
  fun words(text: String): List<String> =
    text
      .lowercase()
      .replace('\u2019', '\'')
      .split(Regex("[^\\p{L}\\p{N}']+"))
      .map { it.trim('\'').removeSuffix("'s") }
      // What still has an apostrophe is a contraction ("don't", "isn't"): how it is asked, not what about.
      .filter { it.isNotEmpty() && '\'' !in it && it !in FILLER && it !in UNITS && !AMOUNT.matches(it) }
      .distinct()
      .take(MAX_WORDS)

  /** True if [words] ask about what is in a food: then food labels are searched as well. */
  fun aboutNutrition(words: List<String>): Boolean = words.any { it in NUTRITION }

  /** [words] without the nutrition terms, which name no food and would only narrow a food search. */
  fun foodWords(words: List<String>): List<String> = words.filterNot { it in NUTRITION }

  const val MAX_WORDS = 8

  /** Numbers and amounts ("2", "100g", "30ml"), which no page title or food name is searched by. */
  private val AMOUNT = Regex("\\d+(?:[.,]\\d+)?[a-z]{0,4}")

  /** Units written apart from their number ("30 g"). Other single letters stay: "vitamin d". */
  private val UNITS = setOf("g", "gm", "gms", "kg", "kgs", "mg", "ml", "l", "cup", "cups", "tbsp", "tsp", "x")

  private val NUTRITION =
    setOf(
      "calorie", "calories", "kcal", "cal", "cals", "energy", "protein", "proteins", "carb", "carbs", "carbohydrate", "carbohydrates",
      "fat", "fats", "sugar", "sugars", "fibre", "fiber", "salt", "sodium", "macro", "macros", "nutrition", "nutritional", "nutrient",
      "nutrients", "ingredient", "ingredients", "label", "healthy",
    )

  /** Words that say how something is asked, not what about. */
  private val FILLER =
    setOf(
      // Articles, pronouns, the verbs "to be" and "to do"
      "a", "an", "the", "i", "i'm", "im", "i've", "ive", "i'd", "me", "my", "mine", "myself", "we", "us", "our", "you", "your", "it", "its", "it's",
      "this", "that", "these", "those", "there", "here", "is", "are", "was", "were", "be", "been", "being", "am", "do", "does", "did", "doing",
      "have", "has", "had", "having", "get", "got", "getting",
      // Questions
      "what", "what's", "whats", "which", "who", "whom", "whose", "why", "how", "how's", "when", "where", "can", "could", "should", "would",
      "will", "shall", "may", "might", "must",
      // Small words
      "of", "in", "on", "at", "to", "for", "from", "by", "with", "about", "into", "onto", "over", "as", "and", "or", "but", "if", "so", "than",
      "then", "too", "very", "just", "also", "any", "some", "much", "many", "more", "most", "less", "per", "each", "every", "all", "not",
      "no", "yes", "really", "actually", "exactly", "kind", "sort", "lot", "lots", "bit", "like",
      // Asking and searching
      "please", "pls", "tell", "know", "explain", "give", "show", "find", "search", "look", "lookup", "up", "google", "web", "internet",
      "online", "wikipedia", "info", "information", "details", "need", "want", "okay", "ok", "hey", "hi", "hello", "coach", "thanks", "thank",
      // Eating, as asked about, not as a topic
      "eat", "eating", "ate", "take", "taking", "good", "bad", "better", "best",
    )
}
