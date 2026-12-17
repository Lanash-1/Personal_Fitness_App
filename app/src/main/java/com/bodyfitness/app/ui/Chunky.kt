package com.bodyfitness.app.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.theme.Accent
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.theme.ButtonLabel

/** How a chunky button is painted. */
enum class ChunkyStyle {
  /** Solid colour: the one main action on a screen. */
  FILLED,

  /** A white face with a coloured label: the other actions. */
  OUTLINE,

  /** A pale tint: actions that sit inside a card. */
  SOFT,
}

private val LIP = 4.dp

/**
 * The app's button: a rounded face over a darker lip, that sinks onto the lip when pressed and
 * springs back, with a tap of haptics. The look of a key you want to press.
 */
@Composable
fun ChunkyButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  accent: Accent = Brand.colors.ember,
  style: ChunkyStyle = ChunkyStyle.FILLED,
  enabled: Boolean = true,
  icon: ImageVector? = null,
  compact: Boolean = false,
) {
  val colors = Brand.colors
  val face: Color
  val lip: Color
  val content: Color
  var border: Color? = null
  when {
    !enabled -> {
      face = colors.disabled
      lip = colors.disabled
      content = colors.onDisabled
    }
    style == ChunkyStyle.FILLED -> {
      face = accent.fill
      lip = accent.lip
      content = accent.onFill
    }
    style == ChunkyStyle.OUTLINE -> {
      face = colors.card
      lip = colors.cardBorder
      content = accent.text
      border = colors.cardBorder
    }
    else -> {
      face = accent.soft
      lip = accent.fill.copy(alpha = 0.35f)
      content = accent.onSoft
    }
  }
  ChunkySurface(
    onClick = onClick,
    face = face,
    lip = lip,
    border = border,
    enabled = enabled,
    shape = RoundedCornerShape(if (compact) 14.dp else 16.dp),
    modifier = modifier.heightIn(min = if (compact) 48.dp else 56.dp),
    contentPadding = PaddingValues(horizontal = if (compact) 16.dp else 20.dp),
  ) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
      if (icon != null) Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
      Text(
        text.uppercase(),
        style = if (compact) ButtonLabel.copy(fontSize = ButtonLabel.fontSize * 0.88f) else ButtonLabel,
        color = content,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
      )
    }
  }
}

/** A square chunky button holding an icon or a short symbol, such as the − and + of a stepper. */
@Composable
fun ChunkyIconButton(
  onClick: () -> Unit,
  contentDescription: String,
  modifier: Modifier = Modifier,
  accent: Accent = Brand.colors.ember,
  style: ChunkyStyle = ChunkyStyle.OUTLINE,
  enabled: Boolean = true,
  size: Dp = 52.dp,
  content: @Composable () -> Unit,
) {
  val colors = Brand.colors
  val (face, lip, tint) =
    when {
      !enabled -> Triple(colors.disabled, colors.disabled, colors.onDisabled)
      style == ChunkyStyle.FILLED -> Triple(accent.fill, accent.lip, accent.onFill)
      style == ChunkyStyle.SOFT -> Triple(accent.soft, accent.fill.copy(alpha = 0.35f), accent.onSoft)
      else -> Triple(colors.card, colors.cardBorder, accent.text)
    }
  ChunkySurface(
    onClick = onClick,
    face = face,
    lip = lip,
    border = if (style == ChunkyStyle.OUTLINE && enabled) colors.cardBorder else null,
    enabled = enabled,
    shape = RoundedCornerShape(size * 0.3f),
    modifier = modifier.size(width = size, height = size + LIP),
    contentPadding = PaddingValues(0.dp),
    contentDescription = contentDescription,
  ) {
    CompositionLocalProvider(LocalContentColor provides tint) { content() }
  }
}

/** The face-over-lip mechanics shared by the chunky controls. */
@Composable
private fun ChunkySurface(
  onClick: () -> Unit,
  face: Color,
  lip: Color,
  border: Color?,
  enabled: Boolean,
  shape: RoundedCornerShape,
  modifier: Modifier,
  contentPadding: PaddingValues,
  contentDescription: String? = null,
  content: @Composable () -> Unit,
) {
  val interaction = remember { MutableInteractionSource() }
  val pressed by interaction.collectIsPressedAsState()
  val sink by animateDpAsState(if (pressed && enabled) LIP else 0.dp, Springs.press(), label = "sink")
  val haptics = LocalHapticFeedback.current

  Box(
    modifier
      .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        onClick()
      }
      .then(if (contentDescription != null) Modifier.clearAndSetSemantics { this.contentDescription = contentDescription } else Modifier),
    // The face fills whatever size the caller asked for, less the lip.
    propagateMinConstraints = true,
  ) {
    // The lip: the same shape, sitting LIP lower.
    Box(Modifier.matchParentSize().padding(top = LIP).background(lip, shape))
    // The face, which sinks onto the lip while pressed.
    Box(
      Modifier.padding(bottom = LIP)
        .offset(y = sink)
        .background(face, shape)
        .then(if (border != null) Modifier.border(BorderStroke(2.dp, border), shape) else Modifier)
        .padding(contentPadding),
      contentAlignment = Alignment.Center,
    ) {
      content()
    }
  }
}

/**
 * A card with the app's chunky edge: a light border that is thicker along the bottom. Pass
 * [onClick] to make the whole card a button that squishes when pressed.
 *
 * @param color the face; [Brand] accents make a bold, coloured card.
 * @param edge the border and lip.
 */
@Composable
fun ChunkyCard(
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
  onClickLabel: String? = null,
  color: Color = Brand.colors.card,
  edge: Color = Brand.colors.cardBorder,
  contentColor: Color = MaterialTheme.colorScheme.onSurface,
  contentPadding: PaddingValues = PaddingValues(16.dp),
  verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(8.dp),
  content: @Composable ColumnScope.() -> Unit,
) {
  val interaction = remember { MutableInteractionSource() }
  val clickable =
    if (onClick != null) {
      Modifier.pressScale(interaction, 0.97f).clickable(interactionSource = interaction, indication = null, role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
    } else {
      Modifier
    }
  val radius = 20.dp
  Column(
    modifier
      .then(clickable)
      .drawBehind {
        val r = radius.toPx()
        val b = 2.dp.toPx()
        val lip = LIP.toPx()
        drawRoundRect(edge, cornerRadius = CornerRadius(r))
        drawRoundRect(color, topLeft = Offset(b, b), size = Size(size.width - 2 * b, size.height - b - lip), cornerRadius = CornerRadius(r - b))
      }
      .padding(start = 2.dp, top = 2.dp, end = 2.dp, bottom = LIP)
      .padding(contentPadding),
    verticalArrangement = verticalArrangement,
  ) {
    CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
  }
}

/** A coloured card in one of the brand accents, with text in the matching colour. */
@Composable
fun AccentCard(
  accent: Accent,
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null,
  onClickLabel: String? = null,
  soft: Boolean = false,
  contentPadding: PaddingValues = PaddingValues(16.dp),
  verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(8.dp),
  content: @Composable ColumnScope.() -> Unit,
) {
  ChunkyCard(
    modifier = modifier,
    onClick = onClick,
    onClickLabel = onClickLabel,
    color = if (soft) accent.soft else accent.fill,
    edge = if (soft) accent.fill.copy(alpha = 0.3f) else accent.lip,
    contentColor = if (soft) accent.onSoft else accent.onFill,
    contentPadding = contentPadding,
    verticalArrangement = verticalArrangement,
    content = content,
  )
}

/** A small rounded label, such as "Next" or "In progress". */
@Composable
fun Pill(text: String, accent: Accent, modifier: Modifier = Modifier, filled: Boolean = false) {
  Box(
    modifier.background(if (filled) accent.fill else accent.soft, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
  ) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = if (filled) accent.onFill else accent.onSoft)
  }
}

/** A row's leading badge: an icon on a rounded square of tint. */
@Composable
fun IconBadge(icon: ImageVector, accent: Accent, modifier: Modifier = Modifier, size: Dp = 44.dp, filled: Boolean = false) {
  Box(
    modifier.size(size).background(if (filled) accent.fill else accent.soft, RoundedCornerShape(size * 0.32f)),
    contentAlignment = Alignment.Center,
  ) {
    Icon(icon, contentDescription = null, tint = if (filled) accent.onFill else accent.text, modifier = Modifier.size(size * 0.55f))
  }
}

/** The small grey heading above a group: "TRAINING", "MEASUREMENTS". */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
  Text(text.uppercase(), style = MaterialTheme.typography.labelMedium.copy(letterSpacing = MaterialTheme.typography.labelMedium.letterSpacing), color = color, modifier = modifier)
}

/** A thin full-width gap filler, for spacing a column out at the end of a page. */
@Composable
fun BottomSpace(height: Dp = 24.dp) {
  Box(Modifier.fillMaxWidth().height(height))
}

/**
 * The accent turned inside out, for a button on a card already in that colour: a white face
 * with coloured text on a light theme.
 */
fun Accent.inverse(): Accent = Accent(fill = onFill, lip = lip, onFill = if (onFill == Color.White) text else fill, soft = soft, onSoft = onSoft, text = text)
