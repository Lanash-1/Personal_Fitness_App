package com.bodyfitness.app.data

import com.bodyfitness.app.data.db.FoodDao
import com.bodyfitness.app.data.db.FoodEntity
import com.bodyfitness.app.data.db.MetaDao
import com.bodyfitness.app.data.db.MetaEntity
import com.bodyfitness.app.data.seed.FoodSeed
import com.bodyfitness.app.data.seed.FoodSeedSource
import com.bodyfitness.app.domain.Food
import com.bodyfitness.app.domain.FoodBasis
import com.bodyfitness.app.domain.FoodCategory
import com.bodyfitness.app.domain.FoodIndex
import com.bodyfitness.app.domain.FoodLimits
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Portion
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * The food catalogue: the list shipped with the app plus the user's own foods. Held in memory
 * once read, because search runs on every keystroke and the list is small.
 */
@Singleton
class FoodRepository
@Inject
constructor(private val dao: FoodDao, private val meta: MetaDao, private val seedSource: FoodSeedSource) {
  private val mutex = Mutex()
  private val cached = MutableStateFlow<FoodIndex?>(null)

  /** The catalogue, and again whenever the user adds or removes a food of their own. */
  val catalogue: Flow<FoodIndex> = cached.onStart { index() }.filterNotNull()

  /** The catalogue, loading the bundled list into the database first if it is missing or outdated. */
  suspend fun index(): FoodIndex =
    cached.value
      ?: mutex.withLock {
        cached.value
          ?: run {
            importSeedIfNeeded()
            load()
          }
      }

  suspend fun byId(id: String): Food? = index()[id]

  /**
   * Adds a food of the user's own, described by one serving.
   *
   * @param servingGrams what a serving weighs, if the user knows; it lets them log by weight.
   * @throws InvalidEntryException with a message for the user if the values cannot be right.
   */
  suspend fun addCustom(name: String, serving: Nutrients, servingGrams: Double? = null): Food {
    val cleanName = name.trim().replace(Regex("\\s+"), " ")
    if (cleanName.length < 2) throw InvalidEntryException("Give the food a name.")
    if (cleanName.length > MAX_NAME_LENGTH) throw InvalidEntryException("That name is too long.")
    if (serving.kcal.isNaN() || serving.kcal <= 0 || serving.kcal > MAX_SERVING_KCAL) {
      throw InvalidEntryException("Calories per serving must be between 1 and $MAX_SERVING_KCAL.")
    }
    for ((label, grams) in listOf("Protein" to serving.proteinG, "Carbs" to serving.carbsG, "Fat" to serving.fatG)) {
      if (grams.isNaN() || grams < 0 || grams > MAX_SERVING_MACRO_G) throw InvalidEntryException("$label must be between 0 and $MAX_SERVING_MACRO_G g.")
    }
    // Protein and carbohydrate carry 4 kcal a gram and fat 9. More than the stated calories
    // allow means a typing slip, usually a misplaced decimal point.
    val fromMacros = 4 * serving.proteinG + 4 * serving.carbsG + 9 * serving.fatG
    if (fromMacros > serving.kcal * 1.3 + 20) {
      throw InvalidEntryException("Those grams add up to about ${fromMacros.toInt()} kcal, more than the calories entered. Check the numbers.")
    }
    if (servingGrams != null && (servingGrams.isNaN() || servingGrams < 1 || servingGrams > MAX_SERVING_GRAMS)) {
      throw InvalidEntryException("Serving weight must be between 1 and $MAX_SERVING_GRAMS g.")
    }
    // With no weight given the serving itself is the unit: it gets a stand-in weight that is
    // never shown, and the food can be counted but not weighed.
    val portion = if (servingGrams == null) Portion("serving", 100.0, nominal = true) else Portion("serving", servingGrams)
    val per100g = serving * (100.0 / portion.grams)
    if (!portion.nominal && per100g.kcal > FoodLimits.MAX_KCAL_PER_100G + 1) {
      throw InvalidEntryException("Nothing has that many calories for its weight. Check the serving weight and calories.")
    }
    mutex.withLock {
      if (current().foods.any { it.name.equals(cleanName, ignoreCase = true) }) throw InvalidEntryException("There is already a food called $cleanName.")
      val food =
        Food(
          // Random rather than made from the time: two foods saved in the same instant, or
          // brought in from a backup, must never share an id.
          id = "custom_${UUID.randomUUID()}",
          name = cleanName,
          category = FoodCategory.OTHER,
          per100g = per100g,
          portions = listOf(portion),
          basis = FoodBasis.CUSTOM,
          custom = true,
        )
      dao.put(FoodEntity.from(food))
      load()
      return food
    }
  }

  /** Removes one of the user's own foods. What was logged with it stays in the diary. */
  suspend fun deleteCustom(id: String): Boolean =
    mutex.withLock {
      current()
      val removed = dao.deleteCustom(id) > 0
      if (removed) load()
      removed
    }

  /** Must be called with [mutex] held. */
  private suspend fun current(): FoodIndex =
    cached.value
      ?: run {
        importSeedIfNeeded()
        load()
      }

  private suspend fun load(): FoodIndex = FoodIndex(dao.all().map { it.toDomain() }.filter { it.portions.isNotEmpty() }.sortedBy { it.name }).also { cached.value = it }

  private suspend fun importSeedIfNeeded() {
    val loaded = meta.get(SEED_VERSION_KEY)?.toIntOrNull()
    if (loaded != null && loaded >= CURRENT_SEED_VERSION && dao.seededCount() > 0) return
    val seed = withContext(Dispatchers.IO) { FoodSeed.parse(seedSource.read()) }
    // If this is interrupted the version is not recorded, so the next start does it again.
    dao.clearSeeded()
    dao.putAll(seed.foods.map(FoodEntity::from))
    meta.put(MetaEntity(SEED_VERSION_KEY, seed.version.toString()))
  }

  companion object {
    private const val SEED_VERSION_KEY = "food_seed_version"

    /** Must match SEED_VERSION in tools/build_food_seed.py; a unit test checks that it does. */
    const val CURRENT_SEED_VERSION = 2

    const val MAX_NAME_LENGTH = 60
    const val MAX_SERVING_KCAL = 3000
    const val MAX_SERVING_MACRO_G = 500
    const val MAX_SERVING_GRAMS = 2000
  }
}
