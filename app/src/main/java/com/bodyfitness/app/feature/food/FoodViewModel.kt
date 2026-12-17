package com.bodyfitness.app.feature.food

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.FoodRepository
import com.bodyfitness.app.data.InvalidEntryException
import com.bodyfitness.app.data.NutritionRepository
import com.bodyfitness.app.data.UserStateRepository
import com.bodyfitness.app.domain.DayIntake
import com.bodyfitness.app.domain.MealEntry
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Portion
import com.bodyfitness.app.domain.Targets
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FoodUiState(
  val loading: Boolean = true,
  val date: LocalDate,
  val today: LocalDate,
  val intake: DayIntake,
  val targets: Targets? = null,
)

/** A diary entry being corrected, with the measures it can be given in. */
data class EntryEdit(val entry: MealEntry, val portions: List<Portion>, val per100g: Nutrients)

/** The food diary for one day at a time. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FoodViewModel
@Inject
constructor(
  private val nutrition: NutritionRepository,
  private val foods: FoodRepository,
  userState: UserStateRepository,
  private val clock: Clock,
) : ViewModel() {
  private val date = MutableStateFlow(LocalDate.now(clock))

  val uiState: StateFlow<FoodUiState> =
    combine(date.flatMapLatest { nutrition.day(it) }, userState.snapshot) { intake, snapshot ->
        FoodUiState(loading = false, date = intake.date, today = LocalDate.now(clock), intake = intake, targets = snapshot?.targets)
      }
      .stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        FoodUiState(date = date.value, today = date.value, intake = DayIntake(date.value, emptyList())),
      )

  /** Moves to an earlier or later day. The diary does not go into the future. */
  fun shiftDay(days: Long) {
    val target = date.value.plusDays(days)
    if (!target.isAfter(LocalDate.now(clock))) date.value = target
  }

  fun showToday() {
    date.value = LocalDate.now(clock)
  }

  private val _editing = MutableStateFlow<EntryEdit?>(null)
  val editing: StateFlow<EntryEdit?> = _editing.asStateFlow()

  private val _editError = MutableStateFlow<String?>(null)
  val editError: StateFlow<String?> = _editError.asStateFlow()

  fun edit(entry: MealEntry) {
    viewModelScope.launch {
      val listed = entry.foodId?.let { foods.byId(it) }?.portions.orEmpty()
      // The measure it was logged in stays available even if the food no longer lists it.
      val portions = if (entry.portion.grams == 1.0 || listed.any { it.name == entry.portion.name }) listed else listOf(entry.portion) + listed
      // Worked out from the entry itself, so a correction scales what was logged.
      val per100g = if (entry.grams > 0) entry.nutrients * (100.0 / entry.grams) else Nutrients.ZERO
      _editError.value = null
      _editing.value = EntryEdit(entry, portions, per100g)
    }
  }

  fun closeEdit() {
    _editing.value = null
    _editError.value = null
  }

  fun saveEdit(quantity: Double?, portion: Portion, meal: MealType) {
    val edit = _editing.value ?: return
    if (quantity == null) {
      _editError.value = "Enter how much you had."
      return
    }
    viewModelScope.launch {
      try {
        nutrition.update(edit.entry.id, quantity, portion, meal)
        closeEdit()
      } catch (invalid: InvalidEntryException) {
        _editError.value = invalid.message
      }
    }
  }

  fun removeEditing() {
    val edit = _editing.value ?: return
    viewModelScope.launch {
      nutrition.delete(edit.entry.id)
      closeEdit()
    }
  }
}
