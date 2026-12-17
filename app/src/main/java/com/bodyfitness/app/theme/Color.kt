package com.bodyfitness.app.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * One colour of the brand, in the forms the app uses it.
 *
 * @property fill the face of a chunky button or a coloured card.
 * @property lip the darker edge under [fill] that makes it look pressable.
 * @property onFill text and icons on [fill].
 * @property soft a pale tint, for backgrounds and selected states.
 * @property onSoft text and icons on [soft].
 * @property text this colour as text on the page, dark enough to read.
 */
@Immutable
data class Accent(val fill: Color, val lip: Color, val onFill: Color, val soft: Color, val onSoft: Color, val text: Color)

/**
 * The fixed brand palette. Bright and the same on every phone, rather than taken from the
 * wallpaper: the app's look depends on these exact colours sitting next to each other.
 */
@Immutable
data class BodyColors(
  /** The brand colour: main actions, training, the mascot. */
  val ember: Accent,
  /** Done, success, food. */
  val mint: Accent,
  /** Information and activity. */
  val sky: Accent,
  /** The coach. */
  val grape: Accent,
  /** Celebrations and highlights. */
  val sun: Accent,
  /** Over target and warnings. */
  val berry: Accent,
  val protein: Color,
  val carbs: Color,
  val fat: Color,
  /** The face of an ordinary card. */
  val card: Color,
  /** The border and lip of an ordinary card. */
  val cardBorder: Color,
  /** The empty part of a progress ring or bar. */
  val track: Color,
  /** Controls that are switched off or not available yet. */
  val disabled: Color,
  val onDisabled: Color,
  /** The mascot's body, light to dark, and its limbs. */
  val mascotLight: Color,
  val mascotDark: Color,
  val mascotLimb: Color,
  val isDark: Boolean,
)

internal val LightBodyColors =
  BodyColors(
    ember = Accent(Color(0xFFE8560F), Color(0xFFB54208), Color.White, Color(0xFFFFE9DC), Color(0xFF6E2600), Color(0xFFC94A12)),
    mint = Accent(Color(0xFF1C9E5C), Color(0xFF13753F), Color.White, Color(0xFFDDF6E8), Color(0xFF0B4D2A), Color(0xFF14804A)),
    sky = Accent(Color(0xFF1A7FD9), Color(0xFF1361A8), Color.White, Color(0xFFDDEEFF), Color(0xFF0B3D6B), Color(0xFF1565B8)),
    grape = Accent(Color(0xFF6A4DFF), Color(0xFF4F33D1), Color.White, Color(0xFFECE7FF), Color(0xFF2E1A8F), Color(0xFF5A3EE0)),
    sun = Accent(Color(0xFFFFC531), Color(0xFFDDA000), Color(0xFF3D2A00), Color(0xFFFFF4D1), Color(0xFF5C4200), Color(0xFF8A6200)),
    berry = Accent(Color(0xFFD42F53), Color(0xFFA51F3E), Color.White, Color(0xFFFFE3E9), Color(0xFF7A0F2A), Color(0xFFC2213F)),
    protein = Color(0xFF1A7FD9),
    carbs = Color(0xFFF2A100),
    fat = Color(0xFFD42F53),
    card = Color.White,
    cardBorder = Color(0xFFECE4DD),
    track = Color(0xFFF1EBE5),
    disabled = Color(0xFFE9E3DE),
    onDisabled = Color(0xFF9A928B),
    mascotLight = Color(0xFFFFA165),
    mascotDark = Color(0xFFEE5E1B),
    mascotLimb = Color(0xFFC94A12),
    isDark = false,
  )

internal val DarkBodyColors =
  BodyColors(
    ember = Accent(Color(0xFFFF8A4C), Color(0xFFC25F2A), Color(0xFF2A1205), Color(0xFF3A2418), Color(0xFFFFC9A8), Color(0xFFFF8A4C)),
    mint = Accent(Color(0xFF3DD68C), Color(0xFF23A065), Color(0xFF052614), Color(0xFF12301F), Color(0xFFA8F0C9), Color(0xFF3DD68C)),
    sky = Accent(Color(0xFF4DA8FF), Color(0xFF2B7FCC), Color(0xFF041D33), Color(0xFF11283D), Color(0xFFB5DAFF), Color(0xFF4DA8FF)),
    grape = Accent(Color(0xFF9C87FF), Color(0xFF6F57E0), Color(0xFF160A4D), Color(0xFF231C42), Color(0xFFD3CAFF), Color(0xFFB0A0FF)),
    sun = Accent(Color(0xFFFFCF4D), Color(0xFFD6A21E), Color(0xFF2E2000), Color(0xFF352B10), Color(0xFFFFE7A3), Color(0xFFFFCF4D)),
    berry = Accent(Color(0xFFFF6B88), Color(0xFFCC4762), Color(0xFF33030F), Color(0xFF3A1820), Color(0xFFFFC2CE), Color(0xFFFF6B88)),
    protein = Color(0xFF4DA8FF),
    carbs = Color(0xFFFFC23D),
    fat = Color(0xFFFF6B88),
    card = Color(0xFF18222B),
    cardBorder = Color(0xFF2A3846),
    track = Color(0xFF2A3846),
    disabled = Color(0xFF26323D),
    onDisabled = Color(0xFF6E7D89),
    mascotLight = Color(0xFFFFA165),
    mascotDark = Color(0xFFEE5E1B),
    mascotLimb = Color(0xFFC94A12),
    isDark = true,
  )

// The Material roles, filled from the palette so stock components fit in.
internal val LightBackground = Color(0xFFFFFBF7)
internal val LightInk = Color(0xFF2D2926)
internal val LightMuted = Color(0xFF6E6762)
internal val DarkBackground = Color(0xFF11181F)
internal val DarkInk = Color(0xFFF2F5F7)
internal val DarkMuted = Color(0xFF9FADB8)
