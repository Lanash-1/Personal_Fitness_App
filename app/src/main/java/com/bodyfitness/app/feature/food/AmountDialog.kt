package com.bodyfitness.app.feature.food

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
) {
  // A food with no known weight is counted in its own servings only.
  val choices = remember(portions) { if (portions.any { it.grams == 1.0 || it.nominal }) portions else portions + Portion.GRAM }
  var portion by remember { mutableStateOf(choices.firstOrNull { it.name == initialPortion.name } ?: initialPortion) }
  var text by remember { mutableStateOf(formatAmount(initialQuantity)) }
  var meal by remember { mutableStateOf(initialMeal) }
  val quantity = ProfileDraft.parseNumber(text)
  val weighing = portion.grams == 1.0 && !portion.nominal

  fun step(direction: Int) {
    val size = if (weighing) 10.0 else 0.5
    val next = ((quantity ?: 0.0) + direction * size).coerceAtLeast(size)
    text = formatAmount(next)
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          for (choice in (choices + portion).distinctBy { it.name }) {
            FilterChip(
              selected = choice.name == portion.name,
              onClick = {
                // Switching to or from the scale keeps the weight; between measures, the count.
                val grams = quantity?.let { it * portion.grams }
                if (grams != null && (choice.grams == 1.0 && !choice.nominal) != weighing) text = formatAmount(grams / choice.grams)
                portion = choice
              },
              label = {
                Text(
                  when {
                    choice.nominal -> choice.name
                    choice.grams == 1.0 -> "grams"
                    else -> "${choice.name} (${formatAmount(choice.grams)} g)"
                  }
                )
              },
            )
          }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilledTonalIconButton(onClick = { step(-1) }, modifier = Modifier.semantics { contentDescription = "Less" }) { Text("−", style = MaterialTheme.typography.titleLarge) }
          OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(7) },
            label = { Text(if (weighing) "Grams" else "How many") },
            singleLine = true,
            isError = error != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f),
          )
          FilledTonalIconButton(onClick = { step(1) }, modifier = Modifier.semantics { contentDescription = "More" }) { Text("+", style = MaterialTheme.typography.titleLarge) }
        }
        val total = per100g * ((quantity ?: 0.0) * portion.grams / 100.0)
        Column {
          Text("${formatKcal(total.kcal)} kcal", style = MaterialTheme.typography.headlineSmall)
          Text(
            "Protein ${formatDecimal(total.proteinG)} g · Carbs ${formatDecimal(total.carbsG)} g · Fat ${formatDecimal(total.fatG)} g",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          for (choice in MealType.entries) {
            FilterChip(selected = meal == choice, onClick = { meal = choice }, label = { Text(choice.title) })
          }
        }
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (removeLabel != null) {
          TextButton(onClick = onRemove, modifier = Modifier.fillMaxWidth()) { Text(removeLabel, color = MaterialTheme.colorScheme.error) }
        }
      }
    },
    confirmButton = { TextButton(onClick = { onConfirm(quantity, portion, meal) }) { Text(confirmLabel) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
