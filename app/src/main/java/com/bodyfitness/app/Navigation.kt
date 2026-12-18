package com.bodyfitness.app

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.bodyfitness.app.feature.backup.BackupScreen
import com.bodyfitness.app.feature.bench.BenchScreen
import com.bodyfitness.app.feature.bench.EvalScreen
import com.bodyfitness.app.feature.bench.PhotoCheckScreen
import com.bodyfitness.app.feature.history.HistoryScreen
import com.bodyfitness.app.feature.main.AppViewModel
import com.bodyfitness.app.feature.main.MainScreen
import com.bodyfitness.app.feature.models.HubScreen
import com.bodyfitness.app.feature.models.ModelsScreen
import com.bodyfitness.app.feature.notes.NotesScreen
import com.bodyfitness.app.feature.onboarding.OnboardingScreen
import com.bodyfitness.app.feature.profile.ProfileScreen
import com.bodyfitness.app.feature.reminders.RemindersScreen
import com.bodyfitness.app.feature.settings.SettingsScreen
import com.bodyfitness.app.feature.workout.WorkoutScreen
import kotlinx.serialization.Serializable
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.feature.food.FoodAddScreen
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.feature.health.HealthScreen
import com.bodyfitness.app.feature.progress.MetricScreen
import java.time.LocalDate

@Serializable data object MainKey : NavKey

@Serializable data object SettingsKey : NavKey

@Serializable data object ProfileKey : NavKey

@Serializable data object ModelsKey : NavKey

@Serializable data object HubKey : NavKey

@Serializable data object BenchKey : NavKey

@Serializable data object EvalKey : NavKey

@Serializable data object PhotoCheckKey : NavKey

@Serializable data object HistoryKey : NavKey

/** One workout: the logger while it is in progress, the record once it is finished. */
@Serializable data class WorkoutKey(val sessionId: Long) : NavKey

/** Adding food to one day's diary. [meal] is a [MealType] name, or null to go by the time of day. */
@Serializable data class FoodAddKey(val date: String, val meal: String?) : NavKey

/** Everything recorded for one measurement. [type] is a [MetricType] name. */
@Serializable data class MetricKey(val type: String) : NavKey

@Serializable data object HealthKey : NavKey

@Serializable data object NotesKey : NavKey

@Serializable data object RemindersKey : NavKey

@Serializable data object BackupKey : NavKey

/** First-run setup until a profile exists, the app proper after that. */
@Composable
fun AppRoot(viewModel: AppViewModel = hiltViewModel()) {
  val onboarded by viewModel.onboarded.collectAsStateWithLifecycle()
  when (onboarded) {
    null -> Unit // A blank frame while storage is read, rather than a flash of the wrong screen.
    false -> OnboardingScreen()
    true -> {
      // Steps and sleep are read while the app is on screen, each time it comes back to it.
      // The repository decides whether enough time has passed to be worth reading again.
      LifecycleResumeEffect(Unit) {
        viewModel.syncHealth()
        onPauseOrDispose {}
      }
      val requestedSection by viewModel.requestedSection.collectAsStateWithLifecycle()
      AppNavigation(requestedSection, viewModel::sectionShown)
    }
  }
}

@Composable
private fun AppNavigation(requestedSection: String?, onSectionShown: () -> Unit) {
  val backStack = rememberNavBackStack(MainKey)
  val back: () -> Unit = { backStack.removeLastOrNull() }

  // A tap on a reminder or the widget lands on a section of the home screen, so whatever
  // was open on top of it is closed first.
  LaunchedEffect(requestedSection) {
    if (requestedSection != null) while (backStack.size > 1) backStack.removeLastOrNull()
  }

  NavDisplay(
    backStack = backStack,
    onBack = back,
    // Gives every screen its own saved state and its own ViewModel scope.
    entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
    // A new page slides in from the right over the one it came from; going back slides it away.
    transitionSpec = {
      (slideInHorizontally(tween(PAGE_MILLIS)) { it } + fadeIn(tween(PAGE_MILLIS / 2))) togetherWith
        (slideOutHorizontally(tween(PAGE_MILLIS)) { -it / 4 } + fadeOut(tween(PAGE_MILLIS)))
    },
    popTransitionSpec = {
      (slideInHorizontally(tween(PAGE_MILLIS)) { -it / 4 } + fadeIn(tween(PAGE_MILLIS))) togetherWith
        (slideOutHorizontally(tween(PAGE_MILLIS)) { it } + fadeOut(tween(PAGE_MILLIS)))
    },
    predictivePopTransitionSpec = {
      (slideInHorizontally(tween(PAGE_MILLIS)) { -it / 4 } + fadeIn(tween(PAGE_MILLIS))) togetherWith
        (slideOutHorizontally(tween(PAGE_MILLIS)) { it } + fadeOut(tween(PAGE_MILLIS)))
    },
    entryProvider =
      entryProvider {
        entry<MainKey> {
          MainScreen(
            requestedSection = requestedSection,
            onSectionShown = onSectionShown,
            onOpenSettings = { backStack.add(SettingsKey) },
            onOpenModels = { backStack.add(ModelsKey) },
            onOpenWorkout = { backStack.add(WorkoutKey(it)) },
            onOpenHistory = { backStack.add(HistoryKey) },
            onAddFood = { date, meal -> backStack.add(FoodAddKey(date.toString(), meal?.name)) },
            onOpenMetric = { backStack.add(MetricKey(it.name)) },
            onOpenHealth = { backStack.add(HealthKey) },
            onOpenProfile = { backStack.add(ProfileKey) },
          )
        }
        entry<MetricKey> { key ->
          // A name this version does not know (a restored back stack from a newer one) falls back to weight.
          MetricScreen(type = MetricType.entries.firstOrNull { it.name == key.type } ?: MetricType.WEIGHT_KG, onBack = back)
        }
        entry<HealthKey> { HealthScreen(onBack = back) }
        entry<FoodAddKey> { key ->
          FoodAddScreen(date = LocalDate.parse(key.date), meal = key.meal?.let { name -> MealType.entries.firstOrNull { it.name == name } }, onBack = back)
        }
        entry<HistoryKey> { HistoryScreen(onBack = back, onOpenWorkout = { backStack.add(WorkoutKey(it)) }) }
        entry<WorkoutKey> { key -> WorkoutScreen(sessionId = key.sessionId, onBack = back) }
        entry<SettingsKey> {
          SettingsScreen(
            onBack = back,
            onOpenProfile = { backStack.add(ProfileKey) },
            onOpenModels = { backStack.add(ModelsKey) },
            onOpenHealth = { backStack.add(HealthKey) },
            onOpenNotes = { backStack.add(NotesKey) },
            onOpenReminders = { backStack.add(RemindersKey) },
            onOpenBackup = { backStack.add(BackupKey) },
          )
        }
        entry<NotesKey> { NotesScreen(onBack = back) }
        entry<RemindersKey> { RemindersScreen(onBack = back) }
        entry<BackupKey> { BackupScreen(onBack = back) }
        entry<ProfileKey> { ProfileScreen(onBack = back) }
        entry<ModelsKey> {
          ModelsScreen(
            onBack = back,
            onOpenHub = { backStack.add(HubKey) },
            onOpenBench = { backStack.add(BenchKey) },
            onOpenEval = { backStack.add(EvalKey) },
            onOpenPhotoCheck = { backStack.add(PhotoCheckKey) },
          )
        }
        entry<HubKey> { HubScreen(onBack = back) }
        entry<BenchKey> { BenchScreen(onBack = back) }
        entry<EvalKey> { EvalScreen(onBack = back) }
        entry<PhotoCheckKey> { PhotoCheckScreen(onBack = back) }
      },
  )
}

private const val PAGE_MILLIS = 320
