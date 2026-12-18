package com.bodyfitness.app.feature.bench

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoCheckScreen(onBack: () -> Unit, viewModel: PhotoCheckViewModel = hiltViewModel()) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Photo check") },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
      )
    }
  ) { padding ->
    LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            "Shows each photo in this folder to the chosen model, the way the coach chat does, and measures the time and memory it takes. " +
              "A .txt file with the same name as a photo can say what is really in it. Nothing is saved.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          SelectionContainer { Text(state.folder, style = MaterialTheme.typography.labelMedium) }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.running) {
              OutlinedButton(onClick = viewModel::stop) { Text("Stop") }
            } else {
              Button(onClick = viewModel::run) { Text(if (state.results.isEmpty()) "Run check" else "Run again") }
            }
            if (state.results.isNotEmpty() && !state.running) {
              OutlinedButton(
                onClick = {
                  val clipboard = context.getSystemService(ClipboardManager::class.java)
                  clipboard.setPrimaryClip(ClipData.newPlainText("Photo check", viewModel.report()))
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
              Text("${state.done} of ${state.total} photos", style = MaterialTheme.typography.bodyMedium)
            }
          }
          state.setup?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
          state.problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        }
      }
      items(state.results, key = { it.file.path }) { result ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
          Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Thumbnail(result.file)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(result.file.name, style = MaterialTheme.typography.titleSmall)
              result.expected?.let { Text("Really: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
              if (result.error != null) {
                Text(result.error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
              } else {
                Text(result.answer, style = MaterialTheme.typography.bodyMedium)
              }
              Text(viewModel.numbers(result), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun Thumbnail(file: File) {
  val bitmap by
    produceState<ImageBitmap?>(null, file) {
      value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 8 })?.asImageBitmap() }
    }
  bitmap?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp).clip(RoundedCornerShape(10.dp))) }
}
