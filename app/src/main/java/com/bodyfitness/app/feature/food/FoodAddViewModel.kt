package com.bodyfitness.app.feature.food

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.FoodRepository
import com.bodyfitness.app.data.InvalidEntryException
import com.bodyfitness.app.data.NutritionRepository
import com.bodyfitness.app.data.UserStateRepository
import com.bodyfitness.app.domain.Food
import com.bodyfitness.app.domain.FoodTaste
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Portion
import com.bodyfitness.app.domain.allows
import com.bodyfitness.app.feature.profile.ProfileDraft
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class FoodAddUiState(
  val loading: Boolean = true,
  val results: List<Food> = emptyList(),
  /** With nothing typed, how many of the first [results] are foods the user had lately. */
  val recentCount: Int = 0,
  val searching: Boolean = false,
)

/** A food chosen from the list, with the amount to start the dialog on. */
data class PickedFood(val food: Food, val quantity: Double, val portion: Portion)

/** What the user typed into the "your own food" form. */
data class CustomFoodForm(
  val name: String = "",
  val grams: String = "",
  val kcal: String = "",
  val protein: String = "",
  val carbs: String = "",
  val fat: String = "",
)

/** Finding a food and adding it to the diary. */
@HiltViewModel
class FoodAddViewModel
@Inject
constructor(
  private val nutrition: NutritionRepository,
  private val foods: FoodRepository,
  userState: UserStateRepository,
  private val clock: Clock,
) : ViewModel() {
  private val query = MutableStateFlow("")
  private var date: LocalDate = LocalDate.now(clock)

  private val _meal = MutableStateFlow(nutrition.mealNow())
  /** The meal new foods go to unless the user picks another in the dialog. */
  val meal: StateFlow<MealType> = _meal.asStateFlow()

  /** Called once by the screen with the day and meal it was opened for. */
  fun bind(date: LocalDate, meal: MealType?) {
    this.date = date
    if (meal != null) _meal.value = meal
  }

  val uiState: StateFlow<FoodAddUiState> =
    combine(query, foods.catalogue, nutrition.recentFoods, userState.snapshot) { text, index, recent, snapshot ->
        val diet = snapshot?.profile?.diet
        if (text.isBlank()) {
          val lately = recent.take(RECENT_SHOWN)
          val everyday = index.search("", limit = EVERYDAY_SHOWN).filter { it.rank == 1 && it !in lately && (diet == null || diet.allows(it.diet)) }
          FoodAddUiState(loading = false, results = lately + everyday, recentCount = lately.size)
        } else {
          val taste = FoodTaste(recent.map { it.id }.toSet(), diet)
          FoodAddUiState(loading = false, results = index.search(text, limit = RESULTS_SHOWN, taste = taste), searching = true)
        }
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FoodAddUiState())

  fun search(text: String) {
    query.value = text
  }

  private val _picked = MutableStateFlow<PickedFood?>(null)
  val picked: StateFlow<PickedFood?> = _picked.asStateFlow()

  private val _amountError = MutableStateFlow<String?>(null)
  val amountError: StateFlow<String?> = _amountError.asStateFlow()

  private val _added = MutableSharedFlow<String>(extraBufferCapacity = 4)
  /** A line to show each time something is added, such as "Idli added to breakfast". */
  val added: SharedFlow<String> = _added.asSharedFlow()

  fun pick(food: Food) {
    viewModelScope.launch {
      // Most people have the same amount of the same thing; start from last time.
      val last = nutrition.lastAmount(food)
      val portion = last?.second?.let { used -> food.portions.firstOrNull { it.name == used.name } ?: used.takeIf { it.grams == 1.0 } }
      _amountError.value = null
      _picked.value = if (last != null && portion != null) PickedFood(food, last.first, portion) else PickedFood(food, 1.0, food.defaultPortion)
    }
  }

  fun closePicked() {
    _picked.value = null
    _amountError.value = null
  }

  fun add(quantity: Double?, portion: Portion, meal: MealType) {
    val choice = _picked.value ?: return
    if (quantity == null) {
      _amountError.value = "Enter how much you had."
      return
    }
    viewModelScope.launch {
      try {
        nutrition.log(choice.food, quantity, portion, meal, date)
        _meal.value = meal
        closePicked()
        _added.tryEmit("${choice.food.name} added")
      } catch (invalid: InvalidEntryException) {
        _amountError.value = invalid.message
      }
    }
  }

  private val _customError = MutableStateFlow<String?>(null)
  val customError: StateFlow<String?> = _customError.asStateFlow()

  fun clearCustomError() {
    _customError.value = null
  }

  /** Saves a food of the user's own and opens it for logging. [onSaved] runs only if it was accepted. */
  fun createFood(form: CustomFoodForm, onSaved: () -> Unit) {
    val kcal = ProfileDraft.parseNumber(form.kcal)
    if (kcal == null) {
      _customError.value = "Enter the calories in one serving."
      return
    }
    val grams = if (form.grams.isBlank()) null else ProfileDraft.parseNumber(form.grams)
    if (form.grams.isNotBlank() && grams == null) {
      _customError.value = "Serving weight must be a number of grams, or left empty."
      return
    }
    fun macro(text: String): Double? = if (text.isBlank()) 0.0 else ProfileDraft.parseNumber(text)
    val protein = macro(form.protein)
    val carbs = macro(form.carbs)
    val fat = macro(form.fat)
    if (protein == null || carbs == null || fat == null) {
      _customError.value = "Protein, carbs and fat must be numbers of grams, or left empty."
      return
    }
    viewModelScope.launch {
      try {
        val food = foods.addCustom(form.name, Nutrients(kcal, protein, carbs, fat), grams)
        _customError.value = null
        onSaved()
        pick(food)
      } catch (invalid: InvalidEntryException) {
        _customError.value = invalid.message
      }
    }
  }

  /** Removes one of the user's own foods from the list. Diary entries made with it stay. */
  fun deletePickedFood() {
    val food = _picked.value?.food ?: return
    if (!food.custom) return
    viewModelScope.launch {
      foods.deleteCustom(food.id)
      closePicked()
    }
  }

  private companion object {
    const val RECENT_SHOWN = 15
    const val EVERYDAY_SHOWN = 40
    const val RESULTS_SHOWN = 40
  }
}
