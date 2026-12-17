package com.bodyfitness.app.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.theme.Accent
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.IconBadge
import com.bodyfitness.app.ui.enter
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(onBack: () -> Unit, viewModel: ProfileViewModel = hiltViewModel()) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Profile and goal") },
        navigationIcon = {
          IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        },
        actions = {
          ChunkyButton("Save", { viewModel.save(onBack) }, Modifier.padding(end = 12.dp), accent = Brand.colors.mint, enabled = state.canSave, compact = true)
        },
      )
    }
  ) { padding ->
    if (state.loading) return@Scaffold
    Column(
      Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Section("About you", AppIcons.Scale, Brand.colors.sky, 0) { AboutYouSection(state.draft, viewModel::edit, askWeight = false) }
      Section("Goal", AppIcons.Trophy, Brand.colors.sun, 1) { GoalSection(state.draft, viewModel::edit) }
      Section("Training", AppIcons.Dumbbell, Brand.colors.ember, 2) { TrainingSection(state.draft, viewModel::edit) }
      Section("Food", AppIcons.Food, Brand.colors.mint, 3) { FoodSection(state.draft, viewModel::edit) }
    }
  }
}

/** One part of the profile on its own card, under a coloured heading. */
@Composable
private fun Section(title: String, icon: ImageVector, accent: Accent, index: Int, content: @Composable () -> Unit) {
  ChunkyCard(Modifier.fillMaxWidth().enter(index), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      IconBadge(icon, accent, size = 40.dp)
      Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
    }
    content()
  }
}
