package com.bodyfitness.app.feature.bench

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.coach.ToolEval

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EvalScreen(onBack: () -> Unit, viewModel: EvalViewModel = hiltViewModel()) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Coach check") },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
      )
    }
  ) { padding ->
    LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            "Puts ${ToolEval.CASES.size} everyday messages to the chosen model and counts how often the right thing would be done with the " +
              "right details. Nothing is saved. On a phone this takes a few minutes.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.running) {
              OutlinedButton(onClick = viewModel::stop) { Text("Stop") }
            } else {
              Button(onClick = viewModel::run) { Text(if (state.report == null) "Run check" else "Run again") }
            }
            if (state.report != null && !state.running) {
              OutlinedButton(
                onClick = {
                  val clipboard = context.getSystemService(ClipboardManager::class.java)
                  clipboard.setPrimaryClip(ClipData.newPlainText("Coach check", viewModel.report()))
                }
              ) {
                Text("Copy results")
              }
            }
          }
          if (state.running) {
            if (state.total == 0) {
              LinearProgressIndicator(Modifier.fillMaxWidth())
              Text("Loading the model…", style = MaterialTheme.typography.bodyMedium)
            } else {
              LinearProgressIndicator(progress = { state.done.toFloat() / state.total }, modifier = Modifier.fillMaxWidth())
              Text("${state.done} of ${state.total} messages", style = MaterialTheme.typography.bodyMedium)
            }
          }
          state.problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        }
      }
      state.report?.let { report ->
        item {
          Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            // Everything up to the list of misses, which follows as cards of its own.
            Text(report.text().substringBefore("\n\nMisses:"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().padding(16.dp))
          }
        }
      }
      if (state.misses.isNotEmpty()) {
        item { Text("Misses", style = MaterialTheme.typography.titleSmall) }
        items(state.misses) { miss ->
          Text(ToolEval.describe(miss), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }
  }
}
