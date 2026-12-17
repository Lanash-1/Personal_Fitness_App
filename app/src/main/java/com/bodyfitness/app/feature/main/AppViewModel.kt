package com.bodyfitness.app.feature.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.core.LaunchRequests
import com.bodyfitness.app.data.HealthRepository
import com.bodyfitness.app.data.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class AppViewModel @Inject constructor(profiles: ProfileRepository, private val health: HealthRepository, private val launches: LaunchRequests) : ViewModel() {

  /** The section a reminder or the widget asked to open; null when there is nothing to honour. */
  val requestedSection: StateFlow<String?> = launches.section

  fun sectionShown() = launches.sectionShown()

  /** Whether setup has been completed; null while that is still being read from storage. */
  val onboarded: StateFlow<Boolean?> =
    profiles.profile.map { it != null }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

  /** Brings steps, sleep and the like up to date, if the user has connected Health Connect. */
  fun syncHealth() {
    viewModelScope.launch { health.sync() }
  }
}
