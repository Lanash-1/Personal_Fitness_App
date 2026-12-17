package com.bodyfitness.app.feature.train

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
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.domain.Place
import com.bodyfitness.app.domain.Plan
import com.bodyfitness.app.domain.PlanDay
import com.bodyfitness.app.domain.WorkoutSession
import com.bodyfitness.app.feature.common.ExerciseInfoDialog
import com.bodyfitness.app.feature.common.WorkoutRow
import com.bodyfitness.app.feature.common.gearText
import com.bodyfitness.app.feature.common.title

/** The training section: the plan, the workout whose turn it is, and what was done lately. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainScreen(onOpenWorkout: (Long) -> Unit, onOpenHistory: () -> Unit, viewModel: TrainViewModel = hiltViewModel()) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  var menuOpen by remember { mutableStateOf(false) }
  var confirmNewPlan by rememberSaveable { mutableStateOf(false) }
  var expandedDay by rememberSaveable { mutableStateOf<Long?>(null) }
  var info by remember { mutableStateOf<Exercise?>(null) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Train") },
        actions = {
          if (state.plan != null) {
            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More options") }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
              DropdownMenuItem(
                text = { Text("Build a new plan") },
                onClick = {
                  menuOpen = false
                  confirmNewPlan = true
                },
              )
            }
          }
        },
      )
    }
  ) { padding ->
    Column(
      Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (state.loading) return@Column
      val inProgress = state.inProgress
      if (inProgress != null) InProgressCard(inProgress, onResume = { onOpenWorkout(inProgress.id) })

      val plan = state.plan
      if (plan == null) {
        NoPlanCard(state, onCreate = viewModel::createPlan)
      } else {
        if (state.places.size > 1) PlaceChooser(state.place, state.places, viewModel::choosePlace)
        val next = state.next
        if (next != null && inProgress == null) {
          NextWorkoutCard(next, state.place, onStart = { viewModel.start(next, onOpenWorkout) }, onInfo = { info = it })
        }
        PlanCard(
          plan = plan,
          place = state.place,
          nextId = state.next?.id,
          expandedId = expandedDay,
          canStart = inProgress == null,
          onToggle = { id -> expandedDay = id.takeIf { it != expandedDay } },
          onStart = { day -> viewModel.start(day, onOpenWorkout) },
          onInfo = { info = it },
        )
      }

      if (inProgress == null) {
        TextButton(onClick = { viewModel.startEmpty(onOpenWorkout) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
          Text(if (plan == null) "Log a workout without a plan" else "Do a different workout")
        }
      }
      if (state.recent.isNotEmpty()) RecentCard(state.recent, onOpenWorkout, onOpenHistory)
    }
  }

  info?.let { ExerciseInfoDialog(it, onDismiss = { info = null }) }

  if (confirmNewPlan) {
    AlertDialog(
      onDismissRequest = { confirmNewPlan = false },
      title = { Text("Build a new plan?") },
      text = {
        Text(
          "It will be made from your profile (${state.planBasis}) and replace the current plan, including any exercises you swapped. " +
            "Your workout history stays."
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            confirmNewPlan = false
            viewModel.createPlan()
          }
        ) {
          Text("Build it")
        }
      },
      dismissButton = { TextButton(onClick = { confirmNewPlan = false }) { Text("Cancel") } },
    )
  }
}

@Composable
private fun InProgressCard(session: WorkoutSession, onResume: () -> Unit) {
  Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Workout in progress", style = MaterialTheme.typography.titleSmall)
        Text(session.name, style = MaterialTheme.typography.titleLarge)
        Text(
          if (session.setCount == 0) "Nothing logged yet" else if (session.setCount == 1) "1 set logged" else "${session.setCount} sets logged",
          style = MaterialTheme.typography.bodyMedium,
        )
      }
      Button(onClick = onResume) { Text("Resume") }
    }
  }
}

@Composable
private fun NoPlanCard(state: TrainUiState, onCreate: () -> Unit) {
  Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("No training plan yet", style = MaterialTheme.typography.titleLarge)
      Text(
        "Get a weekly plan built for you: ${state.planBasis}. Every exercise is one you can do with what you have, " +
          "and you can swap any you do not like.",
        style = MaterialTheme.typography.bodyMedium,
      )
      Button(onClick = onCreate, enabled = !state.working) { Text(if (state.working) "Building…" else "Create my plan") }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaceChooser(selected: Place, places: List<Place>, onChoose: (Place) -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text("Training at", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
      places.forEachIndexed { index, place ->
        SegmentedButton(
          selected = place == selected,
          onClick = { onChoose(place) },
          shape = SegmentedButtonDefaults.itemShape(index, places.size),
        ) {
          Text(place.title)
        }
      }
    }
  }
}

@Composable
private fun NextWorkoutCard(day: PlanDay, place: Place, onStart: () -> Unit, onInfo: (Exercise) -> Unit) {
  Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Next workout", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(day.name, style = MaterialTheme.typography.headlineSmall)
      }
      DayExercises(day, place, onInfo)
      Button(onClick = onStart, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Text("Start workout") }
    }
  }
}

/** The exercises of one workout for [place]; tapping one shows how to do it. */
@Composable
private fun DayExercises(day: PlanDay, place: Place, onInfo: (Exercise) -> Unit) {
  val slots = day.slotsFor(place)
  if (slots.isEmpty()) {
    Text(
      "Nothing in this workout can be done at ${place.title.lowercase()} with your equipment.",
      style = MaterialTheme.typography.bodyMedium,
      modifier = Modifier.padding(horizontal = 16.dp),
    )
    return
  }
  Column {
    for (slot in slots) {
      val exercise = slot.exercise(place) ?: continue
      Row(
        Modifier.fillMaxWidth().clickable { onInfo(exercise) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Column(Modifier.weight(1f)) {
          Text(exercise.name, style = MaterialTheme.typography.bodyLarge)
          Text(
            "${slot.pattern.title} · ${exercise.gearText}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Text(slot.target.describe(exercise.timed), style = MaterialTheme.typography.labelLarge)
      }
    }
  }
}

@Composable
private fun PlanCard(
  plan: Plan,
  place: Place,
  nextId: Long?,
  expandedId: Long?,
  canStart: Boolean,
  onToggle: (Long) -> Unit,
  onStart: (PlanDay) -> Unit,
  onInfo: (Exercise) -> Unit,
) {
  Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Column(Modifier.padding(vertical = 16.dp)) {
      Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Your plan", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(plan.name, style = MaterialTheme.typography.titleLarge)
        Text(
          "The workouts repeat in this order. Do the next one whenever you train; missing a day does not break anything.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        plan.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
      }
      for (day in plan.days) {
        val expanded = day.id == expandedId
        HorizontalDivider(Modifier.padding(top = 8.dp))
        Row(
          Modifier.fillMaxWidth().clickable { onToggle(day.id) }.padding(horizontal = 16.dp, vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(Modifier.weight(1f)) {
            Text(day.name, style = MaterialTheme.typography.titleMedium)
            val count = day.slotsFor(place).size
            Text(
              (if (count == 1) "1 exercise" else "$count exercises") + if (day.id == nextId) " · next" else "",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Icon(
            if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = if (expanded) "Hide exercises" else "Show exercises",
          )
        }
        if (expanded) {
          DayExercises(day, place, onInfo)
          if (canStart && day.id != nextId && day.slotsFor(place).isNotEmpty()) {
            FilledTonalButton(onClick = { onStart(day) }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
              Text("Start this one instead")
            }
          }
        }
      }
    }
  }
}

@Composable
private fun RecentCard(sessions: List<WorkoutSession>, onOpen: (Long) -> Unit, onOpenHistory: () -> Unit) {
  Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Column(Modifier.padding(vertical = 8.dp)) {
      Text(
        "Recent workouts",
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
      )
      for (session in sessions) WorkoutRow(session, onClick = { onOpen(session.id) })
      TextButton(onClick = onOpenHistory, modifier = Modifier.padding(horizontal = 8.dp)) { Text("All workouts") }
    }
  }
}
