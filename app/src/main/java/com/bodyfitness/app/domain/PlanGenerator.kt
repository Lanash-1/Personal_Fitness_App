package com.bodyfitness.app.domain

import com.bodyfitness.app.domain.MovementPattern.BICEPS
import com.bodyfitness.app.domain.MovementPattern.CALF
import com.bodyfitness.app.domain.MovementPattern.CORE
import com.bodyfitness.app.domain.MovementPattern.GLUTE
import com.bodyfitness.app.domain.MovementPattern.HINGE
import com.bodyfitness.app.domain.MovementPattern.LEG_CURL
import com.bodyfitness.app.domain.MovementPattern.LEG_EXTENSION
import com.bodyfitness.app.domain.MovementPattern.LUNGE
import com.bodyfitness.app.domain.MovementPattern.PULL_HORIZONTAL
import com.bodyfitness.app.domain.MovementPattern.PULL_VERTICAL
import com.bodyfitness.app.domain.MovementPattern.PUSH_HORIZONTAL
import com.bodyfitness.app.domain.MovementPattern.PUSH_VERTICAL
import com.bodyfitness.app.domain.MovementPattern.REAR_DELT
import com.bodyfitness.app.domain.MovementPattern.SHOULDER_SIDE
import com.bodyfitness.app.domain.MovementPattern.SQUAT
import com.bodyfitness.app.domain.MovementPattern.TRICEPS

/**
 * Builds a training plan from a profile.
 *
 * The plan is written in movements, not exercises: "a squat, a push, a pull". Each movement is
 * then filled with the best exercise the user can actually do in each place they train, so the
 * same plan works in a gym and at home with a pair of dumbbells or nothing at all.
 *
 * This is deliberate, ordinary code. A phone-sized language model cannot reliably write a
 * balanced week of training, so it never has to: it asks for a plan and explains this one.
 */
object PlanGenerator {

  private class DayTemplate(val name: String, vararg val patterns: MovementPattern)

  // Movements in priority order: a short session keeps the first few.
  private val FULL_A = DayTemplate("Full body A", SQUAT, PUSH_HORIZONTAL, PULL_HORIZONTAL, HINGE, CORE, PUSH_VERTICAL, BICEPS, CALF)
  private val FULL_B = DayTemplate("Full body B", HINGE, PUSH_VERTICAL, PULL_VERTICAL, LUNGE, CORE, PUSH_HORIZONTAL, TRICEPS, GLUTE)
  private val UPPER_A = DayTemplate("Upper body A", PUSH_HORIZONTAL, PULL_HORIZONTAL, PUSH_VERTICAL, PULL_VERTICAL, TRICEPS, BICEPS, SHOULDER_SIDE, REAR_DELT)
  private val UPPER_B = DayTemplate("Upper body B", PULL_VERTICAL, PUSH_VERTICAL, PULL_HORIZONTAL, PUSH_HORIZONTAL, BICEPS, TRICEPS, REAR_DELT, SHOULDER_SIDE)
  private val LOWER_A = DayTemplate("Lower body A", SQUAT, HINGE, LUNGE, CORE, CALF, LEG_CURL, GLUTE, LEG_EXTENSION)
  private val LOWER_B = DayTemplate("Lower body B", HINGE, LUNGE, SQUAT, CORE, GLUTE, CALF, LEG_EXTENSION, LEG_CURL)
  private val PUSH_A = DayTemplate("Push A", PUSH_HORIZONTAL, PUSH_VERTICAL, TRICEPS, SHOULDER_SIDE, PUSH_HORIZONTAL, CORE, TRICEPS)
  private val PUSH_B = DayTemplate("Push B", PUSH_VERTICAL, PUSH_HORIZONTAL, SHOULDER_SIDE, TRICEPS, PUSH_HORIZONTAL, CORE, TRICEPS)
  private val PULL_A = DayTemplate("Pull A", PULL_VERTICAL, PULL_HORIZONTAL, BICEPS, REAR_DELT, PULL_HORIZONTAL, CORE, BICEPS)
  private val PULL_B = DayTemplate("Pull B", PULL_HORIZONTAL, PULL_VERTICAL, REAR_DELT, BICEPS, PULL_VERTICAL, CORE, BICEPS)
  private val LEGS_A = DayTemplate("Legs A", SQUAT, HINGE, LUNGE, CALF, CORE, LEG_CURL, GLUTE, LEG_EXTENSION)
  private val LEGS_B = DayTemplate("Legs B", HINGE, SQUAT, LUNGE, CORE, GLUTE, CALF, LEG_EXTENSION, LEG_CURL)

  /** Sessions a week the plan is written for; the seventh day is always rest. */
  const val MAX_TRAINING_DAYS = 6

  fun generate(profile: Profile, exercises: Collection<Exercise>): PlanSpec {
    val days = profile.trainingDays.coerceIn(1, MAX_TRAINING_DAYS)
    val beginner = profile.experience == Experience.BEGINNER
    val (label, templates) =
      when {
        days <= 3 -> "Full body" to listOf(FULL_A, FULL_B)
        // Beginners progress fastest repeating a few movements often, so they stay on a
        // two-way split however many days they train.
        days == 4 || beginner -> "Upper / lower" to listOf(UPPER_A, LOWER_A, UPPER_B, LOWER_B)
        days == 5 -> "Push / pull / legs + upper / lower" to listOf(PUSH_A, PULL_A, LEGS_A, UPPER_B, LOWER_B)
        else -> "Push / pull / legs" to listOf(PUSH_A, PULL_A, LEGS_A, PUSH_B, PULL_B, LEGS_B)
      }

    val staples = exercises.filter { it.rank != null && it.pattern != null }
    val slotsPerDay = slotCount(profile.sessionMinutes)
    // Exercises already given out, per place: the second workout that needs a squat gets a
    // different one when the equipment allows, for variety across the week.
    val used = profile.places.associateWith { mutableSetOf<String>() }

    val planDays =
      templates.map { template ->
        val slots = mutableListOf<PlanSlotSpec>()
        for (pattern in template.patterns) {
          // Each place is filled on its own: a movement the gym has a machine for may have no
          // home version, and the home workout then takes a later movement in its stead.
          val choices =
            profile.places.associateWith { place ->
              val inThisWorkout = slots.mapNotNull { it.exerciseId(place) }.toSet()
              if (inThisWorkout.size == slotsPerDay) null
              else pick(staples, pattern, profile.gearAt(place), profile.experience, avoid = used.getValue(place), never = inThisWorkout)
            }
          if (choices.values.all { it == null }) continue
          choices.forEach { (place, exercise) -> if (exercise != null) used.getValue(place) += exercise.id }
          slots += prescribe(pattern, profile).copy(gymExerciseId = choices[Place.GYM]?.id, homeExerciseId = choices[Place.HOME]?.id)
        }
        PlanDaySpec(template.name, slots)
      }

    return PlanSpec(
      name = "$label, ${days}x a week",
      days = planDays,
      note = "Seven days a week leaves no time to recover, so this plan uses six. Keep one day for rest.".takeIf { profile.trainingDays > MAX_TRAINING_DAYS },
    )
  }

  /**
   * The best exercise for [pattern] that [gear] and [level] allow.
   *
   * @param avoid exercises to pass over if there is another choice.
   * @param never exercises that must not be chosen (already in this workout).
   */
  fun pick(
    staples: Collection<Exercise>,
    pattern: MovementPattern,
    gear: Set<Gear>,
    level: Experience,
    avoid: Set<String> = emptySet(),
    never: Set<String> = emptySet(),
  ): Exercise? {
    val candidates =
      staples
        .filter { it.pattern == pattern && it.rank != null && it.level <= level && it.doableWith(gear) && it.id !in never }
        .sortedBy { it.rank }
    return candidates.firstOrNull { it.id !in avoid } ?: candidates.firstOrNull()
  }

  /** Exercises a session of [minutes] has room for, allowing for warm-up and changing over. */
  fun slotCount(minutes: Int): Int =
    when {
      minutes <= 20 -> 3
      minutes <= 30 -> 4
      minutes <= 45 -> 5
      minutes <= 60 -> 6
      minutes <= 75 -> 7
      else -> 8
    }

  private fun prescribe(pattern: MovementPattern, profile: Profile): PlanSlotSpec {
    val building = profile.goal == Goal.BUILD_MUSCLE
    val shortSession = profile.sessionMinutes <= 20
    return when {
      pattern == CORE ->
        PlanSlotSpec(pattern, sets = if (shortSession) 2 else 3, repMin = 10, repMax = 15, holdSeconds = if (profile.experience == Experience.BEGINNER) 30 else 45, restSeconds = 45)
      pattern.compound ->
        PlanSlotSpec(
          pattern,
          sets =
            when {
              shortSession -> 2
              profile.experience == Experience.ADVANCED -> 4
              else -> 3
            },
          repMin = if (building) 6 else 8,
          repMax = if (building) 10 else 12,
          holdSeconds = 30,
          restSeconds = if (building) 120 else 90,
        )
      else ->
        PlanSlotSpec(
          pattern,
          sets = if (shortSession || profile.experience == Experience.BEGINNER) 2 else 3,
          repMin = if (pattern == CALF) 12 else 10,
          repMax = if (pattern == CALF) 20 else 15,
          holdSeconds = 30,
          restSeconds = 60,
        )
    }
  }
}
