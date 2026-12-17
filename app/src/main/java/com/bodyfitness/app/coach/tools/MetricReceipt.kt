package com.bodyfitness.app.coach.tools

import com.bodyfitness.app.coach.UndoResult
import com.bodyfitness.app.data.BodyRepository
import com.bodyfitness.app.data.Measurement
import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.domain.formatAmount
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How the tools that save a weigh-in or a measurement remember what to take back. */
internal object MetricReceipt {
  private const val NONE = "-"
  private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

  /** @param replaced what the day held before [saved] was written over it, if anything. */
  fun of(saved: Measurement, replaced: Measurement?): String =
    listOf(saved.type.name, saved.date, saved.value, replaced?.value ?: NONE, replaced?.source?.name ?: NONE).joinToString("|")

  suspend fun undo(body: BodyRepository, receipt: String): UndoResult {
    val parts = receipt.split('|')
    val type = MetricType.entries.firstOrNull { it.name == parts.getOrNull(0) }
    val date = parts.getOrNull(1)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val value = parts.getOrNull(2)?.toDoubleOrNull()
    if (type == null || date == null || value == null) return UndoResult(false, "That can no longer be undone.")
    val replacedValue = parts.getOrNull(3)?.toDoubleOrNull()
    val replacedSource = EntrySource.entries.firstOrNull { it.name == parts.getOrNull(4) }

    if (!body.revert(type, date, value, replacedValue, replacedSource)) {
      return UndoResult(false, "It has been changed since, so it was left as it is.")
    }
    val day = date.format(SHORT_DATE)
    return UndoResult(
      true,
      if (replacedValue == null) "Removed the ${type.label} entry of $day."
      else "Put back ${formatAmount(replacedValue)} ${type.unit} for $day.",
    )
  }
}
