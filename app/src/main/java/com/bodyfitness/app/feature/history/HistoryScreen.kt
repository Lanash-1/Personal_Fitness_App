package com.bodyfitness.app.feature.history

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.bodyfitness.app.data.TrainingRepository
import com.bodyfitness.app.domain.WorkoutSession
import com.bodyfitness.app.feature.common.WorkoutRow
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class HistoryViewModel @Inject constructor(training: TrainingRepository) : ViewModel() {
  /** Null while loading. */
  val sessions: StateFlow<List<WorkoutSession>?> =
    training.finished(MAX_SHOWN).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

  private companion object {
    /** About two years of training four times a week. */
    const val MAX_SHOWN = 400
  }
}

/** Every finished workout, newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(onBack: () -> Unit, onOpenWorkout: (Long) -> Unit, viewModel: HistoryViewModel = hiltViewModel()) {
  val sessions by viewModel.sessions.collectAsStateWithLifecycle()
  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Workouts") },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
      )
    }
  ) { padding ->
    val list = sessions
    when {
      list == null -> Unit
      list.isEmpty() ->
        Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
          Text("Workouts you finish appear here.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      else ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
          items(list, key = { it.id }) { session ->
            WorkoutRow(session, onClick = { onOpenWorkout(session.id) })
            HorizontalDivider()
          }
        }
    }
  }
}
