package com.bodyfitness.app.feature.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.domain.WorkoutSession
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyDialog
import com.bodyfitness.app.ui.IconBadge
import com.bodyfitness.app.ui.Pill
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How to do an exercise: what it works, what it needs, and the steps. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseInfoDialog(exercise: Exercise, onDismiss: () -> Unit) {
  val colors = Brand.colors
  ChunkyDialog(title = exercise.name, confirmLabel = "Got it", onConfirm = onDismiss, onDismiss = onDismiss, dismissLabel = null) {
    val muscles = (exercise.muscles + exercise.secondaryMuscles).distinct()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      for (muscle in muscles) Pill(muscle, colors.sky)
      Pill(exercise.gearText, colors.ember)
    }
    if (exercise.instructions.isEmpty()) {
      Text("No instructions for this exercise yet.", style = MaterialTheme.typography.bodyMedium)
    }
    exercise.instructions.forEachIndexed { index, step ->
      Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(26.dp).background(colors.ember.soft, CircleShape), contentAlignment = Alignment.Center) {
          Text("${index + 1}", style = MaterialTheme.typography.labelMedium, color = colors.ember.onSoft)
        }
        Text(step, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
      }
    }
  }
}

/** One finished workout in a list: when, what, and how much. */
@Composable
fun WorkoutRow(session: WorkoutSession, onClick: () -> Unit, modifier: Modifier = Modifier) {
  Row(
    modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    IconBadge(AppIcons.Trophy, Brand.colors.sun, size = 44.dp)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
      Text(session.name, style = MaterialTheme.typography.titleSmall)
      Text("${session.date.format(ROW_DATE)} · ${session.summary()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
