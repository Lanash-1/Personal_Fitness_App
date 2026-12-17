package com.bodyfitness.app.coach.tools

import kotlin.math.abs

/**
 * Reads numbers out of what the user wrote, so that a tool about to save a number from the
 * model can check that the user actually said it. Small models fill gaps with numbers of
 * their own, most often the ones in a tool description's example.
 */
internal object Said {

  /** Every number in [text]: in digits, or as a word up to a hundred. A count of minutes is also given in seconds. */
  fun numbers(text: String): List<Double> {
    val lower = text.lowercase()
    val found = mutableListOf<Double>()
    for (match in DIGITS.findAll(lower)) {
      val number = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: continue
      found += number
      if (match.groupValues[2].isNotEmpty()) found += number * SECONDS_PER_MINUTE
    }
    val words = lower.split(NOT_LETTERS).filter { it.isNotEmpty() }
    var index = 0
    while (index < words.size) {
      val value = WORDS[words[index]]
      if (value != null) {
        val unit = WORDS[words.getOrNull(index + 1)]?.takeIf { value in TENS && it in 1..9 }
        found += (value + (unit ?: 0)).toDouble()
        if (unit != null) index++
      }
      index++
    }
    return found
  }

  /** True if [number] is among the numbers in [text]. */
  fun has(text: String, number: Double): Boolean = numbers(text).any { abs(it - number) < SAME }

  private const val SAME = 0.011
  private const val SECONDS_PER_MINUTE = 60
  private val DIGITS = Regex("(\\d+(?:[.,]\\d+)?)(?: ?(min|mins|minutes?)\\b)?")
  private val NOT_LETTERS = Regex("[^a-z]+")
  private val TENS = setOf(20, 30, 40, 50, 60, 70, 80, 90)
  private val WORDS =
    mapOf(
      "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
      "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18,
      "nineteen" to 19, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90,
      "hundred" to 100,
    )
}
