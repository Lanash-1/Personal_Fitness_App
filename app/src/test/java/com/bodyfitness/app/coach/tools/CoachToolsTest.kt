package com.bodyfitness.app.coach.tools

import com.bodyfitness.app.data.Fixtures
import com.bodyfitness.app.data.Fixtures.CLOCK
import com.bodyfitness.app.data.Fixtures.TODAY
import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.domain.ActivitySummary
import com.bodyfitness.app.domain.formatCount
import com.bodyfitness.app.llm.Heard
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.llm.ToolArgs
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoachToolsTest {

  private val world = Fixtures.World()
  private val logWeight = LogWeightTool(world.body, CLOCK)
  private var eaten = Nutrients.ZERO
  private val summary = SummaryTool(world.user, { eaten }, world.progress, CLOCK)

  private val logMeasurement = LogMeasurementTool(world.body, CLOCK)

  private fun args(vararg pairs: Pair<String, Any?>) = ToolArgs(mapOf(*pairs))

  /** Arguments from a model, together with what the user actually typed. */
  private fun said(message: String, vararg pairs: Pair<String, Any?>) = ToolArgs(mapOf(*pairs), Heard(message, message))

  @Test
  fun `log_measurement saves what was measured and says how it moved`() = runTest {
    world.body.log(MetricType.WAIST_CM, 85.5, TODAY.minusDays(14))

    val outcome = logMeasurement.execute(args("kind" to "waist", "value" to 84))

    assertTrue(outcome.payload.toString(), outcome.ok)
    assertEquals(mapOf("saved" to true, "kind" to "waist", "value" to 84.0, "unit" to "cm", "date" to TODAY.toString(), "previous_value" to 85.5, "previous_date" to TODAY.minusDays(14).toString(), "change" to -1.5), outcome.payload)
    assertEquals("Saved your waist: 84 cm. That is 1.5 cm less than on 1 Dec.", outcome.account)
    val saved = world.body.latest(MetricType.WAIST_CM)!!
    assertEquals(EntrySource.COACH, saved.source)
    assertEquals(TODAY, saved.date)
  }

  @Test
  fun `log_measurement understands the names people and models use`() = runTest {
    val kinds =
      mapOf(
        "Waist" to MetricType.WAIST_CM,
        "belly" to MetricType.WAIST_CM,
        "chest" to MetricType.CHEST_CM,
        "hips" to MetricType.HIPS_CM,
        "hip_cm" to MetricType.HIPS_CM,
        "upper arm" to MetricType.ARM_CM,
        "biceps" to MetricType.ARM_CM,
        "thigh" to MetricType.THIGH_CM,
        "body_fat" to MetricType.BODY_FAT_PERCENT,
        "Body fat percentage" to MetricType.BODY_FAT_PERCENT,
      )
    for ((kind, type) in kinds) {
      val value = if (type == MetricType.BODY_FAT_PERCENT) 20.0 else 60.0
      val outcome = logMeasurement.execute(args("kind" to kind, "value" to value))
      assertTrue("$kind: ${outcome.payload}", outcome.ok)
      assertEquals(kind, value, world.body.latest(type)!!.value, 0.0)
    }

    val weight = logMeasurement.execute(args("kind" to "weight", "value" to 80))
    assertFalse(weight.ok)
    assertTrue(weight.payload["error"].toString().contains("log_weight"))
    assertFalse(logMeasurement.execute(args("kind" to "neck", "value" to 38)).ok)
    assertFalse(logMeasurement.execute(args("value" to 84)).ok)
    assertFalse(logMeasurement.execute(args("kind" to "waist")).ok)
    assertNull(world.body.latestWeight())
  }

  @Test
  fun `log_measurement goes by the user's unit, whoever did the converting`() = runTest {
    // The model passes the unit along.
    assertEquals(83.8, logMeasurement.execute(args("kind" to "waist", "value" to 33, "unit" to "inches")).payload["value"])
    // The model drops the unit; the user's own words still have it.
    assertEquals(86.4, logMeasurement.execute(said("my waist is 34 inches now", "kind" to "waist", "value" to 34)).payload["value"])
    // The model converts by itself; converting again would be wrong.
    assertEquals(88.9, logMeasurement.execute(said("waist 35 in", "kind" to "waist", "value" to 88.9, "unit" to "cm")).payload["value"])
    // The model invents inches the user never said.
    assertEquals(84.0, logMeasurement.execute(said("waist is 84 cm", "kind" to "waist", "value" to 84, "unit" to "inch")).payload["value"])
    // "in the morning" is not a unit.
    assertEquals(84.5, logMeasurement.execute(said("waist was 84.5 in the morning", "kind" to "waist", "value" to 84.5)).payload["value"])
    // Body fat is a percentage whatever is said about units.
    assertEquals(18.0, logMeasurement.execute(args("kind" to "body fat", "value" to 18, "unit" to "inch")).payload["value"])
  }

  @Test
  fun `log_measurement saves only numbers the user gave`() = runTest {
    val invented = logMeasurement.execute(said("I measured my waist today", "kind" to "waist", "value" to 84))

    assertFalse(invented.ok)
    assertEquals("Not saved: the user did not say 84. Ask them what they measured.", invented.payload["error"])
    assertNull(world.body.latest(MetricType.WAIST_CM))

    // The number may have come a message earlier.
    val earlier = ToolArgs(mapOf("kind" to "waist", "value" to 84), Heard("yes, save it", "User: my waist is 84\nCoach: Shall I save that?\nUser: yes, save it"))
    assertTrue(logMeasurement.execute(earlier).ok)
  }

  @Test
  fun `log_measurement questions numbers that do not fit`() = runTest {
    val inches = logMeasurement.execute(args("kind" to "waist", "value" to 33))
    assertFalse(inches.ok)
    assertEquals("Not saved: 33 cm is too small for a waist. Ask the user whether that was in inches.", inches.payload["error"])

    val absurd = logMeasurement.execute(args("kind" to "waist", "value" to 840))
    assertEquals("Not saved: Waist must be between 40 and 200 cm.", absurd.payload["error"])

    world.body.log(MetricType.WAIST_CM, 84.0, TODAY.minusDays(7))
    val jump = logMeasurement.execute(args("kind" to "waist", "value" to 48))
    assertFalse(jump.ok)
    assertTrue(jump.payload["error"].toString().startsWith("Not saved: 48 cm is very different from the last waist measurement (84 cm on 2026-12-08)."))

    world.body.log(MetricType.BODY_FAT_PERCENT, 22.0, TODAY.minusDays(7))
    assertFalse(logMeasurement.execute(args("kind" to "body_fat", "value" to 12)).ok)
    assertTrue(logMeasurement.execute(args("kind" to "body_fat", "value" to 21)).ok)

    assertFalse(logMeasurement.execute(args("kind" to "waist", "value" to 83, "date" to "2023-01-01")).ok)
    assertEquals(84.0, world.body.latest(MetricType.WAIST_CM)!!.value, 0.0)

    // Correcting today's entry is not a jump from "last time".
    world.body.log(MetricType.CHEST_CM, 150.0)
    assertTrue(logMeasurement.execute(args("kind" to "chest", "value" to 105)).ok)
  }

  @Test
  fun `a measurement stated plainly is saved without asking the model`() = runTest {
    assertEquals(mapOf("kind" to "waist", "value" to "84"), logMeasurement.direct("waist 84"))
    assertEquals(mapOf("kind" to "waist", "value" to "84.5", "unit" to "cm"), logMeasurement.direct("My waist is 84.5 cm today."))
    assertEquals(mapOf("kind" to "body fat", "value" to "18", "unit" to "%"), logMeasurement.direct("log body fat 18%"))
    assertEquals(mapOf("kind" to "upper arm", "value" to "13.5", "unit" to "inches"), logMeasurement.direct("I measured my upper arm at 13,5 inches"))
    assertEquals(mapOf("kind" to "hips", "value" to "98", "date" to "yesterday"), logMeasurement.direct("Hips measured 98 yesterday"))
    assertEquals(mapOf("kind" to "chest", "value" to "102", "unit" to "cm"), logMeasurement.direct("please record my chest measurement: 102cm"))

    for (other in
      listOf(
        "I want my waist at 80",
        "is a 90 cm waist bad?",
        "my waist is 84, is that ok",
        "waist 84 or 85",
        "how do I measure my waist",
        "my waist was 90 last year",
        "arm day today, 12 sets",
        "weight 78",
        "my arm hurts",
        "waist",
        "84",
      )) {
      assertNull(other, logMeasurement.direct(other))
    }

    // What it claims, it can carry out: the comma decimal and the unit survive the trip.
    val heard = "I measured my upper arm at 13,5 inches"
    val outcome = logMeasurement.execute(ToolArgs(logMeasurement.direct(heard)!!, Heard(heard, heard)))
    assertEquals("Saved your upper arm: 34.3 cm.", outcome.account)
  }

  @Test
  fun `the summary answers questions about where the user stands, with the part that was asked about`() {
    val all = ""
    for ((question, about) in
      listOf(
        "How am I doing?" to all,
        "what's my progress" to all,
        "Show me my summary" to all,
        "how is my weight going and how active am I" to "weight,activity",
        "Am I on track?" to "weight",
        "Is my weight going down?" to "weight",
        "How many calories do I have left?" to "food",
        "how many calories left today" to "food",
        "How much protein have I eaten so far?" to "food",
        "What is my calorie target?" to "food",
        "did I hit my protein goal" to "food",
        "How did I sleep?" to "activity",
        "how many steps today" to "activity",
      )) {
      assertEquals(question, about, summary.answers(question)?.let { it["about"] ?: all })
    }
    for (other in
      listOf(
        "My weight is 78.2",
        "I slept badly",
        "I had 2 idli and a coffee",
        "How many calories in a dosa?",
        "How do I do a squat?",
        "What should I train tomorrow?",
        "Is rice bad for fat loss?",
        "thanks",
        "weight 78",
        // Wanting to know what to do is not asking where things stand.
        "How many calories should I eat to lose weight faster?",
        "Why is my weight going up?",
        "How can I sleep better?",
      )) {
      assertNull(other, summary.answers(other))
    }
  }

  @Test
  fun `the summary can say it all in the app's own words`() = runTest {
    world.profiles.save(Fixtures.PROFILE)
    // Targets need a weight, so before the first weigh-in there is only what was eaten.
    assertEquals(
      "Weight: no weigh-in yet.\n" +
        "Food today: 0 kcal so far.\n" +
        "Activity: no steps or sleep to go on. Connect Health Connect under Settings to bring them in.",
      summary.execute(args()).account,
    )

    for (day in 28 downTo 0 step 2) world.body.logWeight(82.0 - 0.4 * (28 - day) / 7.0, TODAY.minusDays(day.toLong()))
    world.activity = ActivitySummary(stepsToday = 3210, stepsDaily = 7450, sleepLastNightMinutes = 405, sleepNightlyMinutes = 431, restingHeartRate = 58, exerciseMinutesThisWeek = 95, daysWithSteps = 6)

    assertEquals(
      "Weight: 80.4 kg today, down 1.6 kg since 17 Nov. On track: down 0.4 kg a week.",
      summary.execute(args("about" to "weight")).account,
    )
    assertEquals(
      "Activity: 3,210 steps today; about 7,400 steps a day lately; slept 6 h 45 min last night (7 h 11 min a night lately); resting heart rate 58 bpm; 1 h 35 min of exercise in the last 7 days.",
      summary.execute(args("about" to "activity")).account,
    )
    val targets = world.user.current()!!.targets!!
    assertEquals(
      "Food today: 0 of ${formatCount(targets.calories.toLong())} kcal, ${formatCount(targets.calories.toLong())} left. Protein: 0 of ${targets.proteinG} g.",
      summary.execute(args("about" to "food")).account,
    )
    // One line for each part asked about, weight first.
    assertEquals(3, summary.execute(args()).account!!.lines().size)
    assertEquals(listOf("Weight", "Activity"), summary.execute(args("about" to "weight,activity")).account!!.lines().map { it.substringBefore(':') })
  }

  @Test
  fun `asked about one thing, the summary leaves the rest out`() = runTest {
    world.profiles.save(Fixtures.PROFILE)
    world.body.logWeight(80.0)
    world.activity = ActivitySummary(4200, 7400, 405, 420, 58, 95, 7)

    val food = summary.execute(args("about" to "food")).payload
    assertEquals(setOf("goal", "daily_targets", "maintenance_calories", "eaten_today", "left_today"), food.keys)

    val moving = summary.execute(args("about" to "weight,activity")).payload
    assertTrue(moving.keys.toString(), moving.keys.containsAll(setOf("goal", "weight_kg", "activity")))
    assertFalse(moving.containsKey("eaten_today"))

    // Nothing named, or nonsense from a model: everything, as before.
    val everything = summary.execute(args("about" to "everything please")).payload
    assertTrue(everything.keys.containsAll(setOf("daily_targets", "left_today", "weight_kg", "activity")))
    assertEquals(everything.keys, summary.execute(args()).payload.keys)
  }

  @Test
  fun `get_summary says whether the weight is on track`() = runTest {
    world.profiles.save(Fixtures.PROFILE)
    world.body.logWeight(82.0, TODAY.minusDays(28))
    world.body.logWeight(82.1, TODAY.minusDays(26))
    assertFalse("two weigh-ins are not a trend", summary.execute(args()).payload.containsKey("weight_trend"))

    for (day in 28 downTo 0 step 2) world.body.logWeight(82.0 + 0.3 * (28 - day) / 7.0, TODAY.minusDays(day.toLong()))
    val trend = summary.execute(args()).payload["weight_trend"] as Map<*, *>

    assertEquals(0.3, trend["kg_per_week"])
    assertEquals(-0.42, trend["planned_kg_per_week"])
    assertEquals("Weight is going up, not down: up 0.3 kg a week. Check that what you log matches what you eat.", trend["verdict"])
  }

  @Test
  fun `get_summary passes on what the phone recorded, and only that`() = runTest {
    world.profiles.save(Fixtures.PROFILE)
    assertFalse(summary.execute(args()).payload.containsKey("activity"))

    world.activity = ActivitySummary(stepsToday = 3210, stepsDaily = 7450, sleepLastNightMinutes = 405, sleepNightlyMinutes = 431, restingHeartRate = null, exerciseMinutesThisWeek = 95, daysWithSteps = 6)

    assertEquals(
      mapOf("steps_today" to 3210L, "steps_daily_average" to 7450, "sleep_last_night_hours" to 6.8, "sleep_average_hours" to 7.2, "exercise_minutes_this_week" to 95),
      summary.execute(args()).payload["activity"],
    )

    world.activity = ActivitySummary(null, null, null, null, null, null, 0)
    assertFalse("connected, but nothing recorded", summary.execute(args()).payload.containsKey("activity"))
  }

  @Test
  fun `log_weight saves today's weight as a coach entry`() = runTest {
    val outcome = logWeight.execute(args("weight_kg" to "72.5"))

    assertTrue(outcome.ok)
    assertEquals(true, outcome.payload["saved"])
    assertEquals(72.5, outcome.payload["weight_kg"])
    assertEquals(TODAY.toString(), outcome.payload["date"])
    assertFalse("no previous weigh-in to compare with", outcome.payload.containsKey("change_kg"))
    val saved = world.body.latestWeight()!!
    assertEquals(EntrySource.COACH, saved.source)
    assertEquals(TODAY, saved.date)
  }

  @Test
  fun `log_weight reports the change from the previous weigh-in`() = runTest {
    world.body.logWeight(73.1, TODAY.minusDays(2))

    val outcome = logWeight.execute(args("weight_kg" to 72.5))

    assertEquals(73.1, outcome.payload["previous_kg"])
    assertEquals(-0.6, outcome.payload["change_kg"])
  }

  @Test
  fun `log_weight understands the dates a small model writes`() = runTest {
    world.body.logWeight(70.0, TODAY.minusDays(5))

    logWeight.execute(args("weight_kg" to 70.2, "date" to "yesterday"))
    logWeight.execute(args("weight_kg" to 70.4, "date" to "Today"))
    logWeight.execute(args("weight_kg" to 70.1, "date" to TODAY.minusDays(3).toString()))

    assertEquals(
      listOf(TODAY.minusDays(5), TODAY.minusDays(3), TODAY.minusDays(1), TODAY),
      world.bodyDao.all.map { it.date }.sorted(),
    )
  }

  @Test
  fun `log_weight accepts the date exactly as a small model sent it on a device`() = runTest {
    val outcome = logWeight.execute(args("weight_kg" to 78.8, "date" to "15 December 2026"))

    assertTrue(outcome.payload.toString(), outcome.ok)
    assertEquals(TODAY, world.body.latestWeight()!!.date)
  }

  @Test
  fun `log_weight refuses bad input without saving anything`() = runTest {
    val missing = logWeight.execute(args())
    val words = logWeight.execute(args("weight_kg" to "heavy"))
    val badDate = logWeight.execute(args("weight_kg" to 70, "date" to "the other day"))
    val inventedYear = logWeight.execute(args("weight_kg" to 70, "date" to "2023-10-05"))
    val future = logWeight.execute(args("weight_kg" to 70, "date" to TODAY.plusDays(2).toString()))
    val absurd = logWeight.execute(args("weight_kg" to 7))

    for (outcome in listOf(missing, words, badDate, inventedYear, future, absurd)) {
      assertFalse(outcome.ok)
      assertTrue(outcome.payload["error"].toString().isNotBlank())
    }
    assertNull(world.body.latestWeight())
  }

  @Test
  fun `log_weight says what it saved in words the user can be shown`() = runTest {
    assertEquals("Saved today's weight: 80.4 kg.", logWeight.execute(args("weight_kg" to 80.4)).account)

    world.body.logWeight(81.0, TODAY.minusDays(14))
    assertEquals("Saved today's weight: 80.4 kg. That is 0.6 kg less than on 1 Dec.", logWeight.execute(args("weight_kg" to 80.4)).account)
    assertEquals(
      "Saved yesterday's weight: 80.9 kg. That is 0.1 kg less than on 1 Dec.",
      logWeight.execute(said("I weighed 80.9 yesterday", "weight_kg" to 80.9)).account,
    )
  }

  @Test
  fun `log_weight saves the number the user said, not one the model made up`() = runTest {
    world.body.logWeight(80.0, TODAY.minusDays(3))

    val invented = logWeight.execute(said("I weighed myself this morning", "weight_kg" to 79.5))
    assertFalse(invented.ok)
    assertEquals("Not saved: the user did not say 79.5. Ask them what they weighed.", invented.payload["error"])
    assertEquals(80.0, world.body.latestWeight()!!.kg, 0.0)

    // Said earlier in the conversation counts too.
    assertTrue(logWeight.execute(ToolArgs(mapOf("weight_kg" to 79.5), Heard("yes, save it", "The scale said 79.5 today\nShall I save that?\nyes, save it"))).ok)
    assertEquals(79.5, world.body.latestWeight()!!.kg, 0.0)
  }

  @Test
  fun `log_weight turns pounds into kilograms, whoever noticed them`() = runTest {
    world.body.logWeight(80.0, TODAY.minusDays(3))

    // The model passed the number on as it was said.
    assertTrue(logWeight.execute(said("I weigh 175 lbs", "weight_kg" to 175)).ok)
    assertEquals(79.38, world.body.latestWeight()!!.kg, 0.0)

    // The model did the conversion itself.
    assertTrue(logWeight.execute(said("weighed in at 174 pounds today", "weight_kg" to 78.9)).ok)
    assertEquals(78.9, world.body.latestWeight()!!.kg, 0.0)
  }

  @Test
  fun `a plain weigh-in is saved without waiting for the model`() = runTest {
    val claimed =
      mapOf(
        "weight 78.2" to "78.2",
        "Weight: 78,2" to "78.2",
        "I weigh 78.2 kg" to "78.2",
        "I weighed 78 this morning." to "78",
        "weighed in at 78.4 today" to "78.4",
        "My weight is 78.2 kg today" to "78.2",
        "Today\u2019s weight is 79" to "79",
        "log my weight 78.2" to "78.2",
        "log weight 78.2" to "78.2",
        "please record weight 172 lbs" to "172",
        "body weight 78.2kg" to "78.2",
      )
    for ((message, weight) in claimed) assertEquals(message, weight, logWeight.direct(message)?.get("weight_kg"))
    assertEquals("yesterday", logWeight.direct("I weighed 78.2 yesterday")?.get("date"))

    for (other in
      listOf(
        "What is my weight?",
        "I want my weight at 70",
        "goal weight 70",
        "squat weight 60",
        "my weight is 78, should I lose more?",
        "I lost weight",
        "weight 5",
        "bench press 60 kg",
        "78.2",
      )) {
      assertNull(other, logWeight.direct(other))
    }

    // And what it claims, it can save.
    val message = "I weighed 172 lbs this morning"
    val outcome = logWeight.execute(ToolArgs(logWeight.direct(message)!!, Heard(message, message)))
    assertEquals("Saved today's weight: 78.02 kg.", outcome.account)
  }

  @Test
  fun `a weigh-in the coach saved can be taken back`() = runTest {
    // Nothing was there for the day: the entry goes.
    val first = logWeight.execute(args("weight_kg" to 80.4))
    val undone = logWeight.undo(first.receipt!!)
    assertTrue(undone.undone)
    assertEquals("Removed the weight entry of 15 Dec.", undone.message)
    assertNull(world.body.latestWeight())

    // The user's own entry for the day was written over: it comes back, as theirs.
    world.body.logWeight(80.0)
    val second = logWeight.execute(args("weight_kg" to 80.6))
    assertEquals(80.6, world.body.latestWeight()!!.kg, 0.0)
    assertEquals("Put back 80 kg for 15 Dec.", logWeight.undo(second.receipt!!).message)
    assertEquals(80.0, world.body.latestWeight()!!.kg, 0.0)
    assertEquals(EntrySource.MANUAL, world.body.latestWeight()!!.source)

    // Changed by hand since: that is the user's later word, and it stays.
    val third = logWeight.execute(args("weight_kg" to 80.6))
    world.body.logWeight(80.3)
    val refused = logWeight.undo(third.receipt!!)
    assertFalse(refused.undone)
    assertEquals("It has been changed since, so it was left as it is.", refused.message)
    assertEquals(80.3, world.body.latestWeight()!!.kg, 0.0)

    assertFalse(logWeight.undo("nonsense").undone)
  }

  @Test
  fun `a measurement the coach saved can be taken back`() = runTest {
    world.body.log(MetricType.WAIST_CM, 86.0, TODAY.minusDays(7))
    val outcome = logMeasurement.execute(args("kind" to "waist", "value" to 84))

    val undone = logMeasurement.undo(outcome.receipt!!)

    assertTrue(undone.undone)
    assertEquals("Removed the waist entry of 15 Dec.", undone.message)
    assertEquals(86.0, world.body.latest(MetricType.WAIST_CM)!!.value, 0.0)
  }

  @Test
  fun `log_weight does not save a sudden jump, which is usually a misheard number`() = runTest {
    world.body.logWeight(80.0, TODAY.minusDays(1))

    val pounds = logWeight.execute(args("weight_kg" to 176))
    val typo = logWeight.execute(args("weight_kg" to 8.0))
    val plausible = logWeight.execute(args("weight_kg" to 78.9))

    assertFalse(pounds.ok)
    assertTrue(pounds.payload["error"].toString(), pounds.payload["error"].toString().contains("(80 kg on"))
    assertFalse(typo.ok)
    assertTrue(plausible.ok)
    assertEquals(78.9, world.body.latestWeight()!!.kg, 0.0)
  }

  @Test
  fun `get_summary explains that there is no profile yet`() = runTest {
    val outcome = summary.execute(args())

    assertFalse(outcome.ok)
    assertTrue(outcome.payload["error"].toString().contains("profile"))
  }

  @Test
  fun `get_summary reports goal, targets, weight and progress`() = runTest {
    world.profiles.save(Fixtures.PROFILE)
    world.body.logWeight(82.0, TODAY.minusDays(14))
    world.body.logWeight(80.0)

    val payload = summary.execute(args()).payload

    assertEquals("lose fat", payload["goal"])
    assertEquals(mapOf("calories" to 1970, "protein_g" to 160, "carbs_g" to 210, "fat_g" to 55), payload["daily_targets"])
    assertEquals(2410, payload["maintenance_calories"])
    assertEquals(80.0, payload["weight_kg"])
    assertEquals(TODAY.toString(), payload["weighed_on"])
    assertEquals(82.0, payload["start_weight_kg"])
    assertEquals(-2.0, payload["change_kg"])
  }

  @Test
  fun `get_summary leaves progress out when there is only one weigh-in`() = runTest {
    world.profiles.save(Fixtures.PROFILE)
    world.body.logWeight(80.0)

    val payload = summary.execute(args()).payload

    assertEquals(80.0, payload["weight_kg"])
    assertFalse(payload.containsKey("change_kg"))
    assertFalse(payload.containsKey("start_weight_kg"))
  }
}
