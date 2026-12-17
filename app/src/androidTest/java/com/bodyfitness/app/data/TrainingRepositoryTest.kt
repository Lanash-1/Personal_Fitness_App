package com.bodyfitness.app.data

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bodyfitness.app.coach.tools.CreatePlanTool
import com.bodyfitness.app.coach.tools.LogSetsTool
import com.bodyfitness.app.coach.tools.PlanTool
import com.bodyfitness.app.coach.tools.SearchExerciseTool
import com.bodyfitness.app.coach.tools.WorkoutHistoryTool
import com.bodyfitness.app.data.db.AppDatabase
import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.seed.ExerciseSeed
import com.bodyfitness.app.data.seed.ExerciseSeedSource
import com.bodyfitness.app.domain.ActivityLevel
import com.bodyfitness.app.domain.Diet
import com.bodyfitness.app.domain.Equipment
import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.domain.Experience
import com.bodyfitness.app.domain.Goal
import com.bodyfitness.app.domain.Pace
import com.bodyfitness.app.domain.Place
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.Sex
import com.bodyfitness.app.domain.Suggestion
import com.bodyfitness.app.domain.TrainingPlace
import com.bodyfitness.app.domain.WorkoutSession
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Plans, workouts and the coach's workout tools against the real database and exercise list. */
@RunWith(AndroidJUnit4::class)
class TrainingRepositoryTest {

  private lateinit var db: AppDatabase
  private lateinit var exercises: ExerciseRepository
  private lateinit var profiles: ProfileRepository
  private lateinit var training: TrainingRepository

  private var now: Instant = Instant.parse("2026-12-15T10:00:00Z")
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
      homeEquipment = setOf(Equipment.DUMBBELLS),
      diet = Diet.VEGETARIAN,
    )

  @Before
  fun open() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder<AppDatabase>(context).setDriver(BundledSQLiteDriver()).build()
    val seed = ExerciseSeedSource {
      seedReads++
      context.assets.open(ExerciseSeed.ASSET_PATH).bufferedReader().use { it.readText() }
    }
    exercises = ExerciseRepository(db.exerciseDao(), db.metaDao(), seed)
    profiles = ProfileRepository(db.profileDao(), clock)
    training = TrainingRepository(db.planDao(), db.workoutDao(), exercises, clock)
  }

  @After
  fun close() {
    db.close()
  }

  private fun later(minutes: Long) {
    now = now.plus(Duration.ofMinutes(minutes))
  }

  private suspend fun named(name: String): Exercise = exercises.index().exercises.single { it.name == name }

  private fun args(vararg pairs: Pair<String, Any?>) = ToolArgs(mapOf(*pairs))

  /** Does the next planned workout at the gym, logging [reps] at [kg] for every set of every exercise. */
  private suspend fun doNextWorkout(kg: Double = 40.0, reps: Int = 10): WorkoutSession {
    val id = training.start(training.nextDay()!!, Place.GYM)
    val session = training.session(id).first()!!
    for (item in session.items) repeat(item.target.sets) {
      if (item.exercise.timed) training.logSet(item.id, null, null, 30) else training.logSet(item.id, reps, kg.takeIf { item.exercise.weighted }, null)
    }
    later(45)
    assertTrue(training.finish(id))
    return training.session(id).first()!!
  }

  @Test
  fun theBundledExercisesAreLoadedOnceAndRememberedAcrossRestarts() = runTest {
    val index = exercises.index()
    assertTrue("only ${index.exercises.size} exercises", index.exercises.size > 850)
    assertEquals("Barbell Squat", index.search("squat").first().name)
    assertEquals(1, seedReads)

    // A new process: the list is already in the database, so the file is not parsed again.
    val restarted = ExerciseRepository(db.exerciseDao(), db.metaDao()) { fail("the seed must not be read again").let { "" } }
    assertEquals(index.exercises.size, restarted.index().exercises.size)
    assertEquals(named("Plank").instructions, restarted.byId(named("Plank").id)!!.instructions)
  }

  @Test
  fun aPlanIsSavedAndReadBackWithItsExercises() = runTest {
    assertNull(training.plan())
    assertNull(training.brief())

    val plan = training.createPlan(profile)

    assertEquals("Full body, 3x a week", plan.name)
    assertEquals(listOf("Full body A", "Full body B"), plan.days.map { it.name })
    val first = plan.days[0].slots[0]
    assertEquals("Barbell Squat", first.gym!!.name)
    assertEquals("Dumbbell Squat", first.home!!.name)
    assertEquals(3, first.target.sets)
    assertEquals(plan, training.plan.first())
    assertEquals(plan.days[0], training.nextDay.first())
  }

  @Test
  fun aNewPlanReplacesTheOldOneButKeepsItForHistory() = runTest {
    val old = training.createPlan(profile)
    doNextWorkout()

    val new = training.createPlan(profile.copy(trainingDays = 4))

    assertNotEquals(old.id, new.id)
    assertEquals("Upper / lower, 4x a week", training.plan()!!.name)
    // The finished workout belonged to the old plan, so the new one starts from its first day.
    assertEquals("Upper body A", training.nextDay()!!.name)
    assertEquals("Full body A", training.finishedNow(5).single().name)
  }

  @Test
  fun workoutsRotateThroughThePlan() = runTest {
    training.createPlan(profile)

    assertEquals("Full body A", training.nextDay()!!.name)
    doNextWorkout()
    later(60 * 24)
    assertEquals("Full body B", training.nextDay()!!.name)
    doNextWorkout()
    later(60 * 24)
    assertEquals("Full body A", training.nextDay()!!.name)
    assertEquals(listOf("Full body B", "Full body A"), training.finishedNow(5).map { it.name })
  }

  @Test
  fun startingAWorkoutLaysOutThePlannedExercisesForThePlace() = runTest {
    val plan = training.createPlan(profile)

    val id = training.start(plan.days[0], Place.HOME)
    val session = training.session(id).first()!!

    assertFalse(session.finished)
    assertEquals(Place.HOME, session.place)
    assertEquals(plan.days[0].slotsFor(Place.HOME).map { it.home!!.name }, session.items.map { it.exercise.name })
    assertEquals(plan.days[0].slots[0].target, session.items[0].target)
    assertEquals(session, training.inProgress.first())
    // There is only ever one workout in progress.
    assertEquals(id, training.start(plan.days[1], Place.GYM))
    assertEquals(id, training.startEmpty(Place.GYM))
  }

  @Test
  fun setsAreCheckedBeforeTheyAreSaved() = runTest {
    val id = training.startEmpty(Place.GYM)
    val bench = training.addExercise(id, named("Barbell Bench Press"))
    val plank = training.addExercise(id, named("Plank"))

    for (attempt in
      listOf<suspend () -> Any>(
        { training.logSet(bench, null, 60.0, null) },
        { training.logSet(bench, 0, 60.0, null) },
        { training.logSet(bench, 500, 60.0, null) },
        { training.logSet(bench, 8, -5.0, null) },
        { training.logSet(bench, 8, 5000.0, null) },
        { training.logSet(plank, 10, null, null) },
        { training.logSet(plank, null, null, 0) },
        { training.logSet(999_999, 8, 60.0, null) },
      )) {
      try {
        attempt()
        fail("an invalid set was saved")
      } catch (expected: InvalidEntryException) {
        assertTrue(expected.message!!.isNotBlank())
      }
    }
    assertEquals(0, training.session(id).first()!!.setCount)

    training.logSet(bench, 8, 60.004, null)
    training.logSet(bench, 8, 0.0, null)
    training.logSet(plank, null, null, 45)
    val saved = training.session(id).first()!!
    assertEquals(listOf(60.0, null), saved.items[0].done.map { it.weightKg })
    assertEquals(45, saved.items[1].done.single().seconds)
    assertEquals(480.0, saved.volumeKg, 0.001)
  }

  @Test
  fun setsCanBeCorrectedAndRemoved() = runTest {
    val id = training.startEmpty(Place.GYM)
    val bench = training.addExercise(id, named("Barbell Bench Press"))
    val first = training.logSet(bench, 8, 60.0, null)
    val second = training.logSet(bench, 7, 60.0, null)

    training.updateSet(second, 9, 62.5, null)
    training.deleteSet(first)

    val done = training.session(id).first()!!.items.single().done
    assertEquals(1, done.size)
    assertEquals(9 to 62.5, done[0].reps to done[0].weightKg)
  }

  @Test
  fun finishingKeepsOnlyWhatWasDone() = runTest {
    val plan = training.createPlan(profile)
    val id = training.start(plan.days[0], Place.GYM)
    val items = training.session(id).first()!!.items
    training.logSet(items[0].id, 8, 50.0, null)
    training.logSet(items[0].id, 8, 50.0, null)
    later(30)

    assertTrue(training.finish(id))

    val finished = training.session(id).first()!!
    assertTrue(finished.finished)
    assertEquals(listOf(items[0].exercise.name), finished.items.map { it.exercise.name })
    assertEquals(Duration.ofMinutes(30), finished.duration)
    assertNull(training.inProgress())
  }

  @Test
  fun aWorkoutWithNothingLoggedIsDiscardedAndDoesNotAdvanceThePlan() = runTest {
    val plan = training.createPlan(profile)
    val id = training.start(plan.days[0], Place.GYM)

    assertFalse(training.finish(id))

    assertNull(training.session(id).first())
    assertTrue(training.finishedNow(5).isEmpty())
    assertEquals("Full body A", training.nextDay()!!.name)
  }

  @Test
  fun deletingAWorkoutRemovesItsSetsFromHistory() = runTest {
    training.createPlan(profile)
    val done = doNextWorkout(kg = 60.0, reps = 12)
    val squat = named("Barbell Squat")
    val target = done.items.first { it.exercise.id == squat.id }.target
    assertEquals(Suggestion.Kind.ADD_WEIGHT, training.suggestion(squat, target, exceptSessionId = -1).kind)

    training.delete(done.id)

    assertEquals(Suggestion.Kind.FIRST_TIME, training.suggestion(squat, target, exceptSessionId = -1).kind)
    assertTrue(training.finishedNow(5).isEmpty())
  }

  @Test
  fun theNextTargetComesFromEarlierWorkoutsNotTheCurrentOne() = runTest {
    training.createPlan(profile)
    doNextWorkout(kg = 60.0, reps = 12) // Full body A
    later(60 * 24)
    doNextWorkout(kg = 30.0, reps = 9) // Full body B
    later(60 * 24)

    val id = training.start(training.nextDay()!!, Place.GYM) // Full body A again
    val session = training.session(id).first()!!
    val squat = session.items.first { it.exercise.name == "Barbell Squat" }
    training.logSet(squat.id, 5, 100.0, null)

    val suggestion = training.suggestion(squat.exercise, squat.target, exceptSessionId = id)

    assertEquals(Suggestion.Kind.ADD_WEIGHT, suggestion.kind)
    assertEquals(65.0, suggestion.weightKg!!, 0.0)
    assertEquals("60 kg × 12, 12, 12", suggestion.lastTime)
    assertEquals(today.minusDays(2), suggestion.lastDate)
  }

  @Test
  fun swappingAnExerciseChangesTheWorkoutAndThePlanForThatPlace() = runTest {
    val plan = training.createPlan(profile)
    val id = training.start(plan.days[0], Place.GYM)
    val squat = training.session(id).first()!!.items[0]
    val legPress = named("Leg Press")

    training.swapExercise(squat.id, legPress)

    val items = training.session(id).first()!!.items
    assertEquals("Leg Press", items[0].exercise.name)
    assertEquals(squat.target, items[0].target)
    val slot = training.plan()!!.days[0].slots[0]
    assertEquals("Leg Press", slot.gym!!.name)
    assertEquals("the home version is untouched", "Dumbbell Squat", slot.home!!.name)
  }

  @Test
  fun swappingAfterSetsWereLoggedKeepsThemAndAddsTheNewExercise() = runTest {
    val plan = training.createPlan(profile)
    val id = training.start(plan.days[0], Place.GYM)
    val squat = training.session(id).first()!!.items[0]
    training.logSet(squat.id, 8, 60.0, null)

    training.swapExercise(squat.id, named("Leg Press"))

    val items = training.session(id).first()!!.items
    assertEquals("Barbell Squat", items[0].exercise.name)
    assertEquals(1, items[0].done.size)
    assertEquals("Leg Press", items.last().exercise.name)
    assertEquals("Leg Press", training.plan()!!.days[0].slots[0].gym!!.name)
  }

  @Test
  fun aWorkoutLeftOpenIsClosedAtItsLastSet() = runTest {
    val id = training.startEmpty(Place.GYM)
    val bench = training.addExercise(id, named("Barbell Bench Press"))
    later(20)
    training.logSet(bench, 8, 60.0, null)
    val lastSetAt = now

    later(60)
    training.tidyStale()
    assertNotNull("an hour is not stale", training.inProgress())

    later(60 * 13)
    training.tidyStale()
    assertNull(training.inProgress())
    assertEquals(lastSetAt, training.session(id).first()!!.finishedAt)
  }

  @Test
  fun anAbandonedEmptyWorkoutIsRemoved() = runTest {
    val id = training.startEmpty(Place.GYM)
    later(60 * 13)

    // Starting again tidies up first, so the stale one does not block the new workout.
    val fresh = training.startEmpty(Place.HOME)

    assertNotEquals(id, fresh)
    assertNull(training.session(id).first())
  }

  @Test
  fun setsLoggedOutsideAWorkoutGetAWorkoutOfTheirOwn() = runTest {
    val squat = named("Barbell Squat")

    val first = training.logSets(squat, 3, 10, 60.0, null, today, Place.GYM, EntrySource.COACH)
    val second = training.logSets(squat, 1, 8, 65.0, null, today, Place.GYM, EntrySource.COACH)
    val pushUps = training.logSets(named("Push-Up"), 2, 15, null, null, today, Place.GYM, EntrySource.COACH)

    assertTrue(first.newWorkout)
    assertFalse(second.newWorkout)
    assertEquals(4, second.totalSets)
    assertEquals(first.session.id, pushUps.session.id)
    val session = training.finishedNow(5).single()
    assertTrue(session.finished)
    assertEquals(listOf("Barbell Squat", "Push-Up"), session.items.map { it.exercise.name })
    assertEquals(listOf(10, 10, 10, 8), session.items[0].done.map { it.reps })
    assertNull(training.inProgress())
  }

  @Test
  fun setsLoggedDuringAWorkoutJoinIt() = runTest {
    val plan = training.createPlan(profile)
    val id = training.start(plan.days[0], Place.GYM)

    val logged = training.logSets(named("Barbell Squat"), 2, 8, 60.0, null, today, Place.GYM, EntrySource.COACH)

    assertEquals(id, logged.session.id)
    assertFalse(logged.newWorkout)
    val session = training.inProgress()!!
    assertEquals(plan.days[0].slotsFor(Place.GYM).size, session.items.size)
    assertEquals(2, session.items[0].done.size)
  }

  @Test
  fun setsForAnEarlierDayAreFiledOnThatDay() = runTest {
    val yesterday = today.minusDays(1)

    val logged = training.logSets(named("Push-Up"), 3, 12, null, null, yesterday, Place.HOME, EntrySource.COACH)

    assertEquals(yesterday, logged.session.date)
    assertTrue(logged.session.finished)
    try {
      training.logSets(named("Push-Up"), 3, 12, null, null, today.plusDays(1), Place.HOME, EntrySource.COACH)
      fail("a workout in the future was saved")
    } catch (expected: InvalidEntryException) {}
  }

  @Test
  fun theCoachIsBriefedOnThePlanAndTheLastWorkout() = runTest {
    training.createPlan(profile)
    val before = training.brief()!!
    assertEquals("Full body, 3x a week", before.planName)
    assertEquals("Full body A", before.nextWorkout)
    assertEquals("Barbell Squat", before.nextExercises.first())
    assertNull(before.lastWorkout)

    doNextWorkout()
    val id = training.start(training.nextDay()!!, Place.GYM)

    val after = training.brief()!!
    assertEquals("Full body A", after.lastWorkout)
    assertEquals(today, after.lastWorkoutDate)
    assertEquals("Full body B", after.inProgress)
    // The workout in progress has not been finished, so it is still the next one.
    assertEquals("Full body B", after.nextWorkout)
    training.finish(id)
  }

  @Test
  fun theCoachLogsSetsByTheNameTheUserSays() = runTest {
    profiles.save(profile)
    val tool = LogSetsTool(training, exercises, profiles, clock)

    val outcome = tool.execute(args("exercise" to "squats", "sets" to 3, "reps" to "10", "weight_kg" to 60))

    assertTrue(outcome.payload.toString(), outcome.ok)
    assertEquals("Barbell Squat", outcome.payload["exercise"])
    assertEquals(3, outcome.payload["sets"])
    assertEquals(today.toString(), outcome.payload["date"])
    val item = training.finishedNow(1).single().items.single()
    assertEquals(listOf(60.0, 60.0, 60.0), item.done.map { it.weightKg })
  }

  @Test
  fun theCoachPrefersTheUsersOwnExerciseAndRespectsBodyweight() = runTest {
    profiles.save(profile.copy(place = TrainingPlace.HOME))
    training.createPlan(profile.copy(place = TrainingPlace.HOME))
    val tool = LogSetsTool(training, exercises, profiles, clock)

    // The plan's squat is the dumbbell squat, so that is what "squats" means for this user.
    assertEquals("Dumbbell Squat", tool.execute(args("exercise" to "squats", "sets" to 3, "reps" to 10, "weight_kg" to 10)).payload["exercise"])
    // No weight, one set implied.
    val pushUps = tool.execute(args("exercise" to "push ups", "reps" to 20))
    assertEquals("Push-Up", pushUps.payload["exercise"])
    assertEquals(1, pushUps.payload["sets"])
    // Holds are counted in seconds.
    val plank = tool.execute(args("exercise" to "plank", "sets" to 2, "reps" to 45))
    assertEquals(45, plank.payload["seconds"])
    assertEquals(listOf(45, 45), training.finishedNow(1).single().items.last().done.map { it.seconds })
  }

  @Test
  fun aLooseNameMeansTheVersionForWhereTheUserTrains() = runTest {
    profiles.save(profile)
    val plan = training.createPlan(profile)
    val tool = LogSetsTool(training, exercises, profiles, clock)
    suspend fun squats() = tool.execute(args("exercise" to "squats", "sets" to 1, "reps" to 10, "weight_kg" to 20)).payload["exercise"]

    // Mid-workout at home, "squats" are the plan's home squat...
    val home = training.start(plan.days[0], Place.HOME)
    assertEquals("Dumbbell Squat", squats())
    training.finish(home)
    assertEquals("Dumbbell Squat", squats())

    // ...and at the gym, the gym one.
    later(60 * 24)
    val gym = training.start(plan.days[1], Place.GYM)
    assertEquals("Barbell Squat", squats())
    training.finish(gym)
  }

  @Test
  fun anExactNameIsTakenAtItsWord() = runTest {
    profiles.save(profile)
    training.createPlan(profile) // has the Romanian deadlift, not the conventional one
    val tool = LogSetsTool(training, exercises, profiles, clock)

    assertEquals("Deadlift", tool.execute(args("exercise" to "deadlifts", "sets" to 3, "reps" to 5, "weight_kg" to 80)).payload["exercise"])
    assertEquals("Goblet Squat", tool.execute(args("exercise" to "goblet squat", "sets" to 3, "reps" to 10, "weight_kg" to 16)).payload["exercise"])
    assertEquals("Romanian Deadlift", tool.execute(args("exercise" to "rdl", "sets" to 3, "reps" to 8, "weight_kg" to 50)).payload["exercise"])
  }

  @Test
  fun setsTheCoachSavedCanBeTakenBack() = runTest {
    profiles.save(profile)
    val tool = LogSetsTool(training, exercises, profiles, clock)

    // A workout made just to hold them goes with them.
    val alone = tool.execute(args("exercise" to "squats", "sets" to 3, "reps" to 10, "weight_kg" to 60))
    assertEquals("Saved 3 sets of Barbell Squat: 10 reps at 60 kg.", alone.account)
    assertEquals(1, training.finishedNow(5).size)
    val undone = tool.undo(alone.receipt!!)
    assertTrue(undone.undone)
    assertEquals("Removed those 3 sets from your workout log.", undone.message)
    assertTrue(training.finishedNow(5).isEmpty())
    assertFalse("nothing left to take back", tool.undo(alone.receipt!!).undone)

    // Sets added to a workout that was already there leave the rest of it alone.
    val plan = training.createPlan(profile)
    val id = training.start(plan.days[0], Place.GYM)
    val first = training.session(id).first()!!.items.first()
    training.logSet(first.id, 8, 40.0, null)
    val joined = tool.execute(args("exercise" to first.exercise.name, "sets" to 2, "reps" to 8, "weight_kg" to 40))
    assertTrue(joined.payload.toString(), joined.ok)
    assertEquals(3, training.session(id).first()!!.items.first().done.size)
    assertEquals("Saved 2 sets of ${first.exercise.name}: 8 reps at 40 kg. That makes 3 sets of it that day.", joined.account)

    assertEquals("Removed those 2 sets from your workout log.", tool.undo(joined.receipt!!).message)
    val after = training.session(id).first()!!
    assertEquals(1, after.items.first().done.size)
    assertEquals(plan.days[0].slots.size, after.items.size)
    training.finish(id)
  }

  @Test
  fun theCoachSavesTheNumbersTheUserSaidNotTheModelsOwn() = runTest {
    profiles.save(profile)
    val tool = LogSetsTool(training, exercises, profiles, clock)
    fun heard(message: String) = Heard(message, message)

    // The example from the tool's description, when the user said something else.
    val copied = tool.execute(ToolArgs(mapOf("exercise" to "squats", "sets" to 3, "reps" to 10, "weight_kg" to 60), heard("I did some bench press today")))
    assertFalse(copied.ok)
    assertTrue(copied.payload["error"].toString(), copied.payload["error"].toString().contains("did not mention squats"))

    val wrongReps = tool.execute(ToolArgs(mapOf("exercise" to "bench press", "sets" to 3, "reps" to 10, "weight_kg" to 40), heard("bench press, 3 sets of 8 at 40")))
    assertEquals("Not saved: the user did not say 10 repetitions. Ask them how many they did.", wrongReps.payload["error"])
    val wrongWeight = tool.execute(ToolArgs(mapOf("exercise" to "bench press", "sets" to 3, "reps" to 8, "weight_kg" to 60), heard("bench press, 3 sets of 8 at 40")))
    assertEquals("Not saved: the user did not say 60 kg. Ask them what weight they used.", wrongWeight.payload["error"])
    assertTrue("nothing was saved along the way", training.finishedNow(5).isEmpty())

    // Said in words, in pounds, or a day late: all still the user's own numbers.
    assertTrue(tool.execute(ToolArgs(mapOf("exercise" to "bench press", "sets" to 3, "reps" to 8, "weight_kg" to 40), heard("three sets of eight on the bench press with 40 kg"))).ok)
    val pounds = tool.execute(ToolArgs(mapOf("exercise" to "deadlift", "sets" to 1, "reps" to 5, "weight_kg" to 135), heard("deadlift 5 reps at 135 lbs yesterday")))
    assertEquals(61.2, pounds.payload["weight_kg"])
    assertEquals(today.minusDays(1).toString(), pounds.payload["date"])
  }

  @Test
  fun aPlainReportOfSetsIsSavedWithoutWaitingForTheModel() = runTest {
    profiles.save(profile)
    val tool = LogSetsTool(training, exercises, profiles, clock)

    assertEquals(mapOf("exercise" to "squats", "sets" to 3, "reps" to 10, "weight_kg" to 60.0), tool.direct("I did 3 sets of 10 squats at 60 kg"))
    assertEquals(mapOf("exercise" to "push-ups", "sets" to 1, "reps" to 20, "date" to "yesterday"), tool.direct("did 20 push-ups yesterday"))
    assertEquals(mapOf("exercise" to "plank", "sets" to 2, "reps" to 45), tool.direct("plank 2x45 seconds"))

    for (other in
      listOf(
        "I did 3 sets of 10 chest at 40 kg", // a muscle, not an exercise
        "I did 20 flurbles",
        "I did 30 minutes of running",
        "I did a 60 second squat",
        "Should I do 3x10 squats?",
        "I had 2 idli",
      )) {
      assertNull(other, tool.direct(other))
    }

    // What it claims, it saves, with the user's words as the check.
    val message = "bench press 3x8 at 135 lbs"
    val outcome = tool.execute(ToolArgs(tool.direct(message)!!, Heard(message, message)))
    assertTrue(outcome.payload.toString(), outcome.ok)
    assertEquals(61.2, outcome.payload["weight_kg"])
    assertEquals(3, training.finishedNow(1).single().items.single().done.size)
  }

  @Test
  fun aPlanTheCoachMadeCanBeSwappedBackForTheEarlierOne() = runTest {
    profiles.save(profile)
    val earlier = training.createPlan(profile)
    val tool = CreatePlanTool(training, profiles)

    // Showing it changes nothing.
    val shown = tool.preview(args("days" to 4))
    assertTrue(shown.payload.toString(), shown.ok)
    assertTrue(shown.account, shown.account!!.startsWith("A new training plan: Upper / lower, 4x a week. Workouts of about 45 minutes: "))
    assertTrue(shown.account, shown.account!!.contains("It replaces your current plan (Full body, 3x a week)."))
    assertEquals(earlier, training.plan())
    assertEquals(3, profiles.current()!!.trainingDays)

    val done = tool.execute(args("days" to 4))
    assertTrue(done.payload.toString(), done.ok)
    val made = training.plan()!!
    assertNotEquals(earlier.id, made.id)
    assertEquals("Upper / lower, 4x a week", made.name)
    assertEquals(4, made.days.size)
    assertEquals(4, profiles.current()!!.trainingDays)

    // Undo puts the earlier plan back whole, exercises and all, and the profile with it.
    val undone = tool.undo(done.receipt!!)
    assertTrue(undone.undone)
    assertEquals("Your earlier plan is back: Full body, 3x a week.", undone.message)
    assertEquals(earlier, training.plan())
    assertEquals(3, profiles.current()!!.trainingDays)
    assertFalse("the plan in use is no longer the one that was made", tool.undo(done.receipt!!).undone)

    // A plan that does not exist cannot be brought back, and asking changes nothing.
    assertFalse(training.reactivate(987_654))
    assertEquals(earlier, training.plan())
    training.retire(earlier.id)
    assertNull(training.plan())
  }

  @Test
  fun theCoachRefusesWhatItCannotTrust() = runTest {
    profiles.save(profile)
    val tool = LogSetsTool(training, exercises, profiles, clock)
    tool.execute(args("exercise" to "bench press", "sets" to 3, "reps" to 8, "weight_kg" to 40))

    val refused =
      listOf(
        tool.execute(args("sets" to 3, "reps" to 8)),
        tool.execute(args("exercise" to "bench press", "sets" to 3)),
        tool.execute(args("exercise" to "flurble wobble", "sets" to 3, "reps" to 8)),
        tool.execute(args("exercise" to "bench press", "sets" to 3, "reps" to 8, "weight_kg" to 400)),
        tool.execute(args("exercise" to "bench press", "sets" to 40, "reps" to 8, "weight_kg" to 40)),
        tool.execute(args("exercise" to "bench press", "sets" to 3, "reps" to 8, "date" to "2023-01-01")),
        tool.execute(args("exercise" to "running", "sets" to 1, "reps" to 30)),
      )

    for (outcome in refused) {
      assertFalse(outcome.payload.toString(), outcome.ok)
      assertTrue(outcome.payload["error"].toString().isNotBlank())
    }
    assertEquals(3, training.finishedNow(5).sumOf { it.setCount })
  }

  @Test
  fun theCoachCanReadThePlanAndTheHistory() = runTest {
    val planTool = PlanTool(training)
    val historyTool = WorkoutHistoryTool(training)
    assertFalse(planTool.execute(args()).ok)
    assertEquals("No finished workouts yet.", historyTool.execute(args()).payload["note"])

    training.createPlan(profile)
    doNextWorkout(kg = 60.0, reps = 10)

    val plan = planTool.execute(args("place" to "home")).payload
    assertEquals("Full body, 3x a week", plan["plan"])
    assertEquals("Full body B", plan["next_workout"])
    @Suppress("UNCHECKED_CAST") val workouts = plan["workouts"] as List<Map<String, Any?>>
    assertEquals(listOf("Full body A", "Full body B"), workouts.map { it["name"] })
    assertEquals("Dumbbell Squat 3x8-12", (workouts[0]["exercises"] as List<*>).first())

    val history = historyTool.execute(args("workouts" to 5)).payload
    @Suppress("UNCHECKED_CAST") val sessions = history["workouts"] as List<Map<String, Any?>>
    assertEquals("Full body A", sessions.single()["name"])
    assertEquals("Barbell Squat: 60 kg x 10, 10, 10", (sessions[0]["exercises"] as List<*>).first())
  }

  @Test
  fun theCoachCanLookExercisesUp() = runTest {
    val tool = SearchExerciseTool(exercises)

    val found = tool.execute(args("query" to "goblet squat")).payload
    @Suppress("UNCHECKED_CAST") val matches = found["matches"] as List<Map<String, Any?>>
    assertEquals("Goblet Squat", matches.first()["name"])
    assertEquals("kettlebell", matches.first()["equipment"])
    assertTrue((found["how_to_do_goblet_squat"] as List<*>).isNotEmpty())

    assertFalse(tool.execute(args("query" to "flurble wobble")).ok)
    assertFalse(tool.execute(args()).ok)
  }
}
