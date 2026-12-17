package com.bodyfitness.app.feature.progress

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.domain.TrendPoint
import com.bodyfitness.app.theme.Brand
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/** The colours charts are drawn in: the app's blue for the data, on the card it sits in. */
@Immutable
data class ChartColors(val series: Color, val muted: Color, val grid: Color, val text: Color, val surface: Color)

@Composable
fun chartColors(surface: Color = MaterialTheme.colorScheme.surfaceContainerLow): ChartColors {
  val scheme = MaterialTheme.colorScheme
  return ChartColors(
    series = Brand.colors.sky.fill,
    muted = scheme.onSurfaceVariant.copy(alpha = 0.55f),
    grid = scheme.outlineVariant,
    text = scheme.onSurfaceVariant,
    surface = surface,
  )
}

/**
 * How much of a chart's data is drawn, from 0 to 1. It runs once each time [key] changes, so
 * a new range draws itself in; with animations turned off it is always 1.
 */
@Composable
private fun rememberReveal(key: Any): Animatable<Float, AnimationVector1D> {
  val reduce = Brand.reduceMotion
  val reveal = remember { Animatable(if (reduce) 1f else 0f) }
  LaunchedEffect(key, reduce) {
    if (reduce) {
      reveal.snapTo(1f)
    } else {
      reveal.snapTo(0f)
      reveal.animateTo(1f, tween(REVEAL_MILLIS, easing = FastOutSlowInEasing))
    }
  }
  return reveal
}

/** The part of the canvas the data is drawn in, inside the axis labels. */
private class Plot(val left: Float, val top: Float, val right: Float, val bottom: Float) {
  val width: Float
    get() = right - left

  val height: Float
    get() = bottom - top
}

/**
 * Values over time. With [showTrend] the values are drawn as quiet dots and the line follows
 * their smoothed trend, which is how body weight is read; without it the line joins the values
 * themselves. Tapping or sliding along the chart picks a day, which the caller shows in words.
 *
 * @param points oldest first.
 * @param description what a screen reader says in place of the picture.
 */
@Composable
fun TrendChart(
  points: List<TrendPoint>,
  showTrend: Boolean,
  selected: LocalDate?,
  onSelect: (LocalDate?) -> Unit,
  description: String,
  modifier: Modifier = Modifier,
  surface: Color = MaterialTheme.colorScheme.surfaceContainerLow,
) {
  if (points.isEmpty()) return
  val colors = chartColors(surface)
  val measurer = rememberTextMeasurer()
  val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colors.text)
  val scale =
    remember(points, showTrend) {
      ChartScale.around(
        points.minOf { if (showTrend) min(it.value, it.trend) else it.value },
        points.maxOf { if (showTrend) maxOf(it.value, it.trend) else it.value },
      )
    }
  val tickLabels = remember(scale, labelStyle) { scale.ticks.map { it to measurer.measure(ChartScale.label(it, scale), labelStyle) } }
  val firstDay = points.first().date.toEpochDay()
  val lastDay = points.last().date.toEpochDay()
  val dateFormat = if (lastDay - firstDay > 300) LONG_DATE else SHORT_DATE
  val dateLabels =
    remember(firstDay, lastDay, labelStyle) {
      listOf(firstDay, (firstDay + lastDay) / 2, lastDay).distinct().map { it to measurer.measure(LocalDate.ofEpochDay(it).format(dateFormat), labelStyle) }
    }

  val pad = with(LocalDensity.current) { 8.dp.toPx() }
  val gutter = tickLabels.maxOf { it.second.size.width } + pad
  val band = dateLabels.first().second.size.height + pad
  val currentSelected by rememberUpdatedState(selected)
  val currentOnSelect by rememberUpdatedState(onSelect)
  val reveal = rememberReveal(points)

  fun plot(width: Float, height: Float) = Plot(gutter, pad, width - pad, height - band)
  fun x(plot: Plot, day: Long): Float = if (lastDay == firstDay) (plot.left + plot.right) / 2 else plot.left + (day - firstDay).toFloat() / (lastDay - firstDay) * plot.width
  fun nearest(plot: Plot, at: Float): LocalDate = points.minBy { abs(x(plot, it.date.toEpochDay()) - at) }.date

  Canvas(
    modifier
      .fillMaxWidth()
      .height(200.dp)
      .semantics { contentDescription = description }
      .pointerInput(points, gutter) {
        detectTapGestures { offset ->
          val date = nearest(plot(size.width.toFloat(), size.height.toFloat()), offset.x)
          currentOnSelect(date.takeIf { it != currentSelected })
        }
      }
      .pointerInput(points, gutter) {
        // Sideways only, so the page still scrolls when the finger moves up or down.
        detectHorizontalDragGestures { change, _ -> currentOnSelect(nearest(plot(size.width.toFloat(), size.height.toFloat()), change.position.x)) }
      }
  ) {
    val plot = plot(size.width, size.height)
    fun y(value: Double) = plot.bottom - scale.fraction(value) * plot.height

    for ((value, label) in tickLabels) {
      val at = y(value)
      drawLine(colors.grid, Offset(plot.left, at), Offset(plot.right, at), strokeWidth = 1.dp.toPx())
      drawText(label, topLeft = Offset(plot.left - pad - label.size.width, at - label.size.height / 2f))
    }
    drawDateLabels(dateLabels.map { (day, label) -> x(plot, day) to label }, plot, size.height)

    // The data draws itself in from the left.
    val shownTo = plot.left + plot.width * reveal.value + 8.dp.toPx()
    clipRect(right = shownTo) {
      if (showTrend) {
        for (point in points) drawCircle(colors.muted, radius = 3.dp.toPx(), center = Offset(x(plot, point.date.toEpochDay()), y(point.value)))
      }
      val line = Path()
      points.forEachIndexed { index, point ->
        val at = Offset(x(plot, point.date.toEpochDay()), y(if (showTrend) point.trend else point.value))
        if (index == 0) line.moveTo(at.x, at.y) else line.lineTo(at.x, at.y)
      }
      drawPath(line, colors.series, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
      if (!showTrend && points.size <= MAX_MARKED_POINTS) {
        for (point in points) marker(Offset(x(plot, point.date.toEpochDay()), y(point.value)), colors.series, colors.surface)
      }
      // The end of the line is where it stands now.
      val last = points.last()
      marker(Offset(x(plot, lastDay), y(if (showTrend) last.trend else last.value)), colors.series, colors.surface)
    }

    points.firstOrNull { it.date == selected }?.let { point ->
      val at = x(plot, point.date.toEpochDay())
      drawLine(colors.text, Offset(at, plot.top), Offset(at, plot.bottom), strokeWidth = 1.dp.toPx())
      if (showTrend) {
        marker(Offset(at, y(point.value)), colors.text, colors.surface)
        marker(Offset(at, y(point.trend)), colors.series, colors.surface)
      } else {
        marker(Offset(at, y(point.value)), colors.series, colors.surface)
      }
    }
  }
}

/**
 * A count per day as bars, such as steps. A day without a value has no bar, which is not the
 * same as a bar of zero. [fadedDay] is drawn lighter: today, which is not over yet.
 *
 * @param days oldest first, one entry for every day shown.
 * @param average drawn as a dashed line across the bars, when given.
 */
@Composable
fun DailyBars(
  days: List<Pair<LocalDate, Long?>>,
  average: Int?,
  fadedDay: LocalDate?,
  selected: LocalDate?,
  onSelect: (LocalDate?) -> Unit,
  description: String,
  modifier: Modifier = Modifier,
  surface: Color = MaterialTheme.colorScheme.surfaceContainerLow,
) {
  if (days.isEmpty()) return
  val colors = chartColors(surface)
  val measurer = rememberTextMeasurer()
  val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colors.text)
  val scale = remember(days, average) { ChartScale.fromZero(maxOf(days.maxOf { it.second ?: 0L }.toDouble(), (average ?: 0).toDouble())) }
  val tickLabels = remember(scale, labelStyle) { scale.ticks.map { it to measurer.measure(ChartScale.label(it, scale), labelStyle) } }
  val dayLabels = remember(days, labelStyle) { days.map { measurer.measure(it.first.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.ENGLISH), labelStyle) } }
  val averageLabel = remember(average, labelStyle) { average?.let { measurer.measure("avg ${String.format(Locale.US, "%,d", it)}", labelStyle) } }

  val pad = with(LocalDensity.current) { 8.dp.toPx() }
  val gutter = tickLabels.maxOf { it.second.size.width } + pad
  val band = dayLabels.first().size.height + pad
  val currentSelected by rememberUpdatedState(selected)
  val currentOnSelect by rememberUpdatedState(onSelect)
  val reveal = rememberReveal(days)

  fun plot(width: Float, height: Float) = Plot(gutter, pad, width - pad, height - band)

  Canvas(
    modifier
      .fillMaxWidth()
      .height(160.dp)
      .semantics { contentDescription = description }
      .pointerInput(days, gutter) {
        detectTapGestures { offset ->
          val plot = plot(size.width.toFloat(), size.height.toFloat())
          // The whole column under the finger counts, not just the painted bar.
          val index = ((offset.x - plot.left) / (plot.width / days.size)).toInt().coerceIn(0, days.lastIndex)
          val (date, value) = days[index]
          currentOnSelect(date.takeIf { value != null && it != currentSelected })
        }
      }
  ) {
    val plot = plot(size.width, size.height)
    val slot = plot.width / days.size
    val bar = min(24.dp.toPx(), slot * 0.6f)
    fun y(value: Double) = plot.bottom - scale.fraction(value) * plot.height

    for ((value, label) in tickLabels) {
      val at = y(value)
      drawLine(colors.grid, Offset(plot.left, at), Offset(plot.right, at), strokeWidth = 1.dp.toPx())
      drawText(label, topLeft = Offset(plot.left - pad - label.size.width, at - label.size.height / 2f))
    }

    days.forEachIndexed { index, (date, value) ->
      val centre = plot.left + slot * (index + 0.5f)
      val label = dayLabels[index]
      drawText(label, topLeft = Offset(centre - label.size.width / 2f, size.height - label.size.height))
      if (value == null || value <= 0) return@forEachIndexed
      // Bars rise one after another, left to right.
      val grown = ((reveal.value - index * 0.4f / days.size) / 0.6f).coerceIn(0f, 1f)
      if (grown <= 0f) return@forEachIndexed
      val top = plot.bottom - (plot.bottom - y(value.toDouble())) * grown
      // Rounded where the value ends, square where it stands on the baseline.
      val corner = CornerRadius(min(4.dp.toPx(), (plot.bottom - top)))
      val shape = Path().apply { addRoundRect(RoundRect(Rect(centre - bar / 2, top, centre + bar / 2, plot.bottom), topLeft = corner, topRight = corner)) }
      val quiet = if (selected != null) date != selected else date == fadedDay
      drawPath(shape, colors.series.copy(alpha = if (quiet) 0.45f else 1f))
    }

    if (average != null && averageLabel != null) {
      val at = y(average.toDouble())
      drawLine(colors.text, Offset(plot.left, at), Offset(plot.right, at), strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
      // The line's name sits on it, on a patch of surface so bars behind do not cut through it.
      val corner = Offset(plot.right - averageLabel.size.width, (at - averageLabel.size.height - 2.dp.toPx()).coerceAtLeast(0f))
      drawRect(colors.surface, topLeft = corner - Offset(4.dp.toPx(), 0f), size = Size(averageLabel.size.width + 4.dp.toPx(), averageLabel.size.height.toFloat()))
      drawText(averageLabel, topLeft = corner)
    }
  }
}

/** A filled dot with a ring of surface around it, so it stays readable on top of a line. */
private fun DrawScope.marker(centre: Offset, color: Color, surface: Color) {
  drawCircle(surface, radius = 6.dp.toPx(), center = centre)
  drawCircle(color, radius = 4.dp.toPx(), center = centre)
}

/** Dates along the bottom: kept inside the plot, and the middle one dropped when it would touch its neighbours. */
private fun DrawScope.drawDateLabels(labels: List<Pair<Float, TextLayoutResult>>, plot: Plot, height: Float) {
  var edge = Float.NEGATIVE_INFINITY
  val gap = 8.dp.toPx()
  val lastLeft = labels.last().let { (at, label) -> (at - label.size.width / 2f).coerceIn(plot.left, maxOf(plot.left, plot.right - label.size.width)) }
  labels.forEachIndexed { index, (at, label) ->
    val left = (at - label.size.width / 2f).coerceIn(plot.left, maxOf(plot.left, plot.right - label.size.width))
    val isLast = index == labels.lastIndex
    if (left < edge + gap || (!isLast && left + label.size.width + gap > lastLeft)) return@forEachIndexed
    drawText(label, topLeft = Offset(left, height - label.size.height))
    edge = left + label.size.width
  }
}

/** Above this many, a dot on every value turns the line into a string of beads. */
private const val MAX_MARKED_POINTS = 40
private const val REVEAL_MILLIS = 900
private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val LONG_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yy", Locale.ENGLISH)
