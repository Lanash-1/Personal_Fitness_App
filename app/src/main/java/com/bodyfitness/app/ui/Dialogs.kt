package com.bodyfitness.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bodyfitness.app.theme.Accent
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.theme.ButtonLabel

/**
 * A dialog in the app's style: a rounded card that pops in, an optional mascot on top, and a
 * full-width chunky button for the main answer with a quiet one under it.
 *
 * @param extra an additional quiet action, such as "Delete set", shown under the buttons.
 */
@Composable
fun ChunkyDialog(
  title: String,
  confirmLabel: String,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
  dismissLabel: String? = "Cancel",
  accent: Accent = Brand.colors.ember,
  mascot: MascotMood? = null,
  confirmEnabled: Boolean = true,
  extra: (@Composable () -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit = {},
) {
  // The platform width is narrow on phones; this card takes the width less a margin instead.
  Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
    val reduce = Brand.reduceMotion
    val grow = remember { Animatable(if (reduce) 1f else 0.85f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 500f)) }
    val shape = RoundedCornerShape(28.dp)
    Column(
      Modifier.padding(horizontal = 24.dp)
        .widthIn(max = 440.dp)
        .fillMaxWidth()
        .graphicsLayer {
          scaleX = grow.value
          scaleY = grow.value
        }
        .background(Brand.colors.card, shape)
        .border(2.dp, Brand.colors.cardBorder, shape)
        .padding(24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (mascot != null) Mascot(mascot, Modifier.size(88.dp).align(Alignment.CenterHorizontally))
      Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
      Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
      ChunkyButton(confirmLabel, onConfirm, Modifier.fillMaxWidth().padding(top = 4.dp), accent = accent, enabled = confirmEnabled)
      if (dismissLabel != null) {
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(dismissLabel.uppercase(), style = ButtonLabel, color = MaterialTheme.colorScheme.onSurfaceVariant) }
      }
      extra?.invoke()
    }
  }
}
