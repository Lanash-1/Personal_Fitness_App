package com.bodyfitness.app.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.bodyfitness.app.R

/**
 * Nunito, a rounded typeface (SIL Open Font License, see assets/licenses). One variable font
 * file carries every weight, which keeps the app smaller than a file per weight.
 */
@OptIn(ExperimentalTextApi::class)
private fun nunito(weight: Int) =
  Font(R.font.nunito, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val Nunito = FontFamily(nunito(400), nunito(500), nunito(600), nunito(700), nunito(800), nunito(900))

private fun style(size: Int, line: Int, weight: Int, spacing: TextUnit = 0.sp) =
  TextStyle(fontFamily = Nunito, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing)

/** Heavy, friendly headings and numbers; body text a touch bolder than usual, which Nunito needs to read well. */
val Typography =
  Typography(
    displayLarge = style(54, 60, 900),
    displayMedium = style(44, 52, 900),
    displaySmall = style(36, 44, 900),
    headlineLarge = style(32, 40, 900),
    headlineMedium = style(28, 36, 800),
    headlineSmall = style(24, 32, 800),
    titleLarge = style(22, 28, 800),
    titleMedium = style(17, 24, 800),
    titleSmall = style(15, 20, 700),
    bodyLarge = style(16, 24, 600),
    bodyMedium = style(14, 20, 600),
    bodySmall = style(13, 18, 600),
    labelLarge = style(15, 20, 800),
    labelMedium = style(13, 16, 700),
    labelSmall = style(12, 16, 700),
  )

/** The label of a chunky button: capitals with a little air between them. */
val ButtonLabel = style(16, 20, 800, 0.8.sp)
