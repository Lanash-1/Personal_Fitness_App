package com.bodyfitness.app.feature.workout

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyBar
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.ChunkyDialog
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.Mascot
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.popIn
import com.bodyfitness.app.ui.shake
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * One workout. While it is in progress this is where sets are logged, with a rest countdown
 * after each: guided, one exercise at a time, or as a list of every exercise. Once finished it
 * celebrates, and after that it is the record of what was done.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutScreen(sessionId: Long, onBack: () -> Unit, viewModel: WorkoutViewModel = hiltViewModel()) {
  LaunchedEffect(sessionId) { viewModel.bind(sessionId) }
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val picker by viewModel.picker.collectAsStateWithLifecycle()
  val closed by viewModel.closed.collectAsStateWithLifecycle()
  val celebrating by viewModel.celebrating.collectAsStateWithLifecycle()
  LaunchedEffect(closed) { if (closed) onBack() }

  val listState = rememberLazyListState()
  var info by remember { mutableStateOf<Exercise?>(null) }
  var editing by remember { mutableStateOf<Pair<WorkoutItem, LoggedSet>?>(null) }
  var confirmFinish by rememberSaveable { mutableStateOf(false) }
  var confirmDelete by rememberSaveable { mutableStateOf(false) }
  var guided by rememberSaveable { mutableStateOf(true) }
  var readyDone by rememberSaveable { mutableStateOf(false) }

  val session = state.session
  val active = session != null && !session.finished
  if (active) KeepScreenOn()

  val finish = {
    if (session != null) {
      // Nothing to warn about when every exercise has been done.
      if (session.setCount > 0 && session.items.all { it.done.isNotEmpty() }) viewModel.finish() else confirmFinish = true
    }
  }

  val choosing = picker
  if (celebrating && session != null && session.finished) {
    WorkoutCelebration(session, onDone = viewModel::closeCelebration)
  } else if (choosing != null) {
    BackHandler { viewModel.closePicker() }
    ExercisePicker(
      state = choosing,
      onChange = viewModel::changePicker,
      onPick = viewModel::pick,
      onInfo = { info = it },
      onClose = viewModel::closePicker,
    )
  } else if (state.loading) {
    // A moment while the workout is read: a bare page rather than a title bar that the
    // countdown would replace straight away.
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
  } else if (active && guided && !readyDone && session.setCount == 0 && session.items.isNotEmpty()) {
    // A fresh workout starts with a countdown, once.
    ReadyCountdown(session.name, onDone = { readyDone = true })
  } else {
    Scaffold(
      topBar = {
        TopAppBar(
          title = {
            Column {
              Text(session?.name ?: "Workout", style = MaterialTheme.typography.titleLarge)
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
              IconButton(onClick = { guided = !guided }) {
                if (guided) Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Show all exercises as a list")
                else Icon(Icons.Filled.PlayArrow, contentDescription = "One exercise at a time")
              }
              TextButton(onClick = finish) { Text("FINISH", style = MaterialTheme.typography.labelLarge) }
            } else if (session != null) {
              IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete workout") }
            }
          },
        )
      },
      bottomBar = {
        val rest = state.rest
        if (rest != null && active && !guided) RestBar(rest, onExtend = { viewModel.extendRest(30) }, onEnd = viewModel::endRest)
      },
    ) { padding ->
      when {
        session == null ->
          Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Mascot(MascotMood.WORRIED, Modifier.size(110.dp))
            Text("This workout is no longer here.", style = MaterialTheme.typography.titleMedium)
          }
        else ->
          AnimatedContent(
            targetState = active && guided,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
            modifier = Modifier.fillMaxSize().padding(padding),
            label = "view",
          ) { showGuided ->
            if (showGuided) {
              GuidedWorkout(
                session = session,
                state = state,
                actions =
                  GuidedActions(
                    onDraft = viewModel::editDraft,
                    onLog = viewModel::logSet,
                    onEditSet = { item, set -> editing = item to set },
                    onInfo = { info = it },
                    onSwap = { viewModel.openPicker(it) },
                    onRemove = { viewModel.removeItem(it.id) },
                    onAddExercise = { viewModel.openPicker(null) },
                    onFinish = finish,
                    onExtendRest = { viewModel.extendRest(30) },
                    onEndRest = viewModel::endRest,
                  ),
              )
            } else {
              WorkoutList(
                session = session,
                state = state,
                active = active,
                listState = listState,
                onDraft = viewModel::editDraft,
                onLog = viewModel::logSet,
                onEditSet = { item, set -> editing = item to set },
                onInfo = { info = it },
                onSwap = { viewModel.openPicker(it) },
                onRemove = { viewModel.removeItem(it) },
                onAdd = { viewModel.openPicker(null) },
              )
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
    ChunkyDialog(
      title = if (nothingLogged) "Nothing logged yet" else "Finish workout?",
      confirmLabel = if (nothingLogged) "Discard" else "Finish",
      onConfirm = {
        confirmFinish = false
        viewModel.finish()
      },
      onDismiss = { confirmFinish = false },
      dismissLabel = "Keep going",
      accent = if (nothingLogged) Brand.colors.berry else Brand.colors.ember,
      mascot = if (nothingLogged) MascotMood.WORRIED else MascotMood.THINKING,
    ) {
      Text(
        if (nothingLogged) "Leaving now discards this workout."
        else if (untouched == 1) "1 exercise has no sets logged. It will be left out of this workout."
        else "$untouched exercises have no sets logged. They will be left out of this workout.",
        style = MaterialTheme.typography.bodyMedium,
      )
    }
  }

  if (confirmDelete) {
    ChunkyDialog(
      title = "Delete this workout?",
      confirmLabel = "Delete",
      onConfirm = {
        confirmDelete = false
        viewModel.delete()
      },
      onDismiss = { confirmDelete = false },
      accent = Brand.colors.berry,
      mascot = MascotMood.WORRIED,
    ) {
      Text("Its sets are removed from your history and no longer count towards your next targets.", style = MaterialTheme.typography.bodyMedium)
    }
  }
}

/** Every exercise of the workout as a card, for logging in any order or reading back a record. */
@Composable
private fun WorkoutList(
  session: WorkoutSession,
  state: WorkoutUiState,
  active: Boolean,
  listState: LazyListState,
  onDraft: (Long, SetDraft) -> Unit,
  onLog: (WorkoutItem) -> Unit,
  onEditSet: (WorkoutItem, LoggedSet) -> Unit,
  onInfo: (Exercise) -> Unit,
  onSwap: (WorkoutItem) -> Unit,
  onRemove: (Long) -> Unit,
  onAdd: () -> Unit,
) {
  LazyColumn(
    state = listState,
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    if (session.items.isEmpty()) {
      item {
        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Mascot(MascotMood.SLEEPY, Modifier.size(110.dp))
          Text(
            if (active) "Add the exercises you are doing, then log each set as you finish it." else "Nothing was logged in this workout.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
    items(session.items, key = { it.id }) { item ->
      ItemCard(
        item = item,
        hint = state.hints[item.id].takeIf { active },
        draft = state.drafts[item.id] ?: SetDraft(),
        error = state.errors[item.id],
        active = active,
        onDraft = { onDraft(item.id, it) },
        onLog = { onLog(item) },
        onEditSet = { onEditSet(item, it) },
        onInfo = { onInfo(item.exercise) },
        onSwap = { onSwap(item) },
        onRemove = { onRemove(item.id) },
      )
    }
    if (active) {
      item { ChunkyButton("Add exercise", onAdd, Modifier.fillMaxWidth(), style = ChunkyStyle.OUTLINE, icon = Icons.Filled.Add) }
    }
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
  val colors = Brand.colors
  var menuOpen by remember { mutableStateOf(false) }
  ChunkyCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, top = 8.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f).clickable(onClickLabel = "How to do it", onClick = onInfo).padding(vertical = 8.dp)) {
        Text(exercise.name, style = MaterialTheme.typography.titleMedium)
        if (active) {
          Text("${item.target.describe(exercise.timed)} · rest ${item.restSeconds} s", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      Box {
        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Options for ${exercise.name}") }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
          DropdownMenuItem(text = { Text("How to do it") }, onClick = { menuOpen = false; onInfo() })
          if (active) {
            DropdownMenuItem(text = { Text("Swap exercise") }, onClick = { menuOpen = false; onSwap() })
            DropdownMenuItem(text = { Text("Remove") }, onClick = { menuOpen = false; onRemove() })
          }
        }
      }
    }

    Column(Modifier.padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      if (hint != null) {
        hint.lastTime?.let { last ->
          val date = hint.lastDate?.format(HINT_DATE)
          Text(if (date != null) "Last time ($date): $last" else "Last time: $last", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(hint.advice, style = MaterialTheme.typography.bodyMedium, color = colors.ember.text)
      }

      item.done.forEachIndexed { index, set ->
        if (index == 0) HorizontalDivider(color = colors.cardBorder, thickness = 2.dp)
        Row(
          Modifier.fillMaxWidth().clickable(onClickLabel = "Change this set") { onEditSet(set) }.padding(vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Box(Modifier.size(28.dp).popIn().background(colors.mint.fill, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Check, contentDescription = "Done", tint = colors.mint.onFill, modifier = Modifier.size(16.dp))
          }
          Text("Set ${index + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
          Text(set.describe(), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        }
      }

      if (active) {
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          if (exercise.weighted) NumberBox(draft.weight, { onDraft(draft.copy(weight = it)) }, exercise.weightUnit, decimal = true, Modifier.weight(1f))
          NumberBox(draft.amount, { onDraft(draft.copy(amount = it)) }, if (exercise.timed) "seconds" else "reps", decimal = false, Modifier.weight(1f))
          ChunkyButton("Log ${item.done.size + 1}", onLog, accent = colors.mint, compact = true)
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.shake(it)) }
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

/** The countdown between sets in the list view. It buzzes at zero and then gets out of the way. */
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
  val sky = Brand.colors.sky

  Column(Modifier.fillMaxWidth().background(sky.soft).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    ChunkyBar(leftMillis / (timer.totalSeconds * 1000f), color = sky.fill, height = 10.dp, delayMillis = 0)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Mascot(if (leftSeconds == 0L) MascotMood.HAPPY else MascotMood.SLEEPY, Modifier.size(44.dp))
      Column(Modifier.weight(1f)) {
        Text(if (leftSeconds == 0L) "Rest over" else "Rest", style = MaterialTheme.typography.labelLarge, color = sky.onSoft)
        Text(String.format(Locale.US, "%d:%02d", leftSeconds / 60, leftSeconds % 60), style = MaterialTheme.typography.headlineSmall, color = sky.onSoft)
      }
      ChunkyButton("+30 s", onExtend, accent = sky, style = ChunkyStyle.OUTLINE, compact = true)
      ChunkyButton("Skip", onEnd, accent = sky, compact = true)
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

  ChunkyDialog(
    title = exercise.name,
    confirmLabel = "Save",
    onConfirm = { onSave(weight, amount) { problem -> if (problem == null) onDismiss() else error = problem } },
    onDismiss = onDismiss,
    extra = { TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) { Text("Delete set", color = MaterialTheme.colorScheme.error) } },
  ) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      if (exercise.weighted) NumberBox(weight, { weight = it }, exercise.weightUnit, decimal = true, Modifier.weight(1f))
      NumberBox(amount, { amount = it }, if (exercise.timed) "seconds" else "reps", decimal = false, Modifier.weight(1f))
    }
    error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.shake(it)) }
  }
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
