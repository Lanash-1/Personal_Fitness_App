package com.bodyfitness.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SetsPhraseTest {

  private fun said(exercise: String, sets: Int, amount: Int, weightKg: Double? = null, timed: Boolean = false, yesterday: Boolean = false) =
    SetsSaid(exercise, sets, amount, weightKg, timed, yesterday)

  @Test
  fun `plain reports of sets are read`() {
    val cases =
      mapOf(
        "I did 3 sets of 10 squats at 60 kg" to said("squats", 3, 10, 60.0),
        "I did 3 sets of 10 squats at 60" to said("squats", 3, 10, 60.0),
        "did 3 sets of 10 reps of squats with 60kg" to said("squats", 3, 10, 60.0),
        "3x10 squats at 60" to said("squats", 3, 10, 60.0),
        "3 x 10 Squats @ 62.5 kg" to said("squats", 3, 10, 62.5),
        "Bench press 3x8 at 50" to said("bench press", 3, 8, 50.0),
        "bench press: 3x8 @50kg" to said("bench press", 3, 8, 50.0),
        "squats 3x10 60kg" to said("squats", 3, 10, 60.0),
        "squats 3 sets of 10 at 60 kg." to said("squats", 3, 10, 60.0),
        "I just did 3 sets of 12 push-ups" to said("push-ups", 3, 12),
        "log 4x6 deadlift at 100 kg" to said("deadlift", 4, 6, 100.0),
        "Please log that I did 3x12 lat pulldown at 45 kg" to said("lat pulldown", 3, 12, 45.0),
        "I did 20 push-ups" to said("push-ups", 1, 20),
        "did 12 reps of pull ups" to said("pull ups", 1, 12),
        "I did 8 squats at 100 kg" to said("squats", 1, 8, 100.0),
        "I've done 15 dumbbell curls with 10 kg each" to said("dumbbell curls", 1, 15, 10.0),
        "3×10 goblet squat, 16 kg" to said("goblet squat", 3, 10, 16.0),
      )
    for ((message, expected) in cases) assertEquals(message, expected, SetsPhrase.parse(message))
  }

  @Test
  fun `pounds become kilograms`() {
    assertEquals(said("bench press", 3, 8, 61.2), SetsPhrase.parse("bench press 3x8 at 135 lbs"))
    assertEquals(said("squats", 5, 5, 102.1), SetsPhrase.parse("I did 5 sets of 5 squats at 225 pounds"))
  }

  @Test
  fun `holds are read in seconds`() {
    assertEquals(said("plank", 3, 45, timed = true), SetsPhrase.parse("plank 3x45 seconds"))
    assertEquals(said("plank", 2, 60, timed = true), SetsPhrase.parse("did 2 sets of 1 minute plank"))
    assertEquals(said("plank", 1, 60, timed = true), SetsPhrase.parse("I did a 60 second plank"))
    assertEquals(said("plank", 1, 90, timed = true), SetsPhrase.parse("I did a plank for 90 seconds"))
    assertEquals(said("wall sit", 1, 45, timed = true), SetsPhrase.parse("did wall sit 45s"))
  }

  @Test
  fun `the day is taken from the end`() {
    assertEquals(said("squats", 3, 10, 60.0, yesterday = true), SetsPhrase.parse("I did 3x10 squats at 60 yesterday"))
    assertEquals(said("push-ups", 1, 20), SetsPhrase.parse("did 20 push-ups this morning"))
  }

  @Test
  fun `anything that leaves a doubt is left for the model`() {
    for (message in
      listOf(
        "How many sets of squats should I do?",
        "Should I do 3x10 squats?",
        "I did 3 sets of 10",
        "I did 3 sets",
        "20 push-ups",
        "I did squats",
        "I did 20 push-ups and 30 sit-ups",
        "I did 3 sets of 10 squats at 60 kg and felt great",
        "squats 3x10 60",
        "I did 30 minutes of yoga",
        "I did 5 km run",
        "I ran 5 km",
        "I did 2 workouts",
        "I had 2 idli",
        "I want to do 3x10 squats at 60",
        "did 99 sets of 10 squats",
        "did 3 sets of 900 squats",
        "bench press 3x8 at 900 kg",
        "",
      )) {
      assertNull(message, SetsPhrase.parse(message))
    }
  }
}
