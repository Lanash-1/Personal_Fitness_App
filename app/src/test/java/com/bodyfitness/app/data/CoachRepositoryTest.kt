package com.bodyfitness.app.data

import com.bodyfitness.app.coach.CoachMessage
import com.bodyfitness.app.coach.ToolActivity
import com.bodyfitness.app.data.db.ChatMessageEntity
import com.bodyfitness.app.llm.ChatRole
import com.bodyfitness.app.llm.GenerationStats
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CoachRepositoryTest {

  private val world = Fixtures.World()
  private val coach = world.coach

  @Test
  fun `a conversation comes back as it was saved`() = runTest {
    val question = CoachMessage(1, ChatRole.USER, "I had 2 idli")
    val answer =
      CoachMessage(
        id = 2,
        role = ChatRole.ASSISTANT,
        text = "Saved to today's breakfast: 2 idli.",
        tools =
          listOf(
            ToolActivity("log_food", "Saving your food", ToolActivity.Status.DONE, actionId = 7),
            ToolActivity("create_plan", "Making a plan", ToolActivity.Status.NEEDS_CONFIRM, note = "Replace your plan?", arguments = mapOf("days" to "3")),
          ),
        notice = "Nothing was saved.",
        stats = GenerationStats(10, 20, 1.0, 2.0, 0.5),
      )

    coach.save(question)
    coach.save(answer)

    // Speed figures belong to the moment and are not kept.
    assertEquals(listOf(question, answer.copy(stats = null)), coach.messages())
  }

  @Test
  fun `a web search keeps the pages it found`() = runTest {
    val links = listOf(WebLink("Wikipedia: Creatine", "https://en.wikipedia.org/wiki/Creatine"))
    val answer = CoachMessage(2, ChatRole.ASSISTANT, "Wikipedia says…", tools = listOf(ToolActivity("web_search", "Searched the web for \"creatine\"", ToolActivity.Status.DONE, links = links)))

    coach.save(answer)

    assertEquals(links, coach.messages().single().tools.single().links)
  }

  @Test
  fun `a message sent with a photo keeps the photo's name`() = runTest {
    coach.save(CoachMessage(1, ChatRole.USER, "", photo = "photo-1.jpg"))

    assertEquals("photo-1.jpg", coach.messages().single().photo)
  }

  @Test
  fun `saving a message again replaces it`() = runTest {
    coach.save(CoachMessage(2, ChatRole.ASSISTANT, "Start with"))
    coach.save(CoachMessage(2, ChatRole.ASSISTANT, "Start with a warm-up.", error = "Stopped"))

    assertEquals(listOf(CoachMessage(2, ChatRole.ASSISTANT, "Start with a warm-up.", error = "Stopped")), coach.messages())
  }

  @Test
  fun `something still running when the app stopped is shown as not done`() = runTest {
    coach.save(CoachMessage(2, ChatRole.ASSISTANT, "", tools = listOf(ToolActivity("log_food", "Saving your food", ToolActivity.Status.RUNNING))))

    assertEquals(ToolActivity.Status.FAILED, coach.messages().single().tools.single().status)
  }

  @Test
  fun `a message whose tool record cannot be read still comes back`() = runTest {
    world.chatDao.put(ChatMessageEntity(1, ChatRole.ASSISTANT, "Hello", tools = "not json", error = null, notice = null, createdAt = Instant.EPOCH))
    world.chatDao.put(ChatMessageEntity(2, ChatRole.ASSISTANT, "Again", tools = """[{"name":"x","label":"X","status":"SOMETHING_NEW","later":1}]""", error = null, notice = null, createdAt = Instant.EPOCH))

    val (first, second) = coach.messages()

    assertEquals("Hello", first.text)
    assertTrue(first.tools.isEmpty())
    assertEquals(listOf(ToolActivity("x", "X", ToolActivity.Status.DONE)), second.tools)
  }

  @Test
  fun `only the newest messages are kept`() = runTest {
    for (id in 1L..CoachRepository.MAX_MESSAGES + 5) coach.save(CoachMessage(id, ChatRole.USER, "message $id"))

    val kept = coach.messages()

    assertEquals(CoachRepository.MAX_MESSAGES, kept.size)
    assertEquals(6L, kept.first().id)
  }

  @Test
  fun `clearing forgets the conversation`() = runTest {
    coach.save(CoachMessage(1, ChatRole.USER, "Hi"))

    coach.clearMessages()

    assertTrue(coach.messages().isEmpty())
  }

  @Test
  fun `what the coach did is on record until it is undone, once`() = runTest {
    val id = coach.recordAction("log_food", "Saved 2 idli.", "41,42")

    assertEquals(RecordedAction(id, "log_food", "Saved 2 idli.", "41,42", undone = false), coach.action(id))
    assertTrue(coach.markUndone(id))
    assertFalse("a second undo finds nothing to do", coach.markUndone(id))
    assertTrue(coach.action(id)!!.undone)
    assertNull(coach.action(id + 1))
  }

  @Test
  fun `notes are kept once, trimmed, and can be deleted`() = runTest {
    val knee = coach.addNote("  Left knee hurts on lunges  ")
    val again = coach.addNote("left knee hurts on lunges.")
    coach.addNote("Does not eat mushrooms")

    assertEquals("Left knee hurts on lunges", knee.text)
    assertEquals(knee.id, again.id)
    assertEquals(listOf("Left knee hurts on lunges", "Does not eat mushrooms"), coach.notes().map { it.text })
    assertEquals(coach.notes(), coach.notesFlow.first())

    assertTrue(coach.deleteNote(knee.id))
    assertFalse(coach.deleteNote(knee.id))
    assertEquals(listOf("Does not eat mushrooms"), coach.notes().map { it.text })
  }

  @Test
  fun `a very long note is cut and a full notebook says so`() = runTest {
    assertEquals(CoachRepository.MAX_NOTE_LENGTH, coach.addNote("x".repeat(500)).text.length)
    for (number in 2..CoachRepository.MAX_NOTES) coach.addNote("note number $number")

    assertThrows(NotesFullException::class.java) { kotlinx.coroutines.runBlocking { coach.addNote("one too many") } }
    assertEquals(CoachRepository.MAX_NOTES, coach.notes().size)
  }
}
