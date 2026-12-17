package com.bodyfitness.app.coach.tools

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ToolDatesTest {

  private val today: LocalDate = LocalDate.of(2026, 12, 15)

  private fun parse(text: String?) = ToolDates.parse(text, today)

  @Test
  fun `nothing means today`() {
    assertEquals(today, parse(null))
    assertEquals(today, parse(""))
    assertEquals(today, parse("  "))
  }

  @Test
  fun `relative words`() {
    for (word in listOf("today", "Today", "now", "this morning", "tonight")) assertEquals(word, today, parse(word))
    assertEquals(today.minusDays(1), parse("yesterday"))
    assertEquals(today.minusDays(1), parse("Last night"))
  }

  @Test
  fun `the formats models actually write`() {
    val expected = LocalDate.of(2026, 12, 9)
    for (text in
      listOf(
        "2026-12-09",
        "2026-12-9",
        "2026/12/09",
        "9 December 2026",
        "09 december 2026",
        "9 Dec 2026",
        "9th December 2026",
        "December 9, 2026",
        "December 9 2026",
        "Dec 9, 2026",
        "Wednesday, 9 December 2026",
        "Wed 9 Dec 2026",
        "9/12/2026",
        "09-12-2026",
        "9.12.2026",
        "2026-12-09T07:30:00",
        " \"2026-12-09\". ",
      )) {
      assertEquals(text, expected, parse(text))
    }
  }

  @Test
  fun `a date without a year is its most recent occurrence`() {
    assertEquals(LocalDate.of(2026, 12, 9), parse("9 December"))
    assertEquals(LocalDate.of(2026, 12, 15), parse("Dec 15"))
    assertEquals(LocalDate.of(2025, 12, 20), parse("20 December"))
    assertEquals(LocalDate.of(2026, 1, 31), parse("January 31"))
  }

  @Test
  fun `nonsense is not guessed at`() {
    for (text in listOf("the other day", "soon", "13/13/2026", "2026-02-30", "last Monday", "12")) assertNull(text, parse(text))
  }
}
