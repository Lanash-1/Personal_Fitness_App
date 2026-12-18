package com.bodyfitness.app.feature.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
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

  private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
    ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply(block).build()

  private fun PathBuilder.oval(cx: Float, cy: Float, rx: Float, ry: Float) {
    moveTo(cx - rx, cy)
    arcToRelative(rx, ry, 0f, true, true, 2 * rx, 0f)
    arcToRelative(rx, ry, 0f, true, true, -2 * rx, 0f)
    close()
  }

  private val ink = SolidColor(Color.Black)

  /** A house with rounded corners and a door. */
  val Home: ImageVector by lazy {
    icon("Home") {
      path(fill = ink) {
        moveTo(12f, 3.2f)
        lineTo(20.5f, 10.2f)
        verticalLineTo(19f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
        horizontalLineTo(14.5f)
        verticalLineTo(15.5f)
        horizontalLineToRelative(-5f)
        verticalLineTo(21f)
        horizontalLineTo(5.5f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
        verticalLineTo(10.2f)
        close()
      }
    }
  }

  /** The mascot's shape: a kettlebell. */
  val Kettlebell: ImageVector by lazy {
    icon("Kettlebell") {
      path(stroke = ink, strokeLineWidth = 2.6f, strokeLineCap = StrokeCap.Round) {
        moveTo(8.2f, 10.5f)
        curveTo(7f, 2.6f, 17f, 2.6f, 15.8f, 10.5f)
      }
      path(fill = ink) {
        oval(12f, 14.6f, 7f, 6.6f)
        moveTo(8.5f, 19.5f)
        horizontalLineTo(15.5f)
        verticalLineTo(21.2f)
        horizontalLineTo(8.5f)
        close()
      }
    }
  }

  /** A flame, for calories burnt or eaten. */
  val Flame: ImageVector by lazy {
    icon("Flame") {
      path(fill = ink) {
        moveTo(12.5f, 2f)
        curveTo(13.2f, 5.6f, 11.4f, 7.6f, 9.8f, 9.6f)
        curveTo(8.4f, 11.3f, 6.5f, 12.9f, 6.5f, 15.4f)
        curveTo(6.5f, 18.9f, 9f, 21.5f, 12f, 21.5f)
        curveTo(15.2f, 21.5f, 17.7f, 19f, 17.7f, 15.4f)
        curveTo(17.7f, 12.6f, 16.3f, 10.6f, 15.2f, 9.2f)
        curveTo(15.1f, 10.7f, 14.5f, 11.8f, 13.4f, 12.4f)
        curveTo(14.3f, 8.8f, 13.9f, 4.8f, 12.5f, 2f)
        close()
      }
    }
  }

  /** Bathroom scales, for body weight. */
  val Scale: ImageVector by lazy {
    icon("Scale") {
      path(fill = ink, pathFillType = PathFillType.EvenOdd) {
        moveTo(6f, 3f)
        horizontalLineTo(18f)
        arcToRelative(3f, 3f, 0f, false, true, 3f, 3f)
        verticalLineTo(18f)
        arcToRelative(3f, 3f, 0f, false, true, -3f, 3f)
        horizontalLineTo(6f)
        arcToRelative(3f, 3f, 0f, false, true, -3f, -3f)
        verticalLineTo(6f)
        arcToRelative(3f, 3f, 0f, false, true, 3f, -3f)
        close()
        // The dial window, and the needle inside it.
        moveTo(7f, 11f)
        arcTo(5f, 5f, 0f, false, true, 17f, 11f)
        close()
        moveTo(11.3f, 10.6f)
        lineTo(13.4f, 6.8f)
        lineTo(14.2f, 7.3f)
        lineTo(12.7f, 11f)
        close()
      }
    }
  }

  /** Two footprints, for steps. */
  val Steps: ImageVector by lazy {
    icon("Steps") {
      path(fill = ink) {
        oval(8.3f, 8.6f, 3.1f, 4.6f)
        oval(8.6f, 16.4f, 2.4f, 2.1f)
        oval(15.7f, 11.6f, 3.1f, 4.6f)
        oval(15.4f, 19.4f, 2.4f, 2.1f)
      }
    }
  }

  /** A sun with rays, for the morning meal. */
  val Sun: ImageVector by lazy {
    icon("Sun") {
      path(fill = ink) { oval(12f, 12f, 4.6f, 4.6f) }
      path(stroke = ink, strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round) {
        for (i in 0 until 8) {
          val a = Math.toRadians(i * 45.0)
          val c = Math.cos(a).toFloat()
          val s = Math.sin(a).toFloat()
          moveTo(12f + c * 7.4f, 12f + s * 7.4f)
          lineTo(12f + c * 9.6f, 12f + s * 9.6f)
        }
      }
    }
  }

  /** An apple with a leaf, for snacks. */
  val Apple: ImageVector by lazy {
    icon("Apple") {
      path(fill = ink) {
        moveTo(12f, 7.6f)
        curveTo(9.6f, 6.2f, 4.4f, 6.4f, 4.4f, 12.4f)
        curveTo(4.4f, 17.2f, 7.6f, 21.4f, 10f, 21.4f)
        curveTo(11f, 21.4f, 11.4f, 20.9f, 12f, 20.9f)
        curveTo(12.6f, 20.9f, 13f, 21.4f, 14f, 21.4f)
        curveTo(16.4f, 21.4f, 19.6f, 17.2f, 19.6f, 12.4f)
        curveTo(19.6f, 6.4f, 14.4f, 6.2f, 12f, 7.6f)
        close()
        // The leaf.
        moveTo(12.6f, 6.2f)
        curveTo(12.8f, 3.8f, 14.6f, 2.4f, 17f, 2.4f)
        curveTo(16.8f, 4.8f, 15f, 6.2f, 12.6f, 6.2f)
        close()
      }
    }
  }

  /** A ruler with marks, for tape measurements. */
  val Ruler: ImageVector by lazy {
    icon("Ruler") {
      path(fill = ink, pathFillType = PathFillType.EvenOdd) {
        moveTo(4f, 7f)
        horizontalLineTo(20f)
        arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
        verticalLineTo(15f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
        horizontalLineTo(4f)
        arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
        verticalLineTo(9f)
        arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
        close()
        // The marks: long, short, long, short, long.
        for ((i, long) in listOf(true, false, true, false, true).withIndex()) {
          val x = 5.4f + i * 3.3f
          moveTo(x, 7f)
          horizontalLineToRelative(1.4f)
          verticalLineToRelative(if (long) 5.4f else 3.2f)
          horizontalLineToRelative(-1.4f)
          close()
        }
      }
    }
  }

  /** A crescent moon, for sleep. */
  val Moon: ImageVector by lazy {
    icon("Moon") {
      path(fill = ink) {
        moveTo(14.8f, 3.2f)
        arcTo(8.6f, 8.6f, 0f, true, false, 20.8f, 15.2f)
        arcTo(7.2f, 7.2f, 0f, false, true, 14.8f, 3.2f)
        close()
      }
    }
  }

  /** A stopwatch, for durations and rest. */
  val Timer: ImageVector by lazy {
    icon("Timer") {
      path(stroke = ink, strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round) {
        oval(12f, 13.6f, 7.4f, 7.4f)
        moveTo(12f, 13.6f)
        lineTo(12f, 9.6f)
        moveTo(18.2f, 6.6f)
        lineTo(19.6f, 5.2f)
      }
      path(fill = ink) {
        moveTo(9.5f, 2f)
        horizontalLineTo(14.5f)
        verticalLineTo(4f)
        horizontalLineTo(9.5f)
        close()
      }
    }
  }

  /** A trophy, for a finished workout. */
  val Trophy: ImageVector by lazy {
    icon("Trophy") {
      path(stroke = ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
        moveTo(7f, 5.5f)
        horizontalLineTo(4.5f)
        curveTo(4.5f, 9f, 5.8f, 10.6f, 8f, 11f)
        moveTo(17f, 5.5f)
        horizontalLineTo(19.5f)
        curveTo(19.5f, 9f, 18.2f, 10.6f, 16f, 11f)
      }
      path(fill = ink) {
        moveTo(6.5f, 3f)
        horizontalLineTo(17.5f)
        verticalLineTo(8.5f)
        arcToRelative(5.5f, 5.5f, 0f, false, true, -11f, 0f)
        close()
        moveTo(11f, 13.5f)
        horizontalLineTo(13f)
        verticalLineTo(17.5f)
        horizontalLineTo(11f)
        close()
        moveTo(8f, 17.5f)
        horizontalLineTo(16f)
        arcToRelative(1f, 1f, 0f, false, true, 1f, 1f)
        verticalLineTo(21f)
        horizontalLineTo(7f)
        verticalLineTo(18.5f)
        arcToRelative(1f, 1f, 0f, false, true, 1f, -1f)
        close()
      }
    }
  }

  /** Skip to the next: a triangle against a bar. */
  val SkipNext: ImageVector by lazy {
    icon("SkipNext") {
      path(fill = ink) {
        moveTo(6f, 5.5f)
        lineTo(15f, 12f)
        lineTo(6f, 18.5f)
        close()
        moveTo(16f, 5.5f)
        horizontalLineTo(18.5f)
        verticalLineTo(18.5f)
        horizontalLineTo(16f)
        close()
      }
    }
  }

  /** A heart, for heart rate. */
  val Heart: ImageVector by lazy {
    icon("Heart") {
      path(fill = ink) {
        moveTo(12f, 20.5f)
        curveTo(5f, 15.6f, 2.5f, 12.4f, 2.5f, 8.8f)
        curveTo(2.5f, 6f, 4.7f, 3.8f, 7.4f, 3.8f)
        curveTo(9.3f, 3.8f, 11f, 4.9f, 12f, 6.5f)
        curveTo(13f, 4.9f, 14.7f, 3.8f, 16.6f, 3.8f)
        curveTo(19.3f, 3.8f, 21.5f, 6f, 21.5f, 8.8f)
        curveTo(21.5f, 12.4f, 19f, 15.6f, 12f, 20.5f)
        close()
      }
    }
  }

  /** A camera, for sending the coach a photo of a meal. */
  val Camera: ImageVector by lazy {
    icon("Camera") {
      path(fill = ink, pathFillType = PathFillType.EvenOdd) {
        // Body with the viewfinder bump on top.
        moveTo(4.5f, 7f)
        horizontalLineTo(8f)
        lineTo(9.6f, 4.5f)
        horizontalLineTo(14.4f)
        lineTo(16f, 7f)
        horizontalLineTo(19.5f)
        arcTo(2.5f, 2.5f, 0f, false, true, 22f, 9.5f)
        verticalLineTo(17.5f)
        arcTo(2.5f, 2.5f, 0f, false, true, 19.5f, 20f)
        horizontalLineTo(4.5f)
        arcTo(2.5f, 2.5f, 0f, false, true, 2f, 17.5f)
        verticalLineTo(9.5f)
        arcTo(2.5f, 2.5f, 0f, false, true, 4.5f, 7f)
        close()
        // The lens, cut out, with its glass in the middle.
        oval(12f, 13.4f, 4.2f, 4.2f)
        oval(12f, 13.4f, 2.4f, 2.4f)
      }
    }
  }

  /** A globe, for looking something up on the web. */
  val Globe: ImageVector by lazy {
    icon("Globe") {
      path(stroke = ink, strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round) {
        oval(12f, 12f, 9f, 9f)
        // The meridian, as a narrow ellipse.
        oval(12f, 12f, 3.8f, 9f)
        // The equator and two latitudes.
        moveTo(3f, 12f)
        horizontalLineTo(21f)
        moveTo(4.6f, 7.5f)
        horizontalLineTo(19.4f)
        moveTo(4.6f, 16.5f)
        horizontalLineTo(19.4f)
      }
    }
  }
}
