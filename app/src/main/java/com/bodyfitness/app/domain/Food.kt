package com.bodyfitness.app.domain

import java.time.LocalDate
import java.time.LocalTime

/** Energy and macronutrients of some amount of food. */
data class Nutrients(val kcal: Double, val proteinG: Double, val carbsG: Double, val fatG: Double, val fibreG: Double = 0.0) {
  operator fun plus(other: Nutrients) =
    Nutrients(kcal + other.kcal, proteinG + other.proteinG, carbsG + other.carbsG, fatG + other.fatG, fibreG + other.fibreG)

  operator fun times(factor: Double) = Nutrients(kcal * factor, proteinG * factor, carbsG * factor, fatG * factor, fibreG * factor)

  companion object {
    val ZERO = Nutrients(0.0, 0.0, 0.0, 0.0)
  }
}

enum class FoodCategory {
  STAPLE,
  TIFFIN,
  RICE_DISH,
  CURRY,
  VEG_SIDE,
  NON_VEG,
  EGG,
  SNACK,
  SWEET,
  DRINK,
  FRUIT,
  DAIRY,
  NUTS,
  EXTRA,
  MEAL,
  OTHER,
}

/** How far a food's numbers can be trusted. */
enum class FoodBasis {
  /** A single food as measured in a food composition table. */
  MEASURED,
  /** Worked out from a typical home recipe. */
  RECIPE,
  /** Restaurant, bakery or packaged food: real servings vary a lot. */
  ESTIMATE,
  /** Entered by the user. */
  CUSTOM,
}

/**
 * A household measure of one food: an idli is a 40 g "piece", sambar comes by the 150 g "cup".
 *
 * @param nominal true when the real weight is not known and [grams] only stands in for it, as
 *   for a food the user entered by the serving. Such a portion is counted, never weighed, and
 *   its grams are never shown.
 */
data class Portion(val name: String, val grams: Double, val nominal: Boolean = false) {
  companion object {
    /** Weighing the food instead of counting portions. */
    val GRAM = Portion("g", 1.0)
  }
}

data class Food(
  val id: String,
  val name: String,
  /** Comma-separated other names, including regional ones. */
  val aliases: String = "",
  val category: FoodCategory,
  val per100g: Nutrients,
  /** The first is what "one" of this food means. Never empty. */
  val portions: List<Portion>,
  /** The strictest diet that can still eat this. */
  val diet: Diet = Diet.VEGAN,
  val basis: FoodBasis = FoodBasis.RECIPE,
  /** 1 for everyday foods, which come first in a search. */
  val rank: Int? = null,
  val custom: Boolean = false,
) {
  val defaultPortion: Portion
    get() = portions.firstOrNull() ?: Portion.GRAM

  /** False for a food whose weight was never entered: it can be counted in servings only. */
  val weighable: Boolean
    get() = portions.none { it.nominal }

  fun nutrients(grams: Double): Nutrients = per100g * (grams / 100.0)

  fun nutrients(quantity: Double, portion: Portion): Nutrients = nutrients(quantity * portion.grams)
}

/** Whether someone following this diet eats food tagged [food]. */
fun Diet.allows(food: Diet): Boolean =
  when (this) {
    Diet.NON_VEGETARIAN -> true
    Diet.EGGETARIAN -> food != Diet.NON_VEGETARIAN
    Diet.VEGETARIAN -> food == Diet.VEGETARIAN || food == Diet.VEGAN
    Diet.VEGAN -> food == Diet.VEGAN
  }

enum class MealType {
  BREAKFAST,
  LUNCH,
  SNACK,
  DINNER;

  companion object {
    /** The meal someone is most likely eating at [time]. */
    fun at(time: LocalTime): MealType =
      when {
        time.hour < 4 -> DINNER
        time.hour < 11 -> BREAKFAST
        time < LocalTime.of(15, 30) -> LUNCH
        time < LocalTime.of(18, 30) -> SNACK
        else -> DINNER
      }
  }
}

/**
 * Something the user ate. The numbers are fixed when it is logged, so correcting a food later
 * does not rewrite the past.
 */
data class MealEntry(
  val id: Long,
  val date: LocalDate,
  val meal: MealType,
  /** Null if the food has since been deleted. */
  val foodId: String?,
  val name: String,
  val quantity: Double,
  val portion: Portion,
  val nutrients: Nutrients,
) {
  val grams: Double
    get() = quantity * portion.grams
}

/** Everything eaten on one day. */
data class DayIntake(val date: LocalDate, val entries: List<MealEntry>) {
  val total: Nutrients = entries.fold(Nutrients.ZERO) { sum, entry -> sum + entry.nutrients }

  fun of(meal: MealType): List<MealEntry> = entries.filter { it.meal == meal }
}

/** What is allowed in a food log entry. */
object FoodLimits {
  /** Grams in one entry: a whole day's food in one line is a typing mistake. */
  const val MAX_GRAMS = 5000.0
  const val MAX_QUANTITY = 100.0
  const val MAX_KCAL_PER_100G = 900.0
}

/** "2 pieces (80 g)", "1 cup (150 g)", "200 g": an amount as it is shown and as the coach reads it. */
fun describeAmount(quantity: Double, portion: Portion): String {
  val count = formatAmount(quantity)
  if (!portion.nominal && (portion.grams == 1.0 || portion.name in WEIGHT_UNITS)) return "$count ${portion.name}"
  val words = portion.name.split(' ')
  val last = words.last()
  val noun = if (quantity > 1.0 && last in COUNTABLE) words.dropLast(1).plus(if (last == "glass") "glasses" else last + "s").joinToString(" ") else portion.name
  return if (portion.nominal) "$count $noun" else "$count $noun (${formatAmount(quantity * portion.grams)} g)"
}

/** A quantity without needless decimals: 2, 1.5, 0.25. */
fun formatAmount(value: Double): String {
  val rounded = Math.round(value * 100) / 100.0
  return if (rounded % 1.0 == 0.0) rounded.toLong().toString() else rounded.toString().trimEnd('0')
}

private val WEIGHT_UNITS = setOf("g", "kg", "ml", "l")
private val COUNTABLE =
  setOf("piece", "cup", "bowl", "plate", "glass", "ladle", "slice", "scoop", "handful", "serving", "packet", "can", "bottle", "bar", "cube", "tub")
