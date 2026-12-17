package com.bodyfitness.app.feature.workout

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.feature.common.gearText
import com.bodyfitness.app.feature.common.title

@Composable
private fun Filter(label: String, selected: Boolean, onToggle: () -> Unit) {
  FilterChip(
    selected = selected,
    onClick = onToggle,
    label = { Text(label, maxLines = 1) },
    // Colour alone does not say "on" clearly enough.
    leadingIcon = if (selected) ({ Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }) else null,
  )
}

/** Chooses an exercise to add to a workout, or to take the place of one already in it. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExercisePicker(
  state: PickerState,
  onChange: ((PickerState) -> PickerState) -> Unit,
  onPick: (Exercise) -> Unit,
  onInfo: (Exercise) -> Unit,
  onClose: () -> Unit,
) {
  val swapping = state.swapItemId != null
  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(if (swapping) "Swap exercise" else "Add exercise") },
        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close") } },
      )
    }
  ) { padding ->
    Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
      Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = state.query,
          onValueChange = { text -> onChange { it.copy(query = text.take(60)) } },
          placeholder = { Text("Search by name, muscle or equipment") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
          modifier = Modifier.fillMaxWidth(),
        )
        // Wraps onto a second line on narrow screens instead of squeezing the labels.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          val pattern = state.pattern
          if (pattern != null) {
            Filter("Same movement: ${pattern.title.lowercase()}", state.sameMovement) { onChange { it.copy(sameMovement = !it.sameMovement) } }
          }
          Filter("With my equipment", state.availableOnly) { onChange { it.copy(availableOnly = !it.availableOnly) } }
        }
        if (swapping) {
          Text(
            "Your plan will use the exercise you pick from now on.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (state.results.isEmpty()) {
        Text(
          if (state.query.isBlank()) "Nothing to show. Try turning a filter off." else "Nothing matches \"${state.query}\". Try a shorter name or turn a filter off.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(16.dp),
        )
      }
      // A list keeps its place by item as its contents change, which would leave the best
      // match for a new search scrolled out of view.
      val list = rememberLazyListState()
      LaunchedEffect(state.results) { list.scrollToItem(0) }
      LazyColumn(Modifier.fillMaxSize(), state = list) {
        items(state.results, key = { it.id }) { exercise ->
          Row(
            Modifier.fillMaxWidth().clickable { onPick(exercise) }.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(Modifier.weight(1f)) {
              Text(exercise.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
              Text(
                "${exercise.gearText} · ${exercise.muscles.joinToString(", ")}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            IconButton(onClick = { onInfo(exercise) }) { Icon(Icons.Filled.Info, contentDescription = "How to do ${exercise.name}") }
          }
        }
      }
    }
  }
}
