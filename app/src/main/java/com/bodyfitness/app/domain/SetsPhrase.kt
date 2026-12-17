package com.bodyfitness.app.domain

/**
 * What a plain report of strength work says, read without a model: "I did 3 sets of 10 squats
 * at 60 kg" or "bench press 3x8 at 50".
 *
 * @property exercise the name as the user wrote it
 * @property amount repetitions in each set, or seconds if [timed]
 * @property timed true if the amount was given as a time ("45 seconds", "1 minute")
 */
data class SetsSaid(
  val exercise: String,
  val sets: Int,
  val amount: Int,
  val weightKg: Double?,
  val timed: Boolean,
  val yesterday: Boolean,
)

object SetsPhrase {

  /**
   * Reads [said] if it is a report of sets and nothing else. Anything that leaves a doubt (two
   * exercises at once, a question, numbers without a name, cardio by time or distance) gives
   * null, and the message is left for the model.
   */
  fun parse(said: String): SetsSaid? {
    var text = said.trim().lowercase().replace('’', '\'').replace('×', 'x').replace(SPACES, " ").trimEnd('.', '!').trim()
    if (text.isEmpty() || '?' in text) return null

    val day = DAY.find(text)
    val yesterday = day?.groupValues?.get(1) == "yesterday"
    if (day != null) text = text.removeRange(day.range).trim()

    val lead = LEAD.find(text) ?: return null
    // "did 20 push-ups" needs its verb, or "20 push-ups" would be claimed from a question about them.
    val reported = lead.groupValues[1].isNotEmpty() || lead.groupValues[2].isNotEmpty()
    text = text.substring(lead.range.last + 1).trim()

    for (form in FORMS) {
      val match = form.pattern.matchEntire(text) ?: continue
      if (form.needsVerb && !reported) continue
      val name = match.named("name")?.trim()?.trim('-', '\'', ':', ',')?.trim() ?: continue
      if (name.length < MIN_NAME || name.split(' ').first() in NOT_AN_EXERCISE || " and " in " $name ") continue

      val sets = match.named("sets")?.toIntOrNull() ?: 1
      val count = match.named("amount")?.toIntOrNull() ?: continue
      val unit = match.named("time").orEmpty()
      val timed = unit.isNotEmpty()
      val amount = if (unit.startsWith("m")) count * SECONDS_PER_MINUTE else count
      if (sets !in 1..SetLimits.MAX_SETS_AT_ONCE) continue
      // Half an hour "of" something is cardio or yoga, not a hold.
      if (amount !in if (timed) 1..MAX_HOLD_SECONDS else SetLimits.REPS) continue

      val weight =
        match.named("weight")?.replace(',', '.')?.toDoubleOrNull()?.let { number ->
          val pounds = match.named("unit").orEmpty().let { it.startsWith("lb") || it.startsWith("pound") }
          if (pounds) Math.round(number * KG_PER_POUND * 10) / 10.0 else number
        }
      if (weight != null && (weight <= 0 || weight > SetLimits.MAX_WEIGHT_KG)) continue
      return SetsSaid(name, sets, amount, weight, timed, yesterday)
    }
    return null
  }

  private class Form(val pattern: Regex, val needsVerb: Boolean = false)

  /** A named group's text, or null if it took no part in the match or the pattern has no such group. */
  private fun MatchResult.named(name: String): String? =
    try {
      groups[name]?.value
    } catch (absent: IllegalArgumentException) {
      null
    }

  private const val KG_PER_POUND = 0.45359237
  private const val SECONDS_PER_MINUTE = 60
  private const val MAX_HOLD_SECONDS = 600
  private const val MIN_NAME = 3
  private val SPACES = Regex("\\s+")
  private val DAY = Regex("(?:^| )(today|yesterday|this morning|this evening|tonight|just now)$")

  /** Group 1: an order to save it. Group 2: a verb that says it was done. */
  private val LEAD = Regex("^(?:please )?((?:log|record|save|add|note)(?: that)? )?(?:(?:i|i've|ive|i have) )?(?:just )?((?:did|done|finished|completed|performed) )?")

  private const val NAME = "(?<name>[a-z][a-z' \\-]{1,40}?)"
  private const val TIME = "(?: ?(?<time>s|sec|secs|seconds?|min|mins|minutes?))"
  private const val AMOUNT = "(?<amount>\\d{1,4})(?:$TIME|(?: (?:reps?|repetitions?))?)"
  private const val SETS = "(?<sets>\\d{1,2})"

  private const val NUMBER = "(?<weight>\\d{1,3}(?:[.,]\\d{1,2})?)"
  private const val UNIT = "(?<unit>kg|kgs|kilos?|kilograms?|lbs?|pounds?)"

  /** After a word that makes the number a weight, the unit may be left out: "at 60". */
  private const val WEIGHT_AFTER_WORD = "(?:,? (?:at|with|using) | ?@ ?)$NUMBER(?: ?$UNIT)?"

  /** Without such a word the unit has to be there: "3x10 60kg". */
  private const val WEIGHT_WITH_UNIT = ",? $NUMBER ?$UNIT"
  private const val TAIL = "(?: each)?"

  private val FORMS: List<Form> =
    listOf(
      // 3 sets of 10 squats at 60 kg
      "$SETS sets? (?:of|x) $AMOUNT(?: (?:of|on|for))? $NAME",
      // 3x10 squats at 60
      "$SETS ?x ?$AMOUNT(?: (?:of|on))? $NAME",
      // bench press 3x8 at 50
      "$NAME[:,]? $SETS ?x ?$AMOUNT",
      // squats 3 sets of 10 at 60 kg
      "$NAME[:,]? $SETS sets? (?:of|x) $AMOUNT",
    ).flatMap { core -> weighted(core).map { Form(it) } } +
      // did 20 push-ups / did 8 squats at 100 kg / did a 60 second plank
      weighted("(?:an? )?$AMOUNT(?: of)? $NAME").map { Form(it, needsVerb = true) } +
      // did a plank for 60 seconds
      Form(Regex("(?:an? )?$NAME (?:for )?(?<amount>\\d{1,4})$TIME"), needsVerb = true)

  /** [core] on its own, and with a weight after it in either spelling. */
  private fun weighted(core: String): List<Regex> = listOf(Regex(core + TAIL), Regex(core + WEIGHT_AFTER_WORD + TAIL), Regex(core + WEIGHT_WITH_UNIT + TAIL))

  /** First words that make what follows something other than a strength exercise. */
  private val NOT_AN_EXERCISE =
    setOf(
      "minute", "minutes", "min", "mins", "hour", "hours", "hrs", "second", "seconds", "km", "kms", "kilometers", "kilometres", "mile", "miles",
      "step", "steps", "calories", "kcal", "lap", "laps", "round", "rounds", "set", "sets", "rep", "reps", "workout", "workouts", "session", "sessions",
      "exercise", "exercises", "day", "days", "week", "weeks", "time", "times", "more", "of",
    )
}
