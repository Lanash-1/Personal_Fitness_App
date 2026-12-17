package com.bodyfitness.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import com.bodyfitness.app.theme.Brand
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

private class Piece(
  val angle: Float,
  val speed: Float,
  val spin: Float,
  val spinStart: Float,
  val flutter: Float,
  val flutterPhase: Float,
  val flip: Float,
  val width: Float,
  val height: Float,
  val round: Boolean,
  val color: Color,
  val originX: Float,
)

private const val SECONDS = 3.4f
private const val DRAG = 1.7f

/**
 * A burst of paper confetti that shoots up from the middle of the screen and drifts down.
 * It plays once each time [key] changes, and draws nothing when animations are off.
 * Purely decorative: it takes no touches.
 */
@Composable
fun Confetti(modifier: Modifier = Modifier, key: Any = Unit, pieces: Int = 160) {
  if (Brand.reduceMotion) return
  val colors = Brand.colors
  val palette = listOf(colors.ember.fill, colors.mint.fill, colors.sky.fill, colors.grape.fill, colors.sun.fill, colors.berry.fill)
  val density = LocalDensity.current.density
  val bits =
    remember(key) {
      val random = Random(key.hashCode())
      List(pieces) {
        Piece(
          // Mostly upwards, fanned out to both sides.
          angle = (-90f + (random.nextFloat() - 0.5f) * 150f) / 180f * PI.toFloat(),
          speed = 0.55f + random.nextFloat() * 0.85f,
          spin = (random.nextFloat() - 0.5f) * 720f,
          spinStart = random.nextFloat() * 360f,
          flutter = (6f + random.nextFloat() * 10f) * density,
          flutterPhase = random.nextFloat() * 6.28f,
          flip = 4f + random.nextFloat() * 8f,
          width = (6f + random.nextFloat() * 6f) * density,
          height = (3f + random.nextFloat() * 3f) * density,
          round = random.nextFloat() < 0.25f,
          color = palette[random.nextInt(palette.size)],
          originX = 0.5f + (random.nextFloat() - 0.5f) * 0.2f,
        )
      }
    }
  val time = remember(key) { Animatable(0f) }
  LaunchedEffect(key) { time.animateTo(SECONDS, tween((SECONDS * 1000).toInt(), easing = LinearEasing)) }

  Canvas(modifier) {
    val t = time.value
    if (t <= 0f || t >= SECONDS) return@Canvas
    val gravity = size.height * 1.5f
    // How far a piece has travelled under drag, and the pull of gravity against that drag.
    val travelled = (1f - exp(-DRAG * t)) / DRAG
    val fallen = gravity / DRAG * (t - travelled)
    val fade = ((SECONDS - t) / 0.7f).coerceIn(0f, 1f)
    for (bit in bits) {
      val v = bit.speed * size.height * 1.6f
      val x = size.width * bit.originX + cos(bit.angle) * v * travelled + sin(t * 3f + bit.flutterPhase) * bit.flutter
      val y = size.height * 0.34f + sin(bit.angle) * v * travelled + fallen
      if (y > size.height + 40f) continue
      val center = Offset(x, y)
      val color = bit.color.copy(alpha = fade)
      withTransform({
        rotate(bit.spinStart + bit.spin * t, pivot = center)
        scale(1f, cos(t * bit.flip + bit.flutterPhase), pivot = center)
      }) {
        if (bit.round) {
          drawCircle(color, radius = bit.height, center = center)
        } else {
          drawRect(color, topLeft = Offset(x - bit.width / 2, y - bit.height / 2), size = Size(bit.width, bit.height))
        }
      }
    }
  }
}
