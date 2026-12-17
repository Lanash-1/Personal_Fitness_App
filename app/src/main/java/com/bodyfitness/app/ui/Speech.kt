package com.bodyfitness.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.theme.Brand
import kotlinx.coroutines.delay

/**
 * A rounded speech bubble with a small tail on its left, pointing at whoever is talking. It
 * pops out from the tail when it appears, and with [typewriter] the words type themselves in.
 */
@Composable
fun SpeechBubble(
  text: String,
  modifier: Modifier = Modifier,
  style: TextStyle = MaterialTheme.typography.bodyLarge,
  typewriter: Boolean = true,
  color: Color = Brand.colors.card,
  edge: Color = Brand.colors.cardBorder,
) {
  val reduce = Brand.reduceMotion
  val grow = remember { Animatable(if (reduce) 1f else 0.6f) }
  LaunchedEffect(Unit) { grow.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 420f)) }
  var shown by remember(text) { mutableIntStateOf(if (reduce || !typewriter) text.length else 0) }
  LaunchedEffect(text) {
    while (shown < text.length) {
      delay(16)
      shown = (shown + 3).coerceAtMost(text.length)
    }
  }
  val tail = 10.dp
  Box(
    modifier
      .graphicsLayer {
        scaleX = grow.value
        scaleY = grow.value
        alpha = ((grow.value - 0.6f) / 0.4f).coerceIn(0f, 1f)
        transformOrigin = TransformOrigin(0f, 0.5f)
      }
      .drawBehind {
        val t = tail.toPx()
        val r = 18.dp.toPx()
        val border = 2.dp.toPx()
        val mid = (size.height / 2).coerceAtMost(28.dp.toPx())
        val bubble = Path().apply { addRoundRect(RoundRect(t, 0f, size.width, size.height, CornerRadius(r))) }
        val pointer =
          Path().apply {
            moveTo(t + r, mid - t * 0.9f)
            lineTo(border / 2, mid)
            lineTo(t + r, mid + t * 0.9f)
            close()
          }
        // One outline, so the border runs round the tail without a seam.
        val outline = Path().apply { op(bubble, pointer, PathOperation.Union) }
        drawPath(outline, color)
        drawPath(outline, edge, style = Stroke(border))
      }
      .padding(start = tail + 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)
      // Read out whole, whatever has been typed so far.
      .clearAndSetSemantics { contentDescription = text }
  ) {
    // The full text sizes the bubble from the start, so it does not grow as the words come in.
    Text(text, style = style, color = Color.Transparent)
    Text(text.take(shown), style = style, color = MaterialTheme.colorScheme.onSurface)
  }
}

/** The mascot with something to say. */
@Composable
fun MascotSays(
  text: String,
  modifier: Modifier = Modifier,
  mood: MascotMood = MascotMood.IDLE,
  mascotSize: Dp = 88.dp,
  style: TextStyle = MaterialTheme.typography.bodyLarge,
  typewriter: Boolean = true,
) {
  Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    Mascot(mood, Modifier.size(mascotSize))
    SpeechBubble(text, Modifier.weight(1f, fill = false), style = style, typewriter = typewriter)
  }
}
