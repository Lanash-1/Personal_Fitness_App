package com.bodyfitness.app.feature.food

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyDialog
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.MascotSays
import com.bodyfitness.app.ui.Pill
import com.bodyfitness.app.ui.SectionLabel
import com.bodyfitness.app.ui.shake
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.domain.Food
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.describeAmount
import com.bodyfitness.app.feature.common.brief
import com.bodyfitness.app.feature.common.caution
import com.bodyfitness.app.feature.common.title
import java.time.LocalDate

/** Search the food list and add what was eaten to [date]'s diary. Stays open to add several. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodAddScreen(date: LocalDate, meal: MealType?, onBack: () -> Unit, viewModel: FoodAddViewModel = hiltViewModel()) {
  LaunchedEffect(date, meal) { viewModel.bind(date, meal) }
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val currentMeal by viewModel.meal.collectAsStateWithLifecycle()
  val picked by viewModel.picked.collectAsStateWithLifecycle()
  val amountError by viewModel.amountError.collectAsStateWithLifecycle()
  val customError by viewModel.customError.collectAsStateWithLifecycle()
  var query by rememberSaveable { mutableStateOf("") }
  var creating by rememberSaveable { mutableStateOf(false) }
  val snackbar = remember { SnackbarHostState() }
  val focus = remember { FocusRequester() }
  val list = rememberLazyListState()

  LaunchedEffect(Unit) { focus.requestFocus() }
  // A list keeps its place by item as its contents change, which would leave the best match
  // for a new search scrolled out of view.
  LaunchedEffect(state.results) { list.scrollToItem(0) }
  LaunchedEffect(Unit) {
    viewModel.added.collect { line ->
      // The next food is usually typed straight away.
      query = ""
      viewModel.search("")
      snackbar.currentSnackbarData?.dismiss()
      snackbar.showSnackbar(line)
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Add to ${currentMeal.title.lowercase()}") },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
        actions = { TextButton(onClick = onBack) { Text("Done") } },
      )
    },
    snackbarHost = { SnackbarHost(snackbar) },
  ) { padding ->
    Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
      OutlinedTextField(
        value = query,
        onValueChange = {
          query = it.take(60)
          viewModel.search(query)
        },
        placeholder = { Text("Search food, like idli or dosa", maxLines = 1) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Brand.colors.mint.text) },
        shape = RoundedCornerShape(50),
        singleLine = true,
        trailingIcon = {
          if (query.isNotEmpty()) {
            IconButton(
              onClick = {
                query = ""
                viewModel.search("")
              }
            ) {
              Icon(Icons.Filled.Close, contentDescription = "Clear search")
            }
          }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus),
      )
      LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(vertical = 8.dp)) {
        if (!state.searching && state.recentCount > 0) item(key = "recent-header") { ListHeader("Had lately") }
        itemsIndexed(state.results, key = { _, food -> food.id }) { index, food ->
          if (!state.searching && index == state.recentCount) ListHeader("Everyday foods")
          FoodRow(food, onClick = { viewModel.pick(food) })
        }
        if (!state.loading) {
          item(key = "create") {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
              if (state.searching && state.results.isEmpty()) {
                MascotSays("I could not find \"$query\". You can add it yourself.", mood = MascotMood.WORRIED)
              }
              ChunkyButton("Add a food of your own", { creating = true }, Modifier.fillMaxWidth(), accent = Brand.colors.mint, style = ChunkyStyle.OUTLINE, icon = Icons.Filled.Add)
            }
          }
        }
      }
    }
  }

  picked?.let { choice ->
    AmountDialog(
      title = choice.food.name,
      per100g = choice.food.per100g,
      portions = choice.food.portions,
      initialQuantity = choice.quantity,
      initialPortion = choice.portion,
      initialMeal = currentMeal,
      confirmLabel = "Add",
      note = if (choice.food.custom) null else choice.food.caution?.let { "$it: restaurant and packaged food varies, so treat this as a guide." },
      error = amountError,
      onConfirm = viewModel::add,
      onDismiss = viewModel::closePicked,
      removeLabel = if (choice.food.custom) "Delete this food" else null,
      onRemove = viewModel::deletePickedFood,
    )
  }

  if (creating) {
    CustomFoodDialog(
      startName = query.trim(),
      error = customError,
      onSave = { form -> viewModel.createFood(form) { creating = false } },
      onDismiss = {
        creating = false
        viewModel.clearCustomError()
      },
    )
  }
}

@Composable
private fun ListHeader(text: String) {
  SectionLabel(text, Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp))
}

@Composable
private fun FoodRow(food: Food, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clickable(onClickLabel = "Add", onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Column(Modifier.weight(1f)) {
      Text(food.name, style = MaterialTheme.typography.bodyLarge)
      val portion = food.defaultPortion
      Text(
        "${describeAmount(1.0, portion)} · ${food.nutrients(1.0, portion).brief()}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    food.caution?.let { Pill(it, Brand.colors.sun) }
    Box(Modifier.size(34.dp).background(Brand.colors.mint.soft, CircleShape), contentAlignment = Alignment.Center) {
      Icon(Icons.Filled.Add, contentDescription = null, tint = Brand.colors.mint.text, modifier = Modifier.size(20.dp))
    }
  }
}

@Composable
private fun CustomFoodDialog(startName: String, error: String?, onSave: (CustomFoodForm) -> Unit, onDismiss: () -> Unit) {
  var form by remember { mutableStateOf(CustomFoodForm(name = startName.replaceFirstChar { it.uppercase() })) }
  val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)
  ChunkyDialog(
    title = "Your own food",
    confirmLabel = "Save",
    onConfirm = { onSave(form) },
    onDismiss = onDismiss,
    accent = Brand.colors.mint,
  ) {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Enter the values for one serving, as printed on the pack or the menu.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
          value = form.name,
          onValueChange = { form = form.copy(name = it.take(60)) },
          label = { Text("Name") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(value = form.kcal, onValueChange = { form = form.copy(kcal = it.take(6)) }, label = { Text("Calories") }, suffix = { Text("kcal") }, singleLine = true, keyboardOptions = decimal, modifier = Modifier.weight(1f))
          OutlinedTextField(value = form.grams, onValueChange = { form = form.copy(grams = it.take(6)) }, label = { Text("Weight") }, suffix = { Text("g") }, singleLine = true, keyboardOptions = decimal, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(value = form.protein, onValueChange = { form = form.copy(protein = it.take(5)) }, label = { Text("Protein") }, suffix = { Text("g") }, singleLine = true, keyboardOptions = decimal, modifier = Modifier.weight(1f))
          OutlinedTextField(value = form.carbs, onValueChange = { form = form.copy(carbs = it.take(5)) }, label = { Text("Carbs") }, suffix = { Text("g") }, singleLine = true, keyboardOptions = decimal, modifier = Modifier.weight(1f))
          OutlinedTextField(value = form.fat, onValueChange = { form = form.copy(fat = it.take(5)) }, label = { Text("Fat") }, suffix = { Text("g") }, singleLine = true, keyboardOptions = decimal.copy(imeAction = ImeAction.Done), modifier = Modifier.weight(1f))
        }
        Text("Weight is optional. With it you can also log this food in grams.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.shake(it)) }
      }
  }
}
