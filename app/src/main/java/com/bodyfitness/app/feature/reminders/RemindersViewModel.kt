package com.bodyfitness.app.feature.reminders

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.ReminderRepository
import com.bodyfitness.app.domain.Reminder
import com.bodyfitness.app.domain.ReminderKind
import com.bodyfitness.app.notifications.ReminderNotifier
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.DayOfWeek
import java.time.LocalTime
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@HiltViewModel
class RemindersViewModel @Inject constructor(private val repository: ReminderRepository, private val notifier: ReminderNotifier) : ViewModel() {

  /** Every reminder, in a fixed order; null while they are read from storage. */
  val reminders: StateFlow<List<Reminder>?> = repository.reminders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

  private val _note = MutableStateFlow<String?>(null)
  /** Something to tell the user once, such as why a test did not show. */
  val note: StateFlow<String?> = _note.asStateFlow()

  // Changes are read-then-written, so two quick taps must not overtake each other.
  private val changes = Mutex()

  fun notificationsAllowed(): Boolean = notifier.allowed()

  fun noteShown() {
    _note.value = null
  }

  fun setEnabled(kind: ReminderKind, enabled: Boolean) = change(kind) { it.copy(enabled = enabled) }

  fun setTime(kind: ReminderKind, time: LocalTime) = change(kind) { it.copy(time = time) }

  /** Adds or removes [day]. The last day stays: a reminder for no day would never come. */
  fun toggleDay(kind: ReminderKind, day: DayOfWeek) =
    change(kind) { reminder ->
      val days = if (day in reminder.days) reminder.days - day else reminder.days + day
      if (days.isEmpty()) reminder else reminder.copy(days = days)
    }

  /** Shows the reminder now, so the user sees what will come and that it can. */
  fun sample(kind: ReminderKind) {
    viewModelScope.launch {
      val shown = notifier.show(kind, sample = true)
      _note.value =
        when {
          shown != null -> "Sent. Pull down from the top of the screen to see it."
          !notifier.allowed() -> "Notifications are off for BodyFitness, so it could not show."
          else -> "There is nothing to show yet."
        }
    }
  }

  private fun change(kind: ReminderKind, edit: (Reminder) -> Reminder) {
    viewModelScope.launch {
      changes.withLock {
        val before = repository.get(kind)
        val after = edit(before)
        if (after != before) repository.save(after)
      }
    }
  }
}
