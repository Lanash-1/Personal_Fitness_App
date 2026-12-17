package com.bodyfitness.app.feature.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyDialog
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.shake
import com.bodyfitness.app.feature.common.howTo
import com.bodyfitness.app.feature.common.title
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Enter or correct one measurement.
 *
 * @param initial what the field starts with: the last value, selected, so that typing replaces
 *   it and a small change is a quick edit.
 * @param dateEditable false when correcting an existing entry, whose day is what identifies it.
 * @param onDelete given when there is an entry to remove.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeasurementDialog(
  type: MetricType,
  initial: String,
  date: LocalDate,
  today: LocalDate,
  dateEditable: Boolean,
  error: String?,
  onSave: (text: String, date: LocalDate) -> Unit,
  onDelete: (() -> Unit)?,
  onDismiss: () -> Unit,
) {
  var field by remember { mutableStateOf(TextFieldValue(initial, selection = TextRange(0, initial.length))) }
  var day by remember { mutableStateOf(date) }
  var pickingDay by remember { mutableStateOf(false) }
  // A complaint about what was typed is out of date as soon as it is typed over.
  var changedSince by remember(error) { mutableStateOf(false) }
  val shownError = error.takeUnless { changedSince }
  val focus = remember { FocusRequester() }
  LaunchedEffect(Unit) { focus.requestFocus() }

  ChunkyDialog(
    title = if (dateEditable) type.title else "${type.title} on ${date.format(DAY)}",
    confirmLabel = "Save",
    onConfirm = { onSave(field.text, day) },
    onDismiss = onDismiss,
    accent = Brand.colors.sky,
    extra = onDelete?.let { delete -> { TextButton(onClick = delete, modifier = Modifier.fillMaxWidth()) { Text("Delete", color = MaterialTheme.colorScheme.error) } } },
  ) {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = field,
          onValueChange = {
            if (it.text != field.text) changedSince = true
            field = it.copy(text = it.text.take(6))
          },
          suffix = { Text(type.unit) },
          singleLine = true,
          textStyle = MaterialTheme.typography.headlineSmall,
          isError = shownError != null,
          supportingText = shownError?.let { { Text(it) } },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
          keyboardActions = KeyboardActions(onDone = { onSave(field.text, day) }),
          modifier = Modifier.fillMaxWidth().focusRequester(focus).shake(shownError),
        )
        if (dateEditable) {
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Measured", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            ChunkyButton(if (day == today) "Today" else day.format(DAY_WITH_YEAR), { pickingDay = true }, accent = Brand.colors.sky, style = ChunkyStyle.OUTLINE, compact = true)
          }
        }
        Text(type.howTo, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
  }

  if (pickingDay) {
    // The picker works in UTC midnights; a calendar day is turned into one and back.
    val todayMillis = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val picker =
      rememberDatePickerState(
        initialSelectedDateMillis = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates =
          object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayMillis

            override fun isSelectableYear(year: Int) = year <= today.year
          },
      )
    DatePickerDialog(
      onDismissRequest = { pickingDay = false },
      confirmButton = {
        TextButton(
          onClick = {
            picker.selectedDateMillis?.let { day = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
            pickingDay = false
          }
        ) {
          Text("OK")
        }
      },
      dismissButton = { TextButton(onClick = { pickingDay = false }) { Text("Cancel") } },
    ) {
      DatePicker(state = picker)
    }
  }
}

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val DAY_WITH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
