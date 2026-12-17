package com.bodyfitness.app.domain

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemindersTest {

  private val zone = ZoneId.of("Asia/Kolkata")

  /** Tuesday 15 December 2026. */
  private fun at(hour: Int, minute: Int = 0, day: Int = 15) = ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone)

  private fun reminder(time: LocalTime, days: Set<DayOfWeek> = Reminder.EVERY_DAY, enabled: Boolean = true) = Reminder(ReminderKind.WORKOUT, enabled, time, days)

  @Test
  fun `a reminder is next due later today, or on the next of its days`() {
    val evening = reminder(LocalTime.of(18, 30))
    assertEquals(at(18, 30), ReminderSchedule.next(evening, at(10)))
    // The moment it is due has passed: not again until tomorrow.
    assertEquals(at(18, 30, day = 16), ReminderSchedule.next(evening, at(18, 30)))
    assertEquals(at(18, 30, day = 16), ReminderSchedule.next(evening, at(23)))

    val mondaysAndThursdays = reminder(LocalTime.of(7, 0), setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY))
    assertEquals(at(7, day = 17), ReminderSchedule.next(mondaysAndThursdays, at(10)))
    // From Thursday after the time, it is Monday's turn.
    assertEquals(at(7, day = 21), ReminderSchedule.next(mondaysAndThursdays, at(8, day = 17)))

    // Only on Tuesdays, asked on a Tuesday after the time: a whole week ahead.
    assertEquals(at(7, day = 22), ReminderSchedule.next(reminder(LocalTime.of(7, 0), setOf(DayOfWeek.TUESDAY)), at(10)))
  }

  @Test
  fun `a reminder that is off or has no days is never due`() {
    assertNull(ReminderSchedule.next(reminder(LocalTime.of(18, 0), enabled = false), at(10)))
    assertNull(ReminderSchedule.next(reminder(LocalTime.of(18, 0), days = emptySet()), at(10)))
  }

  @Test
  fun `a time the clocks skip lands just after the gap`() {
    // In Berlin the clocks go from 02:00 straight to 03:00 on 29 March 2026.
    val berlin = ZoneId.of("Europe/Berlin")
    val before = ZonedDateTime.of(2026, 3, 28, 23, 0, 0, 0, berlin)
    val due = ReminderSchedule.next(reminder(LocalTime.of(2, 30)), before)!!
    assertEquals(ZonedDateTime.of(2026, 3, 29, 3, 30, 0, 0, berlin), due)
  }

  @Test
  fun `suggested days are spread over the week`() {
    assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY), ReminderSchedule.workoutDays(3))
    assertEquals(4, ReminderSchedule.workoutDays(4).size)
    assertEquals(6, ReminderSchedule.workoutDays(6).size)
    assertEquals(7, ReminderSchedule.workoutDays(9).size)
    assertEquals(setOf(DayOfWeek.MONDAY), ReminderSchedule.workoutDays(0))
    // Untouched reminders start switched off.
    assertEquals(false, Reminder.initial(ReminderKind.WORKOUT, 4).enabled)
    assertEquals(Reminder.EVERY_DAY, Reminder.initial(ReminderKind.CHECK_IN, 4).days)
  }

  @Test
  fun `days and times are said the way a person would`() {
    assertEquals("every day", ReminderSchedule.describe(Reminder.EVERY_DAY))
    assertEquals("on weekdays", ReminderSchedule.describe(ReminderSchedule.workoutDays(5)))
    assertEquals("on Mon, Wed and Fri", ReminderSchedule.describe(setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)))
    assertEquals("on Sun", ReminderSchedule.describe(setOf(DayOfWeek.SUNDAY)))
    assertEquals("6:30 pm", ReminderSchedule.clock(LocalTime.of(18, 30)))
    assertEquals("7:00 am", ReminderSchedule.clock(LocalTime.of(7, 0)))
    assertEquals("12:00 pm", ReminderSchedule.clock(LocalTime.NOON))
  }

  @Test
  fun `times of day are read out of a sentence`() {
    fun exact(hour: Int, minute: Int = 0) = SaidTime.Exact(LocalTime.of(hour, minute))
    val cases =
      mapOf(
        "remind me to train at 6 pm" to listOf(exact(18)),
        "remind me to train at 6:30pm every day" to listOf(exact(18, 30)),
        "at 6.30 p.m. please" to listOf(exact(18, 30)),
        "set it for 18:30" to listOf(exact(18, 30)),
        "at 07:15" to listOf(exact(7, 15)),
        "check in at 9 in the evening" to listOf(exact(21)),
        "train at 6 in the morning" to listOf(exact(6)),
        "at noon" to listOf(exact(12)),
        "12 am" to listOf(exact(0)),
        "12 pm" to listOf(exact(12)),
        "remind me to train at 6" to listOf(SaidTime.Open(6, 0)),
        "move it to 7:30" to listOf(SaidTime.Open(7, 30)),
        "between 6 am and 8 am" to listOf(exact(6), exact(8)),
        // Numbers that are not times of day.
        "I did 3 sets of 10 squats at 60 kg" to emptyList(),
        "bench press at 8 reps" to emptyList(),
        "I train 5 days a week" to emptyList(),
        "remind me to train" to emptyList(),
        "at 25:00" to emptyList(),
      )
    for ((text, expected) in cases) assertEquals(text, expected, ClockTime.mentioned(text))
  }

  @Test
  fun `a time given on its own is read as a clock would show it`() {
    assertEquals(SaidTime.Exact(LocalTime.of(18, 30)), ClockTime.parse("18:30"))
    assertEquals(SaidTime.Exact(LocalTime.of(18, 30)), ClockTime.parse("1830"))
    assertEquals(SaidTime.Exact(LocalTime.of(6, 0)), ClockTime.parse("06:00"))
    assertEquals(SaidTime.Exact(LocalTime.of(21, 0)), ClockTime.parse(" 9 PM "))
    assertEquals(SaidTime.Open(6, 0), ClockTime.parse("6"))
    assertEquals(SaidTime.Open(6, 30), ClockTime.parse("6:30"))
    assertNull(ClockTime.parse("soon"))
    assertNull(ClockTime.parse("24:00"))
    assertNull(ClockTime.parse("13 pm"))
    val open = SaidTime.Open(6, 30)
    assertEquals(LocalTime.of(6, 30), open.morning)
    assertEquals(LocalTime.of(18, 30), open.evening)
    assertEquals(LocalTime.of(12, 15), SaidTime.Open(12, 15).evening)
  }
}
