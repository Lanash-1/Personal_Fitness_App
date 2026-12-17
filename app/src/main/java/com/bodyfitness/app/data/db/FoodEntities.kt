package com.bodyfitness.app.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Update
import androidx.room3.Upsert
import com.bodyfitness.app.domain.Diet
import com.bodyfitness.app.domain.Food
import com.bodyfitness.app.domain.FoodBasis
import com.bodyfitness.app.domain.FoodCategory
import com.bodyfitness.app.domain.MealEntry
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Portion
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/** A food the user can log. Nutrient columns are per 100 g. */
@Entity(tableName = "food")
data class FoodEntity(
  @PrimaryKey val id: String,
  val name: String,
  /** Comma-separated. */
  val aliases: String,
  val category: FoodCategory,
  val kcal: Double,
  val proteinG: Double,
  val carbsG: Double,
  val fatG: Double,
  val fibreG: Double,
  /** "piece=40|plate=80": household measures and their weight in grams, the usual one first. */
  val portions: String,
  val diet: Diet,
  val basis: FoodBasis,
  val rank: Int?,
  /** Created by the user rather than shipped with the app; never touched by a seed update. */
  val custom: Boolean,
) {
  fun toDomain() =
    Food(
      id = id,
      name = name,
      aliases = aliases,
      category = category,
      per100g = Nutrients(kcal, proteinG, carbsG, fatG, fibreG),
      portions =
        portions.split('|').mapNotNull { item ->
          // "serving=~100.0": the tilde marks a weight that only stands in for an unknown one.
          val weight = item.substringAfterLast('=', "")
          val grams = weight.removePrefix("~").toDoubleOrNull()
          if (grams == null || grams <= 0) null else Portion(item.substringBeforeLast('='), grams, nominal = weight.startsWith("~"))
        },
      diet = diet,
      basis = basis,
      rank = rank,
      custom = custom,
    )

  companion object {
    fun from(food: Food) =
      FoodEntity(
        id = food.id,
        name = food.name,
        aliases = food.aliases,
        category = food.category,
        kcal = food.per100g.kcal,
        proteinG = food.per100g.proteinG,
        carbsG = food.per100g.carbsG,
        fatG = food.per100g.fatG,
        fibreG = food.per100g.fibreG,
        portions = food.portions.joinToString("|") { "${it.name}=${if (it.nominal) "~" else ""}${it.grams}" },
        diet = food.diet,
        basis = food.basis,
        rank = food.rank,
        custom = food.custom,
      )
  }
}

/** Something eaten. The nutrient columns are for the whole entry, fixed when it was logged. */
@Entity(tableName = "meal_entry", indices = [Index("date"), Index("foodId")])
data class MealEntryEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val date: LocalDate,
  val meal: MealType,
  /** Kept even if the food is later deleted; [name] is what is shown. */
  val foodId: String?,
  val name: String,
  val quantity: Double,
  val portionName: String,
  val portionGrams: Double,
  /** True when [portionGrams] stands in for a weight that is not known. See [Portion.nominal]. */
  @ColumnInfo(defaultValue = "0") val portionNominal: Boolean = false,
  val kcal: Double,
  val proteinG: Double,
  val carbsG: Double,
  val fatG: Double,
  val fibreG: Double,
  val source: EntrySource,
  val createdAt: Instant,
) {
  fun toDomain() =
    MealEntry(
      id = id,
      date = date,
      meal = meal,
      foodId = foodId,
      name = name,
      quantity = quantity,
      portion = Portion(portionName, portionGrams, portionNominal),
      // Whole calories, as they are shown: the lines of a diary then add up to its totals
      // on every screen. The row keeps the exact value, so corrections do not drift.
      nutrients = Nutrients(Math.round(kcal).toDouble(), proteinG, carbsG, fatG, fibreG),
    )
}

@Dao
interface FoodDao {
  @Query("SELECT * FROM food") suspend fun all(): List<FoodEntity>

  @Query("SELECT COUNT(*) FROM food WHERE custom = 0") suspend fun seededCount(): Int

  @Upsert suspend fun putAll(foods: List<FoodEntity>)

  @Upsert suspend fun put(food: FoodEntity)

  /** Clears the shipped list before a newer one is loaded; the user's own foods stay. */
  @Query("DELETE FROM food WHERE custom = 0") suspend fun clearSeeded()

  @Query("DELETE FROM food WHERE id = :id AND custom = 1") suspend fun deleteCustom(id: String): Int
}

@Dao
interface MealDao {
  @Insert suspend fun insert(entry: MealEntryEntity): Long

  @Update suspend fun update(entry: MealEntryEntity)

  @Query("DELETE FROM meal_entry WHERE id = :id") suspend fun delete(id: Long): Int

  @Query("SELECT * FROM meal_entry WHERE id = :id") suspend fun get(id: Long): MealEntryEntity?

  @Query("SELECT * FROM meal_entry WHERE date = :date ORDER BY createdAt, id") fun observeDay(date: LocalDate): Flow<List<MealEntryEntity>>

  @Query("SELECT * FROM meal_entry WHERE date = :date ORDER BY createdAt, id") suspend fun day(date: LocalDate): List<MealEntryEntity>

  /** Foods in the order they were last eaten, most recent first. */
  @Query("SELECT foodId FROM meal_entry WHERE foodId IS NOT NULL GROUP BY foodId ORDER BY MAX(createdAt) DESC LIMIT :limit")
  fun observeRecentFoodIds(limit: Int): Flow<List<String>>

  @Query("SELECT foodId FROM meal_entry WHERE foodId IS NOT NULL GROUP BY foodId ORDER BY MAX(createdAt) DESC LIMIT :limit")
  suspend fun recentFoodIds(limit: Int): List<String>

  /** The last time this food was logged, for offering the same amount again. */
  @Query("SELECT * FROM meal_entry WHERE foodId = :foodId ORDER BY createdAt DESC, id DESC LIMIT 1") suspend fun lastOf(foodId: String): MealEntryEntity?
}
