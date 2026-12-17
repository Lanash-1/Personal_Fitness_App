package com.bodyfitness.app.data

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bodyfitness.app.coach.tools.FoodInfoTool
import com.bodyfitness.app.coach.tools.LogFoodTool
import com.bodyfitness.app.coach.tools.SummaryTool
import com.bodyfitness.app.data.db.AppDatabase
import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.seed.FoodSeed
import com.bodyfitness.app.data.seed.FoodSeedSource
import com.bodyfitness.app.domain.ActivityLevel
import com.bodyfitness.app.domain.Diet
import com.bodyfitness.app.domain.Experience
import com.bodyfitness.app.domain.Food
import com.bodyfitness.app.domain.FoodBasis
import com.bodyfitness.app.domain.Goal
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Pace
import com.bodyfitness.app.domain.Portion
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.Sex
import com.bodyfitness.app.domain.TrainingPlace
import com.bodyfitness.app.domain.formatAmount
import com.bodyfitness.app.llm.Heard
import com.bodyfitness.app.llm.ToolArgs
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The food list, the diary and the coach's food tools against the real database and food list. */
@RunWith(AndroidJUnit4::class)
class NutritionRepositoryTest {
  private lateinit var db: AppDatabase
  private lateinit var foods: FoodRepository
  private lateinit var nutrition: NutritionRepository
  private lateinit var profiles: ProfileRepository
  private lateinit var body: BodyRepository
  private lateinit var user: UserStateRepository
  private lateinit var seedSource: FoodSeedSource
  private var now: Instant = Instant.parse("2026-12-15T08:00:00Z")
  private var seedReads = 0

  /** A clock the test moves forward by hand. */
  private val clock =
    object : Clock() {
      override fun getZone(): ZoneId = ZoneOffset.UTC

      override fun withZone(zone: ZoneId?): Clock = this

      override fun instant(): Instant = now
    }

  private val today: LocalDate
    get() = LocalDate.now(clock)

  private val profile =
    Profile(
      name = "Asha",
      sex = Sex.FEMALE,
      birthYear = 1996,
      heightCm = 165.0,
      goal = Goal.LOSE_FAT,
      pace = Pace.STEADY,
      activity = ActivityLevel.LIGHT,
      experience = Experience.INTERMEDIATE,
      trainingDays = 3,
      sessionMinutes = 45,
      place = TrainingPlace.BOTH,
      diet = Diet.NON_VEGETARIAN,
    )

  @Before
  fun open() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder<AppDatabase>(context).setDriver(BundledSQLiteDriver()).build()
    seedSource = FoodSeedSource {
      seedReads++
      context.assets.open(FoodSeed.ASSET_PATH).bufferedReader().use { it.readText() }
    }
    foods = FoodRepository(db.foodDao(), db.metaDao(), seedSource)
    nutrition = NutritionRepository(db.mealDao(), foods, clock)
    profiles = ProfileRepository(db.profileDao(), clock)
    body = BodyRepository(db.bodyMetricDao(), db.metaDao(), clock)
    user = UserStateRepository(profiles, body, clock)
  }

  @After
  fun close() {
    db.close()
  }

  private fun later(minutes: Long) {
    now = now.plus(Duration.ofMinutes(minutes))
  }

  private fun args(vararg pairs: Pair<String, Any?>) = ToolArgs(mapOf(*pairs))

  private suspend fun food(name: String): Food = foods.index().foods.single { it.name == name }

  private fun logFood() = LogFoodTool(foods, nutrition, user, clock)

  @Test
  fun theFoodListIsLoadedOnceAndKept() = runTest {
    val index = foods.index()
    assertTrue(index.foods.size >= 250)
    assertEquals(1, seedReads)

    // A second repository over the same database (the next app start) reads nothing again.
    val restarted = FoodRepository(db.foodDao(), db.metaDao(), seedSource)
    assertEquals(index.foods.size, restarted.index().foods.size)
    assertEquals(1, seedReads)
    assertEquals(58.0, restarted.byId("idli")!!.nutrients(1.0, restarted.byId("idli")!!.defaultPortion).kcal, 1.0)
  }

  @Test
  fun aNewerFoodListReplacesTheOldOneButKeepsTheUsersFoods() = runTest {
    val mine = foods.addCustom("Amma's kozhukattai", Nutrients(95.0, 1.5, 18.0, 2.0), servingGrams = 40.0)
    db.metaDao().put(com.bodyfitness.app.data.db.MetaEntity("food_seed_version", "0"))
    db.foodDao().put(com.bodyfitness.app.data.db.FoodEntity.from(food("Idli").copy(id = "dropped_food", name = "Dropped food")))

    val restarted = FoodRepository(db.foodDao(), db.metaDao(), seedSource)
    val index = restarted.index()

    assertEquals(2, seedReads)
    assertNull("a food the new list no longer has is gone", index["dropped_food"])
    assertEquals("Amma's kozhukattai", index[mine.id]?.name)
    assertNotNull(index["idli"])
  }

  @Test
  fun loggedFoodAddsUpByDayAndMeal() = runTest {
    nutrition.log(food("Idli"), 3.0, meal = MealType.BREAKFAST)
    nutrition.log(food("Sambar"), 1.0, meal = MealType.BREAKFAST)
    later(300)
    nutrition.log(food("Cooked rice"), 200.0, Portion.GRAM, MealType.LUNCH)
    nutrition.log(food("Banana"), 1.0, date = today.minusDays(1))

    val day = nutrition.day(today).first()
    assertEquals(listOf("Idli", "Sambar"), day.of(MealType.BREAKFAST).map { it.name })
    assertEquals(listOf("Cooked rice"), day.of(MealType.LUNCH).map { it.name })
    assertTrue(day.of(MealType.DINNER).isEmpty())
    // 3 idli (120 g at about 144 kcal per 100 g), a cup of sambar and 200 g of rice.
    assertEquals(3 * 57.7 + 92.6 + 260.7, day.total.kcal, 6.0)
    assertEquals(day.total.kcal, nutrition.eatenOn(today).kcal, 0.001)
    // What is shown adds up: whole calories per line, and totals that are their sum.
    assertEquals(day.entries.sumOf { Math.round(it.nutrients.kcal) }.toDouble(), day.total.kcal, 0.0)
    assertEquals(120.0, day.entries.first().grams, 0.001)

    assertEquals(listOf("Banana"), nutrition.day(today.minusDays(1)).first().entries.map { it.name })
    assertEquals(0.0, nutrition.eatenOn(today.minusDays(5)).kcal, 0.0)
  }

  @Test
  fun theMealIsChosenByTheClockWhenNotGiven() = runTest {
    assertEquals(MealType.BREAKFAST, nutrition.log(food("Idli"), 2.0).meal)
    later(5 * 60) // 13:00
    assertEquals(MealType.LUNCH, nutrition.log(food("Curd rice"), 1.0).meal)
    later(4 * 60) // 17:00
    assertEquals(MealType.SNACK, nutrition.log(food("Tea with milk and sugar"), 1.0).meal)
    later(4 * 60) // 21:00
    assertEquals(MealType.DINNER, nutrition.log(food("Chapati"), 2.0).meal)
  }

  @Test
  fun amountsThatCannotBeRightAreRefused() = runTest {
    val idli = food("Idli")
    for (attempt in listOf<suspend () -> Unit>(
      { nutrition.log(idli, 0.0) },
      { nutrition.log(idli, -2.0) },
      { nutrition.log(idli, Double.NaN) },
      { nutrition.log(idli, 400.0) },
      { nutrition.log(idli, 9000.0, Portion.GRAM) },
      { nutrition.log(idli, 2.0, date = today.plusDays(1)) },
    )) {
      try {
        attempt()
        fail("accepted an amount that cannot be right")
      } catch (expected: InvalidEntryException) {
        assertTrue(expected.message!!.isNotBlank())
      }
    }
    assertTrue(nutrition.dayNow(today).entries.isEmpty())
    // Weighing out a large but real amount is fine.
    nutrition.log(food("Cooked rice"), 450.0, Portion.GRAM)
  }

  @Test
  fun anEntryCanBeCorrectedAndRemoved() = runTest {
    val entry = nutrition.log(food("Plain dosa"), 2.0, meal = MealType.BREAKFAST)
    val before = entry.nutrients

    assertTrue(nutrition.update(entry.id, 3.0, entry.portion, MealType.DINNER))
    val changed = nutrition.dayNow(today).entries.single()
    assertEquals(MealType.DINNER, changed.meal)
    assertEquals(3.0, changed.quantity, 0.0)
    assertEquals(before.kcal * 1.5, changed.nutrients.kcal, 1.0)
    assertEquals(before.proteinG * 1.5, changed.nutrients.proteinG, 0.01)

    // Switching to grams keeps the food's own values per gram.
    assertTrue(nutrition.update(entry.id, 60.0, Portion.GRAM, MealType.DINNER))
    assertEquals(before.kcal / 2, nutrition.dayNow(today).entries.single().nutrients.kcal, 1.0)

    try {
      nutrition.update(entry.id, 0.0, Portion.GRAM, MealType.DINNER)
      fail("accepted an empty amount")
    } catch (expected: InvalidEntryException) {}

    assertTrue(nutrition.delete(entry.id))
    assertFalse(nutrition.delete(entry.id))
    assertFalse(nutrition.update(entry.id, 1.0, Portion.GRAM, MealType.DINNER))
    assertTrue(nutrition.dayNow(today).entries.isEmpty())
  }

  @Test
  fun foodsHadLatelyComeFirstAndRememberTheirAmount() = runTest {
    nutrition.log(food("Idli"), 3.0)
    later(1)
    nutrition.log(food("Milk"), 250.0, Portion.GRAM)
    later(1)
    nutrition.log(food("Idli"), 4.0)
    later(1)
    nutrition.log(food("Banana"), 1.0)

    assertEquals(listOf("Banana", "Idli", "Milk"), nutrition.recentFoods.first().map { it.name })
    assertEquals(setOf("banana", "idli", "milk"), nutrition.recentFoodIds())
    assertEquals(4.0 to Portion("piece", 40.0), nutrition.lastAmount(food("Idli")))
    assertEquals(250.0 to Portion.GRAM, nutrition.lastAmount(food("Milk")))
    assertNull(nutrition.lastAmount(food("Sambar")))
  }

  @Test
  fun aFoodOfTheUsersOwnCanBeAddedLoggedAndDeleted() = runTest {
    val bar = foods.addCustom("  protein   bar ", Nutrients(210.0, 20.0, 22.0, 6.0), servingGrams = 60.0)
    assertEquals("protein bar", bar.name)
    assertTrue(bar.custom)
    assertEquals(FoodBasis.CUSTOM, bar.basis)
    assertEquals(350.0, bar.per100g.kcal, 0.01)
    assertEquals(Portion("serving", 60.0), bar.defaultPortion)
    assertEquals("protein bar", foods.index().search("protein bar").first().name)
    // The catalogue flow hands the new list to screens that are already open.
    assertNotNull(foods.catalogue.first()[bar.id])

    // No weight given: the serving is the unit, however much is in it, and stays so when
    // the food is read back from the database.
    val thali = foods.addCustom("Canteen thali", Nutrients(1200.0, 30.0, 180.0, 35.0))
    assertEquals(1200.0, thali.nutrients(1.0, thali.defaultPortion).kcal, 0.01)
    assertFalse(thali.weighable)
    val reread = FoodRepository(db.foodDao(), db.metaDao(), seedSource).byId(thali.id)!!
    assertEquals(Portion("serving", 100.0, nominal = true), reread.defaultPortion)
    assertTrue(bar.weighable)
    assertEquals("each food has its own id", 2, foods.index().foods.count { it.custom })

    val half = nutrition.log(thali, 0.5, date = today.minusDays(1))
    assertEquals(600.0, half.nutrients.kcal, 0.01)
    assertTrue(nutrition.dayNow(today.minusDays(1)).entries.single().portion.nominal)
    assertTrue(nutrition.update(half.id, 2.0, half.portion, MealType.LUNCH))
    assertEquals(2400.0, nutrition.dayNow(today.minusDays(1)).entries.single().nutrients.kcal, 0.01)
    try {
      nutrition.update(half.id, 300.0, Portion.GRAM, MealType.LUNCH)
      fail("weighed a food that has no weight")
    } catch (expected: InvalidEntryException) {}
    assertEquals(2.0 to thali.defaultPortion, nutrition.lastAmount(thali))

    // The coach cannot weigh it either, and says so.
    val byWeight = logFood().execute(args("food" to "300 g canteen thali", "date" to "yesterday"))
    assertFalse(byWeight.ok)
    assertTrue(byWeight.payload["error"].toString(), "how many servings" in byWeight.payload["error"].toString())
    assertTrue(logFood().execute(args("food" to "1 canteen thali", "date" to "yesterday")).ok)
    assertFalse(FoodInfoTool(foods, nutrition, user).execute(args("food" to "canteen thali")).payload.containsKey("calories_per_100g"))

    val entry = nutrition.log(bar, 2.0)
    assertEquals(420.0, entry.nutrients.kcal, 0.01)

    assertTrue(foods.deleteCustom(bar.id))
    assertNull(foods.byId(bar.id))
    assertFalse("a shipped food cannot be deleted", foods.deleteCustom("idli"))
    assertNotNull(foods.byId("idli"))
    // The diary keeps what was eaten.
    val kept = nutrition.dayNow(today).entries.single()
    assertEquals("protein bar", kept.name)
    assertEquals(420.0, kept.nutrients.kcal, 0.01)
    assertEquals(listOf("Canteen thali"), nutrition.recentFoods.first().map { it.name })
  }

  @Test
  fun aFoodOfTheUsersOwnMustMakeSense() = runTest {
    foods.addCustom("Granola", Nutrients(180.0, 4.0, 30.0, 5.0), servingGrams = 40.0)
    for (attempt in listOf<suspend () -> Unit>(
      { foods.addCustom(" ", Nutrients(100.0, 1.0, 1.0, 1.0)) },
      { foods.addCustom("granola", Nutrients(100.0, 1.0, 1.0, 1.0)) },
      { foods.addCustom("Idli", Nutrients(100.0, 1.0, 1.0, 1.0)) },
      { foods.addCustom("Air", Nutrients(0.0, 0.0, 0.0, 0.0)) },
      { foods.addCustom("Slip", Nutrients(100.0, 80.0, 0.0, 0.0)) }, // 80 g protein is 320 kcal
      { foods.addCustom("Dense", Nutrients(500.0, 0.0, 0.0, 50.0), servingGrams = 20.0) }, // 2500 kcal per 100 g
      { foods.addCustom("Negative", Nutrients(100.0, -1.0, 0.0, 0.0)) },
      { foods.addCustom("Weightless", Nutrients(100.0, 1.0, 1.0, 1.0), servingGrams = 0.0) },
    )) {
      try {
        attempt()
        fail("accepted a food that cannot be right")
      } catch (expected: InvalidEntryException) {
        assertTrue(expected.message!!.isNotBlank())
      }
    }
    assertEquals(1, foods.index().foods.count { it.custom })
  }

  @Test
  fun foodTheCoachSavedCanBeTakenBack() = runTest {
    val kept = nutrition.log(food("Idli"), 2.0, meal = MealType.BREAKFAST)
    val outcome = logFood().execute(args("food" to "a vada and a coffee", "meal" to "breakfast"))
    assertTrue(outcome.payload.toString(), outcome.ok)
    assertEquals(3, nutrition.dayNow(today).entries.size)

    val undone = logFood().undo(outcome.receipt!!)

    assertTrue(undone.undone)
    assertEquals("Removed those 2 entries from your food diary.", undone.message)
    // What the user logged by hand is not the coach's to remove.
    assertEquals(listOf(kept.id), nutrition.dayNow(today).entries.map { it.id })
    val again = logFood().undo(outcome.receipt!!)
    assertFalse(again.undone)
    assertEquals("It was already gone from your food diary.", again.message)
  }

  @Test
  fun theCoachSavesWhatTheUserSaysTheyAte() = runTest {
    profiles.save(profile)
    body.logWeight(70.0)

    val outcome = logFood().execute(args("food" to "3 idli, a vada and sambar", "meal" to "breakfast"))

    assertTrue(outcome.payload.toString(), outcome.ok)
    assertEquals(true, outcome.payload["saved"])
    assertEquals("breakfast", outcome.payload["meal"])
    assertEquals(today.toString(), outcome.payload["date"])
    val items = outcome.payload["items"] as List<*>
    assertEquals(3, items.size)
    assertTrue(items[0].toString(), items[0].toString().startsWith("Idli, 3 pieces (120 g): 17"))
    assertFalse(outcome.payload.containsKey("not_saved"))

    val day = nutrition.dayNow(today)
    assertEquals(listOf("Idli", "Medu vada", "Sambar"), day.entries.map { it.name })
    assertTrue(day.entries.all { it.meal == MealType.BREAKFAST })
    assertEquals(day.total.kcal, (outcome.payload["calories_saved"] as Int).toDouble(), 0.0)
    assertEquals(day.total.kcal, (outcome.payload["calories_that_day"] as Int).toDouble(), 0.0)
    assertEquals(outcome.payload["calories_saved"], items.sumOf { it.toString().substringAfterLast(": ").removeSuffix(" kcal").toInt() })
    val target = user.current()!!.targets!!.calories
    assertEquals(target - (outcome.payload["calories_that_day"] as Int), outcome.payload["calories_left_that_day"])
    assertEquals(EntrySource.COACH, db.mealDao().day(today).first().source)
  }

  @Test
  fun theCoachHearsTheMealAndTheDayFromTheWords() = runTest {
    val tool = logFood()
    assertEquals("dinner", tool.execute(args("food" to "I had 2 chapati and dal for dinner")).payload["meal"])
    assertEquals("breakfast", tool.execute(args("food" to "1 coffee")).payload["meal"]) // 08:00 by the clock
    val yesterday = tool.execute(args("food" to "1 banana", "date" to "yesterday"))
    assertEquals(today.minusDays(1).toString(), yesterday.payload["date"])
    assertEquals(listOf("Banana"), nutrition.dayNow(today.minusDays(1)).entries.map { it.name })
    assertFalse(tool.execute(args("food" to "1 banana", "date" to today.plusDays(2).toString())).ok)
  }

  @Test
  fun theCoachSaysWhatItCouldNotPlaceInsteadOfGuessing() = runTest {
    val tool = logFood()

    val partial = tool.execute(args("food" to "2 idli, unobtainium stew, curry"))
    assertTrue(partial.ok)
    assertEquals(listOf("Idli"), nutrition.dayNow(today).entries.map { it.name })
    val notSaved = (partial.payload["not_saved"] as List<*>).joinToString(" | ")
    assertTrue(notSaved, "unobtainium stew: not in the food list" in notSaved)
    assertTrue(notSaved, "curry: could be" in notSaved && "Ask the user which one" in notSaved)

    val nothing = tool.execute(args("food" to "unobtainium stew"))
    assertFalse(nothing.ok)
    assertTrue(nothing.payload["error"].toString().startsWith("Nothing saved."))

    assertFalse(tool.execute(args()).ok)
    assertFalse("an amount no one eats", tool.execute(args("food" to "200 chicken biryani")).ok)
    assertFalse(tool.execute(args("food" to "90 idli")).ok)
    assertEquals(1, nutrition.dayNow(today).entries.size)
  }

  private fun said(message: String, vararg earlier: String) = Heard(message, (earlier.toList() + message).joinToString("\n"))

  private suspend fun diary() = nutrition.dayNow(today).entries.map { "${formatAmount(it.quantity)} ${it.name}" }

  @Test
  fun foodTheModelMadeUpIsNotSaved() = runTest {
    // Seen with a small model: the user said coffee, the call said sambar.
    val swapped = logFood().execute(ToolArgs(mapOf("food" to "2 idli, 1 cup sambar"), said("I had 2 idli and a coffee for breakfast")))
    assertTrue(swapped.payload.toString(), swapped.ok)
    assertEquals(listOf("2 Idli", "1 Coffee with milk and sugar"), diary())
    assertEquals("breakfast", swapped.payload["meal"])
    assertEquals(2, (swapped.payload["items"] as List<*>).size)
  }

  @Test
  fun foodNobodyMentionedIsRefused() = runTest {
    val invented = logFood().execute(ToolArgs(mapOf("food" to "2 idli, 1 cup sambar"), said("please log my breakfast")))
    assertFalse(invented.ok)
    assertTrue(invented.payload["error"].toString(), "did not say" in invented.payload["error"].toString())
    assertTrue(diary().isEmpty())
  }

  @Test
  fun foodTheModelLeftOutIsStillSaved() = runTest {
    val partial = logFood().execute(ToolArgs(mapOf("food" to "20 idli"), said("3 idli, a vada and a coffee")))
    assertTrue(partial.ok)
    // The amounts are the user's too: 3 idli, not the model's 20.
    assertEquals(listOf("3 Idli", "1 Medu vada", "1 Coffee with milk and sugar"), diary())
  }

  @Test
  fun whatTheUserRefersBackToCanBeSaved() = runTest {
    // "The chicken one" names no food by itself; the earlier messages do.
    val referred =
      logFood().execute(ToolArgs(mapOf("food" to "1 plate chicken biryani"), said("the chicken one", "I had biryani for lunch", "Which one: Chicken biryani or Vegetable biryani?")))
    assertTrue(referred.payload.toString(), referred.ok)
    assertEquals(listOf("1 Chicken biryani"), diary())

    // The model tidying up loose wording is fine, as long as the food is the one that was said.
    val tidied = logFood().execute(ToolArgs(mapOf("food" to "2 chapati, 1 cup dal"), said("had rotis with some dal, two of them, at my friend's place")))
    assertTrue(tidied.payload.toString(), tidied.ok)
    assertEquals(listOf("1 Chicken biryani", "2 Chapati", "1 Dal (plain paruppu)"), diary())
  }

  @Test
  fun aPlainReportIsSavedWithoutAskingTheModel() = runTest {
    val tool = logFood()
    assertEquals(mapOf("food" to "I had 2 idli and a coffee for breakfast"), tool.direct("I had 2 idli and a coffee for breakfast"))
    assertEquals(mapOf("food" to "Yesterday I had 2 dosa", "date" to "yesterday"), tool.direct("Yesterday I had 2 dosa"))
    // Anything not fully understood, or not a plain report, is left to the model.
    for (other in listOf("I had 2 idli and some unobtainium", "I had curry", "Should I have 2 idli?", "I had a great workout", "2 idli", "I had 300 idli")) {
      val claimed = tool.direct(other)
      if (claimed != null) assertFalse(other, tool.execute(ToolArgs(claimed, said(other))).ok)
      else assertNull(other, claimed)
    }
    assertTrue(diary().isEmpty())

    val outcome = tool.execute(ToolArgs(tool.direct("Yesterday I had 2 dosa")!!, said("Yesterday I had 2 dosa")))
    assertTrue(outcome.ok)
    assertEquals(today.minusDays(1).toString(), outcome.payload["date"])
    // What the model is given to say reads like a sentence, not like a record.
    assertEquals("Saved to yesterday's breakfast: 2 pieces (120 g) of Plain dosa (300 kcal). That is 300 kcal and 7.8 g protein. Eaten that day: 300 kcal.", outcome.account)
  }

  @Test
  fun theDayTheUserNamedIsUsedWhenTheModelLeavesItOut() = runTest {
    val outcome = logFood().execute(ToolArgs(mapOf("food" to "2 dosa"), said("I had 2 dosa yesterday night")))
    assertTrue(outcome.payload.toString(), outcome.ok)
    assertEquals(today.minusDays(1).toString(), outcome.payload["date"])
    assertEquals("dinner", outcome.payload["meal"])
  }

  @Test
  fun theCoachTakesFoodsRunTogether() = runTest {
    val outcome = logFood().execute(args("food" to "2 idli 1 vada 1 coffee"))
    assertTrue(outcome.payload.toString(), outcome.ok)
    assertEquals(listOf("Idli", "Medu vada", "Coffee with milk and sugar"), nutrition.dayNow(today).entries.map { it.name })
    assertEquals(listOf(2.0, 1.0, 1.0), nutrition.dayNow(today).entries.map { it.quantity })
  }

  @Test
  fun theCoachRespectsTheUsersDietAndHabits() = runTest {
    profiles.save(profile.copy(diet = Diet.VEGETARIAN))
    val tool = logFood()

    assertEquals("Vegetable biryani", (tool.execute(args("food" to "1 plate biryani")).payload["items"] as List<*>).single().toString().substringBefore(','))
    // Named outright, a dish is logged as said: the user knows what they ate.
    assertEquals("Chicken biryani", (tool.execute(args("food" to "1 plate chicken biryani")).payload["items"] as List<*>).single().toString().substringBefore(','))

    // A plain word keeps its plain meaning, whatever else the user has been eating.
    nutrition.log(food("Masala dosa"), 1.0)
    assertEquals("Plain dosa", (tool.execute(args("food" to "dosa")).payload["items"] as List<*>).single().toString().substringBefore(','))
  }

  @Test
  fun theCoachLooksFoodUpRatherThanRemembering() = runTest {
    val tool = FoodInfoTool(foods, nutrition, user)

    val dosa = tool.execute(args("food" to "masala dosa")).payload
    assertEquals("Masala dosa", dosa["food"])
    assertEquals("1 piece (204 g)", dosa["amount"])
    assertTrue((dosa["calories"] as Int) in 330..450)
    assertTrue(dosa.containsKey("note"))

    val idli = tool.execute(args("food" to "idly")).payload
    assertEquals("Idli", idli["food"])
    assertFalse(idli.containsKey("note"))
    assertTrue((idli["similar"] as List<*>).isNotEmpty())

    assertFalse(tool.execute(args("food" to "unobtainium")).ok)
    assertFalse(tool.execute(args()).ok)
  }

  @Test
  fun theSummaryCountsWhatWasEatenToday() = runTest {
    profiles.save(profile)
    body.logWeight(70.0)
    nutrition.log(food("Chicken biryani"), 1.0)
    nutrition.log(food("Banana"), 1.0, date = today.minusDays(1))

    val payload = SummaryTool(user, nutrition, ProgressRepository(body, user, { null }, clock), clock).execute(args()).payload

    val eaten = payload["eaten_today"] as Map<*, *>
    val left = payload["left_today"] as Map<*, *>
    val targets = user.current()!!.targets!!
    assertEquals(746, eaten["calories"])
    assertEquals(targets.calories - 746, left["calories"])
    assertEquals(targets.proteinG - (eaten["protein_g"] as Int), left["protein_g"])
  }
}
