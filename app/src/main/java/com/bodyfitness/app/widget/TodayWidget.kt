package com.bodyfitness.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.material3.ColorProviders
import com.bodyfitness.app.core.LaunchRequests
import com.bodyfitness.app.theme.DarkScheme
import com.bodyfitness.app.theme.LightScheme
import com.bodyfitness.app.data.TodayOverview
import com.bodyfitness.app.data.TodayOverviewSource
import com.bodyfitness.app.data.TodayTrainingLine
import com.bodyfitness.app.data.db.AppDatabase
import com.bodyfitness.app.di.ApplicationScope
import com.bodyfitness.app.domain.formatCount
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** The home-screen widget: today's calories and protein against the targets, and what training is next. */
class TodayWidget : GlanceAppWidget() {

  override suspend fun provideGlance(context: Context, id: GlanceId) {
    val app = EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)
    val source = app.overview()
    val first = source.now()
    // While the widget is being drawn it follows the database directly.
    val changes = app.database().invalidationTracker.createFlow(*WidgetTables.ALL, emitInitialState = false).map { source.now() }
    provideContent {
      val day by remember { changes }.collectAsState(initial = first)
      // The app's own colours rather than the wallpaper's, so the widget looks like the app.
      GlanceTheme(colors = ColorProviders(light = LightScheme, dark = DarkScheme)) { TodayWidgetContent(day) }
    }
  }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = TodayWidget()
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
  fun overview(): TodayOverviewSource

  fun database(): AppDatabase
}

/** The lines the widget shows for a day. Kept apart from the drawing so the wording can be tested. */
data class TodayWidgetText(val headline: String, val progress: Float?, val detail: String?, val training: String?) {
  companion object {
    fun of(day: TodayOverview): TodayWidgetText {
      if (!day.setUp) return TodayWidgetText("Open BodyFitness to set up your profile.", null, null, null)
      val targets = day.targets
      val training =
        when (val line = day.training) {
          is TodayTrainingLine.InProgress -> "In progress: ${line.workout}"
          is TodayTrainingLine.Done -> "Trained today: ${line.workout}"
          is TodayTrainingLine.Next -> "Next: ${line.workout}"
          TodayTrainingLine.NoPlan -> "No training plan yet"
        }
      return if (targets == null) {
        TodayWidgetText("${formatCount(day.kcalEaten.toLong())} kcal eaten", null, "Protein ${day.proteinEaten} g", training)
      } else {
        TodayWidgetText(
          headline = "${formatCount(day.kcalEaten.toLong())} of ${formatCount(targets.calories.toLong())} kcal",
          progress = if (targets.calories > 0) (day.kcalEaten.toFloat() / targets.calories).coerceIn(0f, 1f) else null,
          detail = "Protein ${day.proteinEaten} of ${targets.proteinG} g",
          training = training,
        )
      }
    }
  }
}

@Composable
private fun TodayWidgetContent(day: TodayOverview) {
  val context = LocalContext.current
  val text = TodayWidgetText.of(day)
  val quiet = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Medium)
  val body = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp)
  Column(
    modifier =
      GlanceModifier.fillMaxSize()
        .appWidgetBackground()
        .background(GlanceTheme.colors.background)
        .cornerRadius(24.dp)
        .padding(14.dp)
        .clickable(actionStartActivity(LaunchRequests.intent(context, LaunchRequests.SECTION_TODAY)))
  ) {
    Text("TODAY", style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold), maxLines = 1)
    Spacer(GlanceModifier.height(2.dp))
    Text(text.headline, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold), maxLines = 2)
    text.progress?.let {
      Spacer(GlanceModifier.height(6.dp))
      LinearProgressIndicator(
        progress = it,
        modifier = GlanceModifier.fillMaxWidth().height(8.dp).cornerRadius(4.dp),
        color = GlanceTheme.colors.primary,
        backgroundColor = GlanceTheme.colors.surfaceVariant,
      )
    }
    text.detail?.let {
      Spacer(GlanceModifier.height(6.dp))
      Text(it, style = body, maxLines = 1)
    }
    text.training?.let {
      Spacer(GlanceModifier.defaultWeight())
      Text(it, style = quiet, maxLines = 1)
    }
  }
}

internal object WidgetTables {
  /** Every table the widget's lines are worked out from. */
  val ALL = arrayOf("profile", "body_metric", "meal_entry", "plan", "plan_day", "workout_session", "workout_item", "workout_set")
}

/** Keeps widgets on the home screen in step with what is logged in the app. */
@Singleton
class TodayWidgetUpdater
@Inject
constructor(@ApplicationContext private val context: Context, private val database: AppDatabase, @ApplicationScope private val scope: CoroutineScope) {

  /** Redraws the widgets whenever something they show changes, for as long as the app runs. */
  @OptIn(FlowPreview::class)
  fun start() {
    scope.launch {
      database.invalidationTracker.createFlow(*WidgetTables.ALL, emitInitialState = false).debounce(SETTLE_MILLIS).collect {
        runCatching { if (GlanceAppWidgetManager(context).getGlanceIds(TodayWidget::class.java).isNotEmpty()) TodayWidget().updateAll(context) }
      }
    }
  }

  /**
   * Asks the home screen to add the widget; the home screen shows its own confirmation.
   *
   * @return false if this home screen cannot do that, so the user has to add it by hand
   */
  fun requestAdd(): Boolean {
    val manager = AppWidgetManager.getInstance(context) ?: return false
    if (!manager.isRequestPinAppWidgetSupported) return false
    return manager.requestPinAppWidget(ComponentName(context, TodayWidgetReceiver::class.java), null, null)
  }

  private companion object {
    /** A workout or a meal is several writes in a row; one redraw after they settle is enough. */
    const val SETTLE_MILLIS = 500L
  }
}
