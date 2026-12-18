package com.bodyfitness.app.feature.coach

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.coach.CoachMessage
import com.bodyfitness.app.coach.CoachOrchestrator
import com.bodyfitness.app.core.LaunchRequests
import com.bodyfitness.app.core.SettingsStore
import com.bodyfitness.app.coach.tools.LogFoodTool
import com.bodyfitness.app.data.CoachPhotos
import com.bodyfitness.app.data.FoodRepository
import com.bodyfitness.app.data.NutritionRepository
import com.bodyfitness.app.data.UserSnapshotSource
import com.bodyfitness.app.domain.Food
import com.bodyfitness.app.domain.FoodTaste
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.PlateReader
import com.bodyfitness.app.domain.Portion
import java.io.File
import com.bodyfitness.app.llm.BackendPref
import com.bodyfitness.app.llm.EngineState
import com.bodyfitness.app.llm.LlmController
import com.bodyfitness.app.llm.ModelStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface CoachStatus {
  /** Working out whether a model is available; shown for a moment at most. */
  data object Checking : CoachStatus

  data object NoModel : CoachStatus

  data object Loading : CoachStatus

  data class Ready(
    val modelName: String,
    val backend: BackendPref,
    val gpuFallback: Boolean,
    /** Whether the model can look at a photo. */
    val seesPhotos: Boolean = false,
  ) : CoachStatus

  data class Failed(val message: String) : CoachStatus
}

data class CoachUiState(
  val status: CoachStatus = CoachStatus.Checking,
  val messages: List<CoachMessage> = emptyList(),
  val generating: Boolean = false,
  /** The photo waiting to go with the next message. */
  val attached: PhotoDraft = PhotoDraft.None,
  /** Foods to pick for the newest photo the coach described, under its reply. */
  val plate: PlateDraft? = null,
)

sealed interface PhotoDraft {
  data object None : PhotoDraft

  /** Being copied in and shrunk. */
  data object Preparing : PhotoDraft

  data class Ready(val name: String) : PhotoDraft

  data class Failed(val message: String) : PhotoDraft
}

@HiltViewModel
class CoachViewModel
@Inject
constructor(
  private val controller: LlmController,
  private val orchestrator: CoachOrchestrator,
  private val settings: SettingsStore,
  private val launches: LaunchRequests,
  private val photos: CoachPhotos,
  private val foods: FoodRepository,
  private val nutrition: NutritionRepository,
  private val user: UserSnapshotSource,
  private val logFood: LogFoodTool,
) : ViewModel() {

  /** True once the user has agreed to voice typing going through the phone's speech service. */
  val voiceServiceAccepted: StateFlow<Boolean> =
    settings.settings.map { it.voiceServiceAccepted }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

  fun acceptVoiceService() {
    viewModelScope.launch { settings.setVoiceServiceAccepted(true) }
  }

  /** True once the user has read what a web search sends. */
  val webSearchAccepted: StateFlow<Boolean> =
    settings.settings.map { it.webSearchAccepted }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

  fun acceptWebSearch() {
    viewModelScope.launch { settings.setWebSearchAccepted(true) }
  }

  private val status = MutableStateFlow<CoachStatus>(CoachStatus.Checking)
  private val generating = MutableStateFlow(false)
  private val attached = MutableStateFlow<PhotoDraft>(PhotoDraft.None)
  private val plate = MutableStateFlow<PlateDraft?>(null)

  val uiState: StateFlow<CoachUiState> =
    combine(status, orchestrator.transcript, generating, attached, plate, ::CoachUiState)
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CoachUiState())

  /** What the user eats and may eat, for ordering the foods offered. */
  private var taste = FoodTaste()

  private var loadJob: Job? = null
  private var replyJob: Job? = null

  init {
    // The conversation from last time, before anything new is said. Photos of messages that
    // were trimmed off its old end go.
    viewModelScope.launch {
      orchestrator.open()
      photos.prune(orchestrator.transcript.value.mapNotNull { it.photo }.toSet() + listOfNotNull((attached.value as? PhotoDraft.Ready)?.name))
    }
    // Once the coach has described a photo, its foods are offered to pick; once they are
    // saved, or the coach saved them, the offer goes.
    viewModelScope.launch {
      orchestrator.transcript.collect { messages ->
        val open = PlateDraft.openReply(messages)
        if (open == null) {
          plate.value = null
        } else if (plate.value?.replyId != open.id) {
          taste = FoodTaste(nutrition.recentFoodIds(), user.current()?.profile?.diet)
          plate.value = PlateDraft.from(open.id, PlateReader(foods.index(), taste).read(open.text), nutrition.mealNow())
        }
      }
    }
    // The daily check-in was tapped: its question is asked once the coach can answer.
    viewModelScope.launch {
      combine(launches.question, status) { question, status -> question.takeIf { status is CoachStatus.Ready } }
        .filterNotNull()
        .collect { question ->
          launches.questionAsked()
          send(question)
        }
    }
    viewModelScope.launch {
      controller.engineState.collect { engine ->
        when (engine) {
          is EngineState.Loading -> status.value = CoachStatus.Loading
          // The model was released (the app sat in the background): it reloads on next show.
          is EngineState.Unloaded -> if (status.value is CoachStatus.Ready) status.value = CoachStatus.Checking
          else -> Unit
        }
      }
    }
  }

  /** Call every time the screen comes to the front. */
  fun onShown() = load(force = false)

  fun retry() = load(force = true)

  private fun load(force: Boolean) {
    if (loadJob?.isActive == true) return
    loadJob =
      viewModelScope.launch {
        status.value =
          when (val result = controller.ensureLoaded(force)) {
            ModelStatus.NoModel -> CoachStatus.NoModel
            is ModelStatus.Failed -> CoachStatus.Failed(result.message)
            is ModelStatus.Ready ->
              CoachStatus.Ready(
                modelName = result.state.model.displayName,
                backend = result.state.backend,
                gpuFallback = result.state.gpuFallback,
                seesPhotos = result.state.supportsImages,
              )
          }
      }
  }

  /** Sends [text], looked up on the web first if [searchWeb]; a photo, if one is attached, goes with it instead. */
  fun send(text: String, searchWeb: Boolean = false) {
    val photo = (attached.value as? PhotoDraft.Ready)?.name
    if (generating.value || status.value !is CoachStatus.Ready || (text.isBlank() && photo == null)) return
    if (attached.value == PhotoDraft.Preparing) return
    generating.value = true
    attached.value = PhotoDraft.None
    replyJob =
      viewModelScope.launch {
        try {
          val jpeg = photo?.let { photos.bytes(it) }
          if (photo != null && jpeg == null) {
            attached.value = PhotoDraft.Failed("That photo is no longer on the phone. Add it again.")
            return@launch
          }
          orchestrator.send(text, if (photo != null && jpeg != null) CoachOrchestrator.Photo(photo, jpeg) else null, searchWeb = searchWeb && photo == null)
        } finally {
          generating.value = false
        }
      }
  }

  /** Where the camera should put a new photo. */
  fun cameraTarget(): Uri = photos.cameraTarget()

  /** Takes the photo at [uri] to go with the next message. */
  fun attach(uri: Uri) {
    if (attached.value == PhotoDraft.Preparing) return
    attached.value = PhotoDraft.Preparing
    viewModelScope.launch {
      attached.value = photos.import(uri)?.let { PhotoDraft.Ready(it) } ?: PhotoDraft.Failed("That photo could not be opened. Try another one.")
    }
  }

  fun detach() {
    attached.value = PhotoDraft.None
  }

  fun photoFile(name: String): File = photos.file(name)

  /** Picks, or drops, one of the foods offered for a line of the photo's description. */
  fun pickFood(row: Int, option: Int) = plate.update { it?.toggle(row, option) }

  fun changeAmount(row: Int, quantity: Double, portion: Portion) = plate.update { it?.amount(row, quantity, portion) }

  /** Puts a food the user searched for in [row], or in a row of its own when null. */
  fun addFood(food: Food, row: Int?) = plate.update { it?.add(food, row) }

  fun plateMeal(meal: MealType) = plate.update { it?.copy(meal = meal) }

  /** Foods matching [query], for adding one the coach did not offer. */
  suspend fun findFoods(query: String): List<Food> = foods.index().search(query, limit = SEARCH_RESULTS, taste = taste)

  /** Saves the picked foods. They then show under the coach's reply, with Undo. */
  fun logPlate() {
    val draft = plate.value ?: return
    if (draft.saving || draft.picked.isEmpty() || generating.value) return
    plate.value = draft.copy(saving = true, error = null)
    viewModelScope.launch {
      val outcome = logFood.save(draft.picked, draft.meal)
      if (outcome.ok) orchestrator.recordPicked(draft.replyId, outcome)
      else plate.update { it?.copy(saving = false, error = outcome.account ?: "That could not be saved. Check the amounts.") }
    }
  }

  /** Stops the reply being written; what has arrived so far stays. */
  fun stop() {
    replyJob?.cancel()
  }

  fun newChat() {
    if (generating.value) return
    viewModelScope.launch {
      orchestrator.clear()
      photos.prune(setOfNotNull((attached.value as? PhotoDraft.Ready)?.name))
    }
  }

  /** Takes back something the coach saved. */
  fun undo(actionId: Long) {
    if (generating.value) return
    viewModelScope.launch { orchestrator.undo(actionId) }
  }

  /** Answers a change the coach proposed and is waiting on. */
  fun decide(messageId: Long, toolName: String, accept: Boolean) {
    if (generating.value) return
    viewModelScope.launch { orchestrator.decide(messageId, toolName, accept) }
  }

  private companion object {
    const val SEARCH_RESULTS = 8
  }
}
