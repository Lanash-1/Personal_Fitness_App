package com.bodyfitness.app.feature.main

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.bodyfitness.app.feature.coach.CoachScreen
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.feature.today.TodayScreen
import com.bodyfitness.app.feature.train.TrainScreen
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.feature.food.FoodScreen
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.feature.progress.ProgressScreen
import java.time.LocalDate

enum class MainTab(val label: String, val icon: ImageVector) {
  TODAY("Today", Icons.Filled.Home),
  TRAIN("Train", AppIcons.Dumbbell),
  FOOD("Food", AppIcons.Food),
  PROGRESS("Progress", AppIcons.Chart),
  COACH("Coach", Icons.Filled.Face),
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
    bottomBar = {
      NavigationBar {
        for (item in MainTab.entries) {
          NavigationBarItem(
            selected = tab == item,
            onClick = { tab = item },
            icon = { Icon(item.icon, contentDescription = null) },
            label = { Text(item.label) },
          )
        }
      }
    },
  ) { padding ->
    // Consuming the bar's height stops sections from adding the navigation-bar and keyboard
    // insets on top of it: the message box then sits directly above the keyboard.
    Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
      stateHolder.SaveableStateProvider(tab) {
        when (tab) {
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
