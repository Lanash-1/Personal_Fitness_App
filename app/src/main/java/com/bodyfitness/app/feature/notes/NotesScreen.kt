package com.bodyfitness.app.feature.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.data.CoachNote
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.MascotSays
import com.bodyfitness.app.ui.shake
import com.bodyfitness.app.data.CoachRepository
import kotlinx.coroutines.launch

/** The facts the coach carries into every conversation. The user can read, add and remove them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(onBack: () -> Unit, viewModel: NotesViewModel = hiltViewModel()) {
  val notes by viewModel.notes.collectAsStateWithLifecycle()
  val problem by viewModel.problem.collectAsStateWithLifecycle()
  var draft by rememberSaveable { mutableStateOf("") }
  val snackbar = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val keep = { viewModel.add(draft) { draft = "" } }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Coach notes") },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
      )
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { padding ->
    LazyColumn(
      Modifier.fillMaxSize().padding(padding).imePadding(),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        MascotSays(
          "What I keep in mind about you in every conversation. Say \"remember that …\" in the chat to add to it, " +
            "or write it here. Notes stay on this phone.",
          mood = MascotMood.THINKING,
          style = MaterialTheme.typography.bodyMedium,
        )
      }
      item {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = draft,
            onValueChange = { draft = it.take(CoachRepository.MAX_NOTE_LENGTH) },
            modifier = Modifier.weight(1f).shake(problem),
            label = { Text("Add a note") },
            placeholder = { Text("For example: no gym on Sundays") },
            supportingText = problem?.let { message -> { Text(message) } },
            isError = problem != null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { keep() }),
            maxLines = 3,
          )
          ChunkyButton("Add", keep, Modifier.padding(top = 6.dp), accent = Brand.colors.sky, enabled = draft.isNotBlank(), compact = true)
        }
      }
      when (val list = notes) {
        null -> Unit // Still reading: a blank moment rather than a wrong "nothing yet".
        emptyList<CoachNote>() ->
          item {
            Text(
              "Nothing yet. Good things to note: an injury, a food you avoid, the days you can train.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        else ->
          items(list, key = { it.id }) { note ->
            NoteRow(note, Modifier.animateItem()) {
              viewModel.remove(note)
              scope.launch {
                // Long enough to read, find the button and reach it, also with a screen reader.
                val answer = snackbar.showSnackbar("Note removed", actionLabel = "Undo", duration = SnackbarDuration.Long)
                if (answer == SnackbarResult.ActionPerformed) viewModel.add(note.text)
              }
            }
          }
      }
    }
  }
}

@Composable
private fun NoteRow(note: CoachNote, modifier: Modifier = Modifier, onRemove: () -> Unit) {
  ChunkyCard(modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 14.dp, top = 4.dp, bottom = 4.dp, end = 4.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      Box(Modifier.size(10.dp).background(Brand.colors.sky.fill, CircleShape))
      Text(note.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
      IconButton(onClick = onRemove) { Icon(Icons.Filled.Delete, contentDescription = "Remove note: ${note.text}") }
    }
  }
}
