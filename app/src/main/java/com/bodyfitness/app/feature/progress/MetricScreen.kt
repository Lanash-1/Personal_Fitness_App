package com.bodyfitness.app.feature.progress

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.Mascot
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.Pill
import com.bodyfitness.app.ui.enter
import com.bodyfitness.app.ui.popIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.data.Measurement
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.domain.TrendPoint
import com.bodyfitness.app.feature.common.formatChange
import com.bodyfitness.app.feature.common.formatDecimal
import com.bodyfitness.app.feature.common.formatMeasure
import com.bodyfitness.app.feature.common.howTo
import com.bodyfitness.app.feature.common.note
import com.bodyfitness.app.feature.common.title
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Every entry of one measurement: a chart of all of them, and a list to correct or remove them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetricScreen(type: MetricType, onBack: () -> Unit, viewModel: MetricViewModel = hiltViewModel()) {
  LaunchedEffect(type) { viewModel.bind(type) }
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val error by viewModel.error.collectAsStateWithLifecycle()
  var adding by rememberSaveable { mutableStateOf(false) }
  // The entry being corrected, by id: the list may change underneath the dialog.
  var editing by rememberSaveable { mutableStateOf<Long?>(null) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(type.title) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
      )
    },
    floatingActionButton = {
      ChunkyButton("Add", { adding = true }, accent = Brand.colors.sky, icon = Icons.Filled.Add, modifier = Modifier.popIn(200))
    },
  ) { padding ->
    if (state.loading) return@Scaffold
    LazyColumn(
      Modifier.fillMaxSize().padding(padding),
      // Room under the last row so the button never covers it.
      contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
    ) {
      if (state.entries.isEmpty()) {
        item {
          Column(Modifier.padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Mascot(MascotMood.THINKING, Modifier.size(100.dp))
            Text("Nothing recorded yet", style = MaterialTheme.typography.titleMedium)
            Text(type.howTo, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Once a week or once a fortnight is plenty.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }
      if (state.points.size >= 2) {
        item { ChartCard(type, state.points) }
      }
      items(state.entries, key = { it.id }) { entry ->
        EntryRow(type, entry, previous = state.entries.getOrNull(state.entries.indexOf(entry) + 1), onClick = { editing = entry.id })
        HorizontalDivider(color = Brand.colors.cardBorder, thickness = 2.dp)
      }
    }
  }

  val edited = state.entries.firstOrNull { it.id == editing }
  when {
    adding ->
      MeasurementDialog(
        type = type,
        initial = state.entries.firstOrNull()?.let { formatDecimal(it.value) }.orEmpty(),
        date = state.today,
        today = state.today,
        dateEditable = true,
        error = error,
        onSave = { text, date -> viewModel.save(text, date) { adding = false } },
        onDelete = null,
        onDismiss = {
          adding = false
          viewModel.clearError()
        },
      )
    edited != null ->
      MeasurementDialog(
        type = type,
        initial = formatDecimal(edited.value),
        date = edited.date,
        today = state.today,
        dateEditable = false,
        error = error,
        onSave = { text, date -> viewModel.save(text, date) { editing = null } },
        onDelete = { viewModel.delete(edited.id) { editing = null } },
        onDismiss = {
          editing = null
          viewModel.clearError()
        },
      )
  }
}

@Composable
private fun ChartCard(type: MetricType, points: List<TrendPoint>) {
  var selected by remember { mutableStateOf<LocalDate?>(null) }
  val smoothed = type == MetricType.WEIGHT_KG
  ChunkyCard(Modifier.fillMaxWidth().padding(bottom = 8.dp).enter(0), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      ChartKey(points.firstOrNull { it.date == selected }, unit = type.unit, showTrend = smoothed)
      TrendChart(
        points = points,
        showTrend = smoothed,
        selected = selected,
        onSelect = { selected = it },
        description =
          "${type.title} chart. ${points.size} entries from ${points.first().date.format(DAY)} to ${points.last().date.format(DAY)}, " +
            "from ${formatDecimal(points.first().value)} to ${formatDecimal(points.last().value)} ${type.unit}.",
      )
  }
}

@Composable
private fun EntryRow(type: MetricType, entry: Measurement, previous: Measurement?, onClick: () -> Unit) {
  Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(entry.date.format(FULL_DAY), style = MaterialTheme.typography.bodyLarge)
      val notes = listOfNotNull(previous?.let { formatChange(entry.value - it.value, type.unit) }, entry.source.note)
      if (notes.isNotEmpty()) {
        Text(notes.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
    Pill(formatMeasure(type, entry.value), Brand.colors.sky)
  }
}

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val FULL_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH)
