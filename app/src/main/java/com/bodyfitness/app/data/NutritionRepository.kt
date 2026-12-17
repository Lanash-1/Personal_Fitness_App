package com.bodyfitness.app.data

import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.db.MealDao
import com.bodyfitness.app.data.db.MealEntryEntity
import com.bodyfitness.app.domain.DayIntake
import com.bodyfitness.app.domain.Food
import com.bodyfitness.app.domain.FoodChoice
import com.bodyfitness.app.domain.FoodLimits
import com.bodyfitness.app.domain.MealEntry
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Portion
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** What was eaten on a day; lets the coach be tested without a database. */
fun interface IntakeSource {
  suspend fun eatenOn(date: LocalDate): Nutrients
}

/** The food diary: what the user ate, by day and meal. */
@Singleton
class NutritionRepository
@Inject
constructor(private val dao: MealDao, private val foods: FoodRepository, private val clock: Clock) : IntakeSource {
  fun day(date: LocalDate): Flow<DayIntake> = dao.observeDay(date).map { rows -> DayIntake(date, rows.map { it.toDomain() }) }

  suspend fun dayNow(date: LocalDate): DayIntake = DayIntake(date, dao.day(date).map { it.toDomain() })

  override suspend fun eatenOn(date: LocalDate): Nutrients = dayNow(date).total

  /** Foods the user logged lately, most recent first, for adding them again in one tap. */
  val recentFoods: Flow<List<Food>> =
    combine(dao.observeRecentFoodIds(RECENT_FOODS), foods.catalogue) { ids, index -> ids.mapNotNull { index[it] } }

  /** Ids of the foods the user eats, so a search can put them first. */
  suspend fun recentFoodIds(): Set<String> = dao.recentFoodIds(RECENT_FOODS).toSet()

  /** The amount this food was last logged in, to offer the same again. */
  suspend fun lastAmount(food: Food): Pair<Double, Portion>? = dao.lastOf(food.id)?.let { it.quantity to Portion(it.portionName, it.portionGrams, it.portionNominal) }

  /** The meal someone logging right now most likely means. */
  fun mealNow(): MealType = MealType.at(LocalTime.now(clock))

  /**
   * Adds something eaten.
   *
   * @throws InvalidEntryException with a message for the user if the amount cannot be right.
   */
  suspend fun log(
    food: Food,
    quantity: Double,
    portion: Portion = food.defaultPortion,
    meal: MealType = mealNow(),
    date: LocalDate = LocalDate.now(clock),
    source: EntrySource = EntrySource.MANUAL,
  ): MealEntry {
    checkAmount(quantity, portion)
    if (date.isAfter(LocalDate.now(clock))) throw InvalidEntryException("Food cannot be logged for a day that has not come yet.")
    val nutrients = food.nutrients(quantity, portion)
    val row =
      MealEntryEntity(
        date = date,
        meal = meal,
        foodId = food.id,
        name = food.name,
        quantity = quantity,
        portionName = portion.name,
        portionGrams = portion.grams,
        portionNominal = portion.nominal,
        kcal = nutrients.kcal,
        proteinG = nutrients.proteinG,
        carbsG = nutrients.carbsG,
        fatG = nutrients.fatG,
        fibreG = nutrients.fibreG,
        source = source,
        createdAt = clock.instant(),
      )
    return row.copy(id = dao.insert(row)).toDomain()
  }

  /** Adds several foods to one meal, or none of them if any amount is refused. */
  suspend fun logAll(items: List<FoodChoice>, meal: MealType, date: LocalDate, source: EntrySource): List<MealEntry> {
    items.forEach { checkAmount(it.quantity, it.portion) }
    return items.map { log(it.food, it.quantity, it.portion, meal, date, source) }
  }

  /**
   * Changes how much was eaten, or which meal it belongs to. The entry keeps the values it was
   * logged with, scaled to the new amount.
   *
   * @return false if the entry no longer exists.
   */
  suspend fun update(entryId: Long, quantity: Double, portion: Portion, meal: MealType): Boolean {
    checkAmount(quantity, portion)
    val row = dao.get(entryId) ?: return false
    // An entry counted in servings of unknown weight has nothing to convert to grams with.
    if (row.portionNominal != portion.nominal) throw InvalidEntryException("This food has no serving weight, so it is logged in servings.")
    val oldGrams = row.quantity * row.portionGrams
    val factor = if (oldGrams > 0) quantity * portion.grams / oldGrams else 1.0
    dao.update(
      row.copy(
        meal = meal,
        quantity = quantity,
        portionName = portion.name,
        portionGrams = portion.grams,
        portionNominal = portion.nominal,
        kcal = row.kcal * factor,
        proteinG = row.proteinG * factor,
        carbsG = row.carbsG * factor,
        fatG = row.fatG * factor,
        fibreG = row.fibreG * factor,
      )
    )
    return true
  }

  suspend fun delete(entryId: Long): Boolean = dao.delete(entryId) > 0

  private fun checkAmount(quantity: Double, portion: Portion) {
    val grams = quantity * portion.grams
    if (quantity.isNaN() || quantity <= 0) throw InvalidEntryException("Enter how much you had.")
    val counted = portion.nominal || portion.grams > 1.0
    if ((!portion.nominal && grams > FoodLimits.MAX_GRAMS) || (counted && quantity > FoodLimits.MAX_QUANTITY)) {
      throw InvalidEntryException("That is more than anyone eats at once. Check the amount.")
    }
  }

  private companion object {
    const val RECENT_FOODS = 30
  }
}
