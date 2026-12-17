package com.bodyfitness.app.domain

import java.time.LocalDate

enum class Sex {
  MALE,
  FEMALE,
}

enum class Goal {
  LOSE_FAT,
  MAINTAIN,
  BUILD_MUSCLE,
}

/** How quickly to move towards the goal. Ignored for [Goal.MAINTAIN]. */
enum class Pace {
  GENTLE,
  STEADY,
  FAST,
}

/** How active daily life is, not counting workouts (those are counted separately). */
enum class ActivityLevel {
  SEDENTARY,
  LIGHT,
  MODERATE,
  ACTIVE,
}

enum class Experience {
  BEGINNER,
  INTERMEDIATE,
  ADVANCED,
}

enum class TrainingPlace {
  GYM,
  HOME,
  BOTH,
}

/** Equipment the user has at home. A gym is assumed to have everything. */
enum class Equipment {
  DUMBBELLS,
  BARBELL,
  BENCH,
  KETTLEBELL,
  BANDS,
  PULL_UP_BAR,
}

enum class Diet {
  VEGETARIAN,
  EGGETARIAN,
  NON_VEGETARIAN,
  VEGAN,
}

/** Everything the app knows about the user that does not change day to day. */
data class Profile(
  val name: String = "",
  val sex: Sex,
  val birthYear: Int,
  val heightCm: Double,
  val goal: Goal,
  val pace: Pace = Pace.STEADY,
  val activity: ActivityLevel,
  val experience: Experience,
  /** Workouts per week. */
  val trainingDays: Int,
  val sessionMinutes: Int,
  val place: TrainingPlace,
  val homeEquipment: Set<Equipment> = emptySet(),
  val diet: Diet,
) {
  /** Age in whole years; only the birth year is stored, so it can be off by one. */
  fun age(today: LocalDate): Int = today.year - birthYear

  companion object {
    val AGE_RANGE = 13..100
    val HEIGHT_CM_RANGE = 100.0..250.0
    val WEIGHT_KG_RANGE = 25.0..350.0
    val TRAINING_DAYS_RANGE = 1..7
    val SESSION_MINUTES_OPTIONS = listOf(20, 30, 45, 60, 75, 90)
  }
}

/** What to eat each day to move towards the goal. */
data class Targets(
  val calories: Int,
  val proteinG: Int,
  val carbsG: Int,
  val fatG: Int,
  /** Calories that would keep the user's weight where it is. */
  val maintenanceCalories: Int,
  /** Expected weight change per week at [calories]; negative when losing. */
  val weeklyChangeKg: Double,
  /** Why the numbers are not simply what the goal and pace asked for, if anything was limited. */
  val limit: TargetLimit? = null,
)

enum class TargetLimit {
  /** The deficit was reduced so intake stays above a safe minimum. */
  CALORIE_FLOOR,
  /** The deficit was capped at a quarter of maintenance. */
  DEFICIT_CAP,
  /** Under 18: no deficit is set at all. */
  MINOR,
}
