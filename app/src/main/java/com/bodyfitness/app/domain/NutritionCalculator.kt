package com.bodyfitness.app.domain

import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Turns a profile and a body weight into daily calorie and macro targets.
 *
 * All of the app's nutrition arithmetic lives here, in plain code, so the numbers are the same
 * every time and never depend on what a language model happens to say.
 */
object NutritionCalculator {

  /** Energy in a kilogram of body-weight change, the usual planning figure. */
  const val KCAL_PER_KG = 7700.0

  private const val MIN_CALORIES_MALE = 1500
  private const val MIN_CALORIES_FEMALE = 1200
  private const val MAX_DEFICIT_FRACTION = 0.25
  private const val ADULT_AGE = 18
  /** Above this body-mass index, protein and fat are scaled to a leaner reference weight. */
  private const val REFERENCE_BMI = 27.5
  private const val MAX_PROTEIN_ENERGY_FRACTION = 0.35
  private const val FAT_ENERGY_FRACTION = 0.25
  private const val MIN_FAT_G_PER_KG = 0.6

  /** Resting energy use per day (Mifflin-St Jeor). */
  fun restingCalories(sex: Sex, weightKg: Double, heightCm: Double, age: Int): Double =
    10.0 * weightKg + 6.25 * heightCm - 5.0 * age + if (sex == Sex.MALE) 5.0 else -161.0

  /** Multiplier from resting to total daily energy use: daily life plus workouts. */
  fun activityFactor(activity: ActivityLevel, trainingDays: Int): Double {
    val daily =
      when (activity) {
        ActivityLevel.SEDENTARY -> 1.2
        ActivityLevel.LIGHT -> 1.3
        ActivityLevel.MODERATE -> 1.45
        ActivityLevel.ACTIVE -> 1.6
      }
    return min(daily + 0.045 * trainingDays.coerceIn(0, 7), 1.9)
  }

  fun maintenanceCalories(profile: Profile, weightKg: Double, today: LocalDate): Double =
    restingCalories(profile.sex, weightKg, profile.heightCm, profile.age(today)) *
      activityFactor(profile.activity, profile.trainingDays)

  fun targets(profile: Profile, weightKg: Double, today: LocalDate): Targets {
    val maintenance = maintenanceCalories(profile, weightKg, today)
    var limit: TargetLimit? = null

    val calories =
      when (profile.goal) {
        Goal.MAINTAIN -> maintenance
        Goal.BUILD_MUSCLE ->
          maintenance *
            when (profile.pace) {
              Pace.GENTLE -> 1.05
              Pace.STEADY -> 1.10
              Pace.FAST -> 1.15
            }
        Goal.LOSE_FAT -> {
          if (profile.age(today) < ADULT_AGE) {
            limit = TargetLimit.MINOR
            maintenance
          } else {
            // Paced as a share of body weight per week, so it scales with the person.
            val weeklyLossKg =
              weightKg *
                when (profile.pace) {
                  Pace.GENTLE -> 0.0025
                  Pace.STEADY -> 0.005
                  Pace.FAST -> 0.0075
                }
            var deficit = weeklyLossKg * KCAL_PER_KG / 7.0
            if (deficit > maintenance * MAX_DEFICIT_FRACTION) {
              deficit = maintenance * MAX_DEFICIT_FRACTION
              limit = TargetLimit.DEFICIT_CAP
            }
            val floor = (if (profile.sex == Sex.MALE) MIN_CALORIES_MALE else MIN_CALORIES_FEMALE).toDouble()
            val wanted = maintenance - deficit
            if (wanted < floor) {
              limit = TargetLimit.CALORIE_FLOOR
              // Never above maintenance: a floor must not turn a deficit into a surplus.
              min(floor, maintenance)
            } else {
              wanted
            }
          }
        }
      }

    val heightM = profile.heightCm / 100.0
    val referenceWeight = min(weightKg, REFERENCE_BMI * heightM * heightM)
    val proteinPerKg =
      when (profile.goal) {
        Goal.LOSE_FAT -> 2.0
        Goal.BUILD_MUSCLE -> 1.8
        Goal.MAINTAIN -> 1.6
      }
    val roundedCalories = roundTo(calories, 10)
    val protein = min(proteinPerKg * referenceWeight, roundedCalories * MAX_PROTEIN_ENERGY_FRACTION / 4.0)
    val fat = max(roundedCalories * FAT_ENERGY_FRACTION / 9.0, MIN_FAT_G_PER_KG * referenceWeight)
    val proteinG = roundTo(protein, 5)
    val fatG = roundTo(fat, 5)
    val carbsG = max(0, roundTo((roundedCalories - proteinG * 4 - fatG * 9) / 4.0, 5))

    return Targets(
      calories = roundedCalories,
      proteinG = proteinG,
      carbsG = carbsG,
      fatG = fatG,
      maintenanceCalories = roundTo(maintenance, 10),
      weeklyChangeKg = (calories - maintenance) * 7.0 / KCAL_PER_KG,
      limit = limit,
    )
  }

  private fun roundTo(value: Double, step: Int): Int = (value / step).roundToInt() * step
}
