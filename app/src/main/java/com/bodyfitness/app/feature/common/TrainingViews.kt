package com.bodyfitness.app.feature.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.domain.WorkoutSession
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How to do an exercise: what it works, what it needs, and the steps. */
@Composable
fun ExerciseInfoDialog(exercise: Exercise, onDismiss: () -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(exercise.name) },
    text = {
      Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val muscles = (exercise.muscles + exercise.secondaryMuscles).distinct()
        if (muscles.isNotEmpty()) Fact("Works", muscles.joinToString(", "))
        Fact("Needs", exercise.gearText)
        if (exercise.instructions.isEmpty()) {
          Text("No instructions for this exercise yet.", style = MaterialTheme.typography.bodyMedium)
        }
        exercise.instructions.forEachIndexed { index, step ->
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${index + 1}.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(step, style = MaterialTheme.typography.bodyMedium)
          }
        }
      }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
  )
}

@Composable
private fun Fact(label: String, value: String) {
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyMedium)
  }
}

/** One finished workout in a list: when, what, and how much. */
@Composable
fun WorkoutRow(session: WorkoutSession, onClick: () -> Unit, modifier: Modifier = Modifier) {
  Row(modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      Text("${session.date.format(ROW_DATE)} · ${session.name}", style = MaterialTheme.typography.titleSmall)
      Text(session.summary(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(
        session.items.joinToString(", ") { it.exercise.name },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

private val ROW_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
