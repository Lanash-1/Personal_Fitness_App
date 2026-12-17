package com.bodyfitness.app.feature.food

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.domain.MealEntry
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Targets
import com.bodyfitness.app.domain.describeAmount
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.feature.common.formatKcal
import com.bodyfitness.app.feature.common.title
import com.bodyfitness.app.feature.today.CalorieRing
import com.bodyfitness.app.feature.today.MacroRow
import com.bodyfitness.app.theme.Accent
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.BottomSpace
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.ChunkyIconButton
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.IconBadge
import com.bodyfitness.app.ui.MascotSays
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.Pill
import com.bodyfitness.app.ui.enter
import com.bodyfitness.app.ui.popIn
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
    Column(Modifier.fillMaxSize().padding(padding)) {
      DayPicker(state.date, state.today, onShift = viewModel::shiftDay, onToday = viewModel::showToday)
      if (state.loading) return@Column
      // Moving a day slides the diary the way the arrow points.
      AnimatedContent(
        targetState = state.date,
        transitionSpec = {
          val forward = targetState.isAfter(initialState)
          (slideInHorizontally(tween(260)) { if (forward) it / 3 else -it / 3 } + fadeIn(tween(260))) togetherWith
            (slideOutHorizontally(tween(200)) { if (forward) -it / 3 else it / 3 } + fadeOut(tween(160)))
        },
        modifier = Modifier.weight(1f),
        label = "day",
      ) { date ->
        Column(
          Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          IntakeCard(state.intake.total, state.targets, Modifier.enter(0))
          if (state.intake.total.kcal == 0.0 && date == state.today) {
            MascotSays("Log what you eat and I will keep count against your target.", Modifier.enter(1), mood = MascotMood.HAPPY)
          }
          MealType.entries.forEachIndexed { index, meal ->
            MealCard(meal, state.intake.of(meal), onAdd = { onAddFood(state.date, meal) }, onEdit = viewModel::edit, modifier = Modifier.enter(index + 2))
          }
          BottomSpace()
        }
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
  val ember = Brand.colors.ember
  Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    ChunkyIconButton(onClick = { onShift(-1) }, contentDescription = "Previous day", accent = ember, style = ChunkyStyle.OUTLINE, size = 44.dp) {
      Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null)
    }
    Column(Modifier.weight(1f).clickable(enabled = date != today, onClickLabel = "Go to today", onClick = onToday), horizontalAlignment = Alignment.CenterHorizontally) {
      AnimatedContent(targetState = dayName(date, today), transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) }, label = "dayName") {
        Text(it, style = MaterialTheme.typography.titleLarge)
      }
      if (date != today) Text("Tap for today", style = MaterialTheme.typography.labelSmall, color = ember.text)
    }
    ChunkyIconButton(onClick = { onShift(1) }, contentDescription = "Next day", accent = ember, style = ChunkyStyle.OUTLINE, enabled = date.isBefore(today), size = 44.dp) {
      Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
  }
}

private fun dayName(date: LocalDate, today: LocalDate): String =
  when (ChronoUnit.DAYS.between(date, today)) {
    0L -> "Today"
    1L -> "Yesterday"
    else -> date.format(DAY)
  }

@Composable
private fun IntakeCard(eaten: Nutrients, targets: Targets?, modifier: Modifier = Modifier) {
  val colors = Brand.colors
  ChunkyCard(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    if (targets == null) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconBadge(AppIcons.Flame, colors.ember)
        Column {
          Text("${formatKcal(eaten.kcal)} kcal eaten", style = MaterialTheme.typography.titleLarge)
          Text("Log your weight on the Today screen to get a daily target.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      return@ChunkyCard
    }
    val left = targets.calories - eaten.kcal.roundToInt()
    val over = left < 0
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
      CalorieRing(
        progress = (eaten.kcal / targets.calories).toFloat(),
        number = if (over) -left else left,
        caption = if (over) "kcal over" else "kcal left",
        accent = if (over) colors.berry else colors.ember,
        description = if (over) "${-left} kcal over the target of ${targets.calories}" else "$left kcal left of ${targets.calories}",
      )
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MacroRow("Protein", eaten.proteinG, targets.proteinG, colors.protein, 0)
        MacroRow("Carbs", eaten.carbsG, targets.carbsG, colors.carbs, 1)
        MacroRow("Fat", eaten.fatG, targets.fatG, colors.fat, 2)
      }
    }
    Text(
      "${formatKcal(eaten.kcal)} of ${formatKcal(targets.calories.toDouble())} kcal eaten",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun mealLook(meal: MealType): Pair<ImageVector, Accent> =
  when (meal) {
    MealType.BREAKFAST -> AppIcons.Sun to Brand.colors.sun
    MealType.LUNCH -> AppIcons.Food to Brand.colors.mint
    MealType.SNACK -> AppIcons.Apple to Brand.colors.berry
    MealType.DINNER -> AppIcons.Moon to Brand.colors.grape
  }

@Composable
private fun MealCard(meal: MealType, entries: List<MealEntry>, onAdd: () -> Unit, onEdit: (MealEntry) -> Unit, modifier: Modifier = Modifier) {
  val (icon, accent) = mealLook(meal)
  ChunkyCard(modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      IconBadge(icon, accent, size = 44.dp)
      Column(Modifier.weight(1f)) {
        Text(meal.title, style = MaterialTheme.typography.titleMedium)
        Text(
          if (entries.isEmpty()) "Nothing logged" else "${entries.size} item${if (entries.size == 1) "" else "s"}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (entries.isNotEmpty()) Pill("${formatKcal(entries.sumOf { it.nutrients.kcal })} kcal", accent, Modifier.popIn())
      ChunkyIconButton(onClick = onAdd, contentDescription = "Add to ${meal.title}", accent = Brand.colors.mint, style = ChunkyStyle.FILLED, size = 40.dp) {
        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(22.dp))
      }
    }
    entries.forEachIndexed { index, entry ->
      HorizontalDivider(Modifier.padding(top = if (index == 0) 8.dp else 0.dp), color = Brand.colors.cardBorder, thickness = 2.dp)
      Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Change", onClick = { onEdit(entry) }).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(Modifier.weight(1f)) {
          Text(entry.name, style = MaterialTheme.typography.bodyLarge)
          Text(describeAmount(entry.quantity, entry.portion), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("${formatKcal(entry.nutrients.kcal)} kcal", style = MaterialTheme.typography.titleSmall)
      }
    }
  }
}

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
