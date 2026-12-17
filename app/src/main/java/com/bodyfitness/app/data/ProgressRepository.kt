package com.bodyfitness.app.data

import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.domain.ActivitySummary
import com.bodyfitness.app.domain.TrendEngine
import com.bodyfitness.app.domain.TrendVerdict
import com.bodyfitness.app.domain.WeightTrend
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** Where the user stands against their plan, in the few numbers the coach needs. */
data class ProgressBrief(
  /** The smoothed weight, which is steadier than the last weigh-in. */
  val trendKg: Double?,
  /** Measured change per week over the last four weeks, negative when losing. */
  val weeklyChangeKg: Double?,
  /** What the calorie target was set to achieve. */
  val plannedWeeklyKg: Double?,
  val verdict: TrendVerdict,
  /** The verdict in a sentence, or null when there is too little to go on. */
  val advice: String?,
  val activity: ActivitySummary?,
)

/** Read access to [ProgressBrief]; lets the coach be tested without a database. */
fun interface ProgressSource {
  suspend fun brief(): ProgressBrief
}

/** Puts weigh-ins, the plan and recorded activity together into how things are going. */
@Singleton
class ProgressRepository
@Inject
constructor(
  private val body: BodyRepository,
  private val user: UserStateRepository,
  private val activity: ActivitySource,
  private val clock: Clock,
) : ProgressSource {

  /** Every weigh-in with its trend, and how the trend compares with the plan. */
  val weightTrend: Flow<WeightTrend> =
    combine(body.series(MetricType.WEIGHT_KG), user.snapshot) { entries, snapshot ->
      TrendEngine.weightTrend(entries.map { it.reading }, snapshot?.targets?.weeklyChangeKg, LocalDate.now(clock))
    }

  override suspend fun brief(): ProgressBrief {
    val planned = user.current()?.targets?.weeklyChangeKg
    val trend = TrendEngine.weightTrend(body.seriesNow(MetricType.WEIGHT_KG).map { it.reading }, planned, LocalDate.now(clock))
    return ProgressBrief(
      trendKg = trend.current,
      weeklyChangeKg = trend.weeklyChangeKg,
      plannedWeeklyKg = planned,
      verdict = trend.verdict,
      advice = planned?.let { TrendEngine.advice(trend.verdict, it, trend.weeklyChangeKg) },
      activity = activity.summary(),
    )
  }
}
