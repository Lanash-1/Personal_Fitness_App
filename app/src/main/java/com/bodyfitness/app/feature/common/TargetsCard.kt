package com.bodyfitness.app.feature.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.domain.TargetLimit
import com.bodyfitness.app.domain.Targets
import kotlin.math.abs

/** The day's calorie and macro targets, with a line on what they are expected to do. */
@Composable
fun TargetsCard(targets: Targets, modifier: Modifier = Modifier) {
  Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Text("Daily targets", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(targets.calories.toString(), style = MaterialTheme.typography.displaySmall)
        Text("kcal", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 6.dp))
      }
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Macro("Protein", targets.proteinG, Modifier.weight(1f))
        Macro("Carbs", targets.carbsG, Modifier.weight(1f))
        Macro("Fat", targets.fatG, Modifier.weight(1f))
      }
      Text(explain(targets), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
private fun Macro(label: String, grams: Int, modifier: Modifier) {
  // Read as one phrase ("Protein, 160 grams") rather than two separate fragments.
  Column(modifier.clearAndSetSemantics { contentDescription = "$label, $grams grams" }) {
    Text("$grams g", style = MaterialTheme.typography.titleMedium)
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

private fun explain(targets: Targets): String {
  val weekly = formatDecimal(abs(targets.weeklyChangeKg))
  val effect =
    when {
      weekly == "0" -> "This keeps your weight about where it is."
      targets.weeklyChangeKg < 0 -> "About $weekly kg lost per week. You burn around ${targets.maintenanceCalories} kcal a day."
      else -> "About $weekly kg gained per week. You burn around ${targets.maintenanceCalories} kcal a day."
    }
  val limit =
    when (targets.limit) {
      TargetLimit.CALORIE_FLOOR -> " Slower than the pace you picked: eating less than this is not advisable without medical supervision."
      TargetLimit.DEFICIT_CAP -> " Slower than the pace you picked, to keep the daily shortfall manageable."
      TargetLimit.MINOR -> " Under 18, the app does not set a calorie deficit. Talk to a doctor about weight goals."
      null -> ""
    }
  return effect + limit
}
