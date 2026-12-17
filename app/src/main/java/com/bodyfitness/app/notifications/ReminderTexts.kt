package com.bodyfitness.app.notifications

import com.bodyfitness.app.data.TodayOverview
import com.bodyfitness.app.data.TodayTrainingLine
import com.bodyfitness.app.domain.formatCount

/** What a reminder says. */
data class ReminderMessage(val title: String, val text: String)

/** The wording of reminders: made from the user's own numbers by the app, never by the model. */
object ReminderTexts {

  /**
   * The nudge to train, or null when there is nothing to nudge about: the user has trained
   * today already. [evenIfDone] is for the sample the user asks to see.
   */
  fun workout(overview: TodayOverview, evenIfDone: Boolean = false): ReminderMessage? =
    when (val training = overview.training) {
      is TodayTrainingLine.Done -> if (evenIfDone) ReminderMessage("Time to train", "You have trained today already (${training.workout}), so this reminder would stay quiet.") else null
      is TodayTrainingLine.InProgress -> ReminderMessage("Your workout is still open", "${training.workout}: pick up where you left off.")
      is TodayTrainingLine.Next -> ReminderMessage("Time to train", "Next up: ${training.workout}" + starting(training.exercises))
      TodayTrainingLine.NoPlan -> ReminderMessage("Time to train", "You have no plan yet. Make one on the Train tab, or start a free workout.")
    }

  fun checkIn(overview: TodayOverview): ReminderMessage {
    val targets = overview.targets
    val food =
      when {
        overview.kcalEaten == 0 -> "No food logged yet today."
        targets == null -> "Food: ${formatCount(overview.kcalEaten.toLong())} kcal so far."
        else -> "Food: ${formatCount(overview.kcalEaten.toLong())} of ${formatCount(targets.calories.toLong())} kcal, protein ${overview.proteinEaten} of ${targets.proteinG} g."
      }
    val training =
      when (val line = overview.training) {
        is TodayTrainingLine.Done -> " Trained: ${line.workout}."
        is TodayTrainingLine.InProgress -> " ${line.workout} is still open."
        // A day without training is not worth a remark: it may well be a rest day.
        else -> ""
      }
    return ReminderMessage("How did today go?", "$food$training Tap to go over it with your coach.")
  }

  private fun starting(exercises: List<String>): String =
    when (exercises.size) {
      0 -> "."
      1 -> ": ${exercises[0]}."
      else -> ", ${exercises.size} exercises starting with ${exercises[0]}."
    }
}
