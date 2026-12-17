package com.bodyfitness.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanGeneratorTest {

  private val index = Catalogue.index

  private fun profile(
    days: Int = 3,
    minutes: Int = 60,
    experience: Experience = Experience.INTERMEDIATE,
    place: TrainingPlace = TrainingPlace.GYM,
    equipment: Set<Equipment> = emptySet(),
    goal: Goal = Goal.LOSE_FAT,
  ) =
    Profile(
      name = "Asha",
      sex = Sex.FEMALE,
      birthYear = 1996,
      heightCm = 165.0,
      goal = goal,
      pace = Pace.STEADY,
      activity = ActivityLevel.LIGHT,
      experience = experience,
      trainingDays = days,
      sessionMinutes = minutes,
      place = place,
      homeEquipment = equipment,
      diet = Diet.VEGETARIAN,
    )

  private fun generate(profile: Profile) = PlanGenerator.generate(profile, index.staples)

  private fun PlanSpec.names(dayIndex: Int, place: Place): List<String> = days[dayIndex].slots.mapNotNull { it.exerciseId(place) }.map { index[it]!!.name }

  @Test
  fun `the split follows the number of training days`() {
    assertEquals(listOf("Full body A", "Full body B"), generate(profile(days = 2)).days.map { it.name })
    assertEquals(listOf("Full body A", "Full body B"), generate(profile(days = 3)).days.map { it.name })
    assertEquals(listOf("Upper body A", "Lower body A", "Upper body B", "Lower body B"), generate(profile(days = 4)).days.map { it.name })
    assertEquals(5, generate(profile(days = 5)).days.size)
    assertEquals(listOf("Push A", "Pull A", "Legs A", "Push B", "Pull B", "Legs B"), generate(profile(days = 6)).days.map { it.name })
    assertEquals("Full body, 3x a week", generate(profile(days = 3)).name)
  }

  @Test
  fun `beginners stay on a simple split however often they train`() {
    val plan = generate(profile(days = 6, experience = Experience.BEGINNER))

    assertEquals(4, plan.days.size)
    assertTrue(plan.name, plan.name.startsWith("Upper / lower"))
  }

  @Test
  fun `seven days a week is planned as six with a note about rest`() {
    val plan = generate(profile(days = 7))

    assertTrue(plan.name, plan.name.endsWith("6x a week"))
    assertNotNull(plan.note)
    assertNull(generate(profile(days = 6)).note)
  }

  @Test
  fun `a gym plan is built on the big barbell lifts`() {
    val names = generate(profile()).names(0, Place.GYM)

    assertEquals(listOf("Barbell Squat", "Barbell Bench Press", "Seated Cable Row", "Romanian Deadlift", "Plank", "Overhead Press"), names)
  }

  @Test
  fun `with nothing at home the same plan is all bodyweight`() {
    val plan = generate(profile(place = TrainingPlace.HOME))
    val exercises = plan.days.flatMap { day -> day.slots.mapNotNull { it.homeExerciseId } }.map { index[it]!! }

    assertTrue(exercises.isNotEmpty())
    assertTrue(exercises.filter { it.gear.isNotEmpty() }.joinToString { it.name }, exercises.all { it.gear.isEmpty() })
    assertEquals("Bodyweight Squat", plan.names(0, Place.HOME).first())
    assertTrue(plan.days.all { day -> day.slots.all { it.gymExerciseId == null } })
  }

  @Test
  fun `home equipment is used when there is some`() {
    val plan = generate(profile(place = TrainingPlace.HOME, equipment = setOf(Equipment.DUMBBELLS, Equipment.BANDS)))
    val names = plan.names(0, Place.HOME)

    assertEquals("Dumbbell Squat", names[0])
    assertEquals("Dumbbell Floor Press", names[1])
    assertEquals("One-Arm Dumbbell Row", names[2])
  }

  @Test
  fun `training in both places gives every movement an exercise for each where possible`() {
    val plan = generate(profile(place = TrainingPlace.BOTH, equipment = setOf(Equipment.DUMBBELLS)))
    val first = plan.days[0].slots[0]

    assertEquals("Barbell Squat", index[first.gymExerciseId!!]!!.name)
    assertEquals("Dumbbell Squat", index[first.homeExerciseId!!]!!.name)
    assertTrue(plan.days.all { day -> day.slots.count { it.homeExerciseId != null } >= 3 })
  }

  @Test
  fun `a movement with no home version is replaced at home by the next one`() {
    // Pull day, twenty minutes, nothing at home: the gym gets a curl, home gets core work.
    val plan = generate(profile(days = 6, minutes = 20, place = TrainingPlace.BOTH))
    val pull = plan.days.single { it.name == "Pull A" }

    assertEquals(3, pull.slots.count { it.gymExerciseId != null })
    assertEquals(3, pull.slots.count { it.homeExerciseId != null })
    assertEquals(MovementPattern.BICEPS, pull.slots.single { it.homeExerciseId == null }.pattern)
    assertEquals(MovementPattern.CORE, pull.slots.single { it.gymExerciseId == null }.pattern)
  }

  @Test
  fun `session length decides how many exercises and sets`() {
    assertEquals(3, generate(profile(minutes = 20)).days[0].slots.size)
    assertEquals(2, generate(profile(minutes = 20)).days[0].slots[0].sets)
    assertEquals(5, generate(profile(minutes = 45)).days[0].slots.size)
    assertEquals(8, generate(profile(minutes = 90)).days[0].slots.size)
    assertEquals(3, generate(profile(minutes = 45)).days[0].slots[0].sets)
    assertEquals(4, generate(profile(minutes = 60, experience = Experience.ADVANCED)).days[0].slots[0].sets)
  }

  @Test
  fun `the goal sets the rep range and rest of the main lifts`() {
    val building = generate(profile(goal = Goal.BUILD_MUSCLE)).days[0].slots[0]
    val leaning = generate(profile(goal = Goal.LOSE_FAT)).days[0].slots[0]

    assertEquals(6 to 10, building.repMin to building.repMax)
    assertEquals(120, building.restSeconds)
    assertEquals(8 to 12, leaning.repMin to leaning.repMax)
    assertEquals(90, leaning.restSeconds)
  }

  @Test
  fun `the same movement on another day gets a different exercise when there is one`() {
    val plan = generate(profile(minutes = 90))
    val pressA = plan.days[0].slots.first { it.pattern == MovementPattern.PUSH_HORIZONTAL }.gymExerciseId
    val pressB = plan.days[1].slots.first { it.pattern == MovementPattern.PUSH_HORIZONTAL }.gymExerciseId

    assertNotEquals(pressA, pressB)
  }

  @Test
  fun `beginners are not given lifts that need experience`() {
    val plan = generate(profile(days = 4, minutes = 90, experience = Experience.BEGINNER))
    val exercises = plan.days.flatMap { day -> day.slots.mapNotNull { it.gymExerciseId } }.map { index[it]!! }

    assertTrue(exercises.filter { it.level != Experience.BEGINNER }.joinToString { it.name }, exercises.all { it.level == Experience.BEGINNER })
  }

  @Test
  fun `every combination of profile yields a usable plan`() {
    val equipmentSets =
      listOf(
        emptySet(),
        setOf(Equipment.DUMBBELLS),
        setOf(Equipment.BANDS),
        setOf(Equipment.PULL_UP_BAR),
        setOf(Equipment.KETTLEBELL),
        setOf(Equipment.DUMBBELLS, Equipment.BENCH, Equipment.BANDS),
        Equipment.entries.toSet(),
      )
    var checked = 0
    for (experience in Experience.entries) for (days in Profile.TRAINING_DAYS_RANGE) for (minutes in Profile.SESSION_MINUTES_OPTIONS) {
      for (place in TrainingPlace.entries) for (equipment in equipmentSets) for (goal in listOf(Goal.LOSE_FAT, Goal.BUILD_MUSCLE)) {
        val profile = profile(days, minutes, experience, place, equipment, goal)
        val plan = generate(profile)
        val label = "$experience, $days days, $minutes min, $place, $equipment"
        assertTrue(label, plan.days.isNotEmpty())

        for (day in plan.days) {
          assertTrue("$label: ${day.name} is empty", day.slots.isNotEmpty())
          for (slot in day.slots) {
            assertTrue(label, slot.sets in 2..4 && slot.repMin in 1..slot.repMax && slot.restSeconds in 30..180 && slot.holdSeconds > 0)
            assertTrue("$label: empty slot ${slot.pattern}", slot.gymExerciseId != null || slot.homeExerciseId != null)
          }
          for (place in profile.places) {
            val chosen = day.slots.mapNotNull { it.exerciseId(place) }.map { index[it]!! }
            // Enough to be a workout, nothing twice, and nothing the user cannot do there.
            val wanted = PlanGenerator.slotCount(minutes)
            assertTrue("$label: ${chosen.size} exercises on ${day.name} at $place", chosen.size in minOf(3, wanted)..wanted)
            assertEquals("$label: repeated exercise on ${day.name}", chosen.size, chosen.toSet().size)
            for (exercise in chosen) {
              assertTrue("$label: ${exercise.name} needs ${exercise.gear}", exercise.doableWith(profile.gearAt(place)))
              assertTrue("$label: ${exercise.name} is ${exercise.level}", exercise.level <= experience)
            }
          }
          // Places the user does not train in are left empty.
          if (Place.GYM !in profile.places) assertTrue(label, day.slots.all { it.gymExerciseId == null })
          if (Place.HOME !in profile.places) assertTrue(label, day.slots.all { it.homeExerciseId == null })
        }
        checked++
      }
    }
    assertTrue(checked > 1000)
  }
}
