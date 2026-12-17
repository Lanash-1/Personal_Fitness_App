package com.bodyfitness.app.feature.today

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.data.WeightEntry
import com.bodyfitness.app.domain.ActivitySummary
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Targets
import com.bodyfitness.app.domain.formatCount
import com.bodyfitness.app.domain.formatMinutes
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.feature.common.explainTargets
import com.bodyfitness.app.feature.common.formatChange
import com.bodyfitness.app.feature.common.formatKg
import com.bodyfitness.app.feature.common.summary
import com.bodyfitness.app.theme.Accent
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.AccentCard
import com.bodyfitness.app.ui.ChunkyBar
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.ChunkyDialog
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.IconBadge
import com.bodyfitness.app.ui.Mascot
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.MascotSays
import com.bodyfitness.app.ui.Pill
import com.bodyfitness.app.ui.ProgressRing
import com.bodyfitness.app.ui.SectionLabel
import com.bodyfitness.app.ui.animatedCount
import com.bodyfitness.app.ui.enter
import com.bodyfitness.app.ui.inverse
import com.bodyfitness.app.ui.popIn
import com.bodyfitness.app.ui.shake
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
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
            Text(if (state.name.isBlank()) "Today" else "Hi ${state.name}", style = MaterialTheme.typography.headlineSmall)
            Text(state.today.format(HEADER_DATE), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        },
        actions = { IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, contentDescription = "Settings") } },
      )
    }
  ) { padding ->
    Column(
      Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      if (state.loading) return@Column
      Greeting(state.training, Modifier.enter(0))
      TrainingCard(state.training, onOpenTrain, onOpenWorkout, Modifier.enter(1))
      FoodCard(state.eaten, state.targets, onOpenFood, onAddFood, Modifier.enter(2))
      WeightCard(state, onOpen = onOpenProgress, onLog = { loggingWeight = true }, modifier = Modifier.enter(3))
      state.activity?.let { ActivityCard(it, onOpenProgress, Modifier.enter(4)) }
      CoachCard(onOpenCoach, Modifier.enter(5))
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

/** The mascot's line for the day, from where training stands. */
@Composable
private fun Greeting(training: TodayTraining, modifier: Modifier = Modifier) {
  val (mood, line) =
    when (training) {
      TodayTraining.NoPlan -> MascotMood.WAVE to "Hi! Let's get you a training plan."
      is TodayTraining.InProgress -> MascotMood.WAVE to "Your workout is waiting. Pick up where you left off."
      is TodayTraining.Done -> MascotMood.HAPPY to "Workout done today. Great work!"
      is TodayTraining.Next -> MascotMood.WAVE to "Next up: ${training.name}. Ready when you are."
    }
  MascotSays(line, modifier, mood = mood, mascotSize = 84.dp)
}

@Composable
private fun TrainingCard(training: TodayTraining, onOpenTrain: () -> Unit, onOpenWorkout: (Long) -> Unit, modifier: Modifier = Modifier) {
  val ember = Brand.colors.ember
  when (training) {
    TodayTraining.NoPlan ->
      AccentCard(ember, modifier.fillMaxWidth(), soft = true) {
        Pill("Training", ember, filled = true)
        Text("No training plan yet", style = MaterialTheme.typography.titleLarge)
        Text("Get a weekly plan built around your goal and equipment.", style = MaterialTheme.typography.bodyMedium)
        ChunkyButton("Set up", onOpenTrain, Modifier.fillMaxWidth().padding(top = 4.dp))
      }
    is TodayTraining.InProgress ->
      HeroWorkout(
        label = "In progress",
        title = training.session.name,
        detail = training.session.summary(),
        action = "Resume",
        onAction = { onOpenWorkout(training.session.id) },
        modifier = modifier,
      )
    is TodayTraining.Next ->
      HeroWorkout(
        label = "Next workout",
        title = training.name,
        detail = if (training.exercises == 1) "1 exercise" else "${training.exercises} exercises",
        action = "Open",
        onAction = onOpenTrain,
        modifier = modifier,
      )
    is TodayTraining.Done -> {
      val mint = Brand.colors.mint
      AccentCard(mint, modifier.fillMaxWidth(), soft = true, onClick = { onOpenWorkout(training.session.id) }, onClickLabel = "View workout") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
          IconBadge(Icons.Filled.Check, mint, Modifier.popIn(250), size = 52.dp, filled = true)
          Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${training.session.name} done", style = MaterialTheme.typography.titleLarge)
            Text(training.session.summary(), style = MaterialTheme.typography.bodyMedium)
            training.next?.let { Text("Next: $it", style = MaterialTheme.typography.bodySmall) }
          }
        }
      }
    }
  }
}

/** The bold orange card for the workout whose turn it is. */
@Composable
private fun HeroWorkout(label: String, title: String, detail: String, action: String, onAction: () -> Unit, modifier: Modifier = Modifier) {
  val ember = Brand.colors.ember
  AccentCard(ember, modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Pill(label, ember)
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = ember.onFill.copy(alpha = 0.9f))
      }
      SwingingDumbbell(ember.onFill.copy(alpha = 0.3f))
    }
    ChunkyButton(action, onAction, Modifier.fillMaxWidth().padding(top = 6.dp), accent = ember.inverse())
  }
}

/** A big dumbbell that rocks gently in the corner of the workout card. */
@Composable
private fun SwingingDumbbell(tint: Color) {
  val reduce = Brand.reduceMotion
  val angle =
    if (reduce) {
      -18f
    } else {
      val swing = rememberInfiniteTransition(label = "dumbbell")
      swing.animateFloat(-26f, -10f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Reverse), label = "angle").value
    }
  Icon(AppIcons.Dumbbell, contentDescription = null, tint = tint, modifier = Modifier.size(72.dp).graphicsLayer { rotationZ = angle })
}

@Composable
private fun FoodCard(eaten: Nutrients, targets: Targets?, onOpen: () -> Unit, onAdd: () -> Unit, modifier: Modifier = Modifier) {
  val colors = Brand.colors
  ChunkyCard(modifier.fillMaxWidth(), onClick = onOpen, onClickLabel = "Open food diary", verticalArrangement = Arrangement.spacedBy(14.dp)) {
    SectionLabel("Food today")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
      val kcal = eaten.kcal.roundToInt()
      if (targets == null) {
        CalorieRing(progress = 0f, number = kcal, caption = "kcal eaten", accent = colors.mint)
      } else {
        val left = targets.calories - kcal
        CalorieRing(
          progress = if (targets.calories > 0) kcal / targets.calories.toFloat() else 0f,
          number = abs(left),
          caption = if (left >= 0) "kcal left" else "kcal over",
          accent = if (left >= 0) colors.mint else colors.berry,
          description = if (left >= 0) "$kcal of ${targets.calories} kilocalories eaten, $left left" else "$kcal of ${targets.calories} kilocalories eaten, ${-left} over",
        )
      }
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (targets == null) {
          Text("Protein ${eaten.proteinG.roundToInt()} g so far", style = MaterialTheme.typography.bodyMedium)
        } else {
          MacroRow("Protein", eaten.proteinG, targets.proteinG, colors.protein, 0)
          MacroRow("Carbs", eaten.carbsG, targets.carbsG, colors.carbs, 1)
          MacroRow("Fat", eaten.fatG, targets.fatG, colors.fat, 2)
        }
      }
    }
    targets?.let { Text(explainTargets(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    ChunkyButton("Add food", onAdd, Modifier.fillMaxWidth(), accent = colors.mint)
  }
}

/** The day's calories as a ring, with the number that matters in the middle. */
@Composable
internal fun CalorieRing(progress: Float, number: Int, caption: String, accent: Accent, description: String? = null, modifier: Modifier = Modifier) {
  val shown by animatedCount(number)
  ProgressRing(
    progress = progress,
    modifier = modifier.size(116.dp).then(if (description != null) Modifier.clearAndSetSemantics { contentDescription = description } else Modifier),
    color = accent.fill,
    stroke = 13.dp,
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Icon(AppIcons.Flame, contentDescription = null, tint = accent.fill, modifier = Modifier.size(18.dp))
      Text(String.format(Locale.US, "%,d", shown), style = MaterialTheme.typography.titleLarge)
      Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
  }
}

/** One macronutrient: a label, grams against the target, and a bar that fills. */
@Composable
internal fun MacroRow(label: String, eaten: Double, target: Int, color: Color, index: Int) {
  val grams = eaten.roundToInt()
  Column(Modifier.clearAndSetSemantics { contentDescription = "$label, $grams of $target grams" }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Row {
      Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
      Text("$grams / $target g", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    ChunkyBar(if (target > 0) (eaten / target).toFloat() else 0f, color = color, height = 10.dp, delayMillis = 250 + index * 120)
  }
}

@Composable
private fun WeightCard(state: TodayUiState, onOpen: () -> Unit, onLog: () -> Unit, modifier: Modifier = Modifier) {
  val sky = Brand.colors.sky
  ChunkyCard(modifier.fillMaxWidth(), onClick = onOpen, onClickLabel = "Open progress") {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
      IconBadge(AppIcons.Scale, sky)
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SectionLabel("Weight")
        val weight = state.weight
        if (weight == null) {
          Text("No weigh-in yet", style = MaterialTheme.typography.titleMedium)
        } else {
          Text("${formatKg(weight.kg)} kg", style = MaterialTheme.typography.headlineSmall)
          Text(weightDetail(weight, state), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      ChunkyButton("Log", onLog, accent = sky, style = ChunkyStyle.SOFT, compact = true)
    }
  }
}

/** Steps and sleep at a glance; the Progress tab has the rest. */
@Composable
private fun ActivityCard(activity: ActivitySummary, onOpen: () -> Unit, modifier: Modifier = Modifier) {
  val steps = activity.stepsToday
  val sleep = activity.sleepLastNightMinutes
  if (steps == null && sleep == null) return
  val colors = Brand.colors
  ChunkyCard(modifier.fillMaxWidth(), onClick = onOpen, onClickLabel = "Open progress", verticalArrangement = Arrangement.spacedBy(12.dp)) {
    SectionLabel("Activity today")
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      if (steps != null) {
        val shown by animatedCount(steps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        StatTile(AppIcons.Steps, colors.mint, formatCount(shown.toLong()), "steps", Modifier.weight(1f))
      }
      if (sleep != null) StatTile(AppIcons.Moon, colors.grape, formatMinutes(sleep), "sleep last night", Modifier.weight(1f))
    }
    activity.stepsDaily?.let {
      Text("${formatCount(it.toLong())} steps a day lately", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

/** An icon, a big number and what it counts. */
@Composable
internal fun StatTile(icon: ImageVector, accent: Accent, value: String, label: String, modifier: Modifier = Modifier) {
  Row(modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    IconBadge(icon, accent, size = 40.dp)
    Column {
      Text(value, style = MaterialTheme.typography.titleMedium)
      Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun CoachCard(onOpenCoach: () -> Unit, modifier: Modifier = Modifier) {
  val grape = Brand.colors.grape
  AccentCard(grape, modifier.fillMaxWidth(), soft = true, onClick = onOpenCoach, onClickLabel = "Open coach") {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      Mascot(MascotMood.IDLE, Modifier.size(64.dp))
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Ask your coach", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text("Questions about training or food, or just tell it what you weighed today.", style = MaterialTheme.typography.bodyMedium)
      }
    }
  }
}

@Composable
private fun WeightDialog(initial: String, error: String?, onSave: (String) -> Unit, onDismiss: () -> Unit) {
  // Starts with the last weight selected: typing replaces it, and small changes are quick edits.
  var field by remember { mutableStateOf(TextFieldValue(initial, selection = TextRange(0, initial.length))) }
  val focus = remember { FocusRequester() }
  LaunchedEffect(Unit) { focus.requestFocus() }

  ChunkyDialog(title = "Today's weight", confirmLabel = "Save", onConfirm = { onSave(field.text) }, onDismiss = onDismiss, accent = Brand.colors.sky) {
    OutlinedTextField(
      value = field,
      onValueChange = { field = it.copy(text = it.text.take(6)) },
      suffix = { Text("kg") },
      singleLine = true,
      isError = error != null,
      supportingText = error?.let { { Text(it) } },
      textStyle = MaterialTheme.typography.headlineSmall,
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
      keyboardActions = KeyboardActions(onDone = { onSave(field.text) }),
      modifier = Modifier.fillMaxWidth().focusRequester(focus).shake(error),
    )
  }
}

private val HEADER_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)
private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
