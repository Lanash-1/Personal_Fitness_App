package com.bodyfitness.app.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.feature.common.TargetsCard
import com.bodyfitness.app.feature.profile.AboutYouSection
import com.bodyfitness.app.feature.profile.FoodSection
import com.bodyfitness.app.feature.profile.GoalSection
import com.bodyfitness.app.feature.profile.TrainingSection
import com.bodyfitness.app.theme.Accent
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.ChunkyBar
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.Confetti
import com.bodyfitness.app.ui.IconBadge
import com.bodyfitness.app.ui.Mascot
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.MascotSays
import com.bodyfitness.app.ui.SectionLabel
import com.bodyfitness.app.ui.enter

/** First-run setup. It ends by saving the profile, which is what moves the app past it. */
@Composable
fun OnboardingScreen(viewModel: OnboardingViewModel = hiltViewModel()) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val firstStep = state.step == OnboardingStep.WELCOME

  BackHandler(enabled = !firstStep, onBack = viewModel::back)

  Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
      if (!firstStep) StepBar(state.step, onBack = viewModel::back)
      AnimatedContent(
        targetState = state.step,
        transitionSpec = {
          val forward = targetState.ordinal > initialState.ordinal
          (slideInHorizontally(tween(320)) { if (forward) it / 2 else -it / 2 } + fadeIn(tween(240))) togetherWith
            (slideOutHorizontally(tween(260)) { if (forward) -it / 3 else it / 3 } + fadeOut(tween(160)))
        },
        modifier = Modifier.weight(1f),
        label = "step",
      ) { step ->
        // Each step starts at its top, whatever the previous one was scrolled to.
        Column(
          Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
          when (step) {
            OnboardingStep.WELCOME -> Welcome()
            OnboardingStep.ABOUT -> {
              Ask(step, "First, a little about you. It sets how much energy your body uses.")
              AboutYouSection(state.draft, viewModel::edit, askWeight = true)
            }
            OnboardingStep.GOAL -> {
              Ask(step, "What are we aiming for?")
              GoalSection(state.draft, viewModel::edit)
            }
            OnboardingStep.TRAINING -> {
              Ask(step, "How do you like to train?")
              TrainingSection(state.draft, viewModel::edit)
            }
            OnboardingStep.FOOD -> {
              Ask(step, "And what do you like to eat?")
              FoodSection(state.draft, viewModel::edit)
            }
            OnboardingStep.PLAN -> Plan(state)
          }
        }
      }
      Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
        HorizontalDivider(thickness = 2.dp, color = Brand.colors.cardBorder)
        ChunkyButton(
          text =
            when (state.step) {
              OnboardingStep.WELCOME -> "Get started"
              OnboardingStep.PLAN -> if (state.saving) "Saving…" else "Start"
              else -> "Continue"
            },
          onClick = viewModel::next,
          enabled = state.canContinue,
          accent = if (state.step == OnboardingStep.PLAN) Brand.colors.mint else Brand.colors.ember,
          modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        )
      }
    }
    if (state.step == OnboardingStep.PLAN) Confetti(Modifier.fillMaxSize(), key = "plan")
  }
}

/** Back, and a chunky bar showing how far through setup this is. */
@Composable
private fun StepBar(step: OnboardingStep, onBack: () -> Unit) {
  Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 20.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
    ChunkyBar(step.ordinal / (OnboardingStep.entries.size - 1).toFloat(), Modifier.weight(1f), height = 16.dp, delayMillis = 0)
  }
}

/** The step's name, read out as its heading, and the mascot asking the question. */
@Composable
private fun Ask(step: OnboardingStep, question: String) {
  SectionLabel("Step ${step.ordinal} of ${OnboardingStep.entries.size - 1} · ${step.title}", Modifier.semantics { heading() })
  MascotSays(question, mood = MascotMood.IDLE, mascotSize = 80.dp, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun ColumnScope.Welcome() {
  val colors = Brand.colors
  Spacer(Modifier.height(8.dp))
  Mascot(MascotMood.WAVE, Modifier.size(150.dp).align(Alignment.CenterHorizontally).enter(0))
  Text(
    "A fitness coach that lives on your phone",
    style = MaterialTheme.typography.headlineMedium,
    textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().semantics { heading() }.enter(1),
  )
  Text(
    "A few questions, then you get daily targets built from your answers.",
    style = MaterialTheme.typography.bodyLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().enter(2),
  )
  Spacer(Modifier.height(4.dp))
  Point(Icons.Filled.Lock, colors.mint, "Private", "Your details, logs and conversations stay on this phone. Only a web search you ask for goes online.", Modifier.enter(3))
  Point(Icons.Filled.Person, colors.sky, "Personal", "Targets and advice come from your own numbers, not a generic chart.", Modifier.enter(4))
  Point(
    Icons.Filled.Info,
    colors.sun,
    "Not medical advice",
    "If you are pregnant, under 18, or have a health condition, check with a doctor before changing how you eat or train.",
    Modifier.enter(5),
  )
}

@Composable
private fun Point(icon: ImageVector, accent: Accent, title: String, body: String, modifier: Modifier = Modifier) {
  Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
    IconBadge(icon, accent, size = 40.dp)
    Column {
      Text(title, style = MaterialTheme.typography.titleMedium)
      Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
private fun Plan(state: OnboardingUiState) {
  SectionLabel("Step ${OnboardingStep.PLAN.ordinal} of ${OnboardingStep.entries.size - 1} · ${OnboardingStep.PLAN.title}", Modifier.semantics { heading() })
  val line = remember { "Here is where to start! These update as your weight changes, and you can change your goal at any time." }
  MascotSays(line, mood = MascotMood.CHEER, mascotSize = 96.dp, style = MaterialTheme.typography.titleMedium)
  state.targets?.let { TargetsCard(it, Modifier.enter(1)) }
  Text(
    "Next, set up your coach: a one-time download of the model that runs on this phone.",
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.enter(2),
  )
}
