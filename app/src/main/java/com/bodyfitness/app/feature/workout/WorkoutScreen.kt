package com.bodyfitness.app.feature.workout

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.domain.LoggedSet
import com.bodyfitness.app.domain.ProgressionEngine
import com.bodyfitness.app.domain.Suggestion
import com.bodyfitness.app.domain.WorkoutItem
import com.bodyfitness.app.domain.WorkoutSession
import com.bodyfitness.app.feature.common.ExerciseInfoDialog
import com.bodyfitness.app.feature.common.describe
import com.bodyfitness.app.feature.common.summary
import com.bodyfitness.app.feature.common.title
import com.bodyfitness.app.feature.common.weightUnit
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * One workout. While it is in progress this is where sets are logged, with a rest countdown
 * after each; once finished it is the record of what was done.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutScreen(sessionId: Long, onBack: () -> Unit, viewModel: WorkoutViewModel = hiltViewModel()) {
  LaunchedEffect(sessionId) { viewModel.bind(sessionId) }
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val picker by viewModel.picker.collectAsStateWithLifecycle()
  val closed by viewModel.closed.collectAsStateWithLifecycle()
  LaunchedEffect(closed) { if (closed) onBack() }

  val listState = rememberLazyListState()
  var info by remember { mutableStateOf<Exercise?>(null) }
  var editing by remember { mutableStateOf<Pair<WorkoutItem, LoggedSet>?>(null) }
  var confirmFinish by rememberSaveable { mutableStateOf(false) }
  var confirmDelete by rememberSaveable { mutableStateOf(false) }

  val session = state.session
  val active = session != null && !session.finished
  if (active) KeepScreenOn()

  val choosing = picker
  if (choosing != null) {
    BackHandler { viewModel.closePicker() }
    ExercisePicker(
      state = choosing,
      onChange = viewModel::changePicker,
      onPick = viewModel::pick,
      onInfo = { info = it },
      onClose = viewModel::closePicker,
    )
  } else {
    Scaffold(
      topBar = {
        TopAppBar(
          title = {
            Column {
              Text(session?.name ?: "Workout")
              if (session != null) {
                Text(
                  if (session.finished) "${session.date.format(TITLE_DATE)} · ${session.summary()}" else "${session.place.title} · in progress",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          },
          navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
          actions = {
            if (session != null && active) {
              TextButton(
                onClick = {
                  // Nothing to warn about when every exercise has been done.
                  if (session.setCount > 0 && session.items.all { it.done.isNotEmpty() }) viewModel.finish() else confirmFinish = true
                }
              ) {
                Text("Finish")
              }
            } else if (session != null) {
              IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete workout") }
            }
          },
        )
      },
      bottomBar = {
        val rest = state.rest
        if (rest != null && active) RestBar(rest, onExtend = { viewModel.extendRest(30) }, onEnd = viewModel::endRest)
      },
    ) { padding ->
      when {
        state.loading -> Unit
        session == null ->
          Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Text("This workout is no longer here.", style = MaterialTheme.typography.bodyLarge)
          }
        else ->
          LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            if (session.items.isEmpty()) {
              item {
                Text(
                  if (active) "Add the exercises you are doing, then log each set as you finish it." else "Nothing was logged in this workout.",
                  style = MaterialTheme.typography.bodyLarge,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            items(session.items, key = { it.id }) { item ->
              ItemCard(
                item = item,
                hint = state.hints[item.id].takeIf { active },
                draft = state.drafts[item.id] ?: SetDraft(),
                error = state.errors[item.id],
                active = active,
                onDraft = { viewModel.editDraft(item.id, it) },
                onLog = { viewModel.logSet(item) },
                onEditSet = { editing = item to it },
                onInfo = { info = item.exercise },
                onSwap = { viewModel.openPicker(item) },
                onRemove = { viewModel.removeItem(item.id) },
              )
            }
            if (active) {
              item {
                OutlinedButton(onClick = { viewModel.openPicker(null) }, modifier = Modifier.fillMaxWidth()) {
                  Icon(Icons.Filled.Add, contentDescription = null)
                  Text("Add exercise", Modifier.padding(start = 8.dp))
                }
              }
            }
          }
      }
    }
  }

  info?.let { ExerciseInfoDialog(it, onDismiss = { info = null }) }

  editing?.let { (item, set) ->
    SetDialog(
      exercise = item.exercise,
      set = set,
      onSave = { weight, amount, onResult -> viewModel.updateSet(item.exercise, set.id, weight, amount, onResult) },
      onDelete = {
        viewModel.deleteSet(set.id)
        editing = null
      },
      onDismiss = { editing = null },
    )
  }

  if (confirmFinish && session != null) {
    val nothingLogged = session.setCount == 0
    val untouched = session.items.count { it.done.isEmpty() }
    AlertDialog(
      onDismissRequest = { confirmFinish = false },
      title = { Text(if (nothingLogged) "Nothing logged yet" else "Finish workout?") },
      text = {
        Text(
          if (nothingLogged) "Leaving now discards this workout."
          else if (untouched == 1) "1 exercise has no sets logged. It will be left out of this workout."
          else "$untouched exercises have no sets logged. They will be left out of this workout."
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            confirmFinish = false
            viewModel.finish()
          }
        ) {
          Text(if (nothingLogged) "Discard" else "Finish")
        }
      },
      dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Keep going") } },
    )
  }

  if (confirmDelete) {
    AlertDialog(
      onDismissRequest = { confirmDelete = false },
      title = { Text("Delete this workout?") },
      text = { Text("Its sets are removed from your history and no longer count towards your next targets.") },
      confirmButton = {
        TextButton(
          onClick = {
            confirmDelete = false
            viewModel.delete()
          }
        ) {
          Text("Delete")
        }
      },
      dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
  }
}

@Composable
private fun ItemCard(
  item: WorkoutItem,
  hint: Suggestion?,
  draft: SetDraft,
  error: String?,
  active: Boolean,
  onDraft: (SetDraft) -> Unit,
  onLog: () -> Unit,
  onEditSet: (LoggedSet) -> Unit,
  onInfo: () -> Unit,
  onSwap: () -> Unit,
  onRemove: () -> Unit,
) {
  val exercise = item.exercise
  var menuOpen by remember { mutableStateOf(false) }
  Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Column(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClick = onInfo).padding(vertical = 8.dp)) {
          Text(exercise.name, style = MaterialTheme.typography.titleMedium)
          if (active) {
            Text(
              "${item.target.describe(exercise.timed)} · rest ${item.restSeconds} s",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        Box {
          IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Options for ${exercise.name}") }
          DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
              text = { Text("How to do it") },
              onClick = {
                menuOpen = false
                onInfo()
              },
            )
            if (active) {
              DropdownMenuItem(
                text = { Text("Swap exercise") },
                onClick = {
                  menuOpen = false
                  onSwap()
                },
              )
              DropdownMenuItem(
                text = { Text("Remove") },
                onClick = {
                  menuOpen = false
                  onRemove()
                },
              )
            }
          }
        }
      }

      Column(Modifier.padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (hint != null) {
          hint.lastTime?.let { last ->
            val date = hint.lastDate?.format(HINT_DATE)
            Text(
              if (date != null) "Last time ($date): $last" else "Last time: $last",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Text(hint.advice, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }

        item.done.forEachIndexed { index, set ->
          Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Change this set") { onEditSet(set) }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("${index + 1}", Modifier.width(28.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(set.describe(), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Icon(Icons.Filled.Check, contentDescription = "Done", tint = MaterialTheme.colorScheme.primary)
          }
        }

        if (active) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (exercise.weighted) {
              NumberBox(draft.weight, { onDraft(draft.copy(weight = it)) }, exercise.weightUnit, decimal = true, Modifier.weight(1f))
            }
            NumberBox(draft.amount, { onDraft(draft.copy(amount = it)) }, if (exercise.timed) "seconds" else "reps", decimal = false, Modifier.weight(1f))
            FilledTonalButton(onClick = onLog) { Text("Log set ${item.done.size + 1}") }
          }
          error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }
      }
    }
  }
}

@Composable
private fun NumberBox(value: String, onChange: (String) -> Unit, label: String, decimal: Boolean, modifier: Modifier = Modifier) {
  OutlinedTextField(
    value = value,
    onValueChange = { onChange(it.take(6)) },
    label = { Text(label) },
    singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = ImeAction.Done),
    modifier = modifier,
  )
}

/** The countdown between sets. It buzzes at zero and then gets out of the way. */
@Composable
private fun RestBar(timer: RestTimer, onExtend: () -> Unit, onEnd: () -> Unit) {
  var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
  val haptics = LocalHapticFeedback.current
  LaunchedEffect(timer) {
    while (true) {
      now = SystemClock.elapsedRealtime()
      if (now >= timer.endsAtMillis) break
      delay(200)
    }
    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    delay(REST_OVER_SHOWN_MILLIS)
    onEnd()
  }
  val leftMillis = (timer.endsAtMillis - now).coerceAtLeast(0)
  val leftSeconds = (leftMillis + 999) / 1000

  Surface(color = MaterialTheme.colorScheme.secondaryContainer, tonalElevation = 3.dp) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
      LinearProgressIndicator(progress = { leftMillis / (timer.totalSeconds * 1000f) }, modifier = Modifier.fillMaxWidth())
      Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
          Text(if (leftSeconds == 0L) "Rest over" else "Rest", style = MaterialTheme.typography.labelLarge)
          Text(String.format(Locale.US, "%d:%02d", leftSeconds / 60, leftSeconds % 60), style = MaterialTheme.typography.headlineSmall)
        }
        TextButton(onClick = onExtend) { Text("+30 s") }
        TextButton(onClick = onEnd) { Text("Skip") }
      }
    }
  }
}

/** Corrects or removes a set that was already logged. */
@Composable
private fun SetDialog(
  exercise: Exercise,
  set: LoggedSet,
  onSave: (weight: String, amount: String, onResult: (String?) -> Unit) -> Unit,
  onDelete: () -> Unit,
  onDismiss: () -> Unit,
) {
  var weight by remember { mutableStateOf(set.weightKg?.let(ProgressionEngine::kg).orEmpty()) }
  var amount by remember { mutableStateOf((if (exercise.timed) set.seconds else set.reps)?.toString().orEmpty()) }
  var error by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(exercise.name) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          if (exercise.weighted) NumberBox(weight, { weight = it }, exercise.weightUnit, decimal = true, Modifier.weight(1f))
          NumberBox(amount, { amount = it }, if (exercise.timed) "seconds" else "reps", decimal = false, Modifier.weight(1f))
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
      }
    },
    confirmButton = { TextButton(onClick = { onSave(weight, amount) { problem -> if (problem == null) onDismiss() else error = problem } }) { Text("Save") } },
    dismissButton = {
      Row {
        TextButton(onClick = onDelete) { Text("Delete set", color = MaterialTheme.colorScheme.error) }
        TextButton(onClick = onDismiss) { Text("Cancel") }
      }
    },
  )
}

/** A phone that dims and locks between sets is the last thing wanted mid-workout. */
@Composable
private fun KeepScreenOn() {
  val view = LocalView.current
  DisposableEffect(view) {
    view.keepScreenOn = true
    onDispose { view.keepScreenOn = false }
  }
}

private const val REST_OVER_SHOWN_MILLIS = 2_000L
private val TITLE_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val HINT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
