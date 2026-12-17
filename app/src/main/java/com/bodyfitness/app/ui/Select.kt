package com.bodyfitness.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.theme.Accent
import com.bodyfitness.app.theme.Brand

/**
 * A chunky tile that can be picked: grey-edged when not chosen, and filled with a tint and a
 * coloured edge when it is, with a check that pops in. One of several in a group.
 *
 * @param multiple true for a tile that toggles on its own (a checkbox), false for one choice of many.
 */
@Composable
fun SelectTile(
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  multiple: Boolean = false,
  accent: Accent = Brand.colors.ember,
  showCheck: Boolean = true,
  radius: Dp = 18.dp,
  contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
  horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
  content: @Composable RowScope.() -> Unit,
) {
  val colors = Brand.colors
  val face by animateColorAsState(if (selected) accent.soft else colors.card, label = "face")
  val edge by animateColorAsState(if (selected) accent.fill else colors.cardBorder, label = "edge")
  val ink = if (selected) accent.onSoft else MaterialTheme.colorScheme.onSurface
  val interaction = remember { MutableInteractionSource() }
  val haptics = LocalHapticFeedback.current
  val pick = {
    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    onClick()
  }
  val choose =
    if (multiple) Modifier.toggleable(value = selected, interactionSource = interaction, indication = null, role = Role.Checkbox, onValueChange = { pick() })
    else Modifier.selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = pick)
  Row(
    modifier
      .pressScale(interaction, 0.97f)
      .then(choose)
      .drawBehind {
        val r = radius.toPx()
        val b = 2.dp.toPx()
        val lip = 4.dp.toPx()
        drawRoundRect(edge, cornerRadius = CornerRadius(r))
        drawRoundRect(face, topLeft = Offset(b, b), size = Size(size.width - 2 * b, size.height - b - lip), cornerRadius = CornerRadius(r - b))
      }
      .padding(start = 2.dp, top = 2.dp, end = 2.dp, bottom = 4.dp)
      .padding(contentPadding),
    horizontalArrangement = horizontalArrangement,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    CompositionLocalProvider(LocalContentColor provides ink) {
      content()
      if (showCheck) {
        Box(Modifier.padding(start = 8.dp).size(24.dp), contentAlignment = Alignment.Center) {
          androidx.compose.animation.AnimatedVisibility(visible = selected, enter = scaleIn(Springs.bouncy()), exit = scaleOut() + fadeOut()) {
            Box(Modifier.size(24.dp).background(accent.fill, CircleShape), contentAlignment = Alignment.Center) {
              Icon(Icons.Filled.Check, contentDescription = null, tint = accent.onFill, modifier = Modifier.size(16.dp))
            }
          }
        }
      }
    }
  }
}

/** A short choice in a row or a wrap of others: "3", "45 min", "Gym". */
@Composable
fun SelectChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, multiple: Boolean = false, accent: Accent = Brand.colors.ember) {
  SelectTile(
    selected = selected,
    onClick = onClick,
    modifier = modifier,
    multiple = multiple,
    accent = accent,
    showCheck = false,
    radius = 14.dp,
    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.Center,
  ) {
    Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
  }
}
