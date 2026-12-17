package com.bodyfitness.app.feature.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.domain.TargetLimit
import com.bodyfitness.app.domain.Targets
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.SectionLabel
import com.bodyfitness.app.ui.animatedCount
import com.bodyfitness.app.ui.popIn
import java.util.Locale
import kotlin.math.abs

/** The day's calorie and macro targets, with a line on what they are expected to do. */
@Composable
fun TargetsCard(targets: Targets, modifier: Modifier = Modifier) {
  val colors = Brand.colors
  ChunkyCard(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    SectionLabel("Daily targets")
    val kcal by animatedCount(targets.calories, durationMillis = 1200)
    Row(
      Modifier.clearAndSetSemantics { contentDescription = "${targets.calories} kilocalories a day" },
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(AppIcons.Flame, contentDescription = null, tint = colors.ember.fill, modifier = Modifier.size(34.dp).popIn(200))
      Text(String.format(Locale.US, "%,d", kcal), style = MaterialTheme.typography.displaySmall)
      Text("kcal", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Macro("Protein", targets.proteinG, colors.sky.text, colors.sky.soft, 0, Modifier.weight(1f))
      Macro("Carbs", targets.carbsG, colors.sun.text, colors.sun.soft, 1, Modifier.weight(1f))
      Macro("Fat", targets.fatG, colors.berry.text, colors.berry.soft, 2, Modifier.weight(1f))
    }
    Text(explainTargets(targets), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

@Composable
private fun Macro(label: String, grams: Int, color: Color, tint: Color, index: Int, modifier: Modifier) {
  val shown by animatedCount(grams, durationMillis = 1000)
  // Read as one phrase ("Protein, 160 grams") rather than two separate fragments.
  Column(
    modifier
      .popIn(300 + index * 90)
      .background(tint, RoundedCornerShape(16.dp))
      .padding(horizontal = 12.dp, vertical = 10.dp)
      .clearAndSetSemantics { contentDescription = "$label, $grams grams" }
  ) {
    Text("$shown g", style = MaterialTheme.typography.titleLarge, color = color)
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

/** What the targets are expected to do, and any limit that slowed them down, in a sentence or two. */
fun explainTargets(targets: Targets): String {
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
