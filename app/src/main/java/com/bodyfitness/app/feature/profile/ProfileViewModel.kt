package com.bodyfitness.app.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProfileUiState(val loading: Boolean = true, val draft: ProfileDraft = ProfileDraft(), val changed: Boolean = false) {
  val canSave: Boolean
    get() = changed && draft.aboutComplete(needWeight = false) && draft.goalComplete && draft.trainingComplete && draft.foodComplete
}

/** Editing the profile after onboarding. Weight is not here: it is logged, not edited. */
@HiltViewModel
class ProfileViewModel @Inject constructor(private val profiles: ProfileRepository, private val clock: Clock) : ViewModel() {

  private val _uiState = MutableStateFlow(ProfileUiState())
  val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch {
      val profile = profiles.current()
      _uiState.value =
        ProfileUiState(loading = false, draft = profile?.let { ProfileDraft.from(it, LocalDate.now(clock)) } ?: ProfileDraft())
    }
  }

  fun edit(draft: ProfileDraft) = _uiState.update { it.copy(draft = draft, changed = true) }

  fun save(onSaved: () -> Unit) {
    val state = _uiState.value
    if (!state.canSave) return
    val profile = state.draft.toProfile(LocalDate.now(clock)) ?: return
    viewModelScope.launch {
      profiles.save(profile)
      onSaved()
    }
  }
}
