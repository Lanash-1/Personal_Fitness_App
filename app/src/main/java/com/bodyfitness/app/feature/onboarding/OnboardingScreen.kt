package com.bodyfitness.app.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.feature.common.TargetsCard
import com.bodyfitness.app.feature.profile.AboutYouSection
import com.bodyfitness.app.feature.profile.FoodSection
import com.bodyfitness.app.feature.profile.GoalSection
import com.bodyfitness.app.feature.profile.TrainingSection

/** First-run setup. It ends by saving the profile, which is what moves the app past it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(viewModel: OnboardingViewModel = hiltViewModel()) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val scroll = rememberScrollState()
  val firstStep = state.step == OnboardingStep.WELCOME

  BackHandler(enabled = !firstStep, onBack = viewModel::back)
  // Each step starts at its top, whatever the previous one was scrolled to.
  LaunchedEffect(state.step) { scroll.scrollTo(0) }

  Scaffold(
    topBar = {
      if (!firstStep) {
        Column {
          TopAppBar(
            title = { Text(state.step.title, Modifier.semantics { heading() }) },
            navigationIcon = {
              IconButton(onClick = viewModel::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            },
          )
          LinearProgressIndicator(
            progress = { state.step.ordinal / (OnboardingStep.entries.size - 1).toFloat() },
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    },
    bottomBar = {
      Surface(tonalElevation = 2.dp) {
        Button(
          onClick = viewModel::next,
          enabled = state.canContinue,
          modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
          Text(
            when (state.step) {
              OnboardingStep.WELCOME -> "Get started"
              OnboardingStep.PLAN -> if (state.saving) "Saving…" else "Start"
              else -> "Continue"
            }
          )
        }
      }
    },
  ) { padding ->
    Column(
      Modifier.fillMaxSize().padding(padding).verticalScroll(scroll).padding(horizontal = 24.dp, vertical = 16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      when (state.step) {
        OnboardingStep.WELCOME -> Welcome()
        OnboardingStep.ABOUT -> AboutYouSection(state.draft, viewModel::edit, askWeight = true)
        OnboardingStep.GOAL -> GoalSection(state.draft, viewModel::edit)
        OnboardingStep.TRAINING -> TrainingSection(state.draft, viewModel::edit)
        OnboardingStep.FOOD -> FoodSection(state.draft, viewModel::edit)
        OnboardingStep.PLAN -> Plan(state)
      }
    }
  }
}

@Composable
private fun Welcome() {
  Spacer(Modifier.height(48.dp))
  Text("A fitness coach that lives on your phone", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
  Text(
    "A few questions, then you get daily targets built from your answers.",
    style = MaterialTheme.typography.bodyLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
  Spacer(Modifier.height(8.dp))
  Point("Private", "Your details, logs and conversations stay on this phone. Nothing is uploaded.")
  Point("Personal", "Targets and advice come from your own numbers, not a generic chart.")
  Point("Not medical advice", "If you are pregnant, under 18, or have a health condition, check with a doctor before changing how you eat or train.")
}

@Composable
private fun Point(title: String, body: String) {
  Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp).size(20.dp))
    Column {
      Text(title, style = MaterialTheme.typography.titleMedium)
      Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
private fun Plan(state: OnboardingUiState) {
  Text(
    "Here is where to start. These update as your weight changes, and you can change your goal at any time.",
    style = MaterialTheme.typography.bodyLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
  state.targets?.let { TargetsCard(it) }
  Text(
    "Next, set up your coach: a one-time download of the model that runs on this phone.",
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
}
