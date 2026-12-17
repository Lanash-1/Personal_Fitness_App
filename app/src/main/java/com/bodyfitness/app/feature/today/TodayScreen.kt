package com.bodyfitness.app.feature.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.data.WeightEntry
import com.bodyfitness.app.feature.common.TargetsCard
import com.bodyfitness.app.feature.common.formatChange
import com.bodyfitness.app.feature.common.formatKg
import com.bodyfitness.app.feature.common.summary
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Targets
import com.bodyfitness.app.feature.common.formatKcal
import com.bodyfitness.app.domain.ActivitySummary
import com.bodyfitness.app.domain.formatCount
import com.bodyfitness.app.domain.formatMinutes
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
  onOpenSettings: () -> Unit,
  onOpenCoach: () -> Unit,
  onOpenTrain: () -> Unit,
  onOpenWorkout: (Long) -> Unit,
  onOpenFood: () -> Unit,
  onAddFood: () -> Unit,
  onOpenProgress: () -> Unit,
  viewModel: TodayViewModel = hiltViewModel(),
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val weightError by viewModel.weightError.collectAsStateWithLifecycle()
  var loggingWeight by rememberSaveable { mutableStateOf(false) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(if (state.name.isBlank()) "Today" else "Hi ${state.name}")
            Text(
              state.today.format(HEADER_DATE),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        },
        actions = { IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, contentDescription = "Settings") } },
      )
    }
  ) { padding ->
    Column(
      Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (state.loading) return@Column
      state.targets?.let { TargetsCard(it) }
      FoodCard(state.eaten, state.targets, onOpenFood, onAddFood)
      TrainingCard(state.training, onOpenTrain, onOpenWorkout)
      WeightCard(state, onOpen = onOpenProgress, onLog = { loggingWeight = true })
      state.activity?.let { ActivityCard(it, onOpenProgress) }
      CoachCard(onOpenCoach)
    }
  }

  if (loggingWeight) {
    WeightDialog(
      initial = state.weight?.let { formatKg(it.kg) }.orEmpty(),
      error = weightError,
      onSave = { text -> viewModel.logWeight(text) { loggingWeight = false } },
      onDismiss = {
        loggingWeight = false
        viewModel.clearWeightError()
      },
    )
  }
}

@Composable
private fun WeightCard(state: TodayUiState, onOpen: () -> Unit, onLog: () -> Unit) {
  Card(onClick = onOpen, modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Weight", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val weight = state.weight
        if (weight == null) {
          Text("No weigh-in yet", style = MaterialTheme.typography.titleLarge)
        } else {
          Text("${formatKg(weight.kg)} kg", style = MaterialTheme.typography.headlineSmall)
          Text(weightDetail(weight, state), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      FilledTonalButton(onClick = onLog) { Text("Log weight") }
    }
  }
}

/** Steps and sleep at a glance; the Progress tab has the rest. */
@Composable
private fun ActivityCard(activity: ActivitySummary, onOpen: () -> Unit) {
  val steps = activity.stepsToday
  val sleep = activity.sleepLastNightMinutes
  val title =
    when {
      steps != null -> "${formatCount(steps)} steps"
      sleep != null -> "Slept ${formatMinutes(sleep)}"
      else -> return
    }
  val details = buildList {
    if (steps != null && sleep != null) add("Slept ${formatMinutes(sleep)}")
    activity.stepsDaily?.let { add("${formatCount(it.toLong())} steps a day lately") }
  }
  Card(onClick = onOpen, modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text("Activity today", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(title, style = MaterialTheme.typography.titleLarge)
      if (details.isNotEmpty()) {
        Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  }
}

@Composable
private fun FoodCard(eaten: Nutrients, targets: Targets?, onOpen: () -> Unit, onAdd: () -> Unit) {
  val title: String
  val detail: String
  if (targets == null) {
    title = if (eaten.kcal < 1) "Nothing logged yet" else "${formatKcal(eaten.kcal)} kcal"
    detail = "Protein ${eaten.proteinG.roundToInt()} g so far"
  } else {
    val left = targets.calories - eaten.kcal.roundToInt()
    title = "${formatKcal(eaten.kcal)} of ${formatKcal(targets.calories.toDouble())} kcal"
    detail =
      "Protein ${eaten.proteinG.roundToInt()} of ${targets.proteinG} g · " +
        if (left >= 0) "${formatKcal(left.toDouble())} kcal left" else "${formatKcal(-left.toDouble())} kcal over"
  }
  Card(onClick = onOpen, modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Food today", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      FilledTonalButton(onClick = onAdd) { Text("Add food") }
    }
  }
}

@Composable
private fun TrainingCard(training: TodayTraining, onOpenTrain: () -> Unit, onOpenWorkout: (Long) -> Unit) {
  val title: String
  val detail: String
  val action: String
  val onAction: () -> Unit
  when (training) {
    TodayTraining.NoPlan -> {
      title = "No training plan yet"
      detail = "Get a weekly plan built around your goal and equipment."
      action = "Set up"
      onAction = onOpenTrain
    }
    is TodayTraining.InProgress -> {
      title = training.session.name
      detail = "Workout in progress · ${training.session.summary()}"
      action = "Resume"
      onAction = { onOpenWorkout(training.session.id) }
    }
    is TodayTraining.Done -> {
      title = "${training.session.name} done"
      detail = training.session.summary() + (training.next?.let { " · next: $it" } ?: "")
      action = "View"
      onAction = { onOpenWorkout(training.session.id) }
    }
    is TodayTraining.Next -> {
      title = training.name
      detail = "Next workout · ${training.exercises} exercises"
      action = "Open"
      onAction = onOpenTrain
    }
  }
  Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Training", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      FilledTonalButton(onClick = onAction) { Text(action) }
    }
  }
}

private fun weightDetail(weight: WeightEntry, state: TodayUiState): String {
  val weighed =
    when (val days = ChronoUnit.DAYS.between(weight.date, state.today)) {
      0L -> "Weighed today"
      1L -> "Weighed yesterday"
      else -> "Weighed $days days ago"
    }
  val start = state.startWeight
  val change = state.changeKg
  return if (start != null && change != null) "$weighed · ${formatChange(change)} since ${start.date.format(SHORT_DATE)}" else weighed
}

@Composable
private fun CoachCard(onOpenCoach: () -> Unit) {
  Card(
    onClick = onOpenCoach,
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text("Ask your coach", style = MaterialTheme.typography.titleMedium)
      Text(
        "Questions about training or food, or just tell it what you weighed today.",
        style = MaterialTheme.typography.bodyMedium,
      )
    }
  }
}

@Composable
private fun WeightDialog(initial: String, error: String?, onSave: (String) -> Unit, onDismiss: () -> Unit) {
  // Starts with the last weight selected: typing replaces it, and small changes are quick edits.
  var field by remember { mutableStateOf(TextFieldValue(initial, selection = TextRange(0, initial.length))) }
  val focus = remember { FocusRequester() }
  LaunchedEffect(Unit) { focus.requestFocus() }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Today's weight") },
    text = {
      OutlinedTextField(
        value = field,
        onValueChange = { field = it.copy(text = it.text.take(6)) },
        suffix = { Text("kg") },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSave(field.text) }),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
      )
    },
    confirmButton = { TextButton(onClick = { onSave(field.text) }) { Text("Save") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

private val HEADER_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
