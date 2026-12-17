package com.bodyfitness.app.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NutritionCalculatorTest {

  private val today: LocalDate = LocalDate.of(2026, 12, 15)

  private fun profile(
    sex: Sex = Sex.MALE,
    age: Int = 30,
    heightCm: Double = 175.0,
    goal: Goal = Goal.LOSE_FAT,
    pace: Pace = Pace.STEADY,
    activity: ActivityLevel = ActivityLevel.SEDENTARY,
    trainingDays: Int = 4,
  ) =
    Profile(
      sex = sex,
      birthYear = today.year - age,
      heightCm = heightCm,
      goal = goal,
      pace = pace,
      activity = activity,
      experience = Experience.BEGINNER,
      trainingDays = trainingDays,
      sessionMinutes = 45,
      place = TrainingPlace.BOTH,
      diet = Diet.VEGETARIAN,
    )

  @Test
  fun `resting calories follow Mifflin-St Jeor`() {
    assertEquals(1748.75, NutritionCalculator.restingCalories(Sex.MALE, 80.0, 175.0, 30), 0.001)
    assertEquals(1320.25, NutritionCalculator.restingCalories(Sex.FEMALE, 60.0, 165.0, 30), 0.001)
  }

  @Test
  fun `workouts raise the activity factor up to a ceiling`() {
    assertEquals(1.2, NutritionCalculator.activityFactor(ActivityLevel.SEDENTARY, 0), 1e-9)
    assertEquals(1.38, NutritionCalculator.activityFactor(ActivityLevel.SEDENTARY, 4), 1e-9)
    assertEquals(1.9, NutritionCalculator.activityFactor(ActivityLevel.ACTIVE, 7), 1e-9)
    assertEquals(1.9, NutritionCalculator.activityFactor(ActivityLevel.ACTIVE, 30), 1e-9)
  }

  @Test
  fun `steady fat loss for a typical man`() {
    // Resting 1748.75 x 1.38 = 2413; losing 0.5% of 80 kg a week is a 440 kcal daily deficit.
    val targets = NutritionCalculator.targets(profile(), weightKg = 80.0, today = today)

    assertEquals(2410, targets.maintenanceCalories)
    assertEquals(1970, targets.calories)
    assertEquals(160, targets.proteinG)
    assertEquals(55, targets.fatG)
    assertEquals(210, targets.carbsG)
    assertEquals(-0.4, targets.weeklyChangeKg, 0.001)
    assertNull(targets.limit)
  }

  @Test
  fun `maintenance keeps calories level`() {
    val targets = NutritionCalculator.targets(profile(goal = Goal.MAINTAIN), weightKg = 80.0, today = today)

    assertEquals(targets.maintenanceCalories, targets.calories)
    assertEquals(0.0, targets.weeklyChangeKg, 1e-9)
    assertEquals(130, targets.proteinG)
  }

  @Test
  fun `building muscle adds a surplus that grows with pace`() {
    val gentle = NutritionCalculator.targets(profile(goal = Goal.BUILD_MUSCLE, pace = Pace.GENTLE), 70.0, today)
    val fast = NutritionCalculator.targets(profile(goal = Goal.BUILD_MUSCLE, pace = Pace.FAST), 70.0, today)

    assertTrue(gentle.calories > gentle.maintenanceCalories)
    assertTrue(fast.calories > gentle.calories)
    assertTrue(fast.weeklyChangeKg > gentle.weeklyChangeKg && gentle.weeklyChangeKg > 0)
    assertEquals(125, gentle.proteinG)
  }

  @Test
  fun `a small woman is never taken below the calorie floor`() {
    val small = profile(sex = Sex.FEMALE, age = 45, heightCm = 150.0, pace = Pace.FAST, trainingDays = 1)

    val targets = NutritionCalculator.targets(small, weightKg = 50.0, today = today)

    assertEquals(1200, targets.calories)
    assertEquals(TargetLimit.CALORIE_FLOOR, targets.limit)
    assertTrue(targets.weeklyChangeKg < 0)
  }

  @Test
  fun `the floor never pushes intake above maintenance`() {
    val tiny = profile(sex = Sex.FEMALE, age = 80, heightCm = 145.0, trainingDays = 0)

    val targets = NutritionCalculator.targets(tiny, weightKg = 38.0, today = today)

    assertTrue(targets.calories <= targets.maintenanceCalories)
    assertEquals(TargetLimit.CALORIE_FLOOR, targets.limit)
  }

  @Test
  fun `a very heavy person's deficit is capped at a quarter of maintenance`() {
    val heavy = profile(pace = Pace.FAST, heightCm = 180.0)

    val targets = NutritionCalculator.targets(heavy, weightKg = 180.0, today = today)

    assertEquals(TargetLimit.DEFICIT_CAP, targets.limit)
    assertEquals(0.75, targets.calories.toDouble() / targets.maintenanceCalories, 0.01)
    // Protein is scaled to a leaner reference weight (BMI 27.5 at 180 cm is 89 kg), not to 180 kg.
    assertEquals(180, targets.proteinG)
  }

  @Test
  fun `under eighteen no deficit is set`() {
    val teen = profile(age = 16)

    val targets = NutritionCalculator.targets(teen, weightKg = 70.0, today = today)

    assertEquals(targets.maintenanceCalories, targets.calories)
    assertEquals(TargetLimit.MINOR, targets.limit)
  }

  @Test
  fun `macros add up to the calorie target`() {
    for (goal in Goal.entries) for (pace in Pace.entries) for (weight in listOf(45.0, 62.5, 80.0, 110.0)) {
      val targets = NutritionCalculator.targets(profile(goal = goal, pace = pace), weight, today)
      val fromMacros = targets.proteinG * 4 + targets.carbsG * 4 + targets.fatG * 9
      // Each macro is rounded to 5 g, so allow that much slack.
      assertEquals("$goal $pace $weight kg", targets.calories.toDouble(), fromMacros.toDouble(), 40.0)
      assertTrue(targets.proteinG * 4 <= targets.calories * 0.36)
    }
  }
}
