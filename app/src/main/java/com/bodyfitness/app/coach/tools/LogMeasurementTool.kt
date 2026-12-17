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

/** Saves a tape measurement or body-fat reading the user mentions in chat. */
class LogMeasurementTool @Inject constructor(private val body: BodyRepository, private val clock: Clock) : CoachTool {

  override val spec =
    ToolSpec(
      name = "log_measurement",
      description =
        "Save a body measurement the user tells you: waist, chest, hips, arm or thigh in centimetres, or body fat in percent. " +
          "For body weight use log_weight.",
      parameters =
        listOf(
          ToolParam("kind", ParamType.STRING, "One of: waist, chest, hips, arm, thigh, body_fat"),
          ToolParam("value", ParamType.NUMBER, "The number the user gave"),
          ToolParam("unit", ParamType.STRING, "cm, inch or percent. Leave out for cm.", required = false),
          ToolParam("date", ParamType.STRING, "Day it was measured as YYYY-MM-DD. Leave out for today.", required = false),
        ),
    )

  override val risk = ToolRisk.WRITE_LOW
  override val profile = ToolProfile.FULL
  override val label = "Saving your measurement"

  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val kind = args.string("kind") ?: return ToolOutcome.error("kind is required: waist, chest, hips, arm, thigh or body_fat.")
    val type =
      typeFor(kind)
        ?: return ToolOutcome.error(
          if (kind.contains("weight", ignoreCase = true)) "Body weight is saved with log_weight, not log_measurement."
          else "kind must be one of: waist, chest, hips, arm, thigh, body_fat."
        )
    val given = args.double("value") ?: return ToolOutcome.error("value is required, as a number.")
    val today = LocalDate.now(clock)
    val date =
      when (val parsed = ToolDates.entryDate(args.string("date"), today)) {
        is ToolDates.EntryDate.Ok -> parsed.date
        is ToolDates.EntryDate.Rejected -> return ToolOutcome.error(parsed.message)
      }

    val value =
      when (val read = inUnits(type, given, args.string("unit"), args.heard)) {
        null -> return ToolOutcome.error("Not saved: the user did not say ${formatAmount(given)}. Ask them what they measured.")
        else -> read
      }
    if (value < type.min && type != MetricType.BODY_FAT_PERCENT && value * CM_PER_INCH in type.min..type.max) {
      return ToolOutcome.error(
        "Not saved: ${formatAmount(value)} cm is too small for a ${type.label}. Ask the user whether that was in inches.",
        account = "I did not save that: ${formatAmount(value)} cm is too small for a ${type.label}. If that was in inches, say it with the unit.",
      )
    }

    // A model can mishear a number. A jump this large since the last time is far more likely
    // to be that than real, so the user is asked to enter it themselves.
    val last = body.latest(type)
    if (last != null && last.date != date) {
      val tooFar = if (type == MetricType.BODY_FAT_PERCENT) abs(value - last.value) > MAX_FAT_JUMP else abs(value - last.value) / last.value > MAX_JUMP_FRACTION
      if (tooFar) {
        return ToolOutcome.error(
          "Not saved: ${formatAmount(value)} ${type.unit} is very different from the last ${type.label} measurement " +
            "(${formatAmount(last.value)} ${type.unit} on ${last.date}). Check the number with the user. If it is right, they can enter it on the Progress tab.",
          account =
            "I did not save that: ${formatAmount(value)} ${type.unit} is very different from your last ${type.label} measurement " +
              "(${formatAmount(last.value)} ${type.unit} on ${last.date.format(SHORT_DATE)}). If it is right, enter it on the Progress tab.",
        )
      }
    }

    val result =
      try {
        body.log(type, value, date, EntrySource.COACH)
      } catch (invalid: InvalidEntryException) {
        return ToolOutcome.error("Not saved: ${invalid.message}", account = invalid.message?.let { "I did not save that. $it" })
      }

    val saved = result.entry
    val payload = linkedMapOf<String, Any?>("saved" to true, "kind" to type.label, "value" to saved.value, "unit" to type.unit, "date" to saved.date.toString())
    val account = StringBuilder("Saved your ${type.label}")
    if (saved.date != today) account.append(" for ${saved.date.format(SHORT_DATE)}")
    account.append(": ${formatAmount(saved.value)} ${type.unit}.")
    result.previous?.let { previous ->
      val change = Math.round((saved.value - previous.value) * 10) / 10.0
      payload["previous_value"] = previous.value
      payload["previous_date"] = previous.date.toString()
      payload["change"] = change
      account.append(
        when {
          change == 0.0 -> " The same as on ${previous.date.format(SHORT_DATE)}."
          change < 0 -> " That is ${formatAmount(-change)} ${type.unit} less than on ${previous.date.format(SHORT_DATE)}."
          else -> " That is ${formatAmount(change)} ${type.unit} more than on ${previous.date.format(SHORT_DATE)}."
        }
      )
    }
    return ToolOutcome(payload, account = account.toString(), receipt = MetricReceipt.of(saved, result.replaced))
  }

  override suspend fun undo(receipt: String): UndoResult = MetricReceipt.undo(body, receipt)

  /**
   * [given] in the unit the measurement is stored in, going by what the user actually said
   * where that is known: the number has to be theirs, and their unit outranks the model's.
   * Null if the user never said the number.
   */
  private fun inUnits(type: MetricType, given: Double, unit: String?, heard: Heard?): Double? {
    val inchesAsked = unit != null && INCH_WORD.matches(unit.trim().lowercase())
    if (heard == null) return if (inchesAsked && type != MetricType.BODY_FAT_PERCENT) given * CM_PER_INCH else given

    val said = NUMBER_WITH_UNIT.findAll(heard.recent.lowercase()).mapNotNull { match -> match.groupValues[1].replace(',', '.').toDoubleOrNull()?.let { it to match.groupValues[2] } }.toList()
    val exact = said.lastOrNull { abs(it.first - given) < SAME_NUMBER }
    return when {
      exact != null && type == MetricType.BODY_FAT_PERCENT -> given
      exact != null -> {
        val inches = if (exact.second.isEmpty()) inchesAsked else INCH_WORD.matches(exact.second)
        if (inches) given * CM_PER_INCH else given
      }
      // The model turned the user's inches into centimetres by itself.
      type != MetricType.BODY_FAT_PERCENT && said.any { abs(it.first * CM_PER_INCH - given) < SAME_AFTER_CONVERTING } -> given
      else -> null
    }
  }

  override suspend fun direct(said: String): Map<String, Any?>? {
    val text = said.trim().lowercase().replace('\u2019', '\'').replace(SPACES, " ")
    val match = STATEMENT.matchEntire(text) ?: return null
    val kind = match.groupValues[1]
    // "arm" alone could be an exercise or an injury; with a number and nothing else it is a measurement.
    typeFor(kind) ?: return null
    val arguments = linkedMapOf<String, Any?>("kind" to kind, "value" to match.groupValues[2].replace(',', '.'))
    match.groupValues[3].takeIf { it.isNotEmpty() }?.let { arguments["unit"] = it }
    if (match.groupValues[4] == "yesterday") arguments["date"] = "yesterday"
    return arguments
  }

  private fun typeFor(kind: String): MetricType? {
    val word = kind.lowercase()
    return when {
      "fat" in word -> MetricType.BODY_FAT_PERCENT
      "waist" in word || "belly" in word || "stomach" in word || "abdomen" in word -> MetricType.WAIST_CM
      "chest" in word || "bust" in word -> MetricType.CHEST_CM
      "hip" in word -> MetricType.HIPS_CM
      "thigh" in word -> MetricType.THIGH_CM
      "arm" in word || "bicep" in word -> MetricType.ARM_CM
      else -> null
    }
  }

  private companion object {
    const val CM_PER_INCH = 2.54
    const val MAX_JUMP_FRACTION = 0.15
    const val MAX_FAT_JUMP = 8.0
    const val SAME_NUMBER = 0.051
    const val SAME_AFTER_CONVERTING = 0.3
    val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    val SPACES = Regex("\\s+")
    val INCH_WORD = Regex("in|ins|inch|inches|\"")
    val NUMBER_WITH_UNIT = Regex("(\\d{1,3}(?:[.,]\\d{1,2})?)\\s*(cm|cms|centimeters?|centimetres?|inches|inch|ins|in(?! the\\b| my\\b)|\"|%|percent)?(?![a-z0-9])")

    /**
     * A measurement stated and nothing else: "waist 84", "my waist is 84 cm today", "log body
     * fat 18%". Anything more ("I want my waist at 80", "is a 90 cm waist bad?") does not match
     * and goes to the model.
     */
    val STATEMENT =
      Regex(
        "(?:please )?(?:(?:log|record|save|note|add) )?(?:(?:i|i have|i've|ive) (?:just )?measured )?(?:my |the )?" +
          "(waist|waistline|belly|stomach|chest|hips?|upper arms?|arms?|biceps?|thighs?|body ?fat)" +
          "(?: (?:size|measurement|circumference|percentage))?[:=]?(?: (?:is|was|measures|measured|at|now|today|this morning|as|=|:))*" +
          " ?(\\d{1,3}(?:[.,]\\d{1,2})?) ?(cm|cms|centimeters?|centimetres?|inches|inch|in|\"|%|percent)?" +
          "(?: (today|now|this morning|yesterday))?[.!]?"
      )
  }
}
