package com.bodyfitness.app.feature.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.feature.coach.CoachScreen
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.feature.food.FoodScreen
import com.bodyfitness.app.feature.progress.ProgressScreen
import com.bodyfitness.app.feature.today.TodayScreen
import com.bodyfitness.app.feature.train.TrainScreen
import com.bodyfitness.app.theme.Brand
import java.time.LocalDate

enum class MainTab(val label: String, val icon: ImageVector) {
  TODAY("Today", AppIcons.Home),
  TRAIN("Train", AppIcons.Dumbbell),
  FOOD("Food", AppIcons.Food),
  PROGRESS("Progress", AppIcons.Chart),
  COACH("Coach", AppIcons.Kettlebell),
}

/** The app's home: the top-level sections, switched with the bar at the bottom. */
@Composable
fun MainScreen(
  requestedSection: String?,
  onSectionShown: () -> Unit,
  onOpenSettings: () -> Unit,
  onOpenModels: () -> Unit,
  onOpenWorkout: (Long) -> Unit,
  onOpenHistory: () -> Unit,
  onAddFood: (LocalDate, MealType?) -> Unit,
  onOpenMetric: (MetricType) -> Unit,
  onOpenHealth: () -> Unit,
  onOpenProfile: () -> Unit,
) {
  var tab by rememberSaveable { mutableStateOf(MainTab.TODAY) }
  // Where a reminder or the widget asked to land.
  LaunchedEffect(requestedSection) {
    if (requestedSection != null) {
      MainTab.entries.firstOrNull { it.name == requestedSection }?.let { tab = it }
      onSectionShown()
    }
  }
  // Keeps each section's scroll position and typed text while another one is showing.
  val stateHolder = rememberSaveableStateHolder()

  // Back returns to the first section before it leaves the app.
  BackHandler(enabled = tab != MainTab.TODAY) { tab = MainTab.TODAY }

  Scaffold(
    // Each section draws its own top bar and handles the system bars itself.
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    bottomBar = { TabBar(tab, onSelect = { tab = it }) },
  ) { padding ->
    // Consuming the bar's height stops sections from adding the navigation-bar and keyboard
    // insets on top of it: the message box then sits directly above the keyboard.
    Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
      AnimatedContent(
        targetState = tab,
        transitionSpec = {
          (fadeIn(tween(220, delayMillis = 60)) + scaleIn(tween(260, delayMillis = 60), initialScale = 0.97f)) togetherWith fadeOut(tween(120))
        },
        label = "section",
      ) { shown ->
        stateHolder.SaveableStateProvider(shown) {
          when (shown) {
            MainTab.TODAY ->
              TodayScreen(
                onOpenSettings = onOpenSettings,
                onOpenCoach = { tab = MainTab.COACH },
                onOpenTrain = { tab = MainTab.TRAIN },
                onOpenWorkout = onOpenWorkout,
                onOpenFood = { tab = MainTab.FOOD },
                onAddFood = { onAddFood(LocalDate.now(), null) },
                onOpenProgress = { tab = MainTab.PROGRESS },
              )
            MainTab.TRAIN -> TrainScreen(onOpenWorkout = onOpenWorkout, onOpenHistory = onOpenHistory)
            MainTab.FOOD -> FoodScreen(onAddFood = onAddFood)
            MainTab.PROGRESS -> ProgressScreen(onOpenMetric = onOpenMetric, onOpenHealth = onOpenHealth, onOpenProfile = onOpenProfile)
            MainTab.COACH -> CoachScreen(onOpenModels = onOpenModels)
          }
        }
      }
    }
  }
}

/** The section switcher: icons that bounce when picked, on a tinted rounded tile. */
@Composable
private fun TabBar(selected: MainTab, onSelect: (MainTab) -> Unit) {
  val haptics = LocalHapticFeedback.current
  Column(Modifier.background(MaterialTheme.colorScheme.background)) {
    HorizontalDivider(thickness = 2.dp, color = Brand.colors.cardBorder)
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp).selectableGroup()) {
      for (item in MainTab.entries) {
        TabItem(
          tab = item,
          selected = item == selected,
          onClick = {
            if (item != selected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onSelect(item)
          },
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}

@Composable
private fun TabItem(tab: MainTab, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
  val accent = Brand.colors.ember
  val muted = MaterialTheme.colorScheme.onSurfaceVariant
  val tile by animateColorAsState(if (selected) accent.soft else Color.Transparent, label = "tile")
  val edge by animateColorAsState(if (selected) accent.fill.copy(alpha = 0.55f) else Color.Transparent, label = "edge")
  val tint by animateColorAsState(if (selected) accent.fill else muted, label = "tint")
  val bounce = remember { Animatable(1f) }
  var first by remember { mutableStateOf(true) }
  LaunchedEffect(selected) {
    // No bounce for the tab that is simply showing when the app opens.
    if (selected && !first) {
      bounce.animateTo(1.25f, spring(stiffness = 1400f))
      bounce.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f))
    }
    first = false
  }
  val shape = RoundedCornerShape(14.dp)
  Column(
    modifier
      .selectable(selected = selected, onClick = onClick, role = Role.Tab, interactionSource = remember { MutableInteractionSource() }, indication = null)
      .padding(vertical = 2.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Box(Modifier.size(width = 56.dp, height = 36.dp).background(tile, shape).border(2.dp, edge, shape), contentAlignment = Alignment.Center) {
      Icon(
        tab.icon,
        contentDescription = null,
        tint = tint,
        modifier =
          Modifier.size(24.dp).graphicsLayer {
            scaleX = bounce.value
            scaleY = bounce.value
          },
      )
    }
    Text(tab.label, style = MaterialTheme.typography.labelSmall, color = if (selected) accent.text else muted, maxLines = 1)
  }
}
