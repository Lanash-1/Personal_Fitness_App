package com.bodyfitness.app.feature.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.BodyRepository
import com.bodyfitness.app.data.HealthRepository
import com.bodyfitness.app.data.HealthStatus
import com.bodyfitness.app.data.Measurement
import com.bodyfitness.app.data.ProgressRepository
import com.bodyfitness.app.data.UserStateRepository
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.domain.ActivityEngine
import com.bodyfitness.app.domain.ActivityLevel
import com.bodyfitness.app.domain.ActivitySummary
import com.bodyfitness.app.domain.TrendEngine
import com.bodyfitness.app.domain.TrendVerdict
import com.bodyfitness.app.domain.WeightTrend
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One tape measurement on the Progress tab: where it stands and where it started. */
data class MetricRow(val type: MetricType, val latest: Measurement?, val first: Measurement?)

data class ProgressUiState(
  val loading: Boolean = true,
  val today: LocalDate,
  val trend: WeightTrend = WeightTrend(emptyList(), null, null, TrendVerdict.NOT_ENOUGH_DATA),
  /** How the weight is moving against the plan, in a sentence; null until it can be told. */
  val advice: String? = null,
  val lastWeighIn: Measurement? = null,
  val metrics: List<MetricRow> = emptyList(),
  val health: HealthStatus = HealthStatus.UNKNOWN,
  /** Steps for each of the last [STEP_DAYS] days, oldest first; null where nothing was counted. */
  val steps: List<Pair<LocalDate, Long?>> = emptyList(),
  val activity: ActivitySummary? = null,
  /** The activity level the step count points to, when it differs from the one in the profile. */
  val suggestedLevel: ActivityLevel? = null,
  val profileLevel: ActivityLevel? = null,
  val syncedAt: Instant? = null,
) {
  companion object {
    const val STEP_DAYS = 14
  }
}

@HiltViewModel
class ProgressViewModel
@Inject
constructor(
  progress: ProgressRepository,
  user: UserStateRepository,
  body: BodyRepository,
  health: HealthRepository,
  private val entry: MeasurementEntry,
  private val clock: Clock,
) : ViewModel() {

  private class BodyPart(val trend: WeightTrend, val advice: String?, val level: ActivityLevel?, val last: Measurement?, val metrics: List<MetricRow>)

  private val bodyPart =
    combine(progress.weightTrend, user.snapshot, body.latestOfEach, body.firstOfEach) { trend, snapshot, latest, first ->
      BodyPart(
        trend = trend,
        advice = snapshot?.targets?.weeklyChangeKg?.let { TrendEngine.advice(trend.verdict, it, trend.weeklyChangeKg) },
        level = snapshot?.profile?.activity,
        last = latest[MetricType.WEIGHT_KG],
        metrics = TAPE.map { MetricRow(it, latest[it], first[it]) },
      )
    }

  val uiState: StateFlow<ProgressUiState> =
    combine(bodyPart, health.status, health.recent(ProgressUiState.STEP_DAYS - 1L), health.syncedAt) { body, status, days, syncedAt ->
        val today = LocalDate.now(clock)
        val connected = status == HealthStatus.CONNECTED
        val byDate = days.associateBy { it.date }
        val summary = if (connected && days.isNotEmpty()) ActivityEngine.summarise(days, today) else null
        ProgressUiState(
          loading = false,
          today = today,
          trend = body.trend,
          advice = body.advice,
          lastWeighIn = body.last,
          metrics = body.metrics,
          health = status,
          steps = if (connected) (ProgressUiState.STEP_DAYS - 1 downTo 0).map { ago -> today.minusDays(ago.toLong()).let { it to byDate[it]?.steps } } else emptyList(),
          activity = summary,
          suggestedLevel = summary?.let(ActivityEngine::levelFromSteps)?.takeIf { it != body.level },
          profileLevel = body.level,
          syncedAt = syncedAt,
        )
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProgressUiState(today = LocalDate.now(clock)))

  private val _error = MutableStateFlow<String?>(null)
  /** Why the last weigh-in was not saved, for the entry dialog. */
  val error: StateFlow<String?> = _error.asStateFlow()

  fun clearError() {
    _error.value = null
  }

  /** Saves a weigh-in. [onSaved] runs only if it was accepted. */
  fun logWeight(text: String, date: LocalDate, onSaved: () -> Unit) {
    viewModelScope.launch {
      _error.value = entry.save(MetricType.WEIGHT_KG, text, date)
      if (_error.value == null) onSaved()
    }
  }

  private companion object {
    /** The measurements listed under the weight chart, in the order people usually care about them. */
    val TAPE = listOf(MetricType.WAIST_CM, MetricType.BODY_FAT_PERCENT, MetricType.CHEST_CM, MetricType.HIPS_CM, MetricType.ARM_CM, MetricType.THIGH_CM)
  }
}
