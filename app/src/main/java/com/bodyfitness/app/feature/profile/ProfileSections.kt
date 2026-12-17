package com.bodyfitness.app.feature.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.domain.ActivityLevel
import com.bodyfitness.app.domain.Diet
import com.bodyfitness.app.domain.Equipment
import com.bodyfitness.app.domain.Experience
import com.bodyfitness.app.domain.Goal
import com.bodyfitness.app.domain.Pace
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.Sex
import com.bodyfitness.app.domain.TrainingPlace
import com.bodyfitness.app.feature.common.detail
import com.bodyfitness.app.feature.common.title

/*
 * The parts of the profile form. Onboarding shows them one per step; the profile screen shows
 * them all on one page. Each takes the draft and reports changes, and holds no state of its own.
 */

@Composable
fun AboutYouSection(draft: ProfileDraft, onChange: (ProfileDraft) -> Unit, askWeight: Boolean) {
  Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
    OutlinedTextField(
      value = draft.name,
      onValueChange = { onChange(draft.copy(name = it.take(40))) },
      label = { Text("First name (optional)") },
      singleLine = true,
      keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
      modifier = Modifier.fillMaxWidth(),
    )
    Field("Sex", "Used to estimate how much energy your body uses.") {
      Segmented(Sex.entries, draft.sex, { it.title }) { onChange(draft.copy(sex = it)) }
    }
    NumberField(
      value = draft.age,
      onValueChange = { onChange(draft.copy(age = it.filter(Char::isDigit).take(3))) },
      label = "Age",
      unit = "years",
      error = draft.ageError,
      decimal = false,
    )
    NumberField(
      value = draft.heightCm,
      onValueChange = { onChange(draft.copy(heightCm = it.take(6))) },
      label = "Height",
      unit = "cm",
      error = draft.heightError,
      last = !askWeight,
    )
    if (askWeight) {
      NumberField(
        value = draft.weightKg,
        onValueChange = { onChange(draft.copy(weightKg = it.take(6))) },
        label = "Weight",
        unit = "kg",
        error = draft.weightError,
        last = true,
      )
    }
  }
}

@Composable
fun GoalSection(draft: ProfileDraft, onChange: (ProfileDraft) -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
    Field("Main goal") {
      ChoiceList(Goal.entries, draft.goal, { it.title }, { it.detail }) { onChange(draft.copy(goal = it)) }
    }
    if (draft.goal == Goal.LOSE_FAT || draft.goal == Goal.BUILD_MUSCLE) {
      Field("Pace", "Steady suits most people. Faster is harder to keep up.") {
        Segmented(Pace.entries, draft.pace, { it.title }) { onChange(draft.copy(pace = it)) }
      }
    }
    Field("Your day, apart from workouts") {
      ChoiceList(ActivityLevel.entries, draft.activity, { it.title }, { it.detail }) { onChange(draft.copy(activity = it)) }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrainingSection(draft: ProfileDraft, onChange: (ProfileDraft) -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
    Field("Training experience") {
      ChoiceList(Experience.entries, draft.experience, { it.title }, { it.detail }) { onChange(draft.copy(experience = it)) }
    }
    Field("Workouts per week") {
      Chips(Profile.TRAINING_DAYS_RANGE.toList(), setOf(draft.trainingDays), { it.toString() }) { onChange(draft.copy(trainingDays = it)) }
    }
    Field("Time per workout") {
      Chips(Profile.SESSION_MINUTES_OPTIONS, setOf(draft.sessionMinutes), { "$it min" }) { onChange(draft.copy(sessionMinutes = it)) }
    }
    Field("Where you train") {
      Segmented(TrainingPlace.entries, draft.place, { it.title }) { onChange(draft.copy(place = it)) }
    }
    if (draft.place == TrainingPlace.HOME || draft.place == TrainingPlace.BOTH) {
      Field("Equipment at home", "Pick what you have. With none, workouts use your body weight.") {
        Chips(Equipment.entries, draft.homeEquipment, { it.title }) { item ->
          val updated = if (item in draft.homeEquipment) draft.homeEquipment - item else draft.homeEquipment + item
          onChange(draft.copy(homeEquipment = updated))
        }
      }
    }
  }
}

@Composable
fun FoodSection(draft: ProfileDraft, onChange: (ProfileDraft) -> Unit) {
  Field("What you eat", "The food list starts with South Indian home and restaurant dishes.") {
    ChoiceList(Diet.entries, draft.diet, { it.title }, { it.detail }) { onChange(draft.copy(diet = it)) }
  }
}

/** A labelled group of controls. */
@Composable
private fun Field(label: String, hint: String? = null, content: @Composable () -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Column {
      Text(label, style = MaterialTheme.typography.titleSmall)
      if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    content()
  }
}

@Composable
private fun NumberField(
  value: String,
  onValueChange: (String) -> Unit,
  label: String,
  unit: String,
  error: String?,
  decimal: Boolean = true,
  last: Boolean = false,
) {
  OutlinedTextField(
    value = value,
    onValueChange = onValueChange,
    label = { Text(label) },
    suffix = { Text(unit) },
    singleLine = true,
    isError = error != null,
    supportingText = error?.let { { Text(it) } },
    keyboardOptions =
      KeyboardOptions(
        keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
        imeAction = if (last) ImeAction.Done else ImeAction.Next,
      ),
    modifier = Modifier.fillMaxWidth(),
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Segmented(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit) {
  SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
    options.forEachIndexed { index, option ->
      SegmentedButton(
        selected = option == selected,
        onClick = { onSelect(option) },
        shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
      ) {
        Text(label(option), maxLines = 1)
      }
    }
  }
}

/** One choice out of a few, each with a line of explanation. */
@Composable
private fun <T> ChoiceList(
  options: List<T>,
  selected: T?,
  title: (T) -> String,
  detail: (T) -> String,
  onSelect: (T) -> Unit,
) {
  Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for (option in options) {
      val isSelected = option == selected
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        border =
          BorderStroke(1.dp, if (isSelected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(option) }),
      ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
          // Decorative: the whole row is the radio button.
          RadioButton(selected = isSelected, onClick = null)
          Column(Modifier.padding(start = 12.dp)) {
            Text(title(option), style = MaterialTheme.typography.bodyLarge)
            Text(detail(option), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(options: List<T>, selected: Set<T>, label: (T) -> String, onToggle: (T) -> Unit) {
  FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    for (option in options) {
      FilterChip(selected = option in selected, onClick = { onToggle(option) }, label = { Text(label(option)) })
    }
  }
}
