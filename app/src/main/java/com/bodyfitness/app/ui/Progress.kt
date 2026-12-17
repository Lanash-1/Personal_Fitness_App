package com.bodyfitness.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.theme.Brand

/**
 * A ring that fills clockwise from the top, sweeping in when first shown. Past 1 the extra is
 * drawn as a second lap in [overColor], so going over a target is visible at a glance.
 *
 * Decorative: say what it shows in the content or in the caller's semantics.
 */
@Composable
fun ProgressRing(
  progress: Float,
  modifier: Modifier = Modifier,
  color: Color = Brand.colors.ember.fill,
  overColor: Color = Brand.colors.berry.fill,
  trackColor: Color = Brand.colors.track,
  stroke: Dp = 14.dp,
  delayMillis: Int = 150,
  /** False for a ring the caller already moves every frame, such as a countdown. */
  animate: Boolean = true,
  content: @Composable BoxScope.() -> Unit = {},
) {
  val target = progress.coerceIn(0f, 2f)
  val swept by animatedFraction(target, durationMillis = 1100, delayMillis = delayMillis)
  val shown = if (animate) swept else target
  Box(modifier, contentAlignment = Alignment.Center) {
    Canvas(Modifier.fillMaxSize()) {
      val width = stroke.toPx()
      val arcSize = Size(size.minDimension - width, size.minDimension - width)
      val topLeft = Offset((size.width - arcSize.width) / 2, (size.height - arcSize.height) / 2)
      val style = Stroke(width, cap = StrokeCap.Round)
      drawArc(trackColor, 0f, 360f, false, topLeft, arcSize, style = Stroke(width))
      val first = shown.coerceAtMost(1f)
      if (first > 0f) drawArc(color, -90f, 360f * first, false, topLeft, arcSize, style = style)
      val over = (shown - 1f).coerceIn(0f, 1f)
      if (over > 0f) drawArc(overColor, -90f, 360f * over, false, topLeft, arcSize, style = style)
    }
    content()
  }
}

/**
 * A thick rounded bar that fills from the left, with a soft highlight along its top: the
 * progress bar of games and lessons.
 */
@Composable
fun ChunkyBar(
  progress: Float,
  modifier: Modifier = Modifier,
  color: Color = Brand.colors.ember.fill,
  trackColor: Color = Brand.colors.track,
  height: Dp = 14.dp,
  delayMillis: Int = 150,
) {
  val shown by animatedFraction(progress.coerceIn(0f, 1f), durationMillis = 900, delayMillis = delayMillis)
  Canvas(modifier.fillMaxWidth().height(height)) {
    val radius = CornerRadius(size.height / 2)
    drawRoundRect(trackColor, cornerRadius = radius)
    if (shown <= 0f) return@Canvas
    // Never narrower than it is tall, so a sliver still reads as a rounded bar.
    val width = (size.width * shown).coerceAtLeast(size.height)
    drawRoundRect(color, size = Size(width, size.height), cornerRadius = radius)
    val shine = size.height * 0.28f
    val inset = size.height * 0.3f
    if (width > inset * 2 + shine) {
      drawRoundRect(
        Color.White.copy(alpha = 0.3f),
        topLeft = Offset(inset, size.height * 0.2f),
        size = Size(width - inset * 2, shine),
        cornerRadius = CornerRadius(shine / 2),
      )
    }
  }
}
