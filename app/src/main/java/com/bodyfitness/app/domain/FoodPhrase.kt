package com.bodyfitness.app.domain

/** One food as someone mentioned it: "2 cups of rice" is quantity 2, unit cup, name rice. */
data class FoodMention(val quantity: Double?, val unit: String?, val name: String)

/** Reads amounts and names out of the way people say what they ate. No food knowledge here. */
object FoodPhrase {
  private val NUMBER_WORDS =
    mapOf(
      "a" to 1.0, "an" to 1.0, "one" to 1.0, "single" to 1.0, "two" to 2.0, "couple" to 2.0, "double" to 2.0, "three" to 3.0,
      "four" to 4.0, "five" to 5.0, "six" to 6.0, "seven" to 7.0, "eight" to 8.0, "nine" to 9.0, "ten" to 10.0, "eleven" to 11.0,
      "twelve" to 12.0, "half" to 0.5, "quarter" to 0.25, "½" to 0.5, "¼" to 0.25, "¾" to 0.75,
    )

  /** What people say, mapped to the unit name used in [Food.portions]. */
  private val UNITS: Map<String, String> = buildMap {
    fun unit(name: String, vararg said: String) = said.forEach { put(it, name) }
    unit("g", "g", "gm", "gms", "gram", "grams", "gr")
    unit("kg", "kg", "kgs", "kilo", "kilos")
    unit("ml", "ml", "mls")
    unit("l", "l", "litre", "litres", "liter", "liters")
    unit("piece", "piece", "pieces", "pc", "pcs", "nos", "no", "number", "numbers", "whole")
    unit("cup", "cup", "cups", "katori", "katoris")
    unit("bowl", "bowl", "bowls")
    unit("plate", "plate", "plates")
    unit("glass", "glass", "glasses", "tumbler", "tumblers")
    unit("tbsp", "tbsp", "tbsps", "tablespoon", "tablespoons", "spoon", "spoons", "spoonful", "spoonfuls")
    unit("tsp", "tsp", "tsps", "teaspoon", "teaspoons")
    unit("ladle", "ladle", "ladles", "karandi")
    unit("slice", "slice", "slices")
    unit("scoop", "scoop", "scoops")
    unit("handful", "handful", "handfuls")
    unit("serving", "serving", "servings", "portion", "portions", "helping", "helpings")
    unit("packet", "packet", "packets", "pack", "packs", "pkt")
    unit("can", "can", "cans")
    unit("bottle", "bottle", "bottles")
    unit("small", "small")
    unit("medium", "medium")
    unit("large", "large", "big")
  }

  /** Words that open a sentence about eating and say nothing about the food. */
  private val LEAD_INS =
    setOf("i", "we", "i've", "ive", "have", "had", "having", "ate", "eaten", "drank", "took", "finished", "just", "also", "already", "then", "today", "yesterday", "please", "log", "add", "record", "save", "note", "and")

  private val MEAL_PHRASE =
    Regex("\\b(?:(?:for|at|as|during|in)\\s+(?:my\\s+|the\\s+)?|this\\s+|last\\s+)?(breakfast|lunch|dinner|supper|snacks?|brunch|morning|afternoon|evening|night|tonight)\\b")
  private val DAY_WORD = Regex("\\b(?:today|yesterday)\\b")
  private val FRACTION = Regex("(\\d+)\\s*/\\s*(\\d+)")
  private val NUMBER = Regex("\\d+(?:\\.\\d+)?")
  private val NUMBER_WITH_UNIT = Regex("(\\d+(?:\\.\\d+)?)([a-z]+)")

  private val EATING =
    Regex("^(?:(?:today|yesterday|this morning|just now)[, ]+)?(?:(?:i|we)\\s+)?(?:(?:just|also|have|already)\\s+|i've\\s+|ive\\s+)*(?:had|ate|eaten|drank|took|finished)\\b|^(?:please\\s+)?(?:log|add|record|save|note)\\b")

  /** Anything that makes a sentence a question, a plan or a denial rather than a plain report. */
  private val DOUBT =
    Regex("\\?|n't\\b|\\b(?:should|shall|can|could|would|will|may|might|if|whether|what|which|how|why|when|is it|not|never|no|instead|skip|skipped|want|wanna|going to|gonna|plan|planning|tomorrow|later|maybe|or|ago|last|usually|always|every|before|about to|thinking)\\b")

  /**
   * True if [text] is a plain report of having eaten or a request to log food, such as "I had
   * 2 idli and a coffee" or "log 3 chapati". False for anything that could be a question, a
   * plan or a denial: those need to be understood, not pattern-matched.
   */
  fun statesEating(text: String): Boolean {
    val said = text.trim().lowercase().replace('\u2019', '\'')
    return EATING.containsMatchIn(said) && !DOUBT.containsMatchIn(said)
  }

  /** True if the sentence is about the day before: "yesterday I had", "2 dosa yesterday". */
  fun saysYesterday(text: String): Boolean = Regex("\\byesterday\\b").containsMatchIn(text.lowercase())

  /** The meal a sentence names ("for breakfast", "tonight"), if it names one. */
  fun mealIn(text: String): MealType? =
    when (MEAL_PHRASE.find(text.lowercase())?.groupValues?.get(1)) {
      "breakfast", "brunch", "morning" -> MealType.BREAKFAST
      "lunch", "afternoon" -> MealType.LUNCH
      "snack", "snacks", "evening" -> MealType.SNACK
      "dinner", "supper", "night", "tonight" -> MealType.DINNER
      else -> null
    }

  /** The parts of a sentence that each name one food: "I had 2 idli, a vada" gives two. */
  fun parts(text: String): List<String> {
    // Which meal and which day are read elsewhere; here they would only look like food names.
    val cleaned = DAY_WORD.replace(MEAL_PHRASE.replace(text.lowercase().replace(Regex("[.!?]+(\\s|$)"), " "), " "), " ")
    return cleaned.split(',', ';', '\n').map { part -> part.trim().split(Regex("\\s+")).dropWhile { it in LEAD_INS }.joinToString(" ") }.filter { it.isNotBlank() }
  }

  /** "idli and sambar" as two foods. Used only when the whole is not itself a food. */
  fun split(part: String): List<String> = part.split(Regex("\\s+(?:and|with|plus|&|\\+)\\s+")).map { it.trim() }.filter { it.isNotBlank() }

  /** Reads "2 idli", "200 g rice", "a glass of milk" or "half plate biryani". */
  fun mention(part: String): FoodMention {
    val words = words(part)
    if (words.isEmpty()) return FoodMention(null, null, "")
    var index = 0
    var quantity: Double? = null
    var unit: String? = null

    val joined = NUMBER_WITH_UNIT.matchEntire(words[0])
    val fraction = FRACTION.matchEntire(words[0])
    when {
      // "200g rice"
      joined != null && joined.groupValues[2] in UNITS -> {
        quantity = joined.groupValues[1].toDouble()
        unit = UNITS[joined.groupValues[2]]
        index = 1
      }
      fraction != null && fraction.groupValues[2].toDouble() > 0 -> {
        quantity = fraction.groupValues[1].toDouble() / fraction.groupValues[2].toDouble()
        index = 1
      }
      NUMBER.matches(words[0]) -> {
        quantity = words[0].toDouble()
        index = 1
      }
      // "a", "an" and the rest only count when a food follows them.
      words[0] in NUMBER_WORDS && words.size > 1 -> {
        quantity = NUMBER_WORDS[words[0]]
        index = 1
        // "half a cup", "a couple of"
        if (index < words.size - 1 && (words[index] == "a" || words[index] == "an")) index++
        if (index < words.size - 1 && words[index] in setOf("couple", "half")) quantity = quantity!! * NUMBER_WORDS.getValue(words[index++])
      }
    }
    if (quantity != null && unit == null && index < words.size - 1 && words[index] in UNITS) unit = UNITS[words[index++]]
    if (index < words.size - 1 && words[index] == "of") index++
    return FoodMention(quantity, unit, words.drop(index).joinToString(" "))
  }

  /**
   * The same mention read with the amount at the end, "idli 2" or "rice 200 g". Null if it does
   * not end in an amount. Kept apart from [mention] because of names like "chicken 65".
   */
  fun amountLast(mention: FoodMention): FoodMention? {
    if (mention.quantity != null) return null
    val words = words(mention.name)
    if (words.size < 2) return null
    val last = words.last()
    val joined = NUMBER_WITH_UNIT.matchEntire(last)
    return when {
      joined != null && joined.groupValues[2] in UNITS -> FoodMention(joined.groupValues[1].toDouble(), UNITS[joined.groupValues[2]], words.dropLast(1).joinToString(" "))
      NUMBER.matches(last) -> FoodMention(last.toDouble(), null, words.dropLast(1).joinToString(" "))
      words.size >= 3 && last in UNITS && NUMBER.matches(words[words.size - 2]) ->
        FoodMention(words[words.size - 2].toDouble(), UNITS[last], words.dropLast(2).joinToString(" "))
      else -> null
    }
  }

  /** True for a word that is only a measure, such as "cup": not something to look up as a food. */
  fun isMeasure(word: String): Boolean = word in UNITS

  /**
   * The ways to cut a run of foods that has no commas, at its amounts: "2 idli 1 vada" as
   * "2 idli" + "1 vada", "idli 2 vada 1" as "idli 2" + "vada 1". Fewest cuts first, because a
   * number can also belong to a name ("chicken 65"); the caller takes the first way in which
   * every piece is a food. Empty when there is nothing to cut.
   */
  fun cuts(part: String): List<List<String>> {
    val words = words(part)
    if (words.size < 3) return emptyList()
    fun amount(word: String) = NUMBER.matches(word) || FRACTION.matches(word) || NUMBER_WITH_UNIT.matchEntire(word)?.let { it.groupValues[2] in UNITS } == true
    val points =
      if (amount(words[0]) || words[0] in NUMBER_WORDS) {
        // Amounts lead: a new food starts at each later amount.
        (2 until words.size).filter { amount(words[it]) || words[it] in COUNTING }
      } else {
        // Amounts trail: a food ends after each amount and its measure.
        (1 until words.size).filter { amount(words[it]) }.map { if (it + 1 < words.size && words[it + 1] in UNITS) it + 2 else it + 1 }.filter { it < words.size }
      }
    val usable = points.distinct().take(MAX_CUTS)
    if (usable.isEmpty()) return emptyList()
    val ways = mutableListOf<List<Int>>()
    for (mask in 1 until (1 shl usable.size)) ways += usable.filterIndexed { bit, _ -> mask and (1 shl bit) != 0 }
    return ways
      .sortedBy { it.size }
      .map { way -> (listOf(0) + way + words.size).zipWithNext { from, to -> words.subList(from, to).joinToString(" ") } }
  }

  /** Number words that can start the next food in a run: "two idli one vada". */
  private val COUNTING = setOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")
  private const val MAX_CUTS = 5

  private fun words(text: String): List<String> =
    text
      .lowercase()
      .replace(Regex("[()\\[\\]:=-]"), " ")
      // "2x idli", "idli x2", "2 x idli"
      .replace(Regex("(\\d)\\s*x\\b"), "$1 ")
      .replace(Regex("\\bx\\s*(\\d)"), "$1")
      .trim()
      .split(Regex("\\s+"))
      .filter { it.isNotEmpty() }
}

/**
 * A food and how much of it.
 *
 * @param assumed true when no amount was said and one usual portion was taken for granted.
 */
data class FoodChoice(val food: Food, val quantity: Double, val portion: Portion, val assumed: Boolean = false) {
  val grams: Double
    get() = quantity * portion.grams

  val nutrients: Nutrients
    get() = food.nutrients(grams)
}

/** What a sentence about eating came to. */
data class FoodMatch(
  val items: List<FoodChoice>,
  /** Names no food was found for. */
  val unknown: List<String>,
  /** Names that could be several foods, with the candidates. */
  val unclear: Map<String, List<Food>>,
  val meal: MealType?,
  /** Foods given by weight whose weight is not known: they can only be counted in servings. */
  val unweighed: List<String> = emptyList(),
)

/** Turns what someone says they ate into foods and amounts from the catalogue. */
class FoodMatcher(private val index: FoodIndex, private val taste: FoodTaste = FoodTaste()) {
  /** What one piece of a sentence came to. */
  private sealed interface Reading

  /** @param exact the words given are the food's own name, not merely the closest fit. */
  private data class Found(val choice: FoodChoice, val exact: Boolean, val name: String) : Reading

  private data class Unclear(val name: String, val options: List<Food>) : Reading

  /** [name] is blank when the piece held no name at all, only an amount or a measure. */
  private data class Unknown(val name: String) : Reading

  /** A weight was given for a food that is only known by the serving. */
  private data class Unweighed(val name: String) : Reading

  fun match(text: String): FoodMatch {
    val items = mutableListOf<FoodChoice>()
    val unknown = mutableListOf<String>()
    val unclear = linkedMapOf<String, List<Food>>()
    val unweighed = mutableListOf<String>()

    fun record(reading: Reading) {
      when (reading) {
        is Found -> items += reading.choice
        is Unclear -> unclear[reading.name] = reading.options
        is Unknown -> if (reading.name.isNotBlank()) unknown += reading.name
        is Unweighed -> unweighed += reading.name
      }
    }

    for (part in FoodPhrase.parts(text)) {
      val pieces = FoodPhrase.split(part)
      if (pieces.size >= 2) {
        // "coffee with milk and sugar" is one food; "vada and sambar" is two, even though
        // "vada sambar" is a dish. Only a name that itself says "and" keeps the words together.
        val whole = read(part)
        if (whole is Found && whole.exact && FoodIndex.isCalled(whole.choice.food, whole.name)) {
          items += whole.choice
          continue
        }
      }
      for (piece in pieces) place(piece).forEach(::record)
    }
    return FoodMatch(items, unknown, unclear, FoodPhrase.mealIn(text), unweighed)
  }

  /**
   * One piece between commas and "and"s. Usually one food, but people also run foods together:
   * "2 idli 1 vada", "idli sambar". A food's own name always wins over cutting the piece up,
   * and cutting it into foods' own names wins over a loose match for the whole.
   */
  private fun place(piece: String): List<Reading> {
    val whole = read(piece)
    if (whole is Found && whole.exact) return listOf(whole)
    return byAmounts(piece) ?: byNames(piece) ?: listOf(whole)
  }

  /** Reads [piece] as a single food with an amount before or after it. */
  private fun read(piece: String): Reading {
    // A name that starts with a number word ("half boil") is a name, not an amount.
    val whole = index.lookup(piece, taste)
    if (whole.exact && whole.best != null) return Found(FoodChoice(whole.best, 1.0, whole.best.defaultPortion, assumed = true), exact = true, name = piece)
    val first = FoodPhrase.mention(piece)
    if (first.name.isBlank() || FoodPhrase.isMeasure(first.name)) return Unknown("")
    var mention = first
    var found = index.lookup(mention.name, taste)
    if (!found.exact) {
      val other = FoodPhrase.amountLast(first)
      val otherFound = other?.let { index.lookup(it.name, taste) }
      if (other != null && otherFound?.best != null && (otherFound.exact || found.best == null)) {
        mention = other
        found = otherFound
      }
    }
    val food = found.best ?: return Unknown(first.name)
    if (!found.sure) return Unclear(mention.name, found.options)
    if (mention.unit in WEIGHTS && !food.weighable) return Unweighed(food.name)
    return Found(FoodChoice(food, mention.quantity ?: 1.0, portionFor(food, mention.unit), assumed = mention.quantity == null), found.exact, mention.name)
  }

  /** "2 idli 1 vada 1 coffee": several foods, each with its amount. Null if [piece] is not that. */
  private fun byAmounts(piece: String): List<Reading>? {
    val ways = FoodPhrase.cuts(piece)
    for (way in ways) {
      val readings = way.map(::read)
      if (readings.all { it is Found }) return readings
    }
    // Something in the run is not a food. Cut at every amount, so the rest is still placed and
    // the missing one is named, unless that leaves pieces that are no name at all.
    val readings = ways.lastOrNull()?.map(::read) ?: return null
    return readings.takeIf { all -> all.any { it is Found } && all.none { it is Unknown && it.name.isBlank() } }
  }

  /**
   * "2 idli sambar chutney": a main dish followed by what it was eaten with. Only when every
   * word belongs to a food's own name, the first is a main and the rest are sides, because
   * "paneer dosa" or "oats idli" is one dish this list may not have, not two it does.
   */
  private fun byNames(piece: String): List<Reading>? {
    val mention = FoodPhrase.mention(piece)
    val words = mention.name.split(' ').filter { it.isNotBlank() }
    if (words.size < 2) return null
    val foods = mutableListOf<Food>()
    var start = 0
    while (start < words.size) {
      var end = words.size
      var food: Food? = null
      while (end > start && food == null) {
        food = index.lookup(words.subList(start, end).joinToString(" "), taste).takeIf { it.exact }?.best
        if (food == null) end--
      }
      foods += food ?: return null
      start = end
    }
    if (foods.size < 2 || foods.first().category !in MAINS || foods.drop(1).any { it.category !in SIDES }) return null
    return foods.mapIndexed { position, food ->
      val choice =
        if (position == 0) FoodChoice(food, mention.quantity ?: 1.0, portionFor(food, mention.unit), assumed = mention.quantity == null)
        else FoodChoice(food, 1.0, food.defaultPortion, assumed = true)
      Found(choice, exact = true, name = food.name)
    }
  }

  companion object {
    private val WEIGHTS = setOf("g", "kg", "ml", "l")
    private val MAINS = setOf(FoodCategory.STAPLE, FoodCategory.TIFFIN, FoodCategory.RICE_DISH)
    private val SIDES = setOf(FoodCategory.CURRY, FoodCategory.VEG_SIDE, FoodCategory.EXTRA, FoodCategory.NON_VEG, FoodCategory.EGG, FoodCategory.DAIRY)

    /** Rough sizes for measures a food does not list, so "a tablespoon of ghee" still works. */
    private val GENERIC = mapOf("tsp" to 5.0, "tbsp" to 15.0, "ladle" to 75.0, "cup" to 150.0, "glass" to 250.0, "bowl" to 250.0, "handful" to 30.0)

    /** The portion [unit] means for [food]; the food's usual one when the unit does not fit it. */
    fun portionFor(food: Food, unit: String?): Portion =
      when (unit) {
        null -> food.defaultPortion
        "g" -> Portion.GRAM
        "kg" -> Portion("kg", 1000.0)
        "ml" -> Portion("ml", 1.0)
        "l" -> Portion("l", 1000.0)
        else ->
          food.portions.firstOrNull { it.name == unit }
            ?: food.portions.firstOrNull { it.name.substringAfterLast(' ') == unit }
            ?: GENERIC[unit]?.let { Portion(unit, it) }
            ?: food.defaultPortion
      }
  }
}
