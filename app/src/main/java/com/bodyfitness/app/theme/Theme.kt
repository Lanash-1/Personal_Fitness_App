package com.bodyfitness.app.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

internal val LightScheme =
  lightColorScheme(
    primary = LightBodyColors.ember.text,
    onPrimary = Color.White,
    primaryContainer = LightBodyColors.ember.soft,
    onPrimaryContainer = LightBodyColors.ember.onSoft,
    secondary = LightBodyColors.mint.text,
    onSecondary = Color.White,
    secondaryContainer = LightBodyColors.mint.soft,
    onSecondaryContainer = LightBodyColors.mint.onSoft,
    tertiary = LightBodyColors.grape.text,
    onTertiary = Color.White,
    tertiaryContainer = LightBodyColors.grape.soft,
    onTertiaryContainer = LightBodyColors.grape.onSoft,
    error = LightBodyColors.berry.text,
    onError = Color.White,
    errorContainer = LightBodyColors.berry.soft,
    onErrorContainer = LightBodyColors.berry.onSoft,
    background = LightBackground,
    onBackground = LightInk,
    surface = LightBackground,
    onSurface = LightInk,
    surfaceVariant = Color(0xFFF3EDE8),
    onSurfaceVariant = LightMuted,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFFBF6F2),
    surfaceContainerHigh = Color(0xFFF5EFEA),
    surfaceContainerHighest = Color(0xFFEFE8E2),
    surfaceBright = Color.White,
    surfaceDim = Color(0xFFEBE4DE),
    outline = Color(0xFFD6CCC3),
    outlineVariant = LightBodyColors.cardBorder,
    inverseSurface = LightInk,
    inverseOnSurface = Color(0xFFFFF7F2),
    inversePrimary = Color(0xFFFF9A66),
  )

internal val DarkScheme =
  darkColorScheme(
    primary = DarkBodyColors.ember.fill,
    onPrimary = DarkBodyColors.ember.onFill,
    primaryContainer = DarkBodyColors.ember.soft,
    onPrimaryContainer = DarkBodyColors.ember.onSoft,
    secondary = DarkBodyColors.mint.fill,
    onSecondary = DarkBodyColors.mint.onFill,
    secondaryContainer = DarkBodyColors.mint.soft,
    onSecondaryContainer = DarkBodyColors.mint.onSoft,
    tertiary = DarkBodyColors.grape.fill,
    onTertiary = DarkBodyColors.grape.onFill,
    tertiaryContainer = DarkBodyColors.grape.soft,
    onTertiaryContainer = DarkBodyColors.grape.onSoft,
    error = DarkBodyColors.berry.fill,
    onError = DarkBodyColors.berry.onFill,
    errorContainer = DarkBodyColors.berry.soft,
    onErrorContainer = DarkBodyColors.berry.onSoft,
    background = DarkBackground,
    onBackground = DarkInk,
    surface = DarkBackground,
    onSurface = DarkInk,
    surfaceVariant = Color(0xFF22303B),
    onSurfaceVariant = DarkMuted,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color(0xFF0C1217),
    surfaceContainerLow = DarkBodyColors.card,
    surfaceContainer = Color(0xFF1C2731),
    surfaceContainerHigh = Color(0xFF223039),
    surfaceContainerHighest = Color(0xFF293843),
    surfaceBright = Color(0xFF2D3C48),
    surfaceDim = DarkBackground,
    outline = Color(0xFF3A4A58),
    outlineVariant = DarkBodyColors.cardBorder,
    inverseSurface = DarkInk,
    inverseOnSurface = Color(0xFF1B252E),
    inversePrimary = LightBodyColors.ember.text,
  )

private val AppShapes =
  Shapes(
    extraSmall = RoundedCornerShape(14.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
  )

private val LocalBodyColors = staticCompositionLocalOf { LightBodyColors }
private val LocalReduceMotion = staticCompositionLocalOf { false }

/** The parts of the theme Material does not have a place for. */
object Brand {
  val colors: BodyColors
    @Composable @ReadOnlyComposable get() = LocalBodyColors.current

  /**
   * True when the phone is set to remove animations. Looping motion (the mascot, confetti) is
   * then left out altogether, and everything else appears in its final state.
   */
  val reduceMotion: Boolean
    @Composable @ReadOnlyComposable get() = LocalReduceMotion.current
}

private fun animationsOff(context: Context): Boolean =
  Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

@Composable
fun BodyFitnessTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
  val context = LocalContext.current
  val preview = LocalInspectionMode.current
  var reduceMotion by remember { mutableStateOf(!preview && animationsOff(context)) }
  if (!preview) {
    // The setting can change while the app is in the background.
    LifecycleResumeEffect(Unit) {
      reduceMotion = animationsOff(context)
      onPauseOrDispose {}
    }
  }

  CompositionLocalProvider(
    LocalBodyColors provides if (darkTheme) DarkBodyColors else LightBodyColors,
    LocalReduceMotion provides reduceMotion,
  ) {
    MaterialTheme(colorScheme = if (darkTheme) DarkScheme else LightScheme, typography = Typography, shapes = AppShapes, content = content)
  }
}
