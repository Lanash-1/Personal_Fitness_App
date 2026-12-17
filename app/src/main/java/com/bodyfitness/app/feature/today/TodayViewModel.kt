package com.bodyfitness.app.feature.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.BodyRepository
import com.bodyfitness.app.data.HealthRepository
import com.bodyfitness.app.data.HealthStatus
import com.bodyfitness.app.domain.ActivityEngine
import com.bodyfitness.app.domain.ActivitySummary
import com.bodyfitness.app.data.InvalidEntryException
import com.bodyfitness.app.data.NutritionRepository
import com.bodyfitness.app.data.TrainingRepository
import com.bodyfitness.app.data.UserStateRepository
import com.bodyfitness.app.data.WeightEntry
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Targets
import com.bodyfitness.app.domain.WorkoutSession
import com.bodyfitness.app.feature.profile.ProfileDraft
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TodayUiState(
  val loading: Boolean = true,
  val today: LocalDate,
  val name: String = "",
  val targets: Targets? = null,
  val weight: WeightEntry? = null,
  val startWeight: WeightEntry? = null,
  val changeKg: Double? = null,
  val training: TodayTraining = TodayTraining.NoPlan,
  val eaten: Nutrients = Nutrients.ZERO,
  /** What the phone recorded lately; null unless Health Connect is connected and has something. */
  val activity: ActivitySummary? = null,
)

/** Where today stands for training, for the card on the Today screen. */
sealed interface TodayTraining {
  data object NoPlan : TodayTraining

  data class InProgress(val session: WorkoutSession) : TodayTraining

  /** A workout was finished today; [next] is what follows it. */
  data class Done(val session: WorkoutSession, val next: String?) : TodayTraining

  data class Next(val name: String, val exercises: Int) : TodayTraining
}

@HiltViewModel
class TodayViewModel
@Inject
constructor(
  userState: UserStateRepository,
  training: TrainingRepository,
  nutrition: NutritionRepository,
  health: HealthRepository,
  private val body: BodyRepository,
  private val clock: Clock,
) : ViewModel() {

  private val todayTraining =
    combine(training.plan, training.nextDay, training.inProgress, training.finished(1)) { plan, next, inProgress, finished ->
      val last = finished.firstOrNull()
      when {
        inProgress != null -> TodayTraining.InProgress(inProgress)
        last != null && last.date == LocalDate.now(clock) -> TodayTraining.Done(last, next?.name)
        plan == null || next == null -> TodayTraining.NoPlan
        else -> TodayTraining.Next(next.name, next.slots.size)
      }
    }

  val uiState: StateFlow<TodayUiState> =
    combine(userState.snapshot, todayTraining, nutrition.day(LocalDate.now(clock)), health.status, health.recent(ActivityEngine.WEEK)) {
        snapshot,
        training,
        intake,
        status,
        days ->
        TodayUiState(
          loading = false,
          today = LocalDate.now(clock),
          name = snapshot?.profile?.name.orEmpty(),
          targets = snapshot?.targets,
          weight = snapshot?.weight,
          startWeight = snapshot?.startWeight,
          changeKg = snapshot?.changeKg,
          training = training,
          eaten = intake.total,
          activity = if (status == HealthStatus.CONNECTED && days.isNotEmpty()) ActivityEngine.summarise(days, LocalDate.now(clock)) else null,
        )
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayUiState(today = LocalDate.now(clock)))

  private val _weightError = MutableStateFlow<String?>(null)
  /** Why the last weigh-in was not saved, for the entry dialog. */
  val weightError: StateFlow<String?> = _weightError.asStateFlow()

  fun clearWeightError() {
    _weightError.value = null
  }

  /** Saves today's weight. [onSaved] runs only if it was accepted. */
  fun logWeight(text: String, onSaved: () -> Unit) {
    val kg = ProfileDraft.parseNumber(text)
    if (kg == null) {
      _weightError.value = "Enter your weight in kilograms, for example 72.5."
      return
    }
    viewModelScope.launch {
      try {
        body.logWeight(kg)
        _weightError.value = null
        onSaved()
      } catch (invalid: InvalidEntryException) {
        _weightError.value = invalid.message
      }
    }
  }
}
