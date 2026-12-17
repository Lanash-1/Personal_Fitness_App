package com.bodyfitness.app.data

import com.bodyfitness.app.domain.Reminder
import com.bodyfitness.app.domain.ReminderKind
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.time.ZoneOffset
import java.time.Clock
import com.bodyfitness.app.llm.ChatRole
import com.bodyfitness.app.coach.ToolActivity
import com.bodyfitness.app.coach.CoachMessage
import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bodyfitness.app.data.db.AppDatabase
import com.bodyfitness.app.data.db.BodyMetricEntity
import com.bodyfitness.app.data.db.DailyHealthEntity
import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.data.db.ProfileEntity
import com.bodyfitness.app.domain.ActivityLevel
import com.bodyfitness.app.domain.Diet
import com.bodyfitness.app.domain.Equipment
import com.bodyfitness.app.domain.Experience
import com.bodyfitness.app.domain.Goal
import com.bodyfitness.app.domain.Pace
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.Sex
import com.bodyfitness.app.domain.TrainingPlace
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Runs against the real SQLite the app ships, on a device: what the in-memory fakes cannot prove. */
@RunWith(AndroidJUnit4::class)
class AppDatabaseTest {

  private lateinit var db: AppDatabase
  private val day: LocalDate = LocalDate.of(2026, 12, 15)
  private val now: Instant = Instant.parse("2026-12-15T10:00:00Z")

  @Before
  fun open() {
    db = Room.inMemoryDatabaseBuilder<AppDatabase>(ApplicationProvider.getApplicationContext<Context>()).setDriver(BundledSQLiteDriver()).build()
  }

  @After
  fun close() {
    db.close()
  }

  private fun weight(date: LocalDate, kg: Double) =
    BodyMetricEntity(type = MetricType.WEIGHT_KG, date = date, value = kg, source = EntrySource.MANUAL, createdAt = now)

  @Test
  fun profileSurvivesARoundTripIncludingEnumsAndEquipment() = runTest {
    val profile =
      Profile(
        name = "Asha",
        sex = Sex.FEMALE,
        birthYear = 1994,
        heightCm = 162.5,
        goal = Goal.BUILD_MUSCLE,
        pace = Pace.GENTLE,
        activity = ActivityLevel.MODERATE,
        experience = Experience.INTERMEDIATE,
        trainingDays = 5,
        sessionMinutes = 60,
        place = TrainingPlace.BOTH,
        homeEquipment = setOf(Equipment.PULL_UP_BAR, Equipment.DUMBBELLS),
        diet = Diet.EGGETARIAN,
      )
    assertNull(db.profileDao().get())

    db.profileDao().put(ProfileEntity.from(profile, createdAt = now, updatedAt = now))
    db.profileDao().put(ProfileEntity.from(profile.copy(name = "Asha K"), createdAt = now, updatedAt = now.plusSeconds(60)))

    val stored = db.profileDao().get()!!
    assertEquals(profile.copy(name = "Asha K"), stored.toDomain())
    assertEquals(now, stored.createdAt)
    assertEquals(now.plusSeconds(60), stored.updatedAt)
    assertEquals(stored, db.profileDao().observe().first())
  }

  @Test
  fun aDayHoldsOneValuePerMeasurement() = runTest {
    val dao = db.bodyMetricDao()
    dao.put(weight(day, 80.0))
    dao.put(weight(day, 79.5))
    dao.put(BodyMetricEntity(type = MetricType.WAIST_CM, date = day, value = 88.0, source = EntrySource.MANUAL, createdAt = now))

    assertEquals(79.5, dao.on(MetricType.WEIGHT_KG, day)!!.value, 0.0)
    assertEquals(1, dao.observeSince(MetricType.WEIGHT_KG, day.minusYears(1)).first().size)
    assertEquals(88.0, dao.latest(MetricType.WAIST_CM)!!.value, 0.0)
  }

  @Test
  fun weighInsAreOrderedByDateNotByWhenTheyWereEntered() = runTest {
    val dao = db.bodyMetricDao()
    // Entered out of order, as happens when someone fills in a day they missed.
    dao.put(weight(day, 79.0))
    dao.put(weight(day.minusDays(10), 81.0))
    dao.put(weight(day.minusDays(3), 80.0))

    assertEquals(79.0, dao.latest(MetricType.WEIGHT_KG)!!.value, 0.0)
    assertEquals(81.0, dao.first(MetricType.WEIGHT_KG)!!.value, 0.0)
    assertEquals(80.0, dao.latestBefore(MetricType.WEIGHT_KG, day)!!.value, 0.0)
    assertNull(dao.latestBefore(MetricType.WEIGHT_KG, day.minusDays(10)))
    assertEquals(listOf(80.0, 79.0), dao.observeSince(MetricType.WEIGHT_KG, day.minusDays(5)).first().map { it.value })
    assertEquals(79.0, dao.observeLatest(MetricType.WEIGHT_KG).first()!!.value, 0.0)
    assertEquals(81.0, dao.observeFirst(MetricType.WEIGHT_KG).first()!!.value, 0.0)
  }

  @Test
  fun deletingAnEntryRemovesOnlyThatEntry() = runTest {
    val dao = db.bodyMetricDao()
    dao.put(weight(day.minusDays(1), 80.0))
    val id = dao.put(weight(day, 79.0))

    assertEquals(1, dao.delete(id))
    assertEquals("already gone", 0, dao.delete(id))

    assertEquals(80.0, dao.latest(MetricType.WEIGHT_KG)!!.value, 0.0)
  }

  @Test
  fun theLatestAndFirstOfEveryMeasurementComeBackTogether() = runTest {
    val dao = db.bodyMetricDao()
    fun waist(date: LocalDate, cm: Double) = BodyMetricEntity(type = MetricType.WAIST_CM, date = date, value = cm, source = EntrySource.MANUAL, createdAt = now)
    assertEquals(emptyList<BodyMetricEntity>(), dao.observeLatestOfEach().first())

    dao.put(weight(day.minusDays(20), 82.0))
    dao.put(weight(day.minusDays(5), 80.5))
    dao.put(weight(day, 80.0))
    dao.put(waist(day.minusDays(14), 88.0))
    dao.put(waist(day.minusDays(1), 86.5))
    dao.put(BodyMetricEntity(type = MetricType.ARM_CM, date = day, value = 33.0, source = EntrySource.COACH, createdAt = now))

    val latest = dao.observeLatestOfEach().first().associate { it.type to it.value }
    val first = dao.observeFirstOfEach().first().associate { it.type to it.value }
    assertEquals(mapOf(MetricType.WEIGHT_KG to 80.0, MetricType.WAIST_CM to 86.5, MetricType.ARM_CM to 33.0), latest)
    assertEquals(mapOf(MetricType.WEIGHT_KG to 82.0, MetricType.WAIST_CM to 88.0, MetricType.ARM_CM to 33.0), first)
    assertEquals(listOf(82.0, 80.5, 80.0), dao.all(MetricType.WEIGHT_KG).map { it.value })
    assertEquals(listOf(88.0, 86.5), dao.observeAll(MetricType.WAIST_CM).first().map { it.value })
    assertEquals(emptyList<BodyMetricEntity>(), dao.all(MetricType.HIPS_CM))
  }

  @Test
  fun aDayOfActivityIsReplacedAsAWholeAndKeepsWhatWasNotRecordedAsNull() = runTest {
    val dao = db.dailyHealthDao()
    fun health(date: LocalDate, steps: Long?, sleep: Int? = null) = DailyHealthEntity(date, steps, sleep, restingHeartRate = null, exerciseMinutes = null, activeKcal = null, syncedAt = now)

    dao.putAll(listOf(health(day.minusDays(9), 5000), health(day.minusDays(2), 7000, 420), health(day.minusDays(1), 3000)))
    dao.putAll(listOf(health(day.minusDays(1), 8200, 400), health(day, null, 390)))

    val recent = dao.since(day.minusDays(3))
    assertEquals(listOf(day.minusDays(2), day.minusDays(1), day), recent.map { it.date })
    assertEquals(listOf(7000L, 8200L, null), recent.map { it.steps })
    assertEquals(listOf(420, 400, 390), recent.map { it.sleepMinutes })
    assertNull(recent.last().toDomain().restingHeartRate)
    assertEquals(4, dao.observeSince(day.minusDays(30)).first().size)

    dao.clear(day.minusDays(2), day.minusDays(1))
    assertEquals(listOf(day.minusDays(9), day), dao.since(day.minusDays(30)).map { it.date })
    dao.clearAll()
    assertEquals(emptyList<DailyHealthEntity>(), dao.since(day.minusDays(30)))
  }

  @Test
  fun theCoachsConversationActionsAndNotesAreKept() = runTest {
    val coach = CoachRepository(db.chatDao(), db.actionLogDao(), db.coachNoteDao(), Clock.fixed(now, ZoneOffset.UTC))

    coach.save(CoachMessage(1, ChatRole.USER, "I had 2 idli"))
    coach.save(CoachMessage(2, ChatRole.ASSISTANT, "Saved.", tools = listOf(ToolActivity("log_food", "Saving your food", ToolActivity.Status.DONE, actionId = 1))))
    coach.save(CoachMessage(2, ChatRole.ASSISTANT, "Saved 2 idli.", tools = listOf(ToolActivity("log_food", "Saving your food", ToolActivity.Status.UNDONE, actionId = 1, note = "Removed it."))))
    val saved = coach.messages()
    assertEquals(listOf("I had 2 idli", "Saved 2 idli."), saved.map { it.text })
    assertEquals(ToolActivity("log_food", "Saving your food", ToolActivity.Status.UNDONE, actionId = 1, note = "Removed it."), saved.last().tools.single())

    val action = coach.recordAction("log_food", "Saved 2 idli.", "41,42")
    assertEquals("41,42", coach.action(action)!!.receipt)
    assertTrue(coach.markUndone(action))
    assertFalse(coach.markUndone(action))
    assertTrue(coach.action(action)!!.undone)

    val note = coach.addNote("Left knee hurts on lunges")
    assertEquals(listOf(note), coach.notesFlow.first())
    assertTrue(coach.deleteNote(note.id))
    assertEquals(emptyList<CoachNote>(), coach.notes())

    coach.clearMessages()
    assertEquals(emptyList<CoachMessage>(), coach.messages())
  }

  @Test
  fun remindersAreKeptAsSetAndStartOutSwitchedOff() = runTest {
    val clock = Clock.fixed(now, ZoneOffset.UTC) // Tuesday 15 December 2026, 10:00
    val alarms = mutableMapOf<ReminderKind, ZonedDateTime?>()
    val reminders = ReminderRepository(db.reminderDao(), ProfileRepository(db.profileDao(), clock), { kind, at -> alarms[kind] = at }, clock)

    val untouched = reminders.reminders.first()
    assertEquals(listOf(ReminderKind.WORKOUT, ReminderKind.CHECK_IN), untouched.map { it.kind })
    assertTrue(untouched.none { it.enabled })

    val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
    reminders.save(Reminder(ReminderKind.WORKOUT, enabled = true, time = LocalTime.of(7, 45), days = weekend))

    assertEquals(Reminder(ReminderKind.WORKOUT, true, LocalTime.of(7, 45), weekend), reminders.get(ReminderKind.WORKOUT))
    assertEquals(LocalDate.of(2026, 12, 19).atTime(7, 45), alarms[ReminderKind.WORKOUT]!!.toLocalDateTime())
    assertFalse(reminders.get(ReminderKind.CHECK_IN).enabled)

    reminders.save(reminders.get(ReminderKind.WORKOUT).copy(enabled = false))
    assertNull("switching it off clears the alarm", alarms[ReminderKind.WORKOUT])
    assertEquals(LocalTime.of(7, 45), reminders.get(ReminderKind.WORKOUT).time)
  }
}
