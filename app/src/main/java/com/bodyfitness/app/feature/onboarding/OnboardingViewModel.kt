package com.bodyfitness.app.feature.onboarding

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.BodyRepository
import com.bodyfitness.app.data.ProfileRepository
import com.bodyfitness.app.domain.NutritionCalculator
import com.bodyfitness.app.domain.Targets
import com.bodyfitness.app.feature.profile.ProfileDraft
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

enum class OnboardingStep(val title: String) {
  WELCOME(""),
  ABOUT("About you"),
  GOAL("Your goal"),
  TRAINING("Your training"),
  FOOD("Your food"),
  PLAN("Your starting plan"),
}

data class OnboardingUiState(
  val step: OnboardingStep = OnboardingStep.WELCOME,
  val draft: ProfileDraft = ProfileDraft(),
  /** The targets the answers lead to; present once every answer is valid. */
  val targets: Targets? = null,
  val saving: Boolean = false,
) {
  val canContinue: Boolean
    get() =
      !saving &&
        when (step) {
          OnboardingStep.WELCOME -> true
          OnboardingStep.ABOUT -> draft.aboutComplete(needWeight = true)
          OnboardingStep.GOAL -> draft.goalComplete
          OnboardingStep.TRAINING -> draft.trainingComplete
          OnboardingStep.FOOD -> draft.foodComplete
          OnboardingStep.PLAN -> targets != null
        }
}

@HiltViewModel
class OnboardingViewModel
@Inject
constructor(
  private val profiles: ProfileRepository,
  private val body: BodyRepository,
  private val clock: Clock,
  private val saved: SavedStateHandle,
) : ViewModel() {

  // Restored after the system kills the app in the background, so answers are not lost.
  private val _uiState =
    MutableStateFlow(
      OnboardingUiState(
        step = saved.get<String>(KEY_STEP)?.let { name -> OnboardingStep.entries.firstOrNull { it.name == name } } ?: OnboardingStep.WELCOME,
        draft = saved.get<String>(KEY_DRAFT)?.let { runCatching { Json.decodeFromString<ProfileDraft>(it) }.getOrNull() } ?: ProfileDraft(),
      )
        .withTargets()
    )
  val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

  fun edit(draft: ProfileDraft) = change { it.copy(draft = draft) }

  fun next() {
    val state = _uiState.value
    if (!state.canContinue) return
    if (state.step == OnboardingStep.PLAN) finish() else change { it.copy(step = OnboardingStep.entries[it.step.ordinal + 1]) }
  }

  fun back() = change { if (it.step.ordinal == 0) it else it.copy(step = OnboardingStep.entries[it.step.ordinal - 1]) }

  private fun finish() {
    val draft = _uiState.value.draft
    val today = LocalDate.now(clock)
    val profile = draft.toProfile(today) ?: return
    val weight = draft.weightValue ?: return
    _uiState.update { it.copy(saving = true) }
    viewModelScope.launch {
      // Weight first: once the profile exists the app leaves onboarding, and it needs a weight.
      body.logWeight(weight, today)
      profiles.save(profile)
    }
  }

  private fun change(transform: (OnboardingUiState) -> OnboardingUiState) {
    _uiState.update { transform(it).withTargets() }
    saved[KEY_STEP] = _uiState.value.step.name
    saved[KEY_DRAFT] = Json.encodeToString(ProfileDraft.serializer(), _uiState.value.draft)
  }

  private fun OnboardingUiState.withTargets(): OnboardingUiState {
    val today = LocalDate.now(clock)
    val profile = draft.toProfile(today)
    val weight = draft.weightValue
    return copy(targets = if (profile != null && weight != null) NutritionCalculator.targets(profile, weight, today) else null)
  }

  private companion object {
    const val KEY_STEP = "step"
    const val KEY_DRAFT = "draft"
  }
}
