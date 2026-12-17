package com.bodyfitness.app.feature.workout

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.ExerciseRepository
import com.bodyfitness.app.data.InvalidEntryException
import com.bodyfitness.app.data.ProfileRepository
import com.bodyfitness.app.data.TrainingRepository
import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.domain.ExerciseKind
import com.bodyfitness.app.domain.Gear
import com.bodyfitness.app.domain.MovementPattern
import com.bodyfitness.app.domain.ProgressionEngine
import com.bodyfitness.app.domain.Suggestion
import com.bodyfitness.app.domain.WorkoutItem
import com.bodyfitness.app.domain.WorkoutSession
import com.bodyfitness.app.domain.gearAt
import com.bodyfitness.app.feature.profile.ProfileDraft
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What is typed for the next set of an exercise. [amount] is repetitions, or seconds for a hold. */
data class SetDraft(val weight: String = "", val amount: String = "")

/** A rest countdown. [endsAtMillis] is on the `SystemClock.elapsedRealtime` clock. */
data class RestTimer(val endsAtMillis: Long, val totalSeconds: Int)

data class WorkoutUiState(
  val loading: Boolean = true,
  /** Null once loaded means the workout no longer exists. */
  val session: WorkoutSession? = null,
  /** What to aim for, by item id. */
  val hints: Map<Long, Suggestion> = emptyMap(),
  val drafts: Map<Long, SetDraft> = emptyMap(),
  /** Why the last set of an item was not saved, by item id. */
  val errors: Map<Long, String> = emptyMap(),
  val rest: RestTimer? = null,
)

/** The exercise chooser, for adding an exercise or swapping one out. */
data class PickerState(
  /** The item being replaced; null when adding. */
  val swapItemId: Long? = null,
  /** The movement of the item being replaced, to offer like for like. */
  val pattern: MovementPattern? = null,
  val query: String = "",
  val sameMovement: Boolean = false,
  val availableOnly: Boolean = true,
  val results: List<Exercise> = emptyList(),
)

@HiltViewModel
class WorkoutViewModel
@Inject
constructor(
  private val training: TrainingRepository,
  private val exercises: ExerciseRepository,
  private val profiles: ProfileRepository,
) : ViewModel() {

  private class Loaded(val session: WorkoutSession?)

  private class Hint(val exerciseId: String, val suggestion: Suggestion)

  private val sessionId = MutableStateFlow<Long?>(null)
  private val hints = MutableStateFlow<Map<Long, Hint>>(emptyMap())
  private val drafts = MutableStateFlow<Map<Long, SetDraft>>(emptyMap())
  private val errors = MutableStateFlow<Map<Long, String>>(emptyMap())
  private val rest = MutableStateFlow<RestTimer?>(null)

  @OptIn(ExperimentalCoroutinesApi::class)
  private val loaded =
    sessionId
      .filterNotNull()
      .flatMapLatest { id -> training.session(id).map { Loaded(it) } }
      .shareIn(viewModelScope, SharingStarted.Lazily, replay = 1)

  val uiState: StateFlow<WorkoutUiState> =
    combine(loaded, hints, drafts, errors, rest) { loaded, hints, drafts, errors, rest ->
        WorkoutUiState(loading = false, session = loaded.session, hints = hints.mapValues { it.value.suggestion }, drafts = drafts, errors = errors, rest = rest)
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkoutUiState())

  private val _picker = MutableStateFlow<PickerState?>(null)
  val picker: StateFlow<PickerState?> = _picker.asStateFlow()

  private val _closed = MutableStateFlow(false)
  /** Becomes true when the workout has been finished or removed and the screen should go away. */
  val closed: StateFlow<Boolean> = _closed.asStateFlow()

  init {
    // Each exercise gets its target once, when it first appears (or is swapped for another),
    // and the entry boxes start from it.
    viewModelScope.launch {
      loaded.collect { state ->
        val session = state.session ?: return@collect
        // A finished workout is a record; there is nothing left to aim for.
        if (session.finished) return@collect
        for (item in session.items) {
          if (hints.value[item.id]?.exerciseId == item.exercise.id) continue
          val suggestion = training.suggestion(item.exercise, item.target, session.id)
          hints.update { it + (item.id to Hint(item.exercise.id, suggestion)) }
          drafts.update { it + (item.id to startingDraft(item, suggestion)) }
        }
      }
    }
  }

  /** Tells the screen's ViewModel which workout it shows. Safe to call again with the same id. */
  fun bind(id: Long) {
    sessionId.value = id
  }

  fun editDraft(itemId: Long, draft: SetDraft) {
    drafts.update { it + (itemId to draft) }
    errors.update { it - itemId }
  }

  /** Saves the typed set for [item] and starts the rest countdown. */
  fun logSet(item: WorkoutItem) {
    val draft = drafts.value[item.id] ?: SetDraft()
    val numbers = parse(item.exercise, draft.weight, draft.amount)
    if (numbers.error != null) {
      errors.update { it + (item.id to numbers.error) }
      return
    }
    viewModelScope.launch {
      try {
        training.logSet(item.id, reps = numbers.reps, weightKg = numbers.weightKg, seconds = numbers.seconds)
        errors.update { it - item.id }
        rest.value = RestTimer(SystemClock.elapsedRealtime() + item.restSeconds * 1000L, item.restSeconds)
      } catch (invalid: InvalidEntryException) {
        errors.update { it + (item.id to (invalid.message ?: "That set could not be saved.")) }
      }
    }
  }

  /** Changes a set that was already logged. [onResult] gets null on success, else what is wrong. */
  fun updateSet(exercise: Exercise, setId: Long, weight: String, amount: String, onResult: (String?) -> Unit) {
    val numbers = parse(exercise, weight, amount)
    if (numbers.error != null) {
      onResult(numbers.error)
      return
    }
    viewModelScope.launch {
      try {
        training.updateSet(setId, reps = numbers.reps, weightKg = numbers.weightKg, seconds = numbers.seconds)
        onResult(null)
      } catch (invalid: InvalidEntryException) {
        onResult(invalid.message ?: "That set could not be saved.")
      }
    }
  }

  fun deleteSet(setId: Long) {
    viewModelScope.launch { training.deleteSet(setId) }
  }

  fun removeItem(itemId: Long) {
    viewModelScope.launch { training.removeItem(itemId) }
  }

  fun extendRest(seconds: Int) {
    rest.update { it?.copy(endsAtMillis = it.endsAtMillis + seconds * 1000L, totalSeconds = it.totalSeconds + seconds) }
  }

  fun endRest() {
    rest.value = null
  }

  private val _celebrating = MutableStateFlow(false)
  /** True once a workout with sets in it has been finished here: the screen celebrates before it closes. */
  val celebrating: StateFlow<Boolean> = _celebrating.asStateFlow()

  /** Ends the workout; one with nothing logged is discarded. */
  fun finish() {
    val id = sessionId.value ?: return
    viewModelScope.launch {
      val kept = training.finish(id)
      rest.value = null
      if (kept) _celebrating.value = true else _closed.value = true
    }
  }

  /** The celebration has been seen. */
  fun closeCelebration() {
    _closed.value = true
  }

  fun delete() {
    val id = sessionId.value ?: return
    viewModelScope.launch {
      training.delete(id)
      _closed.value = true
    }
  }

  fun openPicker(swap: WorkoutItem?) {
    _picker.value = PickerState(swapItemId = swap?.id, pattern = swap?.exercise?.pattern, sameMovement = swap?.exercise?.pattern != null)
    refreshPicker()
  }

  fun closePicker() {
    _picker.value = null
  }

  fun changePicker(change: (PickerState) -> PickerState) {
    _picker.update { it?.let(change) }
    refreshPicker()
  }

  fun pick(exercise: Exercise) {
    val state = _picker.value ?: return
    val id = sessionId.value ?: return
    _picker.value = null
    viewModelScope.launch { if (state.swapItemId != null) training.swapExercise(state.swapItemId, exercise) else training.addExercise(id, exercise) }
  }

  private fun refreshPicker() {
    viewModelScope.launch {
      val asked = _picker.value ?: return@launch
      val session = uiState.value.session
      val profile = profiles.current()
      val gear = if (profile != null && session != null) profile.gearAt(session.place) else Gear.GYM
      val present = session?.items.orEmpty().map { it.exercise.id }.toSet()
      val index = exercises.index()
      val results =
        withContext(Dispatchers.Default) {
          index.search(
            asked.query,
            limit = PICKER_RESULTS,
            filter = { exercise ->
              (exercise.kind == ExerciseKind.STRENGTH || exercise.kind == ExerciseKind.PLYO) &&
                exercise.id !in present &&
                (!asked.sameMovement || exercise.pattern == asked.pattern) &&
                (!asked.availableOnly || exercise.doableWith(gear))
            },
          )
        }
      // Typing continues while a search runs; only the answer to the latest question is shown.
      _picker.update { now -> if (now != null && now.copy(results = emptyList()) == asked.copy(results = emptyList())) now.copy(results = results) else now }
    }
  }

  private class Numbers(val reps: Int? = null, val weightKg: Double? = null, val seconds: Int? = null, val error: String? = null)

  private fun parse(exercise: Exercise, weightText: String, amountText: String): Numbers {
    val weight = weightText.trim().takeIf { it.isNotEmpty() }?.let { ProfileDraft.parseNumber(it) ?: return Numbers(error = "Enter the weight as a number, for example 42.5.") }
    val amount =
      amountText.trim().toIntOrNull()
        ?: return Numbers(error = if (exercise.timed) "Enter the seconds you held it." else "Enter the repetitions you did.")
    return if (exercise.timed) Numbers(weightKg = weight, seconds = amount) else Numbers(reps = amount, weightKg = weight)
  }

  /** The entry boxes start from the last set done today, else from the target. */
  private fun startingDraft(item: WorkoutItem, suggestion: Suggestion): SetDraft {
    val last = item.done.lastOrNull()
    val amount = if (item.exercise.timed) last?.seconds ?: suggestion.seconds else last?.reps ?: suggestion.reps
    return SetDraft(weight = (last?.weightKg ?: suggestion.weightKg)?.let(ProgressionEngine::kg).orEmpty(), amount = amount?.toString().orEmpty())
  }

  private companion object {
    const val PICKER_RESULTS = 80
  }
}
