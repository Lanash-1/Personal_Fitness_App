package com.bodyfitness.app.feature.train

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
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
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.AccentCard
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.ChunkyDialog
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.Mascot
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.Pill
import com.bodyfitness.app.ui.SectionLabel
import com.bodyfitness.app.ui.SelectChip
import com.bodyfitness.app.ui.enter
import com.bodyfitness.app.ui.inverse
import com.bodyfitness.app.ui.pulse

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
        title = { Text("Train", style = MaterialTheme.typography.headlineSmall) },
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
      Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      if (state.loading) return@Column
      var order = 0
      val inProgress = state.inProgress
      if (inProgress != null) InProgressCard(inProgress, onResume = { onOpenWorkout(inProgress.id) }, Modifier.enter(order++))

      val plan = state.plan
      if (plan == null) {
        NoPlanCard(state, onCreate = viewModel::createPlan, Modifier.enter(order++))
      } else {
        if (state.places.size > 1) PlaceChooser(state.place, state.places, viewModel::choosePlace, Modifier.enter(order++))
        val next = state.next
        if (next != null && inProgress == null) {
          NextWorkoutCard(next, state.place, onStart = { viewModel.start(next, onOpenWorkout) }, onInfo = { info = it }, Modifier.enter(order++))
        }
        PlanPath(
          plan = plan,
          place = state.place,
          nextId = state.next?.id,
          expandedId = expandedDay,
          canStart = inProgress == null,
          onToggle = { id -> expandedDay = id.takeIf { it != expandedDay } },
          onStart = { day -> viewModel.start(day, onOpenWorkout) },
          onInfo = { info = it },
          modifier = Modifier.enter(order++),
        )
      }

      if (inProgress == null) {
        ChunkyButton(
          if (plan == null) "Log a workout without a plan" else "Do a different workout",
          onClick = { viewModel.startEmpty(onOpenWorkout) },
          style = ChunkyStyle.OUTLINE,
          modifier = Modifier.fillMaxWidth().enter(order++),
        )
      }
      if (state.recent.isNotEmpty()) RecentCard(state.recent, onOpenWorkout, onOpenHistory, Modifier.enter(order))
    }
  }

  info?.let { ExerciseInfoDialog(it, onDismiss = { info = null }) }

  if (confirmNewPlan) {
    ChunkyDialog(
      title = "Build a new plan?",
      confirmLabel = "Build it",
      onConfirm = {
        confirmNewPlan = false
        viewModel.createPlan()
      },
      onDismiss = { confirmNewPlan = false },
      mascot = MascotMood.THINKING,
    ) {
      Text(
        "It will be made from your profile (${state.planBasis}) and replace the current plan, including any exercises you swapped. " +
          "Your workout history stays.",
        style = MaterialTheme.typography.bodyMedium,
      )
    }
  }
}

@Composable
private fun InProgressCard(session: WorkoutSession, onResume: () -> Unit, modifier: Modifier = Modifier) {
  val ember = Brand.colors.ember
  AccentCard(ember, modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
    Pill("Workout in progress", ember)
    Text(session.name, style = MaterialTheme.typography.headlineSmall)
    Text(
      if (session.setCount == 0) "Nothing logged yet" else if (session.setCount == 1) "1 set logged" else "${session.setCount} sets logged",
      style = MaterialTheme.typography.bodyMedium,
    )
    ChunkyButton("Resume", onResume, Modifier.fillMaxWidth().padding(top = 4.dp).pulse(), accent = ember.inverse())
  }
}

@Composable
private fun NoPlanCard(state: TrainUiState, onCreate: () -> Unit, modifier: Modifier = Modifier) {
  ChunkyCard(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Mascot(if (state.working) MascotMood.THINKING else MascotMood.WAVE, Modifier.size(110.dp).align(Alignment.CenterHorizontally))
    Text("No training plan yet", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    Text(
      "Get a weekly plan built for you: ${state.planBasis}. Every exercise is one you can do with what you have, " +
        "and you can swap any you do not like.",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    ChunkyButton(if (state.working) "Building…" else "Create my plan", onCreate, Modifier.fillMaxWidth().padding(top = 4.dp).pulse(!state.working), enabled = !state.working)
  }
}

@Composable
private fun PlaceChooser(selected: Place, places: List<Place>, onChoose: (Place) -> Unit, modifier: Modifier = Modifier) {
  Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    SectionLabel("Training at")
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      for (place in places) SelectChip(place.title, selected = place == selected, onClick = { onChoose(place) }, modifier = Modifier.weight(1f))
    }
  }
}

/** The bold card for the workout whose turn it is, with its exercises and a big start button. */
@Composable
private fun NextWorkoutCard(day: PlanDay, place: Place, onStart: () -> Unit, onInfo: (Exercise) -> Unit, modifier: Modifier = Modifier) {
  val ember = Brand.colors.ember
  val slots = day.slotsFor(place)
  AccentCard(ember, modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Pill("Next workout", ember)
    Text(day.name, style = MaterialTheme.typography.headlineMedium)
    if (slots.isEmpty()) {
      Text("Nothing in this workout can be done at ${place.title.lowercase()} with your equipment.", style = MaterialTheme.typography.bodyMedium)
    } else {
      Column {
        slots.forEachIndexed { index, slot ->
          val exercise = slot.exercise(place) ?: return@forEachIndexed
          Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "How to do it") { onInfo(exercise) }.padding(vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Box(Modifier.size(30.dp).background(ember.onFill.copy(alpha = 0.2f), CircleShape), contentAlignment = Alignment.Center) {
              Text("${index + 1}", style = MaterialTheme.typography.labelLarge)
            }
            Text(exercise.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(slot.target.describe(exercise.timed), style = MaterialTheme.typography.labelLarge, color = ember.onFill.copy(alpha = 0.9f))
          }
        }
      }
      ChunkyButton("Start workout", onStart, Modifier.fillMaxWidth().padding(top = 4.dp).pulse(), accent = ember.inverse())
    }
  }
}

/**
 * The plan as a path of workouts, one circle each, joined by a line: the one whose turn it is
 * glows. Tapping a workout opens its exercises.
 */
@Composable
private fun PlanPath(
  plan: Plan,
  place: Place,
  nextId: Long?,
  expandedId: Long?,
  canStart: Boolean,
  onToggle: (Long) -> Unit,
  onStart: (PlanDay) -> Unit,
  onInfo: (Exercise) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = Brand.colors
  ChunkyCard(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    SectionLabel("Your plan")
    Text(plan.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    Text(
      "The workouts repeat in this order. Do the next one whenever you train; missing a day does not break anything.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    plan.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    Box(Modifier.height(6.dp))
    plan.days.forEachIndexed { index, day ->
      val expanded = day.id == expandedId
      val isNext = day.id == nextId
      val count = day.slotsFor(place).size
      Row(Modifier.fillMaxWidth()) {
        // The node and the line down to the next one.
        Column(Modifier.width(52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
          val accent = if (isNext) colors.ember else colors.sky
          Box(
            Modifier.size(48.dp)
              .pulse(isNext, 0.06f)
              .background(if (isNext) accent.fill else accent.soft, CircleShape)
              .border(3.dp, if (isNext) accent.lip else accent.fill.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center,
          ) {
            Text("${index + 1}", style = MaterialTheme.typography.titleMedium, color = if (isNext) accent.onFill else accent.onSoft)
          }
          if (index < plan.days.lastIndex || expanded) {
            Box(Modifier.width(4.dp).height(if (expanded) 0.dp else 18.dp).background(colors.track, CircleShape))
          }
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
          val turn by animateFloatAsState(if (expanded) 180f else 0f, label = "arrow")
          Row(
            Modifier.fillMaxWidth()
              .clickable(role = Role.Button, onClickLabel = if (expanded) "Hide exercises" else "Show exercises") { onToggle(day.id) }
              .semantics { stateDescription = if (expanded) "Exercises shown" else "Exercises hidden" }
              .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(Modifier.weight(1f)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(day.name, style = MaterialTheme.typography.titleMedium)
                if (isNext) Pill("Next", colors.ember, filled = true)
              }
              Text(if (count == 1) "1 exercise" else "$count exercises", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, modifier = Modifier.graphicsLayer { rotationZ = turn })
          }
        }
      }
      AnimatedVisibility(expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Row(Modifier.fillMaxWidth()) {
          Box(Modifier.width(52.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            if (index < plan.days.lastIndex) Box(Modifier.width(4.dp).fillMaxHeight().background(colors.track))
          }
          Column(Modifier.weight(1f).padding(start = 10.dp, bottom = 8.dp)) {
            DayExercises(day, place, onInfo)
            if (canStart && !isNext && day.slotsFor(place).isNotEmpty()) {
              ChunkyButton("Start this one instead", { onStart(day) }, Modifier.padding(top = 6.dp), style = ChunkyStyle.SOFT, compact = true)
            }
          }
        }
      }
    }
  }
}

/** The exercises of one workout for [place]; tapping one shows how to do it. */
@Composable
private fun DayExercises(day: PlanDay, place: Place, onInfo: (Exercise) -> Unit) {
  val slots = day.slotsFor(place)
  if (slots.isEmpty()) {
    Text("Nothing in this workout can be done at ${place.title.lowercase()} with your equipment.", style = MaterialTheme.typography.bodyMedium)
    return
  }
  Column {
    for (slot in slots) {
      val exercise = slot.exercise(place) ?: continue
      Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "How to do it") { onInfo(exercise) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Column(Modifier.weight(1f)) {
          Text(exercise.name, style = MaterialTheme.typography.bodyLarge)
          Text("${slot.pattern.title} · ${exercise.gearText}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(slot.target.describe(exercise.timed), style = MaterialTheme.typography.labelLarge, color = Brand.colors.ember.text)
      }
    }
  }
}

@Composable
private fun RecentCard(sessions: List<WorkoutSession>, onOpen: (Long) -> Unit, onOpenHistory: () -> Unit, modifier: Modifier = Modifier) {
  ChunkyCard(modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
    SectionLabel("Recent workouts", Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
    for (session in sessions) WorkoutRow(session, onClick = { onOpen(session.id) })
    TextButton(onClick = onOpenHistory, modifier = Modifier.padding(horizontal = 8.dp)) { Text("All workouts") }
  }
}
