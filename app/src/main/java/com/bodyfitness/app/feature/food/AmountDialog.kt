package com.bodyfitness.app.feature.food

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Portion
import com.bodyfitness.app.domain.formatAmount
import com.bodyfitness.app.feature.common.formatDecimal
import com.bodyfitness.app.feature.common.formatKcal
import com.bodyfitness.app.feature.common.title
import com.bodyfitness.app.feature.profile.ProfileDraft
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyDialog
import com.bodyfitness.app.ui.ChunkyIconButton
import com.bodyfitness.app.ui.SectionLabel
import com.bodyfitness.app.ui.SelectChip
import com.bodyfitness.app.ui.shake

/**
 * Asks how much of a food was eaten, in which measure, at which meal. Used both to add a food
 * and to correct an entry.
 *
 * @param per100g what the food holds, for showing the result while the amount is changed.
 * @param portions the food's own measures; weighing in grams is always offered as well.
 * @param onConfirm receives the amount, or null if the box does not hold a number.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AmountDialog(
  title: String,
  per100g: Nutrients,
  portions: List<Portion>,
  initialQuantity: Double,
  initialPortion: Portion,
  initialMeal: MealType,
  confirmLabel: String,
  note: String?,
  error: String?,
  onConfirm: (quantity: Double?, portion: Portion, meal: MealType) -> Unit,
  onDismiss: () -> Unit,
  removeLabel: String? = null,
  onRemove: () -> Unit = {},
  /** False where the meal is chosen elsewhere, as for a whole plate at once. */
  showMeal: Boolean = true,
) {
  // A food with no known weight is counted in its own servings only.
  val choices = remember(portions) { if (portions.any { it.grams == 1.0 || it.nominal }) portions else portions + Portion.GRAM }
  var portion by remember { mutableStateOf(choices.firstOrNull { it.name == initialPortion.name } ?: initialPortion) }
  var text by remember { mutableStateOf(formatAmount(initialQuantity)) }
  var meal by remember { mutableStateOf(initialMeal) }
  val quantity = ProfileDraft.parseNumber(text)
  val weighing = portion.grams == 1.0 && !portion.nominal
  val haptics = LocalHapticFeedback.current
  val colors = Brand.colors

  fun step(direction: Int) {
    val size = if (weighing) 10.0 else 0.5
    val next = ((quantity ?: 0.0) + direction * size).coerceAtLeast(size)
    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    text = formatAmount(next)
  }

  ChunkyDialog(
    title = title,
    confirmLabel = confirmLabel,
    onConfirm = { onConfirm(quantity, portion, meal) },
    onDismiss = onDismiss,
    accent = colors.mint,
    extra =
      if (removeLabel != null) {
        { TextButton(onClick = onRemove, modifier = Modifier.fillMaxWidth()) { Text(removeLabel, color = MaterialTheme.colorScheme.error) } }
      } else null,
  ) {
    SectionLabel("Measure")
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      for (choice in (choices + portion).distinctBy { it.name }) {
        SelectChip(
          text =
            when {
              choice.nominal -> choice.name
              choice.grams == 1.0 -> "grams"
              else -> "${choice.name} (${formatAmount(choice.grams)} g)"
            },
          selected = choice.name == portion.name,
          onClick = {
            // Switching to or from the scale keeps the weight; between measures, the count.
            val grams = quantity?.let { it * portion.grams }
            if (grams != null && (choice.grams == 1.0 && !choice.nominal) != weighing) text = formatAmount(grams / choice.grams)
            portion = choice
          },
          accent = colors.mint,
        )
      }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      ChunkyIconButton(onClick = { step(-1) }, contentDescription = "Less", accent = colors.mint, size = 48.dp) {
        Text("−", style = MaterialTheme.typography.titleLarge, color = LocalContentColor.current)
      }
      OutlinedTextField(
        value = text,
        onValueChange = { text = it.take(7) },
        label = { Text(if (weighing) "Grams" else "How many") },
        singleLine = true,
        isError = error != null,
        textStyle = MaterialTheme.typography.titleLarge,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.weight(1f),
      )
      ChunkyIconButton(onClick = { step(1) }, contentDescription = "More", accent = colors.mint, size = 48.dp) {
        Text("+", style = MaterialTheme.typography.titleLarge, color = LocalContentColor.current)
      }
    }
    val total = per100g * ((quantity ?: 0.0) * portion.grams / 100.0)
    Column(Modifier.fillMaxWidth()) {
      AnimatedContent(targetState = formatKcal(total.kcal), transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(100)) }, label = "kcal") {
        Text("$it kcal", style = MaterialTheme.typography.headlineSmall, color = colors.ember.text)
      }
      Text(
        "Protein ${formatDecimal(total.proteinG)} g · Carbs ${formatDecimal(total.carbsG)} g · Fat ${formatDecimal(total.fatG)} g",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    if (showMeal) {
      SectionLabel("Meal")
      FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (choice in MealType.entries) SelectChip(choice.title, selected = meal == choice, onClick = { meal = choice }, accent = colors.mint)
      }
    }
    error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.shake(it)) }
    note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
  }
}
