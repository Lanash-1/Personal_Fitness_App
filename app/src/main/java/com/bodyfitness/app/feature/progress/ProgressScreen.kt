package com.bodyfitness.app.feature.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.semantics
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.theme.ButtonLabel
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyCard
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.IconBadge
import com.bodyfitness.app.ui.SectionLabel
import com.bodyfitness.app.ui.SelectChip
import com.bodyfitness.app.ui.enter
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bodyfitness.app.data.HealthStatus
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.domain.ActivityEngine
import com.bodyfitness.app.domain.TrendPoint
import com.bodyfitness.app.feature.common.formatChange
import com.bodyfitness.app.domain.formatCount
import com.bodyfitness.app.feature.common.formatDecimal
import com.bodyfitness.app.feature.common.formatKg
import com.bodyfitness.app.feature.common.formatMeasure
import com.bodyfitness.app.domain.formatMinutes
import com.bodyfitness.app.feature.common.title
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/** How far back the weight chart looks. */
private enum class Range(val label: String, val days: Long?) {
  MONTH("1M", 30),
  QUARTER("3M", 91),
  HALF_YEAR("6M", 182),
  ALL("All", null),
}

/** How the body is changing: weight with its trend, tape measurements, and recorded activity. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressScreen(
  onOpenMetric: (MetricType) -> Unit,
  onOpenHealth: () -> Unit,
  onOpenProfile: () -> Unit,
  viewModel: ProgressViewModel = hiltViewModel(),
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val error by viewModel.error.collectAsStateWithLifecycle()
  var loggingWeight by rememberSaveable { mutableStateOf(false) }

  Scaffold(topBar = { TopAppBar(title = { Text("Progress") }) }) { padding ->
    Column(
      Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      if (state.loading) return@Column
      WeightCard(state, onLog = { loggingWeight = true }, onOpenHistory = { onOpenMetric(MetricType.WEIGHT_KG) }, Modifier.enter(0))
      MeasurementsCard(state.metrics, onOpenMetric, Modifier.enter(1))
      ActivityCard(state, onOpenHealth, onOpenProfile, Modifier.enter(2))
    }
  }

  if (loggingWeight) {
    MeasurementDialog(
      type = MetricType.WEIGHT_KG,
      initial = state.lastWeighIn?.let { formatKg(it.value) }.orEmpty(),
      date = state.today,
      today = state.today,
      dateEditable = true,
      error = error,
      onSave = { text, date -> viewModel.logWeight(text, date) { loggingWeight = false } },
      onDelete = null,
      onDismiss = {
        loggingWeight = false
        viewModel.clearError()
      },
    )
  }
}

@Composable
private fun WeightCard(state: ProgressUiState, onLog: () -> Unit, onOpenHistory: () -> Unit, modifier: Modifier = Modifier) {
  var range by rememberSaveable { mutableStateOf(Range.QUARTER) }
  var selected by remember { mutableStateOf<LocalDate?>(null) }
  val all = state.trend.points
  val from = range.days?.let { state.today.minusDays(it) }
  val shown = remember(all, from) { if (from == null) all else all.filter { !it.date.isBefore(from) } }

  val sky = Brand.colors.sky
  ChunkyCard(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconBadge(AppIcons.Scale, sky)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          SectionLabel("Weight")
          val current = state.trend.current
          val last = state.lastWeighIn
          if (current == null || last == null) {
            Text("No weigh-in yet", style = MaterialTheme.typography.headlineMedium)
          } else {
            Text("${formatKg(current)} kg", style = MaterialTheme.typography.headlineMedium)
            Text(
              if (all.size < 2) "Weighed ${daysAgo(last.date, state.today)}" else "Trend · last weigh-in ${formatKg(last.value)} kg ${daysAgo(last.date, state.today)}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        ChunkyButton("Log", onLog, accent = sky, style = ChunkyStyle.SOFT, compact = true)
      }

      Text(
        state.advice
          ?: when {
            all.isEmpty() -> "Log your weight to start your chart."
            all.size < 2 -> "Weigh in again on another day and your chart starts here."
            else ->
              "Weight jumps around from day to day with water and food. Keep weighing in: after about ten days the line shows where it is really heading."
          },
        style = MaterialTheme.typography.bodyMedium,
      )

      if (all.size >= 2) {
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          for (option in Range.entries) {
            SelectChip(
              option.label,
              selected = range == option,
              onClick = {
                range = option
                selected = null
              },
              modifier = Modifier.weight(1f),
              accent = sky,
            )
          }
        }
        if (shown.isEmpty()) {
          Text(
            "No weigh-ins in this period. The last one was ${daysAgo(all.last().date, state.today)}.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          ChartKey(shown.firstOrNull { it.date == selected }, unit = "kg", showTrend = true)
          TrendChart(
            points = shown,
            showTrend = true,
            selected = selected,
            onSelect = { selected = it },
            description = weightDescription(shown, state.trend.weeklyChangeKg),
          )
        }
      }
      if (all.isNotEmpty()) {
        TextButton(onClick = onOpenHistory, modifier = Modifier.align(Alignment.End)) {
          Text((if (all.size == 1) "1 weigh-in" else "All ${all.size} weigh-ins").uppercase(), style = ButtonLabel, color = sky.text)
        }
      }
  }
}

/**
 * The line above a chart: what the marks mean, or, once a day is picked, that day's numbers.
 * It keeps its height either way so the chart does not jump when a day is picked.
 */
@Composable
fun ChartKey(point: TrendPoint?, unit: String, showTrend: Boolean) {
  val colors = chartColors()
  Row(Modifier.fillMaxWidth().heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    val quiet = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (point != null) {
      Text(point.date.format(READOUT_DATE), style = quiet)
      Dot(if (showTrend) colors.text else colors.series)
      Text("${formatDecimal(point.value)} $unit", style = MaterialTheme.typography.labelLarge)
      if (showTrend) {
        LineKey(colors.series, Modifier.padding(start = 6.dp))
        Text("${formatDecimal(point.trend)} $unit", style = MaterialTheme.typography.labelLarge)
        Text("trend", style = quiet)
      }
    } else if (showTrend) {
      Dot(colors.muted)
      Text("Weigh-in", style = quiet)
      LineKey(colors.series, Modifier.padding(start = 6.dp))
      Text("Trend", style = quiet)
      Text("· tap the chart for a day", style = quiet)
    } else {
      Text("Tap the chart for a day", style = quiet)
    }
  }
}

@Composable
private fun Dot(color: Color) {
  Box(Modifier.size(8.dp).background(color, CircleShape))
}

@Composable
private fun LineKey(color: Color, modifier: Modifier = Modifier) {
  Box(modifier.size(width = 16.dp, height = 2.dp).background(color, RoundedCornerShape(1.dp)))
}

@Composable
private fun MeasurementsCard(metrics: List<MetricRow>, onOpen: (MetricType) -> Unit, modifier: Modifier = Modifier) {
  ChunkyCard(modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 16.dp)) {
      Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconBadge(AppIcons.Ruler, Brand.colors.grape)
        SectionLabel("Measurements")
      }
      Text(
        "The scale cannot tell fat from muscle. A tape can: a shrinking waist at a steady weight is progress.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
      )
      metrics.forEachIndexed { index, row ->
        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Brand.colors.cardBorder, thickness = 2.dp)
        Row(
          Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(row.type) }.padding(horizontal = 16.dp, vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(Modifier.weight(1f)) {
            Text(row.type.title, style = MaterialTheme.typography.bodyLarge)
            val latest = row.latest
            val first = row.first
            Text(
              when {
                latest == null -> "Not measured yet"
                first == null || first.date == latest.date -> latest.date.format(SHORT_DATE)
                else -> "${latest.date.format(SHORT_DATE)} · ${formatChange(latest.value - first.value, row.type.unit)} since ${first.date.format(SHORT_DATE)}"
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          row.latest?.let { Text(formatMeasure(row.type, it.value), style = MaterialTheme.typography.titleMedium) }
          Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
  }
}

@Composable
private fun ActivityCard(state: ProgressUiState, onOpenHealth: () -> Unit, onOpenProfile: () -> Unit, modifier: Modifier = Modifier) {
  if (state.health == HealthStatus.UNKNOWN) return
  ChunkyCard(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconBadge(AppIcons.Steps, Brand.colors.mint)
        SectionLabel("Activity")
      }
      when (state.health) {
        HealthStatus.UNAVAILABLE ->
          Text("Steps and sleep come from Health Connect, which this phone does not have.", style = MaterialTheme.typography.bodyMedium)
        HealthStatus.NEEDS_UPDATE,
        HealthStatus.HANDING_BACK,
        HealthStatus.NOT_CONNECTED -> {
          Text(
            "Connect Health Connect to see your steps, sleep and resting heart rate here, and to let your coach take them into account. " +
              "It is read on this phone and stays on it.",
            style = MaterialTheme.typography.bodyMedium,
          )
          ChunkyButton("Connect", onOpenHealth, accent = Brand.colors.mint, style = ChunkyStyle.SOFT, compact = true)
        }
        else -> ConnectedActivity(state, onOpenHealth, onOpenProfile)
      }
  }
}

@Composable
private fun ConnectedActivity(state: ProgressUiState, onOpenHealth: () -> Unit, onOpenProfile: () -> Unit) {
  val activity = state.activity
  val tiles = buildList {
    if (activity == null) return@buildList
    if (activity.stepsToday != null || activity.stepsDaily != null) {
      add(Triple("Steps today", activity.stepsToday?.let(::formatCount) ?: "–", activity.stepsDaily?.let { "${formatCount(it.toLong())} a day lately" }))
    }
    if (activity.sleepLastNightMinutes != null || activity.sleepNightlyMinutes != null) {
      add(Triple("Sleep last night", activity.sleepLastNightMinutes?.let(::formatMinutes) ?: "–", activity.sleepNightlyMinutes?.let { "${formatMinutes(it)} a night lately" }))
    }
    activity.restingHeartRate?.let { add(Triple("Resting heart rate", "$it bpm", null)) }
    activity.exerciseMinutesThisWeek?.let { add(Triple("Exercise, last 7 days", formatMinutes(it), null)) }
  }

  if (tiles.isEmpty()) {
    Text(
      "Connected, but nothing has been recorded lately. Steps and sleep appear here once your phone or watch writes them to Health Connect.",
      style = MaterialTheme.typography.bodyMedium,
    )
  }
  for (pair in tiles.chunked(2)) {
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      for ((label, value, detail) in pair) {
        Column(
          Modifier.weight(1f).background(Brand.colors.track.copy(alpha = 0.5f), RoundedCornerShape(16.dp)).padding(12.dp).semantics(mergeDescendants = true) {},
        ) {
          Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          Text(value, style = MaterialTheme.typography.titleLarge)
          detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
      }
      if (pair.size == 1) Box(Modifier.weight(1f))
    }
  }

  if (state.steps.count { it.second != null } >= 2) {
    var selected by remember { mutableStateOf<LocalDate?>(null) }
    val picked = state.steps.firstOrNull { it.first == selected }
    val quiet = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.fillMaxWidth().heightIn(min = 24.dp).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      if (picked?.second != null) {
        Text(picked.first.format(READOUT_DATE), style = quiet)
        Text("${formatCount(picked.second ?: 0)} steps", style = MaterialTheme.typography.labelLarge)
      } else {
        Text("Steps, last ${ProgressUiState.STEP_DAYS} days · today is still counting", style = quiet)
      }
    }
    DailyBars(
      days = state.steps,
      average = activity?.stepsDaily,
      fadedDay = state.today,
      selected = selected,
      onSelect = { selected = it },
      description = stepsDescription(state.steps, activity?.stepsDaily),
    )
  }

  val suggested = state.suggestedLevel
  val current = state.profileLevel
  val steps = activity?.stepsDaily
  if (suggested != null && current != null && steps != null) {
    HorizontalDivider(color = Brand.colors.cardBorder, thickness = 2.dp)
    Text(
      "You walk about ${formatCount(steps / 100 * 100L)} steps a day, which is \"${suggested.title}\". Your profile says \"${current.title}\", " +
        "and your calorie target is worked out from that. " +
        if (suggested > current) "You may be eating less than you need." else "You may be eating more than you need.",
      style = MaterialTheme.typography.bodyMedium,
    )
    ChunkyButton("Review profile", onOpenProfile, accent = Brand.colors.ember, style = ChunkyStyle.SOFT, compact = true)
  }

  Row(verticalAlignment = Alignment.CenterVertically) {
    Text(
      "From Health Connect" + (state.syncedAt?.let { " · updated ${syncedText(it, state.today)}" } ?: ""),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.weight(1f),
    )
    TextButton(onClick = onOpenHealth) { Text("Manage") }
  }
}

internal fun daysAgo(date: LocalDate, today: LocalDate): String =
  when (val days = ChronoUnit.DAYS.between(date, today)) {
    0L -> "today"
    1L -> "yesterday"
    else -> "$days days ago"
  }

private fun syncedText(at: Instant, today: LocalDate): String {
  val local = at.atZone(ZoneId.systemDefault())
  return if (local.toLocalDate() == today) local.format(TIME) else local.format(DAY_AND_TIME)
}

/** The weight chart in a sentence, for people who cannot see it. */
private fun weightDescription(points: List<TrendPoint>, weeklyChangeKg: Double?): String = buildString {
  append("Weight chart. ${points.size} weigh-ins from ${points.first().date.format(SHORT_DATE)} to ${points.last().date.format(SHORT_DATE)}. ")
  append("Trend from ${formatKg(points.first().trend)} to ${formatKg(points.last().trend)} kilograms.")
  weeklyChangeKg?.let { if (abs(it) >= 0.05) append(" ${if (it < 0) "Down" else "Up"} ${formatDecimal(abs(it))} kilograms a week lately.") }
}

private fun stepsDescription(days: List<Pair<LocalDate, Long?>>, average: Int?): String = buildString {
  val counted = days.filter { it.second != null }
  append("Steps for the last ${days.size} days, counted on ${counted.size} of them. ")
  counted.maxByOrNull { it.second ?: 0 }?.let { append("Most on ${it.first.format(SHORT_DATE)}: ${formatCount(it.second ?: 0)}. ") }
  average?.let { append("Average over the last ${ActivityEngine.WEEK} days: ${formatCount(it.toLong())}.") }
}

private val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val READOUT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
private val DAY_AND_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH)
