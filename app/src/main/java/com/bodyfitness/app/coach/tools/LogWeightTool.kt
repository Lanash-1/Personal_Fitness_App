package com.bodyfitness.app.coach.tools

import com.bodyfitness.app.coach.CoachTool
import com.bodyfitness.app.coach.ToolOutcome
import com.bodyfitness.app.coach.ToolRisk
import com.bodyfitness.app.coach.UndoResult
import com.bodyfitness.app.data.BodyRepository
import com.bodyfitness.app.data.InvalidEntryException
import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.domain.formatAmount
import com.bodyfitness.app.llm.Heard
import com.bodyfitness.app.llm.ParamType
import com.bodyfitness.app.llm.ToolArgs
import com.bodyfitness.app.llm.ToolParam
import com.bodyfitness.app.llm.ToolProfile
import com.bodyfitness.app.llm.ToolSpec
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs

/** Saves a weigh-in the user mentions in chat. */
class LogWeightTool @Inject constructor(private val body: BodyRepository, private val clock: Clock) : CoachTool {

  override val spec =
    ToolSpec(
      name = "log_weight",
      description = "Save the user's body weight when they tell you what they weigh.",
      parameters =
        listOf(
          ToolParam("weight_kg", ParamType.NUMBER, "Body weight in kilograms"),
          ToolParam("date", ParamType.STRING, "Day of the weigh-in as YYYY-MM-DD. Leave out for today.", required = false),
        ),
    )

  override val risk = ToolRisk.WRITE_LOW
  override val profile = ToolProfile.LITE
  override val label = "Saving your weight"

  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val given = args.double("weight_kg") ?: return ToolOutcome.error("weight_kg is required, as a number in kilograms.")
    val today = LocalDate.now(clock)
    val date =
      // A model often leaves the day out even when the user said "yesterday".
      when (val parsed = ToolDates.entryDate(args.string("date") ?: "yesterday".takeIf { args.heard?.userMessage?.let(YESTERDAY::containsMatchIn) == true }, today)) {
        is ToolDates.EntryDate.Ok -> parsed.date
        is ToolDates.EntryDate.Rejected -> return ToolOutcome.error(parsed.message)
      }
    val kg =
      inKilograms(given, args.heard)
        ?: return ToolOutcome.error("Not saved: the user did not say ${formatAmount(given)}. Ask them what they weighed.")

    // A model can mishear a number or pass pounds. A jump this large is far more likely to be
    // that than real, so it is not saved without the user doing it themselves.
    val last = body.latestWeight()
    if (last != null && abs(kg - last.kg) / last.kg > MAX_JUMP_FRACTION) {
      return ToolOutcome.error(
        "Not saved: ${formatAmount(kg)} kg is very different from the last weigh-in (${formatAmount(last.kg)} kg on ${last.date}). " +
          "Check the number with the user. If it is right, they can enter it on the Today screen.",
        account =
          "I did not save that: ${formatAmount(kg)} kg is very different from your last weigh-in (${formatAmount(last.kg)} kg on ${last.date.format(SHORT_DATE)}). " +
            "If it is right, enter it on the Today screen.",
      )
    }

    val result =
      try {
        body.log(MetricType.WEIGHT_KG, kg, date, EntrySource.COACH)
      } catch (invalid: InvalidEntryException) {
        return ToolOutcome.error(invalid.message ?: "That weight could not be saved.", account = invalid.message?.let { "I did not save that. $it" })
      }

    val saved = result.entry
    val payload = linkedMapOf<String, Any?>("saved" to true, "weight_kg" to saved.value, "date" to saved.date.toString())
    val day =
      when (saved.date) {
        today -> "today's"
        today.minusDays(1) -> "yesterday's"
        else -> "the ${saved.date.format(SHORT_DATE)}"
      }
    val account = StringBuilder("Saved $day weight: ${formatAmount(saved.value)} kg.")
    result.previous?.let { previous ->
      val change = Math.round((saved.value - previous.value) * 10) / 10.0
      payload["previous_kg"] = previous.value
      payload["previous_date"] = previous.date.toString()
      payload["change_kg"] = change
      account.append(
        when {
          change == 0.0 -> " The same as on ${previous.date.format(SHORT_DATE)}."
          change < 0 -> " That is ${formatAmount(-change)} kg less than on ${previous.date.format(SHORT_DATE)}."
          else -> " That is ${formatAmount(change)} kg more than on ${previous.date.format(SHORT_DATE)}."
        }
      )
    }
    return ToolOutcome(payload, account = account.toString(), receipt = MetricReceipt.of(saved, result.replaced))
  }

  override suspend fun undo(receipt: String): UndoResult = MetricReceipt.undo(body, receipt)

  /**
   * [given] in kilograms, going by what the user actually said where that is known: the number
   * has to be theirs, and pounds are converted whether or not the model noticed them. Null if
   * the user never said the number.
   */
  private fun inKilograms(given: Double, heard: Heard?): Double? {
    if (heard == null) return given
    val said = NUMBER_WITH_UNIT.findAll(heard.recent.lowercase()).mapNotNull { match -> match.groupValues[1].replace(',', '.').toDoubleOrNull()?.let { it to match.groupValues[2] } }.toList()
    val exact = said.lastOrNull { abs(it.first - given) < SAME_NUMBER }
    return when {
      exact != null -> if (POUND_WORD.matches(exact.second)) given * KG_PER_POUND else given
      // The model turned the user's pounds into kilograms by itself.
      said.any { POUND_WORD.matches(it.second) && abs(it.first * KG_PER_POUND - given) < SAME_AFTER_CONVERTING } -> given
      else -> null
    }
  }

  override suspend fun direct(said: String): Map<String, Any?>? {
    val text = said.trim().lowercase().replace('’', '\'').replace(SPACES, " ")
    val match = STATEMENT.matchEntire(text) ?: return null
    val arguments = linkedMapOf<String, Any?>("weight_kg" to match.groupValues[1].replace(',', '.'))
    if (match.groupValues[3] == "yesterday") arguments["date"] = "yesterday"
    return arguments
  }

  private companion object {
    const val MAX_JUMP_FRACTION = 0.10
    const val KG_PER_POUND = 0.45359237
    const val SAME_NUMBER = 0.011
    const val SAME_AFTER_CONVERTING = 0.3
    val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    val SPACES = Regex("\\s+")
    val YESTERDAY = Regex("\\byesterday\\b", RegexOption.IGNORE_CASE)
    val POUND_WORD = Regex("lb|lbs|pounds?")
    private const val UNIT = "kg|kgs|kilos?|kilograms?|lbs?|pounds?"
    val NUMBER_WITH_UNIT = Regex("(\\d{2,3}(?:[.,]\\d{1,2})?)\\s*($UNIT)?(?![a-z0-9])")

    /**
     * A weigh-in stated and nothing else: "weight 78.2", "I weighed 78.2 this morning", "my
     * weight is 172 lbs". Anything more ("I want my weight at 70", "goal weight 70", "squat
     * weight 60", a question) does not match and goes to the model.
     */
    val STATEMENT =
      Regex(
        "(?:please )?(?:(?:log|record|save|note|add) )?" +
          "(?:(?:i|i've|ive|i have) (?:just )?weigh(?:ed)?(?: in)?(?: at)?|weighed(?: in)?(?: at)?|(?:my |the |today's |todays )?(?:body ?)?weight)" +
          "[:=]?(?: (?:is|was|at|now|today|this morning|=|:))*" +
          " ?(\\d{2,3}(?:[.,]\\d{1,2})?) ?($UNIT)?" +
          "(?: (today|now|this morning|yesterday))?[.!]?"
      )
  }
}
