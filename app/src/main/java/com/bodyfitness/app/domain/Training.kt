package com.bodyfitness.app.domain

/** The basic movements training is built from. A plan is a list of these; exercises fill them. */
enum class MovementPattern {
  SQUAT,
  HINGE,
  LUNGE,
  PUSH_HORIZONTAL,
  PUSH_VERTICAL,
  PULL_HORIZONTAL,
  PULL_VERTICAL,
  CORE,
  GLUTE,
  BICEPS,
  TRICEPS,
  SHOULDER_SIDE,
  REAR_DELT,
  CALF,
  LEG_CURL,
  LEG_EXTENSION;

  /** Multi-joint movements: trained first, with more rest. */
  val compound: Boolean
    get() = this in COMPOUND

  private companion object {
    val COMPOUND = setOf(SQUAT, HINGE, LUNGE, PUSH_HORIZONTAL, PUSH_VERTICAL, PULL_HORIZONTAL, PULL_VERTICAL)
  }
}

/** What an exercise needs. The first six are things people own at home; see [Equipment]. */
enum class Gear {
  DUMBBELLS,
  BARBELL,
  BENCH,
  KETTLEBELL,
  BANDS,
  PULL_UP_BAR,
  CABLE,
  MACHINE,
  OTHER;

  /** Whether the load is a number worth recording (plates, dumbbells, a weight stack). */
  val weighted: Boolean
    get() = this == DUMBBELLS || this == BARBELL || this == KETTLEBELL || this == CABLE || this == MACHINE

  companion object {
    /** A gym is assumed to have everything. */
    val GYM: Set<Gear> = entries.toSet()

    fun of(equipment: Set<Equipment>): Set<Gear> = equipment.map { valueOf(it.name) }.toSet()
  }
}

enum class ExerciseKind {
  STRENGTH,
  CARDIO,
  STRETCH,
  PLYO,
}

/** Where a workout happens, which decides the exercises that fill each movement. */
enum class Place {
  GYM,
  HOME,
}

data class Exercise(
  val id: String,
  val name: String,
  val kind: ExerciseKind,
  val pattern: MovementPattern?,
  val gear: Set<Gear>,
  val muscles: List<String>,
  val secondaryMuscles: List<String> = emptyList(),
  /** The least experience someone should have before a plan gives them this exercise. */
  val level: Experience = Experience.BEGINNER,
  /** Preference within its pattern for generated plans (lower first); null if not shortlisted. */
  val rank: Int? = null,
  /** Held for time (a plank) rather than counted in repetitions. */
  val timed: Boolean = false,
  val aliases: String = "",
  val instructions: List<String> = emptyList(),
  val custom: Boolean = false,
) {
  val weighted: Boolean
    get() = gear.any { it.weighted }

  fun doableWith(available: Set<Gear>): Boolean = available.containsAll(gear)
}

/** The gear available to the user in [place]. */
fun Profile.gearAt(place: Place): Set<Gear> = if (place == Place.GYM) Gear.GYM else Gear.of(homeEquipment)

/** The places this user trains in, in the order they should be offered. */
val Profile.places: List<Place>
  get() =
    when (this.place) {
      TrainingPlace.GYM -> listOf(Place.GYM)
      TrainingPlace.HOME -> listOf(Place.HOME)
      TrainingPlace.BOTH -> listOf(Place.GYM, Place.HOME)
    }

/** What to aim for when an exercise is added to a workout by hand rather than by a plan. */
fun Exercise.defaultTarget(): Prescription =
  when {
    timed -> Prescription(sets = 3, repMin = 1, repMax = 1, holdSeconds = 30)
    pattern?.compound == true -> Prescription(sets = 3, repMin = 8, repMax = 12, holdSeconds = 30)
    else -> Prescription(sets = 3, repMin = 10, repMax = 15, holdSeconds = 30)
  }

fun Exercise.defaultRestSeconds(): Int =
  when {
    timed -> 45
    pattern?.compound == true -> 90
    else -> 60
  }

/** How much of an exercise to do. */
data class Prescription(
  val sets: Int,
  val repMin: Int,
  val repMax: Int,
  /** Target per set when the exercise is held for time; the rep range is ignored then. */
  val holdSeconds: Int,
) {
  fun describe(timed: Boolean): String = if (timed) "$sets × $holdSeconds s" else if (repMin == repMax) "$sets × $repMin" else "$sets × $repMin–$repMax"
}

/** The saved training plan: a repeating cycle of workouts. */
data class Plan(val id: Long, val name: String, val note: String?, val days: List<PlanDay>) {
  /** The workout that follows [lastDayId] in the cycle; the first one if that is unknown. */
  fun dayAfter(lastDayId: Long?): PlanDay? {
    if (days.isEmpty()) return null
    val index = days.indexOfFirst { it.id == lastDayId }
    return days[(index + 1) % days.size]
  }
}

data class PlanDay(val id: Long, val name: String, val slots: List<PlanSlot>) {
  /** The movements that can be done in [place], in order. */
  fun slotsFor(place: Place): List<PlanSlot> = slots.filter { it.exercise(place) != null }
}

data class PlanSlot(
  val id: Long,
  val pattern: MovementPattern,
  val target: Prescription,
  val restSeconds: Int,
  val gym: Exercise?,
  val home: Exercise?,
) {
  fun exercise(place: Place): Exercise? = if (place == Place.GYM) gym else home
}

/** A training plan before it is saved. */
data class PlanSpec(val name: String, val days: List<PlanDaySpec>, val note: String? = null)

data class PlanDaySpec(val name: String, val slots: List<PlanSlotSpec>)

/** One movement in a workout, with how much of it to do and the exercise that fills it in each place. */
data class PlanSlotSpec(
  val pattern: MovementPattern,
  val sets: Int,
  val repMin: Int,
  val repMax: Int,
  /** Target per set, used instead of the rep range when the chosen exercise is held for time. */
  val holdSeconds: Int,
  val restSeconds: Int,
  val gymExerciseId: String? = null,
  val homeExerciseId: String? = null,
) {
  fun exerciseId(place: Place): String? = if (place == Place.GYM) gymExerciseId else homeExerciseId
}
