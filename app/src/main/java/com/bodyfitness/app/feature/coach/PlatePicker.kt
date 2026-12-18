package com.bodyfitness.app.feature.coach

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.domain.Food
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.Portion
import com.bodyfitness.app.domain.describeAmount
import com.bodyfitness.app.feature.common.formatKcal
import com.bodyfitness.app.feature.common.title
import com.bodyfitness.app.feature.food.AmountDialog
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.theme.ButtonLabel
import com.bodyfitness.app.ui.AccentCard
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyDialog
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.SectionLabel
import com.bodyfitness.app.ui.SelectChip
import com.bodyfitness.app.ui.popIn

/** What the plate picker can ask for. */
class PlateActions(
  val pick: (row: Int, option: Int) -> Unit,
  val amount: (row: Int, quantity: Double, portion: Portion) -> Unit,
  val find: suspend (query: String) -> List<Food>,
  /** Puts a food in a row, or in a new row when the row is null. */
  val add: (food: Food, row: Int?) -> Unit,
  val meal: (MealType) -> Unit,
  val log: () -> Unit,
)

/**
 * Under the coach's description of a photo: for each thing it saw, the dishes it may be, to tap.
 * The coach's own words stay beside them, so the user can tell what each row is about.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlatePicker(draft: PlateDraft, enabled: Boolean, actions: PlateActions, modifier: Modifier = Modifier) {
  val accent = Brand.colors.mint
  // The row a search is for, NEW_ROW for a food the coach missed, or null when not searching.
  var searchFor by remember { mutableStateOf<Int?>(null) }
  var amountFor by remember { mutableStateOf<Int?>(null) }

  AccentCard(accent, modifier.popIn(), soft = true, verticalArrangement = Arrangement.spacedBy(12.dp)) {
    SectionLabel("Tap what you ate", color = accent.onSoft)
    Text(
      if (draft.rows.isEmpty()) "The coach could not name anything here. Add what you ate."
      else "The coach can't always tell dishes apart from a photo. Pick the right one for each line, or search for it.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    draft.rows.forEachIndexed { row, line ->
      if (row > 0) HorizontalDivider(color = accent.fill.copy(alpha = 0.25f))
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(line.seen?.let { "Coach saw: $it" } ?: "Added by you", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          line.options.forEachIndexed { option, choice ->
            SelectChip(choice.food.name, selected = line.chosen == option, onClick = { actions.pick(row, option) }, accent = accent)
          }
          ChunkyButton("Other", { searchFor = row }, accent = accent, style = ChunkyStyle.OUTLINE, icon = Icons.Filled.Search, compact = true, enabled = enabled)
        }
        // Always the same height: the chat is pinned to its bottom edge, so a line that grew
        // on a tap would push the chip just tapped out from under the finger.
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
          val choice = line.choice
          if (choice == null) {
            Text("Nothing picked", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          } else {
            Text(
              "${describeAmount(choice.quantity, choice.portion)} · ${formatKcal(choice.nutrients.kcal)} kcal",
              style = MaterialTheme.typography.bodyMedium,
              modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { amountFor = row }, enabled = enabled, modifier = Modifier.semantics { contentDescription = "Change the amount of ${choice.food.name}" }) {
              Text("CHANGE", style = ButtonLabel, color = Brand.colors.ember.text)
            }
          }
        }
      }
    }
    TextButton(onClick = { searchFor = NEW_ROW }, enabled = enabled) {
      Text("+ ADD A FOOD THE COACH MISSED", style = ButtonLabel, color = Brand.colors.ember.text)
    }
    SectionLabel("Meal")
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      for (meal in MealType.entries) SelectChip(meal.title, selected = draft.meal == meal, onClick = { actions.meal(meal) }, accent = accent)
    }
    draft.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    val count = draft.picked.size
    val kcal = formatKcal(draft.total.kcal)
    ChunkyButton(
      text =
        when {
          draft.saving -> "Saving…"
          count == 0 -> "Pick what you ate"
          count == 1 -> "Log 1 food · $kcal kcal"
          else -> "Log $count foods · $kcal kcal"
        },
      onClick = actions.log,
      modifier = Modifier.fillMaxWidth(),
      accent = accent,
      enabled = enabled && count > 0 && !draft.saving,
    )
  }

  searchFor?.let { target ->
    FoodSearchDialog(
      find = actions.find,
      onPick = { food ->
        actions.add(food, target.takeIf { it != NEW_ROW })
        searchFor = null
      },
      onDismiss = { searchFor = null },
    )
  }

  val row = amountFor
  val choice = row?.let { draft.rows.getOrNull(it)?.choice }
  if (row != null && choice != null) {
    var error by remember(row) { mutableStateOf<String?>(null) }
    AmountDialog(
      title = choice.food.name,
      per100g = choice.food.per100g,
      portions = choice.food.portions,
      initialQuantity = choice.quantity,
      initialPortion = choice.portion,
      initialMeal = draft.meal,
      confirmLabel = "Done",
      note = null,
      error = error,
      onConfirm = { quantity, portion, _ ->
        if (quantity == null || quantity <= 0) {
          error = "Enter how much you had."
        } else {
          actions.amount(row, quantity, portion)
          amountFor = null
        }
      },
      onDismiss = { amountFor = null },
      showMeal = false,
    )
  }
}

/** Finds a food by name, for one the coach did not offer. */
@Composable
private fun FoodSearchDialog(find: suspend (String) -> List<Food>, onPick: (Food) -> Unit, onDismiss: () -> Unit) {
  var query by remember { mutableStateOf("") }
  val results by produceState(emptyList<Food>(), query) { value = find(query) }
  val focus = remember { FocusRequester() }
  LaunchedEffect(Unit) { focus.requestFocus() }
  ChunkyDialog(title = "Find a food", confirmLabel = "Close", onConfirm = onDismiss, onDismiss = onDismiss, dismissLabel = null, accent = Brand.colors.mint) {
    OutlinedTextField(
      value = query,
      onValueChange = { query = it.take(MAX_QUERY) },
      label = { Text("Food name") },
      singleLine = true,
      keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Search),
      modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
    if (results.isEmpty() && query.isNotBlank()) {
      Text("Nothing by that name. You can add your own foods on the Food tab.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    for (food in results) {
      val one = food.nutrients(1.0, food.defaultPortion)
      Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Pick") { onPick(food) }.padding(horizontal = 8.dp, vertical = 10.dp)
      ) {
        Text(food.name, style = MaterialTheme.typography.bodyLarge)
        Text(
          "${describeAmount(1.0, food.defaultPortion)} · ${formatKcal(one.kcal)} kcal",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

private const val NEW_ROW = -1
private const val MAX_QUERY = 60
