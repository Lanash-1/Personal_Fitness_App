package com.bodyfitness.app.feature.progress

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.BodyRepository
import com.bodyfitness.app.data.Measurement
import com.bodyfitness.app.data.ProgressRepository
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.domain.TrendPoint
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
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MetricUiState(
  val loading: Boolean = true,
  val type: MetricType? = null,
  val today: LocalDate,
  /** Newest first, for the list. */
  val entries: List<Measurement> = emptyList(),
  /** Oldest first, for the chart. For weight the trend is the smoothed one. */
  val points: List<TrendPoint> = emptyList(),
)

/** Everything recorded for one kind of measurement: the chart, the list, and changing either. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MetricViewModel
@Inject
constructor(private val body: BodyRepository, progress: ProgressRepository, private val entry: MeasurementEntry, private val clock: Clock) :
  ViewModel() {

  private val type = MutableStateFlow<MetricType?>(null)

  /** Tells the screen's ViewModel which measurement it shows. Safe to call again with the same one. */
  fun bind(metric: MetricType) {
    type.value = metric
  }

  val uiState: StateFlow<MetricUiState> =
    type
      .filterNotNull()
      .flatMapLatest { metric ->
        val points =
          if (metric == MetricType.WEIGHT_KG) progress.weightTrend.map { it.points }
          else body.series(metric).map { entries -> entries.map { TrendPoint(it.date, it.value, it.value) } }
        combine(body.series(metric), points) { entries, line -> MetricUiState(false, metric, LocalDate.now(clock), entries.asReversed(), line) }
      }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MetricUiState(today = LocalDate.now(clock)))

  private val _error = MutableStateFlow<String?>(null)
  val error: StateFlow<String?> = _error.asStateFlow()

  fun clearError() {
    _error.value = null
  }

  /** Saves a value for [date], replacing what was there. [onSaved] runs only if it was accepted. */
  fun save(text: String, date: LocalDate, onSaved: () -> Unit) {
    val metric = type.value ?: return
    viewModelScope.launch {
      _error.value = entry.save(metric, text, date)
      if (_error.value == null) onSaved()
    }
  }

  fun delete(id: Long, onDone: () -> Unit) {
    viewModelScope.launch {
      body.delete(id)
      onDone()
    }
  }
}
