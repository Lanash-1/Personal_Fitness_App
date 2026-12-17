package com.bodyfitness.app.feature.common

import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.domain.ActivityLevel
import com.bodyfitness.app.domain.Diet
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.FoodBasis
import com.bodyfitness.app.domain.Food
import com.bodyfitness.app.domain.Equipment
import com.bodyfitness.app.domain.Exercise
import com.bodyfitness.app.domain.Experience
import com.bodyfitness.app.domain.Gear
import com.bodyfitness.app.domain.Goal
import com.bodyfitness.app.domain.LoggedSet
import com.bodyfitness.app.domain.MovementPattern
import com.bodyfitness.app.domain.Pace
import com.bodyfitness.app.domain.Place
import com.bodyfitness.app.domain.ProgressionEngine
import com.bodyfitness.app.domain.Sex
import com.bodyfitness.app.domain.TrainingPlace
import com.bodyfitness.app.domain.WorkoutSession
import java.time.Duration
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the user sees for each choice: a short title and, where it helps, one line of detail. */
val Sex.title: String
  get() =
    when (this) {
      Sex.MALE -> "Male"
      Sex.FEMALE -> "Female"
    }

val Goal.title: String
  get() =
    when (this) {
      Goal.LOSE_FAT -> "Lose fat"
      Goal.MAINTAIN -> "Get fitter"
      Goal.BUILD_MUSCLE -> "Build muscle"
    }

val Goal.detail: String
  get() =
    when (this) {
      Goal.LOSE_FAT -> "Eat a little under what you burn while keeping your strength."
      Goal.MAINTAIN -> "Stay around your current weight and improve strength and stamina."
      Goal.BUILD_MUSCLE -> "Eat a little over what you burn and train to grow."
    }

val Pace.title: String
  get() =
    when (this) {
      Pace.GENTLE -> "Gentle"
      Pace.STEADY -> "Steady"
      Pace.FAST -> "Fast"
    }

val ActivityLevel.title: String
  get() =
    when (this) {
      ActivityLevel.SEDENTARY -> "Mostly sitting"
      ActivityLevel.LIGHT -> "Lightly active"
      ActivityLevel.MODERATE -> "On my feet"
      ActivityLevel.ACTIVE -> "Physical work"
    }

val ActivityLevel.detail: String
  get() =
    when (this) {
      ActivityLevel.SEDENTARY -> "Desk job or studying, little walking."
      ActivityLevel.LIGHT -> "Some walking most days, light chores."
      ActivityLevel.MODERATE -> "Standing or walking for much of the day."
      ActivityLevel.ACTIVE -> "Manual labour or many hours on the move."
    }

val Experience.title: String
  get() =
    when (this) {
      Experience.BEGINNER -> "New to it"
      Experience.INTERMEDIATE -> "Some experience"
      Experience.ADVANCED -> "Experienced"
    }

val Experience.detail: String
  get() =
    when (this) {
      Experience.BEGINNER -> "Less than six months of regular training."
      Experience.INTERMEDIATE -> "Six months to two years, comfortable with the main exercises."
      Experience.ADVANCED -> "More than two years of consistent training."
    }

val TrainingPlace.title: String
  get() =
    when (this) {
      TrainingPlace.GYM -> "Gym"
      TrainingPlace.HOME -> "Home"
      TrainingPlace.BOTH -> "Both"
    }

val Equipment.title: String
  get() =
    when (this) {
      Equipment.DUMBBELLS -> "Dumbbells"
      Equipment.BARBELL -> "Barbell"
      Equipment.BENCH -> "Bench"
      Equipment.KETTLEBELL -> "Kettlebell"
      Equipment.BANDS -> "Resistance bands"
      Equipment.PULL_UP_BAR -> "Pull-up bar"
    }

val Diet.title: String
  get() =
    when (this) {
      Diet.VEGETARIAN -> "Vegetarian"
      Diet.EGGETARIAN -> "Vegetarian + eggs"
      Diet.NON_VEGETARIAN -> "Non-vegetarian"
      Diet.VEGAN -> "Vegan"
    }

val Diet.detail: String
  get() =
    when (this) {
      Diet.VEGETARIAN -> "Dairy, pulses, grains and vegetables."
      Diet.EGGETARIAN -> "Vegetarian food and eggs."
      Diet.NON_VEGETARIAN -> "Meat, fish and eggs as well."
      Diet.VEGAN -> "No animal products."
    }

/** 80.0 -> "80", 72.46 -> "72.5". */
fun formatKg(kg: Double): String = formatDecimal(kg)

fun formatDecimal(value: Double): String {
  val rounded = Math.round(value * 10) / 10.0
  return if (rounded % 1.0 == 0.0) rounded.toLong().toString() else String.format(Locale.US, "%.1f", rounded)
}

/** A weight change with its direction spelled out: "down 2 kg", "up 0.4 kg", "no change". */
fun formatChange(deltaKg: Double): String {
  val size = formatDecimal(abs(deltaKg))
  return when {
    size == "0" -> "no change"
    deltaKg < 0 -> "down $size kg"
    else -> "up $size kg"
  }
}

val Place.title: String
  get() =
    when (this) {
      Place.GYM -> "Gym"
      Place.HOME -> "Home"
    }

val Gear.title: String
  get() =
    when (this) {
      Gear.DUMBBELLS -> "Dumbbells"
      Gear.BARBELL -> "Barbell"
      Gear.BENCH -> "Bench"
      Gear.KETTLEBELL -> "Kettlebell"
      Gear.BANDS -> "Bands"
      Gear.PULL_UP_BAR -> "Pull-up bar"
      Gear.CABLE -> "Cable machine"
      Gear.MACHINE -> "Machine"
      Gear.OTHER -> "Other equipment"
    }

val MovementPattern.title: String
  get() =
    when (this) {
      MovementPattern.SQUAT -> "Squat"
      MovementPattern.HINGE -> "Hip hinge"
      MovementPattern.LUNGE -> "Single leg"
      MovementPattern.PUSH_HORIZONTAL -> "Chest press"
      MovementPattern.PUSH_VERTICAL -> "Overhead press"
      MovementPattern.PULL_HORIZONTAL -> "Row"
      MovementPattern.PULL_VERTICAL -> "Pull-down"
      MovementPattern.CORE -> "Core"
      MovementPattern.GLUTE -> "Glutes"
      MovementPattern.BICEPS -> "Biceps"
      MovementPattern.TRICEPS -> "Triceps"
      MovementPattern.SHOULDER_SIDE -> "Side shoulders"
      MovementPattern.REAR_DELT -> "Rear shoulders"
      MovementPattern.CALF -> "Calves"
      MovementPattern.LEG_CURL -> "Hamstrings"
      MovementPattern.LEG_EXTENSION -> "Quads"
    }

/** "Dumbbells, Bench" or "No equipment". */
val Exercise.gearText: String
  get() = if (gear.isEmpty()) "No equipment" else gear.sortedBy { it.ordinal }.joinToString(", ") { it.title }

/** The unit beside the weight box: dumbbells and kettlebells are counted per hand. */
val Exercise.weightUnit: String
  get() = if (Gear.DUMBBELLS in gear && Gear.BARBELL !in gear) "kg each" else "kg"

/** "60 kg × 8", "12 reps", "45 s". */
fun LoggedSet.describe(): String =
  when {
    seconds != null -> weightKg?.let { "${ProgressionEngine.kg(it)} kg · $seconds s" } ?: "$seconds s"
    weightKg != null -> "${ProgressionEngine.kg(weightKg)} kg × ${reps ?: 0}"
    else -> "${reps ?: 0} reps"
  }

/** "48 min", "1 h 5 min". */
fun formatDuration(duration: Duration): String {
  val minutes = duration.toMinutes().coerceAtLeast(1)
  return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
}

/** "12 sets · 2,340 kg · 48 min"; parts with nothing to say are left out. */
fun WorkoutSession.summary(): String = buildList {
  add(if (setCount == 1) "1 set" else "$setCount sets")
  if (volumeKg >= 1) add(String.format(Locale.US, "%,d kg", Math.round(volumeKg)))
  // A workout typed in afterwards has no real duration.
  duration?.takeIf { it.seconds >= 60 }?.let { add(formatDuration(it)) }
}.joinToString(" · ")

val MealType.title: String
  get() =
    when (this) {
      MealType.BREAKFAST -> "Breakfast"
      MealType.LUNCH -> "Lunch"
      MealType.SNACK -> "Snacks"
      MealType.DINNER -> "Dinner"
    }

/** 1240.4 -> "1,240". */
fun formatKcal(kcal: Double): String = String.format(Locale.US, "%,d", kcal.roundToInt())

/** "116 kcal · protein 3.6 g": the two numbers people look for first. */
fun Nutrients.brief(): String = "${formatKcal(kcal)} kcal · protein ${formatDecimal(proteinG)} g"

/** A word on how much to trust a food's numbers, where that needs saying. */
val Food.caution: String?
  get() =
    when {
      custom -> "Your own food"
      basis == FoodBasis.ESTIMATE -> "Estimate"
      else -> null
    }

val MetricType.title: String
  get() =
    when (this) {
      MetricType.WEIGHT_KG -> "Weight"
      MetricType.BODY_FAT_PERCENT -> "Body fat"
      MetricType.WAIST_CM -> "Waist"
      MetricType.CHEST_CM -> "Chest"
      MetricType.HIPS_CM -> "Hips"
      MetricType.ARM_CM -> "Upper arm"
      MetricType.THIGH_CM -> "Thigh"
    }

/** How to take the measurement so that it can be compared with last time. */
val MetricType.howTo: String
  get() =
    when (this) {
      MetricType.WEIGHT_KG -> "Same scale, same time of day: best in the morning, before eating."
      MetricType.BODY_FAT_PERCENT -> "From a body-fat scale or calipers. Use the same method each time; they do not agree with each other."
      MetricType.WAIST_CM -> "Around the navel, standing relaxed, after breathing out."
      MetricType.CHEST_CM -> "Around the fullest part, tape level, after breathing out."
      MetricType.HIPS_CM -> "Around the widest part of the hips, feet together."
      MetricType.ARM_CM -> "Around the middle of the upper arm, hanging relaxed. Same arm each time."
      MetricType.THIGH_CM -> "Around the middle of the thigh, standing. Same leg each time."
    }

/** A number of the right size, for the hint when something else was typed. */
val MetricType.example: String
  get() =
    when (this) {
      MetricType.WEIGHT_KG -> "72.5"
      MetricType.BODY_FAT_PERCENT -> "18.5"
      MetricType.WAIST_CM -> "84"
      MetricType.CHEST_CM -> "98"
      MetricType.HIPS_CM -> "96"
      MetricType.ARM_CM -> "33.5"
      MetricType.THIGH_CM -> "56"
    }

/** "84 cm", "78.8 kg", "18.5 %". */
fun formatMeasure(type: MetricType, value: Double): String = "${formatDecimal(value)} ${type.unit}"

/** A change with its direction spelled out: "down 2 cm", "up 0.4 kg", "no change". */
fun formatChange(delta: Double, unit: String): String {
  val size = formatDecimal(abs(delta))
  return when {
    size == "0" -> "no change"
    delta < 0 -> "down $size $unit"
    else -> "up $size $unit"
  }
}

/** Where an entry came from, when it was not typed in by hand. */
val EntrySource.note: String?
  get() =
    when (this) {
      EntrySource.MANUAL -> null
      EntrySource.COACH -> "Saved by the coach"
      EntrySource.HEALTH_CONNECT -> "From Health Connect"
    }
