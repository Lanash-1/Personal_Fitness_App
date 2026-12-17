package com.bodyfitness.app.coach.tools

import com.bodyfitness.app.data.CoachRepository
import com.bodyfitness.app.data.Fixtures
import com.bodyfitness.app.llm.Heard
import com.bodyfitness.app.llm.ToolArgs
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RememberToolTest {

  private val world = Fixtures.World()
  private val remember = RememberTool(world.coach)

  private fun said(message: String, note: String) = ToolArgs(mapOf("note" to note), Heard(message, message))

  @Test
  fun `a fact the user states is kept, tidied, and can be forgotten again`() = runTest {
    val outcome = remember.execute(said("my left knee hurts when I do lunges", "left knee hurts on lunges."))

    assertTrue(outcome.payload.toString(), outcome.ok)
    assertEquals(listOf("Left knee hurts on lunges"), world.coach.notes().map { it.text })
    assertEquals("Noted. I will keep in mind: \"Left knee hurts on lunges\". You can see and remove these notes under Settings → Coach notes.", outcome.account)

    val undone = remember.undo(outcome.receipt!!)
    assertTrue(undone.undone)
    assertEquals("Forgotten: that note is removed.", undone.message)
    assertTrue(world.coach.notes().isEmpty())
    assertFalse(remember.undo(outcome.receipt!!).undone)
  }

  @Test
  fun `a model may reword the user a little but not add facts of its own`() = runTest {
    assertTrue(remember.execute(said("my left knee hurts when I do lunges", "User has left knee pain during lunges")).ok)

    val invented = remember.execute(said("I had 2 idli for breakfast", "User prefers morning workouts"))
    assertFalse(invented.ok)
    assertTrue(invented.payload["error"].toString().startsWith("Not saved: the user did not say that."))
    val padded = remember.execute(said("I'm vegetarian", "User is vegetarian and wants to lose ten kilograms by March"))
    assertFalse(padded.ok)
    assertEquals(1, world.coach.notes().size)
  }

  @Test
  fun `a note nobody asked for is turned down quietly, a garbled one the user wanted is a failure`() = runTest {
    // Asked for a tip, the model wrote itself a note.
    val unasked = remember.execute(said("give me a tip to sleep better", "User asked for a sleep tip. I will provide general advice."))
    assertFalse(unasked.ok)
    assertTrue(unasked.turnedDown)
    assertTrue(remember.execute(said("is 2 dosa too much for dinner?", "User wonders whether two dosa is too much?")).turnedDown)

    // The user told it something and the note added to it: they should see that nothing was kept.
    val padded = remember.execute(said("I'm vegetarian", "User is vegetarian and wants to lose ten kilograms by March"))
    assertFalse(padded.ok)
    assertFalse(padded.turnedDown)
    val asked = remember.execute(said("can you note my knee is sore?", "User has a broken ankle"))
    assertFalse(asked.turnedDown)
    assertTrue(world.coach.notes().isEmpty())
  }

  @Test
  fun `what is not a fact about the user is not kept`() = runTest {
    assertFalse(remember.execute(ToolArgs(mapOf("note" to "ok"))).ok)
    assertFalse(remember.execute(ToolArgs(emptyMap())).ok)
    assertFalse(remember.execute(ToolArgs(mapOf("note" to "Does the user like running?"))).ok)
    val long = remember.execute(ToolArgs(mapOf("note" to "I train ".repeat(40))))
    assertFalse(long.ok)
    assertEquals("I did not note that: it is too long to keep. Say it in a sentence or two.", long.account)
    assertTrue(world.coach.notes().isEmpty())
  }

  @Test
  fun `a note that is already there is not written twice or undone by mistake`() = runTest {
    val first = remember.execute(ToolArgs(mapOf("note" to "I train at home on weekends")))
    val again = remember.execute(ToolArgs(mapOf("note" to "i train at home on weekends.")))

    assertTrue(again.ok)
    assertEquals("I already have that noted: \"I train at home on weekends\".", again.account)
    assertNull("undoing the repeat must not remove the original", again.receipt)
    assertEquals(1, world.coach.notes().size)
    assertTrue(first.receipt != null)
  }

  @Test
  fun `when the notes are full the user is told where to make room`() = runTest {
    repeat(CoachRepository.MAX_NOTES) { world.coach.addNote("Fact number $it about me") }

    val outcome = remember.execute(ToolArgs(mapOf("note" to "One fact too many")))

    assertFalse(outcome.ok)
    assertEquals("I could not note that: I am already keeping 30 notes. Remove some under Settings → Coach notes first.", outcome.account)
  }

  @Test
  fun `a plain request to remember is understood without a model`() = runTest {
    val kept =
      mapOf(
        "Remember that my left knee hurts on lunges" to "My left knee hurts on lunges",
        "please remember I don't eat mushrooms." to "I don't eat mushrooms",
        "remember: no gym on Sundays" to "No gym on Sundays",
        "Keep in mind that I train at home on weekends" to "I train at home on weekends",
        "don’t forget that I'm allergic to peanuts!" to "I'm allergic to peanuts",
        "Can you remember that I prefer evening workouts" to "I prefer evening workouts",
        "make a note that my gym is closed on Mondays" to "My gym is closed on Mondays",
      )
    for ((message, note) in kept) assertEquals(message, mapOf("note" to note), remember.direct(message))

    for (other in
      listOf(
        "remember to log my weight tomorrow", // a reminder, not a fact
        "Do you remember what I weighed last week?",
        "remember that time I ran 10k",
        "remember when I started",
        "remember me",
        "remember that",
        "make a note of my weight 78",
        "I can't remember my plan",
        "what do you remember about me",
        "remember squats",
        "remember that " + "I train ".repeat(40),
      )) {
      assertNull(other, remember.direct(other))
    }
  }
}
