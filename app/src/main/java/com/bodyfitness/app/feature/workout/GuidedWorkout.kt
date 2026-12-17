package com.bodyfitness.app.feature.workout

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.domain.LoggedSet
import com.bodyfitness.app.domain.ProgressionEngine
import com.bodyfitness.app.domain.Suggestion
import com.bodyfitness.app.domain.WorkoutItem
import com.bodyfitness.app.domain.WorkoutSession
import com.bodyfitness.app.feature.common.AppIcons
import com.bodyfitness.app.feature.common.describe
import com.bodyfitness.app.feature.common.weightUnit
import com.bodyfitness.app.feature.profile.ProfileDraft
import com.bodyfitness.app.theme.Brand
import com.bodyfitness.app.ui.AccentCard
import com.bodyfitness.app.ui.ChunkyBar
import com.bodyfitness.app.ui.ChunkyButton
import com.bodyfitness.app.ui.ChunkyIconButton
import com.bodyfitness.app.ui.ChunkyStyle
import com.bodyfitness.app.ui.Mascot
import com.bodyfitness.app.ui.MascotMood
import com.bodyfitness.app.ui.ProgressRing
import com.bodyfitness.app.ui.SectionLabel
import com.bodyfitness.app.ui.inverse
import com.bodyfitness.app.ui.popIn
import com.bodyfitness.app.ui.pulse
import com.bodyfitness.app.ui.shake
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the guided mode needs from the workout screen. */
internal class GuidedActions(
  val onDraft: (Long, SetDraft) -> Unit,
  val onLog: (WorkoutItem) -> Unit,
  val onEditSet: (WorkoutItem, LoggedSet) -> Unit,
  val onInfo: (Exercise) -> Unit,
  val onSwap: (WorkoutItem) -> Unit,
  val onRemove: (WorkoutItem) -> Unit,
  val onAddExercise: () -> Unit,
  val onFinish: () -> Unit,
  val onExtendRest: () -> Unit,
  val onEndRest: () -> Unit,
)

/** The first exercise that still has sets to do, or the last one. */
internal fun firstUnfinished(session: WorkoutSession): Int =
  session.items.indexOfFirst { it.done.size < it.target.sets }.takeIf { it >= 0 } ?: max(0, session.items.lastIndex)

private fun nextUnfinished(session: WorkoutSession, after: Int): Int? {
  val n = session.items.size
  for (step in 1 until n) {
    val i = (after + step) % n
    if (session.items[i].done.size < session.items[i].target.sets) return i
  }
  return null
}

/**
 * The workout one exercise at a time, like a home-workout app: swipe between exercises, see
 * which set this is on a ring, nudge the weight and reps with big − and + buttons, and log.
 * After each set a full-screen rest countdown says what comes next.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GuidedWorkout(session: WorkoutSession, state: WorkoutUiState, actions: GuidedActions, modifier: Modifier = Modifier) {
  val items = session.items
  if (items.isEmpty()) {
    EmptyWorkout(actions.onAddExercise, modifier)
    return
  }
  val pager = rememberPagerState(initialPage = firstUnfinished(session)) { items.size }
  val scope = rememberCoroutineScope()

  // When the last set of an exercise is logged, move on to the next one that still has sets to do.
  var lastCounts by remember { mutableStateOf<Map<Long, Int>>(emptyMap()) }
  val counts = items.associate { it.id to it.done.size }
  LaunchedEffect(counts) {
    val current = items.getOrNull(pager.currentPage)
    val before = current?.let { lastCounts[it.id] }
    lastCounts = counts
    if (current != null && before != null && before < current.target.sets && current.done.size >= current.target.sets) {
      val next = nextUnfinished(session, pager.currentPage)
      if (next != null) {
        delay(650)
        pager.animateScrollToPage(next)
      }
    }
  }

  Box(modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
      WorkoutProgress(session, pager)
      HorizontalPager(state = pager, modifier = Modifier.weight(1f), key = { items.getOrNull(it)?.id ?: it }, beyondViewportPageCount = 1) { page ->
        val item = items.getOrNull(page) ?: return@HorizontalPager
        ExercisePage(
          item = item,
          hint = state.hints[item.id],
          draft = state.drafts[item.id] ?: SetDraft(),
          error = state.errors[item.id],
          allDone = items.all { it.done.size >= it.target.sets },
          hasNext = nextUnfinished(session, page) != null,
          onNext = { nextUnfinished(session, page)?.let { scope.launch { pager.animateScrollToPage(it) } } },
          actions = actions,
        )
      }
    }

    val rest = state.rest
    androidx.compose.animation.AnimatedVisibility(
      visible = rest != null,
      enter = fadeIn(tween(200)) + scaleIn(spring(dampingRatio = 0.7f, stiffness = 400f), initialScale = 0.92f),
      exit = fadeOut(tween(200)) + scaleOut(targetScale = 0.95f),
    ) {
      // Keeps showing the last timer while it fades out.
      var shown by remember { mutableStateOf(rest) }
      if (rest != null) shown = rest
      shown?.let { RestScreen(it, nextUp(session, pager.currentPage), actions.onExtendRest, actions.onEndRest) }
    }
  }
}

/** How far through the whole workout: sets done against sets planned, and which exercise this is. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkoutProgress(session: WorkoutSession, pager: PagerState) {
  val planned = session.items.sumOf { max(1, it.target.sets) }
  val done = session.items.sumOf { min(it.done.size, max(1, it.target.sets)) }
  Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    ChunkyBar(done / planned.toFloat(), color = Brand.colors.mint.fill, height = 14.dp, delayMillis = 0)
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        "Exercise ${pager.currentPage + 1} of ${session.items.size}",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.weight(1f),
      )
      // A dot per exercise: filled once its sets are done, wide for the one showing.
      Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        session.items.forEachIndexed { index, item ->
          val complete = item.done.size >= item.target.sets
          val current = index == pager.currentPage
          Box(
            Modifier.size(width = if (current) 18.dp else 8.dp, height = 8.dp)
              .background(
                when {
                  current -> Brand.colors.ember.fill
                  complete -> Brand.colors.mint.fill
                  else -> Brand.colors.track
                },
                CircleShape,
              )
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExercisePage(
  item: WorkoutItem,
  hint: Suggestion?,
  draft: SetDraft,
  error: String?,
  allDone: Boolean,
  hasNext: Boolean,
  onNext: () -> Unit,
  actions: GuidedActions,
) {
  val exercise = item.exercise
  val colors = Brand.colors
  val sets = max(1, item.target.sets)
  val done = item.done.size
  val complete = done >= sets
  var menuOpen by remember { mutableStateOf(false) }
  var holding by remember { mutableStateOf(false) }

  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Row(verticalAlignment = Alignment.Top) {
      Column(Modifier.weight(1f)) {
        Text(exercise.name, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        Text(
          "${item.target.describe(exercise.timed)} · rest ${item.restSeconds} s",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      IconButton(onClick = { actions.onInfo(exercise) }) { Icon(Icons.Filled.Info, contentDescription = "How to do ${exercise.name}", tint = colors.sky.text) }
      Box {
        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Options for ${exercise.name}") }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
          DropdownMenuItem(text = { Text("Swap exercise") }, onClick = { menuOpen = false; actions.onSwap(item) })
          DropdownMenuItem(text = { Text("Remove") }, onClick = { menuOpen = false; actions.onRemove(item) })
          DropdownMenuItem(text = { Text("Add exercise") }, onClick = { menuOpen = false; actions.onAddExercise() })
        }
      }
    }

    // Which set this is, on a ring that fills as sets are done.
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
      ProgressRing(
        progress = done / sets.toFloat(),
        modifier =
          Modifier.size(180.dp).semantics {
            contentDescription = if (complete) "All $sets sets done" else "Set ${done + 1} of $sets"
            liveRegion = LiveRegionMode.Polite
          },
        color = if (complete) colors.mint.fill else colors.ember.fill,
        stroke = 16.dp,
        delayMillis = 0,
      ) {
        AnimatedContent(targetState = complete to done, transitionSpec = { (scaleIn(spring(dampingRatio = 0.45f)) + fadeIn()) togetherWith (scaleOut() + fadeOut()) }, label = "set") { (finished, count) ->
          if (finished) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Icon(Icons.Filled.Check, contentDescription = null, tint = colors.mint.fill, modifier = Modifier.size(56.dp))
              Text("Done", style = MaterialTheme.typography.titleLarge, color = colors.mint.text)
            }
          } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text("SET", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text("${count + 1}", style = MaterialTheme.typography.displayLarge)
              Text("of $sets", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
        }
      }
    }

    if (item.done.isNotEmpty()) {
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item.done.forEachIndexed { index, set -> DoneSetChip(index, set, onClick = { actions.onEditSet(item, set) }) }
      }
    }

    if (hint != null && !complete) Coaching(hint)

    if (!complete || error != null) {
      Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (exercise.weighted) {
          val step = if (exercise.weightUnit == "kg each") 1.0 else 2.5
          Stepper(exercise.weightUnit, draft.weight, { actions.onDraft(item.id, draft.copy(weight = it)) }, step = step, decimal = true, modifier = Modifier.weight(1f))
        }
        Stepper(
          if (exercise.timed) "seconds" else "reps",
          draft.amount,
          { actions.onDraft(item.id, draft.copy(amount = it)) },
          step = if (exercise.timed) 5.0 else 1.0,
          decimal = false,
          modifier = Modifier.weight(1f),
        )
      }
      if (exercise.timed) {
        val seconds = draft.amount.toIntOrNull()?.takeIf { it > 0 } ?: item.target.holdSeconds
        ChunkyButton("Start ${seconds} s timer", { holding = true }, Modifier.fillMaxWidth(), accent = colors.sky, style = ChunkyStyle.SOFT, icon = AppIcons.Timer)
      }
      error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.shake(it)) }
    }

    Spacer(Modifier.height(4.dp))
    when {
      !complete -> ChunkyButton("Log set ${done + 1}", { actions.onLog(item) }, Modifier.fillMaxWidth(), accent = colors.mint, icon = Icons.Filled.Check)
      allDone -> {
        Text("Every set is done. Great work!", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        ChunkyButton("Finish workout", actions.onFinish, Modifier.fillMaxWidth().pulse(), icon = AppIcons.Trophy)
      }
      hasNext -> ChunkyButton("Next exercise", onNext, Modifier.fillMaxWidth().pulse(), icon = AppIcons.SkipNext)
      else -> Unit
    }
    if (complete) {
      ChunkyButton("Log an extra set", { actions.onLog(item) }, Modifier.fillMaxWidth(), style = ChunkyStyle.OUTLINE, accent = colors.mint, icon = Icons.Filled.Add)
    }
    Spacer(Modifier.height(16.dp))
  }

  if (holding) {
    val seconds = draft.amount.toIntOrNull()?.takeIf { it > 0 } ?: item.target.holdSeconds
    HoldTimer(
      seconds = seconds,
      onDone = { held ->
        holding = false
        if (held > 0) actions.onDraft(item.id, draft.copy(amount = held.toString()))
      },
    )
  }
}

/** A set already logged, as a green pill; tapping it corrects or removes it. */
@Composable
private fun DoneSetChip(index: Int, set: LoggedSet, onClick: () -> Unit) {
  val mint = Brand.colors.mint
  Row(
    Modifier.popIn()
      .background(mint.soft, RoundedCornerShape(50))
      .border(2.dp, mint.fill.copy(alpha = 0.4f), RoundedCornerShape(50))
      .clickable(onClickLabel = "Change this set", onClick = onClick)
      .padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Box(Modifier.size(22.dp).background(mint.fill, CircleShape), contentAlignment = Alignment.Center) {
      Icon(Icons.Filled.Check, contentDescription = null, tint = mint.onFill, modifier = Modifier.size(14.dp))
    }
    Text("${index + 1} · ${set.describe()}", style = MaterialTheme.typography.labelLarge, color = mint.onSoft)
  }
}

/** The coach's word for this exercise: what to aim for, and what was done last time. */
@Composable
private fun Coaching(hint: Suggestion) {
  AccentCard(Brand.colors.sky, Modifier.fillMaxWidth(), soft = true, contentPadding = PaddingValues(12.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Mascot(MascotMood.IDLE, Modifier.size(52.dp))
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(hint.advice, style = MaterialTheme.typography.bodyMedium)
        hint.lastTime?.let { last ->
          val date = hint.lastDate?.format(HINT_DATE)
          Text(if (date != null) "Last time ($date): $last" else "Last time: $last", style = MaterialTheme.typography.bodySmall, color = LocalContentColor.current.copy(alpha = 0.75f))
        }
      }
    }
  }
}

/** A number with big − and + buttons either side; the number itself can be typed over. */
@Composable
private fun Stepper(label: String, value: String, onValue: (String) -> Unit, step: Double, decimal: Boolean, modifier: Modifier = Modifier) {
  val colors = Brand.colors
  val haptics = LocalHapticFeedback.current
  fun nudge(direction: Int) {
    val current = ProfileDraft.parseNumber(value) ?: 0.0
    val next = (current + direction * step).coerceAtLeast(0.0)
    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    onValue(if (decimal) ProgressionEngine.kg(next) else next.toInt().toString())
  }
  Column(
    modifier.background(colors.card, RoundedCornerShape(20.dp)).border(2.dp, colors.cardBorder, RoundedCornerShape(20.dp)).padding(10.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    SectionLabel(label)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      ChunkyIconButton(onClick = { nudge(-1) }, contentDescription = "Less", size = 40.dp, accent = colors.ember) {
        Text("−", style = MaterialTheme.typography.titleLarge, color = LocalContentColor.current)
      }
      BasicTextField(
        value = value,
        onValueChange = { onValue(it.take(6)) },
        singleLine = true,
        textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(colors.ember.fill),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = ImeAction.Done),
        modifier = Modifier.weight(1f).semantics { contentDescription = label },
      )
      ChunkyIconButton(onClick = { nudge(1) }, contentDescription = "More", size = 40.dp, accent = colors.ember) {
        Text("+", style = MaterialTheme.typography.titleLarge, color = LocalContentColor.current)
      }
    }
  }
}

/** What follows the rest: the set still to do here, or the next exercise with sets left. */
private fun nextUp(session: WorkoutSession, page: Int): Pair<String, String>? {
  val here = session.items.getOrNull(page)
  val item =
    if (here != null && here.done.size < here.target.sets) here else nextUnfinished(session, page)?.let { session.items[it] } ?: return null
  return item.exercise.name to "Set ${item.done.size + 1} of ${max(1, item.target.sets)}"
}

/** The full-screen rest between sets: a ring that runs down, and what comes next. */
@Composable
private fun RestScreen(timer: RestTimer, next: Pair<String, String>?, onExtend: () -> Unit, onEnd: () -> Unit) {
  val sky = Brand.colors.sky
  var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
  val haptics = LocalHapticFeedback.current
  LaunchedEffect(timer) {
    while (true) {
      now = SystemClock.elapsedRealtime()
      if (now >= timer.endsAtMillis) break
      withFrameMillis {}
    }
    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    delay(REST_OVER_SHOWN_MILLIS)
    onEnd()
  }
  val leftMillis = (timer.endsAtMillis - now).coerceAtLeast(0)
  val leftSeconds = (leftMillis + 999) / 1000
  val over = leftSeconds == 0L

  Column(
    Modifier.fillMaxSize()
      .background(if (over) Brand.colors.mint.fill else sky.fill)
      // Takes every touch, so nothing underneath is pressed by mistake.
      .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
      .statusBarsPadding()
      .navigationBarsPadding()
      .padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
  ) {
    val ink = if (over) Brand.colors.mint.onFill else sky.onFill
    Text(if (over) "Rest over" else "Rest", style = MaterialTheme.typography.headlineLarge, color = ink, modifier = Modifier.semantics { heading() })
    ProgressRing(
      progress = if (over) 1f else leftMillis / (timer.totalSeconds * 1000f),
      modifier = Modifier.size(240.dp),
      color = ink,
      trackColor = ink.copy(alpha = 0.22f),
      stroke = 18.dp,
      animate = false,
    ) {
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Mascot(if (over) MascotMood.HAPPY else MascotMood.SLEEPY, Modifier.size(72.dp))
        Text(
          String.format(Locale.US, "%d:%02d", leftSeconds / 60, leftSeconds % 60),
          style = MaterialTheme.typography.displayMedium,
          color = ink,
          modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
      }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      val accent = if (over) Brand.colors.mint else sky
      ChunkyButton("+30 s", onExtend, Modifier.weight(1f), accent = accent.inverse(), style = ChunkyStyle.FILLED)
      ChunkyButton(if (over) "Go" else "Skip", onEnd, Modifier.weight(1f), accent = accent.inverse(), style = ChunkyStyle.FILLED)
    }
    if (next != null) {
      Column(
        Modifier.fillMaxWidth().background(ink.copy(alpha = 0.14f), RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Text("NEXT UP", style = MaterialTheme.typography.labelMedium, color = ink.copy(alpha = 0.8f))
        Text(next.first, style = MaterialTheme.typography.titleLarge, color = ink)
        Text(next.second, style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = 0.9f))
      }
    } else {
      Text("All sets done. Finish when you are ready.", style = MaterialTheme.typography.titleMedium, color = ink, textAlign = TextAlign.Center)
    }
  }
}

/** A countdown for a held exercise such as a plank. [onDone] gets the seconds held (0 if cancelled at once). */
@Composable
private fun HoldTimer(seconds: Int, onDone: (Int) -> Unit) {
  val mint = Brand.colors.mint
  val haptics = LocalHapticFeedback.current
  val start = remember { SystemClock.elapsedRealtime() }
  var now by remember { mutableLongStateOf(start) }
  val total = seconds * 1000L
  LaunchedEffect(Unit) {
    while (now - start < total) {
      withFrameMillis {}
      now = SystemClock.elapsedRealtime()
    }
    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    delay(900)
    onDone(seconds)
  }
  val elapsed = (now - start).coerceAtMost(total)
  val left = ((total - elapsed) + 999) / 1000
  androidx.compose.ui.window.Dialog(onDismissRequest = { onDone(((now - start) / 1000).toInt()) }) {
    Column(
      Modifier.fillMaxWidth().background(mint.fill, RoundedCornerShape(28.dp)).padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Text(if (left == 0L) "Done!" else "Hold it", style = MaterialTheme.typography.headlineMedium, color = mint.onFill)
      ProgressRing(
        progress = 1f - elapsed / total.toFloat(),
        modifier = Modifier.size(200.dp),
        color = mint.onFill,
        trackColor = mint.onFill.copy(alpha = 0.22f),
        stroke = 16.dp,
        animate = false,
      ) {
        Text("$left", style = MaterialTheme.typography.displayLarge, color = mint.onFill, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
      }
      ChunkyButton("Stop", { onDone(((now - start) / 1000).toInt()) }, Modifier.fillMaxWidth(), accent = mint.inverse())
    }
  }
}

/**
 * "Ready? 3, 2, 1, go!" before the first set of a fresh workout. A tap anywhere skips it.
 */
@Composable
internal fun ReadyCountdown(name: String, onDone: () -> Unit) {
  val ember = Brand.colors.ember
  val haptics = LocalHapticFeedback.current
  var count by remember { mutableIntStateOf(4) }
  LaunchedEffect(Unit) {
    delay(900)
    for (n in 3 downTo 0) {
      count = n
      haptics.performHapticFeedback(if (n == 0) HapticFeedbackType.Confirm else HapticFeedbackType.SegmentTick)
      delay(if (n == 0) 700 else 850)
    }
    onDone()
  }
  Column(
    Modifier.fillMaxSize()
      .background(ember.fill)
      .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Skip", onClick = onDone)
      .statusBarsPadding()
      .navigationBarsPadding()
      .padding(24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
  ) {
    Mascot(if (count == 0) MascotMood.CHEER else MascotMood.WAVE, Modifier.size(150.dp))
    Text(name, style = MaterialTheme.typography.titleLarge, color = ember.onFill.copy(alpha = 0.9f), textAlign = TextAlign.Center)
    AnimatedContent(
      targetState = count,
      transitionSpec = { (scaleIn(spring(dampingRatio = 0.4f, stiffness = 500f), initialScale = 0.3f) + fadeIn()) togetherWith (scaleOut(targetScale = 1.6f) + fadeOut(tween(150))) },
      label = "count",
    ) { n ->
      Text(
        when (n) {
          4 -> "Ready?"
          0 -> "Go!"
          else -> "$n"
        },
        style = if (n in 1..3) MaterialTheme.typography.displayLarge.copy(fontSize = MaterialTheme.typography.displayLarge.fontSize * 2) else MaterialTheme.typography.displayMedium,
        color = ember.onFill,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
      )
    }
    Text("Tap to skip", style = MaterialTheme.typography.labelLarge, color = ember.onFill.copy(alpha = 0.75f))
  }
}

@Composable
private fun EmptyWorkout(onAdd: () -> Unit, modifier: Modifier = Modifier) {
  Column(
    modifier.fillMaxSize().padding(32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
  ) {
    Mascot(MascotMood.SLEEPY, Modifier.size(130.dp))
    Text("Add the exercises you are doing, then log each set as you finish it.", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    ChunkyButton("Add exercise", onAdd, Modifier.fillMaxWidth().pulse(), icon = Icons.Filled.Add)
  }
}

private const val REST_OVER_SHOWN_MILLIS = 2_000L
private val HINT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
