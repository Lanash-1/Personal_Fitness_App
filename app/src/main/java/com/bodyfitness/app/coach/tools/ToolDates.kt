package com.bodyfitness.app.coach.tools

import java.time.LocalDate
import java.time.MonthDay
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

/**
 * Reads the dates language models write. They are asked for YYYY-MM-DD, but small models also
 * produce "today", "15 December 2026" or "Dec 15", and refusing those only makes the coach fail
 * at something the user said clearly.
 */
object ToolDates {

  private fun pattern(text: String): DateTimeFormatter =
    // Strict, so an impossible date such as 30 February is refused instead of quietly moved.
    DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(text).toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)

  private val FULL = listOf("uuuu-M-d", "uuuu/M/d", "d MMMM uuuu", "d MMM uuuu", "MMMM d, uuuu", "MMMM d uuuu", "MMM d, uuuu", "MMM d uuuu", "d/M/uuuu", "d-M-uuuu", "d.M.uuuu").map(::pattern)
  private val NO_YEAR = listOf("d MMMM", "d MMM", "MMMM d", "MMM d").map(::pattern)
  private val WEEKDAY_PREFIX = Regex("^(mon|tues?|wed(nes)?|thu(rs)?|fri|sat(ur)?|sun)(day)?[,\\s]+", RegexOption.IGNORE_CASE)
  private val ORDINAL = Regex("(?<=\\d)(st|nd|rd|th)\\b", RegexOption.IGNORE_CASE)

  /** The day a log entry is for, or why the model's date cannot be used. */
  sealed interface EntryDate {
    data class Ok(val date: LocalDate) : EntryDate

    /** [message] is written for the model: it says what was wrong and what to send instead. */
    data class Rejected(val message: String) : EntryDate
  }

  /**
   * The date for something the user says they did. Dates far in the past are refused: a small
   * model inventing a year is far more likely than someone logging a workout from two years ago.
   */
  fun entryDate(text: String?, today: LocalDate): EntryDate {
    val date = parse(text, today) ?: return EntryDate.Rejected("date must look like $today, or be left out for today.")
    return when {
      date.isBefore(today.minusDays(MAX_DAYS_BACK)) ->
        EntryDate.Rejected("Not saved: $date is too long ago. Today is $today. Leave date out to save it for today.")
      date.isAfter(today) -> EntryDate.Rejected("Not saved: $date is in the future. Today is $today. Leave date out to save it for today.")
      else -> EntryDate.Ok(date)
    }
  }

  private const val MAX_DAYS_BACK = 366L

  /**
   * @return the date meant by [text]; [today] when it is null or blank; null when it cannot be
   *   understood. A date without a year is taken as its most recent occurrence.
   */
  fun parse(text: String?, today: LocalDate): LocalDate? {
    val cleaned = text?.trim()?.trim('.', '"', '\'')?.replace(ORDINAL, "")?.replace(WEEKDAY_PREFIX, "")?.trim().orEmpty()
    when (cleaned.lowercase()) {
      "",
      "today",
      "now",
      "this morning",
      "this afternoon",
      "this evening",
      "tonight" -> return today
      "yesterday",
      "last night" -> return today.minusDays(1)
    }
    // Timestamps: keep the date part.
    val datePart = cleaned.substringBefore('T').takeIf { cleaned.length > 10 && cleaned.getOrNull(10) == 'T' } ?: cleaned
    for (format in FULL) {
      try {
        return LocalDate.parse(datePart, format)
      } catch (_: DateTimeParseException) {}
    }
    for (format in NO_YEAR) {
      try {
        val day = MonthDay.parse(datePart, format)
        val thisYear = day.atYear(today.year)
        return if (thisYear.isAfter(today)) day.atYear(today.year - 1) else thisYear
      } catch (_: DateTimeParseException) {}
    }
    return null
  }
}
