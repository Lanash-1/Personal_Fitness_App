package com.bodyfitness.app.domain

import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

enum class ReminderKind {
  /** A nudge to train, on the days the user picked. Stays quiet once they have trained that day. */
  WORKOUT,

  /** The day's numbers in the evening, with the coach one tap away. */
  CHECK_IN,
}

/** One reminder as the user set it. */
data class Reminder(val kind: ReminderKind, val enabled: Boolean, val time: LocalTime, val days: Set<DayOfWeek>) {
  companion object {
    val EVERY_DAY: Set<DayOfWeek> = DayOfWeek.entries.toSet()

    /** How a reminder starts out before the user has touched it: off, at a sensible time. */
    fun initial(kind: ReminderKind, trainingDays: Int?): Reminder =
      when (kind) {
        ReminderKind.WORKOUT -> Reminder(kind, enabled = false, time = LocalTime.of(18, 0), days = ReminderSchedule.workoutDays(trainingDays ?: 3))
        ReminderKind.CHECK_IN -> Reminder(kind, enabled = false, time = LocalTime.of(21, 0), days = EVERY_DAY)
      }
  }
}

object ReminderSchedule {

  /** The next moment [reminder] is due after [now]; null if it is off or has no days. */
  fun next(reminder: Reminder, now: ZonedDateTime): ZonedDateTime? {
    if (!reminder.enabled || reminder.days.isEmpty()) return null
    for (ahead in 0L..DAYS_IN_WEEK) {
      val date = now.toLocalDate().plusDays(ahead)
      if (date.dayOfWeek !in reminder.days) continue
      // A time that does not exist on the day the clocks go forward lands just after the gap.
      val due = ZonedDateTime.of(date, reminder.time, now.zone)
      if (due.isAfter(now)) return due
    }
    return null
  }

  /** Days to suggest for someone who trains [trainingDays] times a week, spread over the week. */
  fun workoutDays(trainingDays: Int): Set<DayOfWeek> =
    when (trainingDays.coerceIn(1, DAYS_IN_WEEK.toInt())) {
      1 -> setOf(DayOfWeek.MONDAY)
      2 -> setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)
      3 -> setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
      4 -> setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
      5 -> WEEKDAYS
      6 -> WEEKDAYS + DayOfWeek.SATURDAY
      else -> Reminder.EVERY_DAY
    }

  /** "every day", "on weekdays", "on Mon, Wed and Fri". */
  fun describe(days: Set<DayOfWeek>): String =
    when {
      days.size == DAYS_IN_WEEK.toInt() -> "every day"
      days == WEEKDAYS -> "on weekdays"
      days.isEmpty() -> "on no day"
      else -> {
        val names = days.sorted().map { it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
        "on " + if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " and " + names.last()
      }
    }

  /** "6:30 pm": the way a time is said in a sentence. Screens use the phone's own 12 or 24 hour setting. */
  fun clock(time: LocalTime): String = CLOCK.format(time).lowercase(Locale.ENGLISH)

  private const val DAYS_IN_WEEK = 7L
  private val WEEKDAYS = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
  private val CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
}

/** A time of day as someone wrote it, which may leave morning or evening open ("at 6"). */
sealed interface SaidTime {
  data class Exact(val time: LocalTime) : SaidTime

  /** An hour from 1 to 12 with no am or pm. */
  data class Open(val hour: Int, val minute: Int) : SaidTime {
    val morning: LocalTime
      get() = LocalTime.of(hour % HALF_DAY, minute)

    val evening: LocalTime
      get() = LocalTime.of(hour % HALF_DAY + HALF_DAY, minute)

    fun allows(time: LocalTime): Boolean = time == morning || time == evening
  }

  companion object {
    private const val HALF_DAY = 12
  }
}

/** Reads times of day out of text: "6 pm", "6:30pm", "18:30", "at 7", "noon". */
object ClockTime {

  /** Every time of day mentioned in [text], in the order written. Plain numbers count only after "at". */
  fun mentioned(text: String): List<SaidTime> {
    val lower = text.lowercase(Locale.ENGLISH).replace('’', '\'')
    val found = sortedMapOf<Int, SaidTime>()
    val taken = mutableListOf<IntRange>()
    fun note(range: IntRange, time: SaidTime?) {
      if (time == null || taken.any { it.first <= range.last && range.first <= it.last }) return
      taken += range
      found[range.first] = time
    }
    for (match in WITH_MERIDIEM.findAll(lower)) {
      note(match.range, withMeridiem(match.groupValues[1].toInt(), match.groupValues[2].toIntOrNull() ?: 0, evening = match.groupValues[3].startsWith("p")))
    }
    for (match in CLOCK.findAll(lower)) {
      val time = of(match.groupValues[1], match.groupValues[2].toInt())
      note(match.range, resolve(time, lower.substring(match.range.last + 1)))
    }
    for (match in AFTER_AT.findAll(lower)) {
      val time = of(match.groupValues[1], 0)
      note(match.range, resolve(time, lower.substring(match.range.last + 1)))
    }
    for (match in NAMED.findAll(lower)) note(match.range, SaidTime.Exact(if (match.value == "midnight") LocalTime.MIDNIGHT else LocalTime.NOON))
    return found.values.toList()
  }

  /** [text] as a time when it is nothing but a time: "18:30", "6 pm", "1830", "7". Null otherwise. */
  fun parse(text: String): SaidTime? {
    val lower = text.trim().lowercase(Locale.ENGLISH)
    WITH_MERIDIEM.matchEntire(lower)?.let { return withMeridiem(it.groupValues[1].toInt(), it.groupValues[2].toIntOrNull() ?: 0, evening = it.groupValues[3].startsWith("p")) }
    CLOCK.matchEntire(lower)?.let { return of(it.groupValues[1], it.groupValues[2].toInt()) }
    COMPACT.matchEntire(lower)?.let { return of(it.groupValues[1], it.groupValues[2].toInt()) }
    BARE.matchEntire(lower)?.let { return of(it.groupValues[1], 0) }
    return when (lower) {
      "noon", "midday" -> SaidTime.Exact(LocalTime.NOON)
      "midnight" -> SaidTime.Exact(LocalTime.MIDNIGHT)
      else -> null
    }
  }

  private fun withMeridiem(hour: Int, minute: Int, evening: Boolean): SaidTime? {
    if (hour !in 1..HALF_DAY || minute > LAST_MINUTE) return null
    return SaidTime.Exact(LocalTime.of(hour % HALF_DAY + if (evening) HALF_DAY else 0, minute))
  }

  /** An hour written as on a 24-hour clock ("18", "06", "0") is exact; "6" could be either half of the day. */
  private fun of(hourText: String, minute: Int): SaidTime? {
    val hour = hourText.toInt()
    if (hour > LAST_HOUR || minute > LAST_MINUTE) return null
    val twentyFourHour = hour == 0 || hour > HALF_DAY || (hourText.length == 2 && hourText[0] == '0')
    return if (twentyFourHour) SaidTime.Exact(LocalTime.of(hour, minute)) else SaidTime.Open(hour, minute)
  }

  /** "at 6 in the evening": the words after an open time can settle which half of the day it is. */
  private fun resolve(time: SaidTime?, after: String): SaidTime? {
    if (time !is SaidTime.Open) return time
    return when {
      MORNING.containsMatchIn(after) -> SaidTime.Exact(time.morning)
      EVENING.containsMatchIn(after) -> SaidTime.Exact(time.evening)
      else -> time
    }
  }

  private const val HALF_DAY = 12
  private const val LAST_HOUR = 23
  private const val LAST_MINUTE = 59
  private val WITH_MERIDIEM = Regex("(?<![\\d.:])(\\d{1,2})(?:[:.](\\d{2}))? ?(a\\.?m\\.?|p\\.?m\\.?)(?![a-z])")
  private val CLOCK = Regex("(?<![\\d.:])(\\d{1,2}):(\\d{2})(?![\\d:])")
  private val COMPACT = Regex("(\\d{2})(\\d{2})")
  private val BARE = Regex("(\\d{1,2})")

  /** "at 6", but not "at 60 kg" or "at 8 reps". */
  private val AFTER_AT = Regex("\\b(?:at|for|to) (\\d{1,2})(?![\\d:.,]|\\s?(?:kg|kgs|kilos?|lbs?|pounds?|reps?|sets?|x|%|days?|times?|minutes?|mins?|hours?|kcal|calories|g\\b))")
  private val NAMED = Regex("\\b(?:noon|midday|midnight)\\b")
  private val MORNING = Regex("^\\s*(?:in the morning|this morning|every morning|each morning)\\b")
  private val EVENING = Regex("^\\s*(?:in the (?:evening|afternoon)|this (?:evening|afternoon)|every (?:evening|afternoon|night)|at night|tonight)\\b")
}
