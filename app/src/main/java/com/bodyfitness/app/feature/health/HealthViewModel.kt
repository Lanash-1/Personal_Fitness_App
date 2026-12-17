package com.bodyfitness.app.feature.health

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.HealthRepository
import com.bodyfitness.app.data.HealthStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class HealthViewModel @Inject constructor(private val health: HealthRepository) : ViewModel() {
  val status: StateFlow<HealthStatus> = health.status
  val syncedAt: StateFlow<Instant?> = health.syncedAt

  /** What to ask Health Connect for. */
  val permissions: Set<String>
    get() = health.permissions

  private val _busy = MutableStateFlow(false)
  /** True while Health Connect is being read or disconnected. */
  val busy: StateFlow<Boolean> = _busy.asStateFlow()

  private val _declined = MutableStateFlow(false)
  /**
   * True after a request came back with nothing granted. Android stops showing the request
   * after it has been declined twice, so from then on the user is pointed to Health Connect.
   */
  val declined: StateFlow<Boolean> = _declined.asStateFlow()

  /** Looks again, and reads if allowed: the user may have changed things in Health Connect meanwhile. */
  fun refresh() {
    viewModelScope.launch { health.sync() }
  }

  fun onPermissionResult(granted: Set<String>) {
    _declined.value = granted.isEmpty()
    syncNow()
  }

  fun syncNow() {
    if (_busy.value) return
    _busy.value = true
    viewModelScope.launch {
      try {
        health.sync(force = true)
      } finally {
        _busy.value = false
      }
    }
  }

  fun disconnect() {
    if (_busy.value) return
    _busy.value = true
    viewModelScope.launch {
      try {
        health.disconnect()
      } finally {
        _busy.value = false
      }
    }
  }
}
