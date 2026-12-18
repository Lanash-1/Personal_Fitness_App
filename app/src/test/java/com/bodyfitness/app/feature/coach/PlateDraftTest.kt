package com.bodyfitness.app.feature.coach

import com.bodyfitness.app.coach.CoachMessage
import com.bodyfitness.app.coach.CoachOrchestrator
import com.bodyfitness.app.coach.ToolActivity
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.Pantry
import com.bodyfitness.app.domain.PlateReader
import com.bodyfitness.app.domain.Portion
import com.bodyfitness.app.llm.ChatRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlateDraftTest {
  private val photo = CoachMessage(1, ChatRole.USER, "", photo = "photo-1.jpg")
  private val reply = CoachMessage(2, ChatRole.ASSISTANT, "- 3 idli\n- A serving of a curry with chickpeas (not sure)")

  private fun draft() = PlateDraft.from(reply.id, PlateReader(Pantry.index).read(reply.text), MealType.BREAKFAST)

  private fun picked(status: ToolActivity.Status) = ToolActivity(CoachOrchestrator.PHOTO_PICK, "Saved from your photo", status, actionId = 7)

  @Test
  fun `the newest photo's reply is open for picking until its foods are saved`() {
    assertEquals(reply, PlateDraft.openReply(listOf(photo, reply)))
    assertEquals(reply, PlateDraft.openReply(listOf(photo, reply, CoachMessage(3, ChatRole.USER, "thanks"), CoachMessage(4, ChatRole.ASSISTANT, "Enjoy."))))

    assertNull("still being written", PlateDraft.openReply(listOf(photo, reply.copy(streaming = true))))
    assertNull("failed", PlateDraft.openReply(listOf(photo, reply.copy(text = "", error = "The coach could not answer."))))
    assertNull("no photo", PlateDraft.openReply(listOf(photo.copy(photo = null), reply)))
    assertNull("picked and saved", PlateDraft.openReply(listOf(photo, reply.copy(tools = listOf(picked(ToolActivity.Status.DONE))))))
    // Saved, then taken back: the user can pick again.
    assertEquals(reply.id, PlateDraft.openReply(listOf(photo, reply.copy(tools = listOf(picked(ToolActivity.Status.UNDONE)))))?.id)
  }

  @Test
  fun `food the coach saved after the photo closes the picking, so nothing is saved twice`() {
    val saved = CoachMessage(4, ChatRole.ASSISTANT, "Saved.", tools = listOf(ToolActivity("log_food", "Saving your food", ToolActivity.Status.DONE, actionId = 3)))
    assertNull(PlateDraft.openReply(listOf(photo, reply, CoachMessage(3, ChatRole.USER, "yes, 3 idli"), saved)))
    // Only the newest photo is offered.
    val later = CoachMessage(5, ChatRole.USER, "", photo = "photo-2.jpg")
    val laterReply = CoachMessage(6, ChatRole.ASSISTANT, "- 1 dosa")
    assertEquals(laterReply, PlateDraft.openReply(listOf(photo, reply, later, laterReply)))
  }

  @Test
  fun `a food named outright starts picked, a guess does not`() {
    val draft = draft()
    assertEquals(0, draft.rows[0].chosen)
    assertNull(draft.rows[1].chosen)
    assertEquals(listOf("Idli"), draft.picked.map { it.food.name })
    assertEquals(3.0, draft.picked.single().quantity, 0.0)
  }

  @Test
  fun `tapping picks one food a line, and tapping it again drops it`() {
    val draft = draft().toggle(1, 0).toggle(0, 0)
    assertEquals(listOf("Chana masala"), draft.picked.map { it.food.name })
    assertEquals(listOf<String>(), draft.toggle(1, 0).picked.map { it.food.name })
    assertEquals(draft.rows[1].options[2].food, draft.toggle(1, 2).picked.single().food)
  }

  @Test
  fun `a searched food goes first in its line, or on a line of its own`() {
    val dosa = Pantry.named("Plain dosa")
    val inLine = draft().add(dosa, 1)
    assertEquals(dosa, inLine.rows[1].choice?.food)
    assertEquals(1, inLine.rows[1].options.count { it.food == dosa })

    val added = draft().add(Pantry.named("Coffee with milk and sugar"), null)
    assertEquals(3, added.rows.size)
    assertNull(added.rows.last().seen)
    assertEquals(listOf("Idli", "Coffee with milk and sugar"), added.picked.map { it.food.name })
  }

  @Test
  fun `the amount changes only for the food picked`() {
    val draft = draft().amount(0, 2.0, Portion.GRAM)
    assertEquals(2.0, draft.picked.single().quantity, 0.0)
    assertEquals("g", draft.picked.single().portion.name)
    // A line with nothing picked has no amount to change.
    assertEquals(draft.rows[1], draft.amount(1, 5.0, Portion.GRAM).rows[1])
    assertTrue(draft.total.kcal > 0)
  }
}
