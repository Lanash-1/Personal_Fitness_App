package com.bodyfitness.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.theme.Brand
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The app's springs: lively, with a little overshoot, and quick to settle. */
object Springs {
  fun <T> bouncy(): SpringSpec<T> = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)

  fun <T> snappy(): SpringSpec<T> = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium)

  fun <T> press(): SpringSpec<T> = spring(dampingRatio = 0.5f, stiffness = 900f)
}

/** Shrinks a little while pressed and springs back when let go. */
fun Modifier.pressScale(interactionSource: InteractionSource, pressedScale: Float = 0.96f): Modifier = composed {
  val pressed by interactionSource.collectIsPressedAsState()
  val scale by animateFloatAsState(if (pressed) pressedScale else 1f, Springs.press(), label = "press")
  graphicsLayer {
    scaleX = scale
    scaleY = scale
  }
}

/**
 * Rises and fades into place when it first appears. [index] staggers a column of cards so
 * they arrive one after another. It plays again whenever the screen is opened afresh.
 */
fun Modifier.enter(index: Int = 0): Modifier = composed {
  val reduce = Brand.reduceMotion
  val progress = remember { Animatable(if (reduce) 1f else 0f) }
  LaunchedEffect(Unit) {
    if (progress.value < 1f) {
      delay(index.coerceAtMost(8) * 55L)
      progress.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 260f))
    }
  }
  val rise = with(LocalDensity.current) { 36.dp.toPx() }
  graphicsLayer {
    alpha = progress.value.coerceIn(0f, 1f)
    translationY = (1f - progress.value) * rise
  }
}

/** Grows from nothing with an overshoot, for checks, badges and anything that "lands". */
fun Modifier.popIn(delayMillis: Int = 0): Modifier = composed {
  val reduce = Brand.reduceMotion
  val scale = remember { Animatable(if (reduce) 1f else 0f) }
  LaunchedEffect(Unit) {
    if (scale.value < 1f) {
      delay(delayMillis.toLong())
      scale.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 500f))
    }
  }
  graphicsLayer {
    scaleX = scale.value
    scaleY = scale.value
  }
}

/** A quick side-to-side shake each time [trigger] changes to a new non-null value: "not quite". */
fun Modifier.shake(trigger: Any?): Modifier = composed {
  val reduce = Brand.reduceMotion
  val offset = remember { Animatable(0f) }
  LaunchedEffect(trigger) {
    if (trigger == null || reduce) return@LaunchedEffect
    offset.snapTo(0f)
    offset.animateTo(
      0f,
      keyframes {
        durationMillis = 420
        -14f at 60
        12f at 130
        -9f at 200
        6f at 270
        -3f at 340
      },
    )
  }
  val unit = with(LocalDensity.current) { 1.dp.toPx() }
  graphicsLayer { translationX = offset.value * unit }
}

/**
 * A whole number that counts up to [target] the first time it is shown, and rolls from one
 * value to the next after that. Screen readers only ever meet the settled value in practice.
 */
@Composable
fun animatedCount(target: Int, durationMillis: Int = 900): State<Int> {
  val reduce = Brand.reduceMotion
  val value = remember { Animatable(if (reduce) target.toFloat() else 0f) }
  LaunchedEffect(target, reduce) {
    if (reduce) value.snapTo(target.toFloat()) else value.animateTo(target.toFloat(), tween(durationMillis, easing = FastOutSlowInEasing))
  }
  return remember { DerivedInt(value) }
}

private class DerivedInt(private val source: Animatable<Float, *>) : State<Int> {
  override val value: Int
    get() = source.value.roundToInt()
}

/**
 * A fraction that sweeps from 0 to [target] on first show and glides between later values:
 * the fill of rings and bars.
 */
@Composable
fun animatedFraction(target: Float, durationMillis: Int = 1000, delayMillis: Int = 0): State<Float> {
  val reduce = Brand.reduceMotion
  val value = remember { Animatable(if (reduce) target else 0f) }
  LaunchedEffect(target, reduce) {
    if (reduce) {
      value.snapTo(target)
    } else {
      if (value.value == 0f) delay(delayMillis.toLong())
      value.animateTo(target, tween(durationMillis, easing = FastOutSlowInEasing))
    }
  }
  return value.asState()
}

/** Breathes gently bigger and smaller, to draw the eye to the one thing to do next. */
fun Modifier.pulse(enabled: Boolean = true, amount: Float = 0.035f): Modifier = composed {
  if (!enabled || Brand.reduceMotion) return@composed Modifier
  val beat = rememberInfiniteTransition(label = "pulse")
  val scale by beat.animateFloat(1f, 1f + amount, infiniteRepeatable(tween(850, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "scale")
  graphicsLayer {
    scaleX = scale
    scaleY = scale
  }
}
