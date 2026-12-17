package com.bodyfitness.app.feature.food

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.domain.MealEntry
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Targets
import com.bodyfitness.app.domain.describeAmount
import com.bodyfitness.app.feature.common.formatKcal
import com.bodyfitness.app.feature.common.title
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

/** The food diary: what was eaten on a day against the day's targets. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodScreen(onAddFood: (LocalDate, MealType?) -> Unit, viewModel: FoodViewModel = hiltViewModel()) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val editing by viewModel.editing.collectAsStateWithLifecycle()
  val editError by viewModel.editError.collectAsStateWithLifecycle()

  Scaffold(topBar = { TopAppBar(title = { Text("Food") }) }) { padding ->
    Column(
      Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      DayPicker(state.date, state.today, onShift = viewModel::shiftDay, onToday = viewModel::showToday)
      if (state.loading) return@Column
      IntakeCard(state.intake.total, state.targets)
      for (meal in MealType.entries) {
        MealCard(meal, state.intake.of(meal), onAdd = { onAddFood(state.date, meal) }, onEdit = viewModel::edit)
      }
    }
  }

  editing?.let { edit ->
    AmountDialog(
      title = edit.entry.name,
      per100g = edit.per100g,
      portions = edit.portions,
      initialQuantity = edit.entry.quantity,
      initialPortion = edit.entry.portion,
      initialMeal = edit.entry.meal,
      confirmLabel = "Save",
      note = null,
      error = editError,
      onConfirm = viewModel::saveEdit,
      onDismiss = viewModel::closeEdit,
      removeLabel = "Remove from diary",
      onRemove = viewModel::removeEditing,
    )
  }
}

@Composable
private fun DayPicker(date: LocalDate, today: LocalDate, onShift: (Long) -> Unit, onToday: () -> Unit) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    IconButton(onClick = { onShift(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous day") }
    Column(Modifier.weight(1f).clickable(enabled = date != today, onClickLabel = "Go to today", onClick = onToday), horizontalAlignment = Alignment.CenterHorizontally) {
      Text(dayName(date, today), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
      if (date != today) Text("Tap for today", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    IconButton(onClick = { onShift(1) }, enabled = date.isBefore(today)) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next day") }
  }
}

private fun dayName(date: LocalDate, today: LocalDate): String =
  when (ChronoUnit.DAYS.between(date, today)) {
    0L -> "Today"
    1L -> "Yesterday"
    else -> date.format(DAY)
  }

@Composable
private fun IntakeCard(eaten: Nutrients, targets: Targets?) {
  Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(formatKcal(eaten.kcal), style = MaterialTheme.typography.displaySmall)
        Text(if (targets == null) "kcal eaten" else "of ${formatKcal(targets.calories.toDouble())} kcal", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 6.dp))
      }
      if (targets == null) {
        Text("Log your weight on the Today screen to get a daily target.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return@Column
      }
      val left = targets.calories - eaten.kcal.roundToInt()
      LinearProgressIndicator(
        progress = { (eaten.kcal / targets.calories).toFloat().coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth(),
        color = if (left < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
      )
      Text(
        if (left >= 0) "${formatKcal(left.toDouble())} kcal left" else "${formatKcal(-left.toDouble())} kcal over",
        style = MaterialTheme.typography.bodyMedium,
        color = if (left < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MacroBar("Protein", eaten.proteinG, targets.proteinG, Modifier.weight(1f))
        MacroBar("Carbs", eaten.carbsG, targets.carbsG, Modifier.weight(1f))
        MacroBar("Fat", eaten.fatG, targets.fatG, Modifier.weight(1f))
      }
    }
  }
}

@Composable
private fun MacroBar(label: String, eaten: Double, target: Int, modifier: Modifier) {
  val grams = eaten.roundToInt()
  // Read as one phrase rather than three fragments.
  Column(modifier.clearAndSetSemantics { contentDescription = "$label, $grams of $target grams" }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    LinearProgressIndicator(progress = { if (target > 0) (eaten / target).toFloat().coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth())
    Text("$grams / $target g", style = MaterialTheme.typography.labelLarge)
  }
}

@Composable
private fun MealCard(meal: MealType, entries: List<MealEntry>, onAdd: () -> Unit, onEdit: (MealEntry) -> Unit) {
  Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 8.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(meal.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        if (entries.isNotEmpty()) {
          Text("${formatKcal(entries.sumOf { it.nutrients.kcal })} kcal", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onAdd, modifier = Modifier.clearAndSetSemantics { contentDescription = "Add to ${meal.title}" }) { Text("Add") }
      }
      if (entries.isEmpty()) {
        Text("Nothing logged", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
      }
      entries.forEachIndexed { index, entry ->
        if (index > 0) HorizontalDivider(Modifier.padding(end = 8.dp))
        Row(
          Modifier.fillMaxWidth().clickable(onClickLabel = "Change", onClick = { onEdit(entry) }).padding(vertical = 10.dp).padding(end = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(Modifier.weight(1f)) {
            Text(entry.name, style = MaterialTheme.typography.bodyLarge)
            Text(describeAmount(entry.quantity, entry.portion), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          Text("${formatKcal(entry.nutrients.kcal)} kcal", style = MaterialTheme.typography.bodyMedium)
        }
      }
    }
  }
}

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
