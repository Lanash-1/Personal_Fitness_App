package com.bodyfitness.app.feature.notes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.CoachNote
import com.bodyfitness.app.data.CoachRepository
import com.bodyfitness.app.data.NotesFullException
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the coach has been asked to keep in mind, for the user to read, add to and prune. */
@HiltViewModel
class NotesViewModel @Inject constructor(private val coach: CoachRepository) : ViewModel() {

  /** Null while storage is read, so the screen does not flash "nothing yet". */
  val notes: StateFlow<List<CoachNote>?> = coach.notesFlow.stateIn<List<CoachNote>?>(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MS), null)

  private val _problem = MutableStateFlow<String?>(null)
  /** Why the last note could not be added, until the next attempt. */
  val problem: StateFlow<String?> = _problem.asStateFlow()

  /** Keeps [text]; [onKept] runs once it is stored, so a note that did not fit is not lost from the field. */
  fun add(text: String, onKept: () -> Unit = {}) {
    if (text.isBlank()) return
    viewModelScope.launch {
      try {
        coach.addNote(text)
        _problem.value = null
        onKept()
      } catch (full: NotesFullException) {
        _problem.value = "There is room for ${CoachRepository.MAX_NOTES} notes. Remove one to add another."
      }
    }
  }

  fun remove(note: CoachNote) {
    viewModelScope.launch {
      coach.deleteNote(note.id)
      _problem.value = null
    }
  }

  private companion object {
    const val STOP_AFTER_MS = 5_000L
  }
}
