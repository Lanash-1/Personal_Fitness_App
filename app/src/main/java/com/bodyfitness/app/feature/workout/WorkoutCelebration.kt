package com.bodyfitness.app.feature.workout

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.domain.WorkoutSession
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.feature.common.formatDuration
import com.bodyfitness.app.theme.Accent
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.AccentCard
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.Confetti
import com.bodyfitness.app.ui.Mascot
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.animatedCount
import com.bodyfitness.app.ui.enter
import com.bodyfitness.app.ui.popIn
import java.util.Locale

/** The moment a workout is finished: confetti, a cheering mascot, and what was done. */
@Composable
internal fun WorkoutCelebration(session: WorkoutSession, onDone: () -> Unit) {
  val colors = Brand.colors
  val haptics = LocalHapticFeedback.current
  LaunchedEffect(Unit) { haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
  BackHandler(onBack = onDone)

  Box(Modifier.fillMaxSize()) {
    Column(
      Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Spacer(Modifier.size(24.dp))
      Mascot(MascotMood.CHEER, Modifier.size(180.dp).popIn())
      Text(
        "Workout complete!",
        style = MaterialTheme.typography.headlineLarge,
        color = colors.ember.text,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { heading() }.enter(1),
      )
      Text(session.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.enter(2))
      Spacer(Modifier.size(4.dp))
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val minutes = session.duration?.takeIf { it.seconds >= 60 }
        if (minutes != null) {
          Stat(AppIcons.Timer, colors.sky, "Time", formatDuration(minutes), null, 0, Modifier.weight(1f))
        } else {
          Stat(AppIcons.Dumbbell, colors.sky, "Exercises", null, session.items.size, 0, Modifier.weight(1f))
        }
        Stat(AppIcons.Kettlebell, colors.ember, "Sets", null, session.setCount, 1, Modifier.weight(1f))
        val volume = Math.round(session.volumeKg).toInt()
        if (volume >= 1) {
          Stat(AppIcons.Flame, colors.mint, "Lifted", null, volume, 2, Modifier.weight(1f), suffix = " kg")
        } else {
          Stat(AppIcons.Dumbbell, colors.mint, "Exercises", null, session.items.size, 2, Modifier.weight(1f))
        }
      }
      Spacer(Modifier.size(20.dp))
      ChunkyButton("Continue", onDone, Modifier.fillMaxWidth().enter(5), accent = colors.mint)
    }
    Confetti(Modifier.fillMaxSize(), key = session.id)
  }
}

/** One number from the workout, on a coloured tile that pops in; whole numbers count up. */
@Composable
private fun Stat(icon: ImageVector, accent: Accent, label: String, text: String?, number: Int?, index: Int, modifier: Modifier, suffix: String = "") {
  val counted by animatedCount(number ?: 0, durationMillis = 1200)
  AccentCard(accent, modifier.popIn(350 + index * 150), contentPadding = PaddingValues(vertical = 14.dp, horizontal = 8.dp)) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Icon(icon, contentDescription = null, modifier = Modifier.size(26.dp))
      val shown = text ?: (String.format(Locale.US, "%,d", counted) + suffix)
      val final = text ?: (String.format(Locale.US, "%,d", number ?: 0) + suffix)
      // Sized for the final value, so the text does not jump as the number counts up.
      Text(shown, style = if (final.length > 6) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 1)
      Text(label.uppercase(), style = MaterialTheme.typography.labelSmall)
    }
  }
}
