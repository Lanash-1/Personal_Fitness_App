package com.bodyfitness.app.domain

import java.text.Normalizer

/**
 * One thing the coach said it could see in a photo, with the foods from the list it may be.
 *
 * @param seen the coach's words for it, as it wrote them.
 * @param options what it may be, likeliest first, each with the amount to start from.
 * @param sure the coach named a food outright and did not hedge: the first option starts picked.
 */
data class SeenFood(val seen: String, val options: List<FoodChoice>, val sure: Boolean)

/**
 * Turns the coach's description of a photo into foods to tap.
 *
 * A small model tells rice from bread from curry, but not idli from puttu or parotta from
 * chapati, and asked for names it guesses with confidence. So each line it wrote becomes a short
 * list of dishes that look like what it described ("fried donut" offers medu vada), and the user
 * picks. Nothing here decides what was eaten, and every number comes from the food list.
 */
class PlateReader(private val index: FoodIndex, private val taste: FoodTaste = FoodTaste()) {

  /** The foods the coach listed in [reply], one per line it wrote as a list item. */
  fun read(reply: String): List<SeenFood> =
    reply.lines().mapNotNull { line -> BULLET.matchEntire(line.trim())?.groupValues?.get(1) }.flatMap(::place).filter { it.options.isNotEmpty() }

  /** One list item: usually one food, sometimes several named outright ("3 idli with sambar"). */
  private fun place(line: String): List<SeenFood> {
    val seen = line.replace("**", "").trim()
    val text = plain(seen)
    val unsure = DOUBT.containsMatchIn(text)
    val cleaned = HEDGES.replace(text, " ").replace(Regex("\\s+"), " ").trim()
    val main = cleaned.substringBefore('(').trim()
    val amount = amountIn(main)

    // A word like "curry" or "bread" is what the coach says when it cannot tell which: it
    // stands for everything that looks like that, not for the food the list files under it.
    val whole = index.lookup(amount.name, taste).takeIf { it.exact && !generic(amount.name) }?.best

    // "3 idli with sambar and chutney" is three foods; "curry with chickpeas" is one.
    val pieces = FoodPhrase.split(amount.name)
    if (whole == null && pieces.size >= 2) {
      val named = pieces.map { index.lookup(it, taste).takeIf { found -> found.exact }?.best }
      if (named.all { it != null }) {
        return named.mapIndexed { at, food ->
          val own = if (at == 0) amount else Mention(null, null, pieces[at])
          SeenFood(seen, candidates(pieces[at], pieces[at], food).map { choose(it, own) }, sure = !unsure)
        }
      }
    }

    val foods = candidates(cleaned, amount.name, whole)
    return listOf(SeenFood(seen, foods.map { choose(it, amount) }, sure = whole != null && !unsure && foods.firstOrNull()?.id == whole.id))
  }

  /**
   * The foods [text] may describe, likeliest first.
   *
   * @param name the description without its amount, "curry with chickpeas"
   * @param exactName the food [name] is the very name of, if any
   */
  private fun candidates(text: String, name: String, exactName: Food?): List<Food> {
    val score = HashMap<String, Double>()
    fun add(food: Food, points: Double) {
      score[food.id] = (score[food.id] ?: 0.0) + points
    }
    // A colour alone is no food: "a white plate with some residue" offers nothing.
    var evidence = false

    exactName?.let { add(it, EXACT) }
    // Alternatives it gave: "flatbread (naan or roti)", "coconut chutney or similar side".
    for (part in text.split(ALTERNATIVES).map { it.trim() }.filter { it.isNotEmpty() }) {
      val alternative = amountIn(part).name
      if (generic(alternative)) continue
      val found = index.lookup(alternative, taste)
      if (found.exact && found.best != null && found.best.id != exactName?.id) add(found.best, ALTERNATIVE)
    }
    if (!generic(name)) index.search(name, limit = WHOLE_RESULTS, taste = taste).forEachIndexed { rank, food -> add(food, WHOLE - rank * 3) }

    // Then word by word: what each word looks like, or failing that, foods with that word in
    // their name. Two words for the same look ("bread or flatbread") count once.
    val words = FoodIndex.tokens(text).filter { it !in IGNORED }
    val looked = mutableSetOf<List<String>>()
    fun look(ids: List<String>, top: Double, step: Double) {
      if (looked.add(ids)) ids.forEachIndexed { place, id -> index[id]?.let { add(it, top - place * step) } }
    }
    evidence = score.isNotEmpty()
    var at = 0
    while (at < words.size) {
      val pair = if (at + 1 < words.size) "${words[at]} ${words[at + 1]}" else null
      val looks = pair?.let { LOOKS_LIKE[it] }
      if (looks != null) {
        look(looks, LOOK, 2.0)
        evidence = true
        at += 2
        continue
      }
      val word = words[at++]
      val single = LOOKS_LIKE[word]
      when {
        single != null -> {
          look(single, LOOK, 2.0)
          evidence = true
        }
        word in WEAK -> TINTS[word]?.let { look(it, TINT, 1.0) }
        word.length < 3 || word.all { it.isDigit() } -> Unit
        else ->
          index.search(word, limit = WORD_RESULTS, taste = taste).forEachIndexed { rank, food ->
            add(food, WORD - rank * 2)
            evidence = true
          }
      }
    }

    if (!evidence) return emptyList()

    // Colours and the like only sort what is already there: "green" puts green chutney first.
    val described = words.filter { it in WEAK }.toSet()
    for (id in score.keys.toList()) {
      val food = index[id] ?: continue
      val own = FoodIndex.tokens(food.name + " " + food.aliases).toSet()
      add(food, described.count { it in own } * DESCRIBED)
      if (food.id in taste.recentIds) add(food, EATEN_LATELY)
      if (!taste.allows(food)) add(food, OUTSIDE_DIET)
      if (food.rank == 1) add(food, EVERYDAY)
    }
    return score.entries
      .filter { it.value > 0 }
      .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { index[it.key]?.name })
      .mapNotNull { index[it.key] }
      .take(MAX_OPTIONS)
  }

  /** The amount at the start of a description, "2 pieces of", with sizes left out. */
  private fun amountIn(text: String): Mention {
    var said = SIZES.replace(text, " ").replace(Regex("\\s+"), " ").trim()
    // "bowl of curry" is one bowl.
    if (said.substringBefore(' ') in LEADING_UNITS) said = "1 $said"
    val mention = FoodPhrase.mention(said)
    return Mention(mention.quantity?.takeIf { it > 0 && it <= MAX_COUNT }, mention.unit, mention.name)
  }

  /** True if [name] is only a word for a look, such as "curry", "white rice" or "flatbread". */
  private fun generic(name: String): Boolean = FoodIndex.tokens(name).filter { it !in IGNORED && it !in WEAK }.joinToString(" ").let { it.isEmpty() || it in LOOKS_LIKE }

  private fun choose(food: Food, amount: Mention): FoodChoice {
    val portion = FoodMatcher.portionFor(food, amount.unit).let { if (it.grams == 1.0 && !food.weighable) food.defaultPortion else it }
    return FoodChoice(food, amount.quantity ?: 1.0, portion, assumed = amount.quantity == null)
  }

  private data class Mention(val quantity: Double?, val unit: String?, val name: String)

  companion object {
    /** Shown for one line: enough to hold the right dish most of the time, few enough to scan. */
    const val MAX_OPTIONS = 6

    private const val EXACT = 100.0
    private const val ALTERNATIVE = 60.0
    private const val WHOLE = 30.0
    private const val LOOK = 18.0
    private const val WORD = 12.0
    private const val TINT = 8.0
    private const val DESCRIBED = 4.0
    private const val EATEN_LATELY = 3.0
    private const val EVERYDAY = 1.0
    private const val OUTSIDE_DIET = -40.0
    private const val WHOLE_RESULTS = 5
    private const val WORD_RESULTS = 5
    /** More than this many of one thing is a misreading of the picture, not an amount. */
    private const val MAX_COUNT = 12.0

    /** A list item: "- ", "* ", "• " or "1. ". */
    private val BULLET = Regex("^(?:[-*•–]|\\d{1,2}[.)])\\s+(.+)$")
    private val DOUBT = Regex("\\b(?:not sure|unsure|uncertain|maybe|possibly|perhaps|likely|probably|appears|seems|looks like|or similar)\\b|\\?")
    private val HEDGES =
      Regex(
        "\\b(?:not sure|unsure|uncertain)\\b" +
          "|\\b(?:what\\s+)?(?:appears|seems|looks)\\s+(?:to\\s+be|like)\\b" +
          "|\\b(?:likely|possibly|probably|perhaps|maybe|presumably|about|around|approximately|roughly|approx)\\b" +
          "|\\b(?:some\\s+)?(?:kind|type|sort|variety)\\s+of\\b"
      )
    private val SIZES = Regex("\\b(?:small|medium|large|big|huge|tiny|little|generous|good|full|heaped)\\b")
    private val ALTERNATIVES = Regex("\\bor\\b|[/(),;]")
    private val LEADING_UNITS = setOf("bowl", "cup", "plate", "glass", "piece", "slice", "serving", "portion", "ladle", "tumbler")

    /** Lower case, accents dropped ("crêpe"), dashes as spaces. */
    private fun plain(text: String): String =
      Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("[-–—]"), " ")

    private fun sounded(words: String) = FoodIndex.tokens(words).joinToString(" ")

    /** Words that only describe: they never bring in foods, only sort the ones found. */
    private val WEAK: Set<String> =
      listOf(
          "cooked", "steamed", "boiled", "fried", "deep", "roasted", "grilled", "baked", "fresh", "plain", "hard", "dried", "dry",
          "white", "yellow", "yellowish", "brown", "red", "reddish", "green", "greenish", "orange", "golden", "light", "dark", "colored", "coloured",
          "crispy", "crisp", "soft", "thin", "thick", "flat", "textured", "sliced", "chopped", "cut", "whole", "half",
          "piece", "slice", "serving", "portion", "dish", "food", "side", "item", "mixed", "assorted", "mound", "pile", "heap", "dollop", "bit",
          "bowl", "cup", "plate", "glass", "spoon", "ladle", "leaf", "leaves", "metal", "steel", "pot", "tray", "container", "visible",
          "ingredient", "amount", "savory", "savoury", "spicy", "hot", "cold", "traditional", "indian", "south", "north", "style",
          "homemade", "typical", "topped", "garnished", "served", "slivered", "seed", "residue", "preparation", "seasoned", "marinated",
          "containing", "filled", "wedge", "similar", "saucy", "crumbled", "some", "several", "few", "one", "two", "three", "four", "five", "lots",
        )
        .map(::sounded)
        .toSet()

    /** Filler that carries nothing at all. */
    private val IGNORED: Set<String> = setOf("a", "an", "the", "of", "with", "and", "or", "in", "on", "at", "to", "it", "is", "its", "from", "for", "into", "s").map(::sounded).toSet()

    /** Foods a colour or shape alone hints at, weakly: enough to be offered when little else is. */
    private val TINTS: Map<String, List<String>> =
      buildMap<String, List<String>> {
          fun tint(vararg said: String, ids: List<String>) = said.forEach { put(sounded(it), ids) }
          tint("yellow", "yellowish", ids = listOf("potato_masala", "lemon_rice", "pongal", "dal", "kesari"))
          tint("green", "greenish", ids = listOf("green_chutney", "keerai_poriyal", "beans_poriyal"))
          tint("white", ids = listOf("idli", "coconut_chutney", "curd_rice", "curd"))
          tint("red", "reddish", "orange", ids = listOf("tomato_chutney", "sambar", "chicken_65", "pickle"))
          tint("brown", ids = listOf("coffee", "tea", "vada", "chicken_fry"))
        }

    /**
     * What things a model describes by look usually are, by food id, likeliest first for the
     * South Indian plates the app is made for. Keys are one or two words.
     */
    private val LOOKS_LIKE: Map<String, List<String>> =
      buildMap<String, List<String>> {
          fun looks(vararg said: String, ids: List<String>) = said.forEach { put(sounded(it), ids) }
          // Fried, round, ring-shaped
          looks("donut", "doughnut", "ring", ids = listOf("vada", "sambar_vada", "curd_vada", "masala_vada", "doughnut"))
          looks("fritter", ids = listOf("bajji", "pakoda", "masala_vada", "bonda", "vada"))
          looks("dumpling", ids = listOf("kozhukattai", "idli", "bonda", "momos"))
          looks("ball", ids = listOf("bonda", "laddu", "gulab_jamun", "ragi_kali", "kozhukattai"))
          looks("patty", "patties", "disc", ids = listOf("vada", "cutlet", "idli", "masala_vada", "uthappam"))
          // Steamed
          looks("rice cake", "steamed cake", "cake", "white cake", ids = listOf("idli", "puttu", "rava_idli", "mini_idli", "kozhukattai"))
          looks("cylinder", "cylindrical", "log", ids = listOf("puttu", "idli"))
          looks("round", "circular", "disk", ids = listOf("idli", "vada", "uthappam", "poori", "appam", "dosa"))
          // Flat
          looks("flatbread", "flat bread", "bread", ids = listOf("chapati", "parotta", "poori", "paratha", "naan", "dosa", "appalam"))
          looks("crispy flatbread", "crisp flatbread", "cracker", "wafer", ids = listOf("appalam", "papad_roasted", "dosa"))
          looks("pancake", ids = listOf("dosa", "uthappam", "appam", "adai", "pesarattu", "neer_dosa"))
          looks("crepe", ids = listOf("dosa", "masala_dosa", "ghee_roast", "rava_dosa", "appam", "neer_dosa"))
          looks("puffed", "puffy", "fried bread", "puffed bread", ids = listOf("poori", "bajji", "parotta"))
          looks("layered", "flaky", ids = listOf("parotta", "paratha"))
          // Soft and mashed
          looks("porridge", ids = listOf("pongal", "upma", "oats_milk", "ragi_koozh", "rice_kanji", "khichdi"))
          looks("mash", "mashed", "mush", ids = listOf("pongal", "upma", "potato_masala", "khichdi", "curd_rice"))
          looks("creamy", "cream", ids = listOf("curd_rice", "curd", "raita", "pongal", "payasam"))
          looks("semolina", "couscous", ids = listOf("upma", "rava_kichadi", "kesari", "rava_idli"))
          // Rice
          looks("rice", ids = listOf("rice_cooked", "pongal", "curd_rice", "puttu", "lemon_rice", "rice_boiled"))
          looks("pilaf", "pilau", ids = listOf("veg_pulao", "lemon_rice", "tomato_rice", "jeera_rice", "ghee_rice", "chicken_biryani"))
          looks("yellow rice", ids = listOf("lemon_rice", "veg_pulao", "khichdi", "tomato_rice", "chicken_biryani"))
          looks("rice dish", "mixed rice", "seasoned rice", ids = listOf("lemon_rice", "tomato_rice", "tamarind_rice", "veg_pulao", "chicken_biryani", "curd_rice"))
          // Wet
          looks("curry", ids = listOf("sambar", "veg_kurma", "chana_masala", "salna", "chicken_curry", "egg_curry", "fish_curry"))
          looks("gravy", ids = listOf("salna", "veg_kurma", "chicken_curry", "sambar", "mutton_curry"))
          looks("stew", ids = listOf("veg_kurma", "sambar", "chicken_curry", "mutton_curry", "fish_curry"))
          looks("soup", "liquid", ids = listOf("sambar", "rasam", "tomato_soup", "chicken_soup", "sweet_corn_soup"))
          looks("broth", ids = listOf("rasam", "chicken_soup", "sambar"))
          looks("lentil", "lentils", ids = listOf("dal", "sambar", "dal_tadka", "khichdi", "masala_vada"))
          looks("soaked", "submerged", "dipped", "drenched", ids = listOf("sambar_idli", "sambar_vada", "curd_vada", "rasam"))
          // Sides
          looks("sauce", "dip", "dipping", "condiment", ids = listOf("coconut_chutney", "tomato_chutney", "sambar", "green_chutney", "peanut_chutney"))
          looks("paste", "relish", ids = listOf("coconut_chutney", "tomato_chutney", "green_chutney", "peanut_chutney", "pickle"))
          looks("powder", "powdered", "spice", "seasoning", ids = listOf("idli_podi"))
          looks("vegetable", "vegetables", "veggies", "stir fry", "stir fried", ids = listOf("aviyal", "veg_kurma", "beans_poriyal", "cabbage_poriyal", "kootu", "boiled_vegetables"))
          looks("greens", "spinach", "leafy", ids = listOf("keerai_poriyal", "keerai_masiyal", "palak_paneer"))
          looks("plantain", ids = listOf("banana", "raw_banana_fry", "bajji", "banana_chips"))
          looks("chickpea", "chickpeas", "garbanzo", ids = listOf("chana_masala", "sundal"))
          // Chickpeas and kidney beans are "beans" to a model; green beans are a side.
          looks("bean", "beans", "legume", "legumes", "pulses", ids = listOf("chana_masala", "rajma", "sundal", "green_gram_curry", "beans_poriyal"))
          looks("green beans", "french beans", "string beans", ids = listOf("beans_poriyal"))
          looks("noodle", "noodles", "vermicelli", "string", "strings", ids = listOf("idiyappam", "sevai", "semiya_upma", "veg_noodles"))
          looks("chili", "chilli", "chilies", "chillies", "pepper", "peppers", ids = listOf("vathal", "bajji", "pickle"))
          looks("nut", "nuts", ids = listOf("cashews", "peanuts", "almonds"))
          looks("sweet", "dessert", "pudding", ids = listOf("payasam", "kesari", "halwa", "sweet_pongal", "gulab_jamun"))
          looks("beverage", "drink", ids = listOf("tea", "coffee", "buttermilk", "milk", "lime_juice"))
          looks("meat", ids = listOf("chicken_curry", "mutton_curry", "chicken_fry", "mutton_chukka"))
          looks("chicken", ids = listOf("chicken_curry", "chicken_fry", "chicken_65", "grilled_chicken", "chilli_chicken", "chicken_biryani"))
          looks("egg", ids = listOf("boiled_egg", "omelette", "egg_curry", "fried_egg", "egg_podimas"))
          looks("fish", ids = listOf("fish_curry", "fish_fry", "fish_meals"))
          looks("platter", "thali", ids = listOf("veg_meals", "chicken_meals", "fish_meals"))
          looks("fruit", ids = listOf("banana", "mango", "papaya", "apple", "pineapple", "fruit_salad"))
        }
  }
}
