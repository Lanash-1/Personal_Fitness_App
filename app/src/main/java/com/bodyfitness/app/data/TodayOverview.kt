package com.bodyfitness.app.data

import com.bodyfitness.app.domain.Targets
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.roundToInt

/** Where the user's day stands, for places outside the app's own screens: the widget and reminders. */
data class TodayOverview(
  /** False until the user has set up a profile. */
  val setUp: Boolean,
  val kcalEaten: Int,
  val proteinEaten: Int,
  /** Null until there is a weigh-in to work targets out from. */
  val targets: Targets?,
  val training: TodayTrainingLine,
)

sealed interface TodayTrainingLine {
  data object NoPlan : TodayTrainingLine

  data class InProgress(val workout: String) : TodayTrainingLine

  data class Done(val workout: String) : TodayTrainingLine

  data class Next(val workout: String, val exercises: List<String>) : TodayTrainingLine

  companion object {
    fun of(brief: TrainingBrief?, today: LocalDate): TodayTrainingLine =
      when {
        brief == null -> NoPlan
        brief.inProgress != null -> InProgress(brief.inProgress)
        brief.lastWorkout != null && brief.lastWorkoutDate == today -> Done(brief.lastWorkout)
        brief.nextWorkout != null -> Next(brief.nextWorkout, brief.nextExercises)
        else -> NoPlan
      }
  }
}

class TodayOverviewSource
@Inject
constructor(
  private val user: UserSnapshotSource,
  private val intake: IntakeSource,
  private val training: TrainingBriefSource,
  private val clock: Clock,
) {
  suspend fun now(): TodayOverview {
    val today = LocalDate.now(clock)
    val snapshot = user.current()
    val eaten = intake.eatenOn(today)
    return TodayOverview(
      setUp = snapshot != null,
      kcalEaten = eaten.kcal.roundToInt(),
      proteinEaten = eaten.proteinG.roundToInt(),
      targets = snapshot?.targets,
      training = TodayTrainingLine.of(training.brief(), today),
    )
  }
}
