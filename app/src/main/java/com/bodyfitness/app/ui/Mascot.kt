package com.bodyfitness.app.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.bodyfitness.app.theme.Brand
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.isActive

/** What the mascot is doing. */
enum class MascotMood {
  /** Breathing gently and blinking: the default. */
  IDLE,

  /** Hopping with a big smile: something went well. */
  HAPPY,

  /** Jumping with both arms up: a workout finished, a plan made. */
  CHEER,

  /** Head tilted, looking up, thought bubbles: the coach is writing. */
  THINKING,

  /** Waving hello. */
  WAVE,

  /** Eyes shut, slow breathing, floating Zs: nothing here yet. */
  SLEEPY,

  /** Brows up, a wobbly mouth: something went wrong. */
  WORRIED,
}

/** The pose a mood moves towards; the body glides from one pose to the next. */
private class Pose(
  val armL: Float,
  val armR: Float,
  val tilt: Float,
  val hop: Float,
  val lookX: Float,
  val lookY: Float,
)

private fun poseOf(mood: MascotMood) =
  when (mood) {
    MascotMood.IDLE -> Pose(armL = 18f, armR = 18f, tilt = 0f, hop = 0f, lookX = 0f, lookY = 0f)
    MascotMood.HAPPY -> Pose(armL = 62f, armR = 62f, tilt = 0f, hop = 5f, lookX = 0f, lookY = 0f)
    MascotMood.CHEER -> Pose(armL = 150f, armR = 150f, tilt = 0f, hop = 11f, lookX = 0f, lookY = 0f)
    MascotMood.THINKING -> Pose(armL = 14f, armR = 118f, tilt = 7f, hop = 0f, lookX = 1.6f, lookY = -2.2f)
    MascotMood.WAVE -> Pose(armL = 18f, armR = 140f, tilt = -3f, hop = 0f, lookX = 0f, lookY = 0f)
    MascotMood.SLEEPY -> Pose(armL = 8f, armR = 8f, tilt = -4f, hop = 0f, lookX = 0f, lookY = 0f)
    MascotMood.WORRIED -> Pose(armL = 32f, armR = 32f, tilt = 0f, hop = 0f, lookX = 0f, lookY = 1.6f)
  }

/**
 * The app's mascot: a cheerful kettlebell, drawn and animated in code. It is decorative unless
 * given a [contentDescription]. With animations turned off on the phone it holds still.
 */
@Composable
fun Mascot(mood: MascotMood, modifier: Modifier = Modifier, contentDescription: String? = null) {
  val colors = Brand.colors
  val reduce = Brand.reduceMotion
  val pose = poseOf(mood)
  val springy = spring<Float>(dampingRatio = 0.5f, stiffness = Spring.StiffnessLow)
  val armL by animateFloatAsState(pose.armL, springy, label = "armL")
  val armR by animateFloatAsState(pose.armR, springy, label = "armR")
  val tilt by animateFloatAsState(pose.tilt, springy, label = "tilt")
  val hop by animateFloatAsState(pose.hop, springy, label = "hop")
  val lookX by animateFloatAsState(pose.lookX, springy, label = "lookX")
  val lookY by animateFloatAsState(pose.lookY, springy, label = "lookY")

  // Seconds since it appeared. Read only while drawing, so time passing redraws the picture
  // without recomposing anything.
  val clock = remember { mutableFloatStateOf(0f) }
  if (!reduce) {
    LaunchedEffect(Unit) {
      val start = withFrameNanos { it }
      while (isActive) withFrameNanos { now -> clock.floatValue = (now - start) / 1_000_000_000f }
    }
  }

  val paths = remember { MascotPaths() }
  val ink = Color(0xFF2A1A12)
  val shadow = if (colors.isDark) Color.Black.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.10f)
  val extra = colors.grape.fill
  val sleepInk = colors.sky.text
  val sparkle = colors.sun.fill

  Canvas(modifier.then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier)) {
    val t = clock.floatValue
    val unit = size.minDimension / 100f
    val left = (size.width - 100f * unit) / 2f
    val top = (size.height - 100f * unit) / 2f

    // Motion worked out from the clock.
    val hopRate = if (mood == MascotMood.CHEER) 1.5f else 1.25f
    val phase = if (hop > 0.1f) abs(sin(PI.toFloat() * t * hopRate)) else 0f
    val lift = hop * phase
    val grounded = (1f - phase).pow(6)
    val squash = if (hop > 0.1f) grounded * 0.07f else 0f
    val breathRate = if (mood == MascotMood.SLEEPY) 0.3f else 0.42f
    val breath = sin(2f * PI.toFloat() * t * breathRate) * (if (mood == MascotMood.SLEEPY) 0.025f else 0.014f)
    val stretchX = 1f + squash - breath * 0.6f
    val stretchY = 1f - squash + breath
    val sway = when (mood) {
      MascotMood.THINKING -> sin(2f * PI.toFloat() * t * 0.5f) * 2f
      MascotMood.IDLE -> sin(2f * PI.toFloat() * t * 0.25f) * 1.2f
      else -> 0f
    }
    val shiver = if (mood == MascotMood.WORRIED) sin(2f * PI.toFloat() * t * 7f) * 0.5f else 0f
    val wave = when (mood) {
      MascotMood.WAVE -> sin(2f * PI.toFloat() * t * 2.2f) * 28f
      MascotMood.CHEER -> sin(2f * PI.toFloat() * t * 3f) * 14f
      MascotMood.HAPPY -> sin(2f * PI.toFloat() * t * 2.5f) * 10f
      else -> sin(2f * PI.toFloat() * t * 0.42f) * 4f
    }
    val blinkAt = t % 3.6f
    val eyesOpen = if (reduce || blinkAt < 3.45f) 1f else 0.1f

    withTransform({
      translate(left, top)
      scale(unit, unit, pivot = Offset.Zero)
    }) {
      // The shadow stays on the ground and shrinks as the body leaves it.
      val shrink = 1f - lift / 28f
      drawOval(shadow, topLeft = Offset(50f - 22f * shrink, 95.5f), size = Size(44f * shrink, 4.5f))

      withTransform({
        translate(shiver, -lift)
        rotate(tilt + sway, pivot = Offset(50f, 92f))
        scale(stretchX, stretchY, pivot = Offset(50f, 94f))
      }) {
        // Arms first, so the shoulders tuck in behind the body.
        arm(Offset(24f, 64f), armL + if (mood == MascotMood.WAVE) 0f else wave, left = true, colors.mascotLimb)
        arm(Offset(76f, 64f), armR + wave, left = false, colors.mascotLimb)
        // Feet, half hidden under the base.
        drawOval(colors.mascotLimb, topLeft = Offset(32f, 88.5f), size = Size(15f, 7f))
        drawOval(colors.mascotLimb, topLeft = Offset(53f, 88.5f), size = Size(15f, 7f))
        // Handle.
        drawPath(paths.handle, colors.mascotDark, style = Stroke(width = 9f, cap = StrokeCap.Round))
        drawPath(paths.handleShine, colors.mascotLight.copy(alpha = 0.7f), style = Stroke(width = 2.4f, cap = StrokeCap.Round))
        // Body.
        val body = Brush.verticalGradient(listOf(colors.mascotLight, colors.mascotDark), startY = 30f, endY = 92f)
        drawPath(paths.bell, body)
        drawRoundRect(colors.mascotDark, topLeft = Offset(34f, 85f), size = Size(32f, 7f), cornerRadius = CornerRadius(3.5f))
        // Shine.
        rotate(-24f, pivot = Offset(36f, 44f)) { drawOval(Color.White.copy(alpha = 0.38f), topLeft = Offset(29f, 40f), size = Size(15f, 8f)) }
        drawCircle(Color.White.copy(alpha = 0.38f), radius = 1.8f, center = Offset(28.5f, 52f))
        face(mood, eyesOpen, lookX, lookY, ink, paths)
      }

      when (mood) {
        MascotMood.THINKING -> for (i in 0..2) {
          val pulse = max(0f, sin(2f * PI.toFloat() * (t * 0.9f - i * 0.22f)))
          val center = listOf(Offset(79f, 31f), Offset(86f, 21f), Offset(94f, 10f))[i]
          drawCircle(extra.copy(alpha = 0.35f + 0.65f * pulse), radius = 2.2f + i * 0.9f, center = center)
        }
        MascotMood.SLEEPY -> for (i in 0..1) {
          val p = (t * 0.35f + i * 0.5f) % 1f
          val s = 4.5f + p * 4f
          val x = 72f + p * 14f
          val y = 30f - p * 22f
          val z = Path().apply {
            moveTo(x, y)
            lineTo(x + s, y)
            lineTo(x, y + s)
            lineTo(x + s, y + s)
          }
          drawPath(z, sleepInk.copy(alpha = if (reduce) 1f else sin(PI.toFloat() * p)), style = Stroke(width = 1.8f, cap = StrokeCap.Round))
        }
        MascotMood.CHEER -> {
          val spots = listOf(Offset(12f, 30f), Offset(88f, 26f), Offset(8f, 66f), Offset(92f, 62f))
          spots.forEachIndexed { i, at ->
            val twinkle = if (reduce) 1f else 0.4f + 0.6f * abs(sin(2f * PI.toFloat() * (t * 0.8f + i * 0.25f)))
            star(at, 4.5f * twinkle, sparkle)
          }
        }
        else -> Unit
      }
    }
  }
}

/** Shapes that never change, built once. In the mascot's own 100 × 100 space. */
private class MascotPaths {
  val bell: Path =
    Path().apply {
      val round = Path().apply { addOval(Rect(19f, 31f, 81f, 93f)) }
      val cut = Path().apply { addRect(Rect(0f, 0f, 100f, 90f)) }
      op(round, cut, PathOperation.Intersect)
    }
  val handle: Path =
    Path().apply {
      moveTo(31f, 44f)
      cubicTo(26f, 7f, 74f, 7f, 69f, 44f)
    }
  val handleShine: Path =
    Path().apply {
      moveTo(34f, 30f)
      cubicTo(35f, 18f, 44f, 14.5f, 50f, 14.5f)
    }
  val mouthOpen: Path =
    Path().apply {
      moveTo(44f, 71f)
      quadraticTo(50f, 83f, 56f, 71f)
      close()
    }
  val mouthBig: Path =
    Path().apply {
      moveTo(42f, 70f)
      quadraticTo(50f, 89f, 58f, 70f)
      close()
    }
}

private fun DrawScope.arm(shoulder: Offset, degrees: Float, left: Boolean, color: Color) {
  val radians = degrees / 180f * PI.toFloat()
  val dx = sin(radians) * 15f * if (left) -1f else 1f
  val dy = cos(radians) * 15f
  drawLine(color, shoulder, Offset(shoulder.x + dx, shoulder.y + dy), strokeWidth = 8f, cap = StrokeCap.Round)
}

private fun DrawScope.star(center: Offset, radius: Float, color: Color) {
  val inner = radius * 0.35f
  val path = Path()
  for (i in 0 until 8) {
    val r = if (i % 2 == 0) radius else inner
    val a = PI.toFloat() / 4f * i - PI.toFloat() / 2f
    val x = center.x + cos(a) * r
    val y = center.y + sin(a) * r
    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
  }
  path.close()
  drawPath(path, color)
}

private fun DrawScope.face(mood: MascotMood, eyesOpen: Float, lookX: Float, lookY: Float, ink: Color, paths: MascotPaths) {
  val line = Stroke(width = 2.8f, cap = StrokeCap.Round)
  val eyes = listOf(Offset(40f, 63f), Offset(60f, 63f))

  // Cheeks.
  val blush = Color(0xFFFF5C7A).copy(alpha = 0.45f)
  drawOval(blush, topLeft = Offset(26f, 69.5f), size = Size(10f, 5.5f))
  drawOval(blush, topLeft = Offset(64f, 69.5f), size = Size(10f, 5.5f))

  // Eyes.
  when {
    mood == MascotMood.HAPPY || mood == MascotMood.CHEER ->
      for (eye in eyes) {
        val arc = Path().apply {
          moveTo(eye.x - 5f, eye.y + 2f)
          quadraticTo(eye.x, eye.y - 6f, eye.x + 5f, eye.y + 2f)
        }
        drawPath(arc, ink, style = line)
      }
    mood == MascotMood.SLEEPY || eyesOpen < 0.3f ->
      for (eye in eyes) {
        val arc = Path().apply {
          moveTo(eye.x - 5f, eye.y)
          quadraticTo(eye.x, eye.y + if (mood == MascotMood.SLEEPY) 4f else 1.5f, eye.x + 5f, eye.y)
        }
        drawPath(arc, ink, style = line)
      }
    else ->
      for (eye in eyes) {
        drawOval(Color.White, topLeft = Offset(eye.x - 6f, eye.y - 7f * eyesOpen), size = Size(12f, 14f * eyesOpen))
        val pupil = Offset(eye.x + lookX, eye.y + lookY + 0.5f)
        drawCircle(ink, radius = 3.9f, center = pupil)
        drawCircle(Color.White, radius = 1.35f, center = Offset(pupil.x + 1.3f, pupil.y - 1.5f))
      }
  }

  // Brows, for the moods that need them.
  when (mood) {
    MascotMood.WORRIED -> {
      drawLine(ink, Offset(34f, 55f), Offset(44f, 52f), strokeWidth = 2.4f, cap = StrokeCap.Round)
      drawLine(ink, Offset(56f, 52f), Offset(66f, 55f), strokeWidth = 2.4f, cap = StrokeCap.Round)
    }
    MascotMood.THINKING -> {
      drawLine(ink, Offset(35f, 54.5f), Offset(44f, 54.5f), strokeWidth = 2.4f, cap = StrokeCap.Round)
      drawLine(ink, Offset(56f, 52f), Offset(65f, 50.5f), strokeWidth = 2.4f, cap = StrokeCap.Round)
    }
    else -> Unit
  }

  // Mouth.
  val mouthColor = Color(0xFF5A1A0A)
  val tongue = Color(0xFFFF7A8A)
  when (mood) {
    MascotMood.IDLE, MascotMood.WAVE -> {
      val smile = Path().apply {
        moveTo(45f, 72f)
        quadraticTo(50f, 77.5f, 55f, 72f)
      }
      drawPath(smile, ink, style = line)
    }
    MascotMood.HAPPY -> {
      drawPath(paths.mouthOpen, mouthColor)
      clipPath(paths.mouthOpen) { drawCircle(tongue, radius = 3.4f, center = Offset(50f, 79.5f)) }
    }
    MascotMood.CHEER -> {
      drawPath(paths.mouthBig, mouthColor)
      clipPath(paths.mouthBig) { drawCircle(tongue, radius = 4.5f, center = Offset(50f, 84f)) }
    }
    MascotMood.THINKING -> drawOval(mouthColor, topLeft = Offset(50f, 72.5f), size = Size(5f, 4f))
    MascotMood.SLEEPY -> drawOval(mouthColor, topLeft = Offset(47.5f, 72.5f), size = Size(5f, 4.5f))
    MascotMood.WORRIED -> {
      val wobble = Path().apply {
        moveTo(44f, 76f)
        quadraticTo(47f, 73f, 50f, 75.5f)
        quadraticTo(53f, 78f, 56f, 75f)
      }
      drawPath(wobble, ink, style = line)
    }
  }
}
