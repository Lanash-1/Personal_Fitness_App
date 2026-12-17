package com.bodyfitness.app.feature.train

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.ProfileRepository
import com.bodyfitness.app.data.TrainingRepository
import com.bodyfitness.app.domain.Place
import com.bodyfitness.app.domain.Plan
import com.bodyfitness.app.domain.PlanDay
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.TrainingPlace
import com.bodyfitness.app.domain.WorkoutSession
import com.bodyfitness.app.domain.places
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TrainUiState(
  val loading: Boolean = true,
  val plan: Plan? = null,
  /** The workout whose turn it is. */
  val next: PlanDay? = null,
  /** Where the user trains; the choice is only offered when there is more than one. */
  val places: List<Place> = emptyList(),
  val place: Place = Place.GYM,
  val inProgress: WorkoutSession? = null,
  val recent: List<WorkoutSession> = emptyList(),
  /** What a new plan would be built from, in words. */
  val planBasis: String = "",
  val working: Boolean = false,
)

@HiltViewModel
class TrainViewModel @Inject constructor(private val training: TrainingRepository, private val profiles: ProfileRepository) : ViewModel() {

  private val chosenPlace = MutableStateFlow<Place?>(null)
  private val working = MutableStateFlow(false)

  private data class Training(val plan: Plan?, val next: PlanDay?, val inProgress: WorkoutSession?, val recent: List<WorkoutSession>)

  val uiState: StateFlow<TrainUiState> =
    combine(
        combine(training.plan, training.nextDay, training.inProgress, training.finished(RECENT_WORKOUTS), ::Training),
        profiles.profile,
        chosenPlace,
        working,
      ) { data, profile, chosen, working ->
        val places = profile?.places.orEmpty()
        TrainUiState(
          loading = false,
          plan = data.plan,
          next = data.next,
          places = places,
          // Wherever they trained last is the best guess for today.
          place = chosen?.takeIf { it in places } ?: data.recent.firstOrNull()?.place?.takeIf { it in places } ?: places.firstOrNull() ?: Place.GYM,
          inProgress = data.inProgress,
          recent = data.recent,
          planBasis = profile?.let(::basis).orEmpty(),
          working = working,
        )
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TrainUiState())

  init {
    viewModelScope.launch { training.tidyStale() }
  }

  fun choosePlace(place: Place) {
    chosenPlace.value = place
  }

  /** Builds a plan from the profile; it replaces the current one. */
  fun createPlan() {
    if (working.value) return
    viewModelScope.launch {
      working.value = true
      try {
        profiles.current()?.let { training.createPlan(it) }
      } finally {
        working.value = false
      }
    }
  }

  fun start(day: PlanDay, onStarted: (Long) -> Unit) {
    val place = uiState.value.place
    viewModelScope.launch { onStarted(training.start(day, place)) }
  }

  fun startEmpty(onStarted: (Long) -> Unit) {
    val place = uiState.value.place
    viewModelScope.launch { onStarted(training.startEmpty(place)) }
  }

  private fun basis(profile: Profile): String {
    val where =
      when (profile.place) {
        TrainingPlace.GYM -> "at the gym"
        TrainingPlace.HOME -> "at home"
        TrainingPlace.BOTH -> "at the gym and at home"
      }
    val days = if (profile.trainingDays == 1) "1 day a week" else "${profile.trainingDays} days a week"
    return "$days, about ${profile.sessionMinutes} minutes, $where"
  }

  private companion object {
    const val RECENT_WORKOUTS = 3
  }
}
