package com.bodyfitness.app.notifications

import com.bodyfitness.app.data.TodayOverview
import com.bodyfitness.app.data.TodayTrainingLine
import com.bodyfitness.app.domain.Targets
import com.bodyfitness.app.widget.TodayWidgetText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderTextsTest {

  private val targets = Targets(calories = 2630, proteinG = 140, carbsG = 350, fatG = 75, maintenanceCalories = 2390, weeklyChangeKg = 0.2)
  private val next = TodayTrainingLine.Next("Upper body A", listOf("Bench Press", "Barbell Row", "Overhead Press"))

  private fun day(kcal: Int = 1850, protein: Int = 96, targets: Targets? = this.targets, training: TodayTrainingLine = next, setUp: Boolean = true) =
    TodayOverview(setUp, kcal, protein, targets, training)

  @Test
  fun `the workout reminder names what is next`() {
    assertEquals(ReminderMessage("Time to train", "Next up: Upper body A, 3 exercises starting with Bench Press."), ReminderTexts.workout(day()))
    assertEquals("Next up: Plank day: Plank.", ReminderTexts.workout(day(training = TodayTrainingLine.Next("Plank day", listOf("Plank"))))!!.text)
    assertEquals(
      ReminderMessage("Your workout is still open", "Lower body A: pick up where you left off."),
      ReminderTexts.workout(day(training = TodayTrainingLine.InProgress("Lower body A"))),
    )
    assertEquals("You have no plan yet. Make one on the Train tab, or start a free workout.", ReminderTexts.workout(day(training = TodayTrainingLine.NoPlan))!!.text)
  }

  @Test
  fun `the workout reminder stays quiet once the day's training is done`() {
    val done = day(training = TodayTrainingLine.Done("Upper body A"))
    assertNull(ReminderTexts.workout(done))
    // Unless the user asked to see a sample: then it says why it would have been quiet.
    assertEquals("You have trained today already (Upper body A), so this reminder would stay quiet.", ReminderTexts.workout(done, evenIfDone = true)!!.text)
  }

  @Test
  fun `the check-in gives the day's own numbers`() {
    assertEquals(
      ReminderMessage("How did today go?", "Food: 1,850 of 2,630 kcal, protein 96 of 140 g. Tap to go over it with your coach."),
      ReminderTexts.checkIn(day()),
    )
    assertEquals(
      "Food: 1,850 of 2,630 kcal, protein 96 of 140 g. Trained: Upper body A. Tap to go over it with your coach.",
      ReminderTexts.checkIn(day(training = TodayTrainingLine.Done("Upper body A"))).text,
    )
    assertEquals("No food logged yet today. Tap to go over it with your coach.", ReminderTexts.checkIn(day(kcal = 0, protein = 0)).text)
    // No weigh-in yet, so no targets to hold the day against.
    assertEquals("Food: 640 kcal so far. Lower body A is still open. Tap to go over it with your coach.", ReminderTexts.checkIn(day(kcal = 640, targets = null, training = TodayTrainingLine.InProgress("Lower body A"))).text)
  }

  @Test
  fun `the widget shows the same day in a few lines`() {
    assertEquals(TodayWidgetText("1,850 of 2,630 kcal", 1850f / 2630f, "Protein 96 of 140 g", "Next: Upper body A"), TodayWidgetText.of(day()))
    // Over target: the bar is full, not overflowing.
    assertEquals(1f, TodayWidgetText.of(day(kcal = 3000)).progress)
    assertEquals(TodayWidgetText("640 kcal eaten", null, "Protein 30 g", "Trained today: Full body A"), TodayWidgetText.of(day(kcal = 640, protein = 30, targets = null, training = TodayTrainingLine.Done("Full body A"))))
    assertEquals("No training plan yet", TodayWidgetText.of(day(training = TodayTrainingLine.NoPlan)).training)
    assertEquals(TodayWidgetText("Open BodyFitness to set up your profile.", null, null, null), TodayWidgetText.of(day(setUp = false)))
  }
}
