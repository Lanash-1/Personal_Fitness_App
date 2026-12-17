package com.bodyfitness.app.feature.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Icons the bundled core set does not have, drawn here to avoid shipping the full icon library. */
object AppIcons {
  val Dumbbell: ImageVector by lazy {
    ImageVector.Builder(name = "Dumbbell", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
      .apply {
        path(fill = SolidColor(Color.Black)) {
          rect(8f, 11f, 16f, 13f) // bar
          rect(5f, 6f, 8f, 18f) // inner plates
          rect(16f, 6f, 19f, 18f)
          rect(2f, 9f, 4f, 15f) // outer plates
          rect(20f, 9f, 22f, 15f)
        }
      }
      .build()
  }

  /** A fork and knife. */
  val Food: ImageVector by lazy {
    ImageVector.Builder(name = "Food", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
      .apply {
        path(fill = SolidColor(Color.Black)) {
          moveTo(11f, 9f)
          horizontalLineTo(9f)
          verticalLineTo(2f)
          horizontalLineTo(7f)
          verticalLineToRelative(7f)
          horizontalLineTo(5f)
          verticalLineTo(2f)
          horizontalLineTo(3f)
          verticalLineToRelative(7f)
          curveToRelative(0f, 2.12f, 1.66f, 3.84f, 3.75f, 3.97f)
          verticalLineTo(22f)
          horizontalLineToRelative(2.5f)
          verticalLineToRelative(-9.03f)
          curveTo(11.34f, 12.84f, 13f, 11.12f, 13f, 9f)
          verticalLineTo(2f)
          horizontalLineToRelative(-2f)
          close()
          moveTo(16f, 6f)
          verticalLineToRelative(8f)
          horizontalLineToRelative(2.5f)
          verticalLineToRelative(8f)
          horizontalLineTo(21f)
          verticalLineTo(2f)
          curveTo(18.24f, 2f, 16f, 4.24f, 16f, 6f)
          close()
        }
      }
      .build()
  }

  private fun androidx.compose.ui.graphics.vector.PathBuilder.rect(left: Float, top: Float, right: Float, bottom: Float) {
    moveTo(left, top)
    horizontalLineTo(right)
    verticalLineTo(bottom)
    horizontalLineTo(left)
    close()
  }

  /** Three rising bars. */
  val Chart: ImageVector by lazy {
    ImageVector.Builder(name = "Chart", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
      .apply {
        path(fill = SolidColor(Color.Black)) {
          rect(4f, 13f, 8f, 20f)
          rect(10f, 9f, 14f, 20f)
          rect(16f, 4f, 20f, 20f)
        }
      }
      .build()
  }
}
