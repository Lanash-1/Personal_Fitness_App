package com.bodyfitness.app.coach.tools

import com.bodyfitness.app.data.Fixtures
import com.bodyfitness.app.domain.ReminderKind
import com.bodyfitness.app.llm.Heard
import com.bodyfitness.app.llm.ToolArgs
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderToolTest {

  private val world = Fixtures.World()
  private var notificationsOn = true
  private val tool = SetReminderTool(world.reminders) { notificationsOn }

  private fun args(kind: String, time: String, said: String? = null) = ToolArgs(mapOf("kind" to kind, "time" to time), said?.let { Heard(it, it) })

  @Test
  fun `a workout reminder is set for the time the user said, on days that suit their week`() = runTest {
    world.profiles.save(Fixtures.PROFILE) // trains 4 days a week

    val outcome = tool.execute(args("workout", "18:30", said = "remind me to train at 6:30 pm"))

    assertTrue(outcome.ok)
    assertEquals("Done: I will remind you to train at 6:30 pm, on Mon, Tue, Thu and Fri. You can change the days under Settings → Reminders.", outcome.account)
    val saved = world.reminders.get(ReminderKind.WORKOUT)
    assertTrue(saved.enabled)
    assertEquals(LocalTime.of(18, 30), saved.time)
    // The fixed clock reads Tuesday 10:00, so the phone's alarm is for this evening.
    assertEquals(Fixtures.TODAY.atTime(18, 30), world.alarms.set[ReminderKind.WORKOUT]!!.toLocalDateTime())
    assertNull("the other reminder is untouched", world.alarms.set[ReminderKind.CHECK_IN])
  }

  @Test
  fun `the user's own words decide the time, not the model's rendering of them`() = runTest {
    // The model was told 9 pm and wrote 09:00.
    val outcome = tool.execute(args("check_in", "09:00", said = "set the check-in reminder for 9 pm"))

    assertEquals("Done: your daily check-in will come at 9:00 pm, every day.", outcome.account)
    assertEquals(LocalTime.of(21, 0), world.reminders.get(ReminderKind.CHECK_IN).time)
  }

  @Test
  fun `a time that leaves morning or evening open is asked about, unless the model's choice fits`() = runTest {
    val asked = tool.execute(args("workout", "6", said = "remind me to train at 6"))
    assertFalse(asked.ok)
    assertEquals("Do you mean 6:00 am or 6:00 pm?", asked.account)
    assertFalse(world.reminders.get(ReminderKind.WORKOUT).enabled)

    // A model that read the same words as the evening is within what was said.
    val taken = tool.execute(args("workout", "18:00", said = "remind me to train at 6"))
    assertTrue(taken.ok)
    assertEquals(LocalTime.of(18, 0), world.reminders.get(ReminderKind.WORKOUT).time)
  }

  @Test
  fun `no reminder is set for a time nobody said`() = runTest {
    val invented = tool.execute(args("workout", "18:30", said = "remind me to train"))
    assertFalse(invented.ok)
    assertEquals("What time should it come? For example 6:30 pm.", invented.account)

    val two = tool.execute(args("workout", "06:00", said = "remind me to train at 6 am or 7 am"))
    assertFalse(two.ok)
    assertEquals("Which of those times should it be?", two.account)

    val unknown = tool.execute(args("water", "18:30", said = "remind me to drink water at 6:30 pm"))
    assertFalse(unknown.ok)
    assertTrue(world.alarms.set.isEmpty())
  }

  @Test
  fun `turning a reminder off clears its alarm, and only when the user asked for that`() = runTest {
    tool.execute(args("workout", "18:30", said = "remind me to train at 6:30 pm"))

    val notAsked = tool.execute(args("workout", "off", said = "remind me to train at 7 pm"))
    assertFalse(notAsked.ok)
    assertTrue(world.reminders.get(ReminderKind.WORKOUT).enabled)

    val off = tool.execute(args("workout", "off", said = "turn off the workout reminder"))
    assertEquals("Done: the workout reminder is off.", off.account)
    assertFalse(world.reminders.get(ReminderKind.WORKOUT).enabled)
    assertNull(world.alarms.set[ReminderKind.WORKOUT])

    val again = tool.execute(args("workout", "off", said = "turn off the workout reminder"))
    assertEquals("The workout reminder is off already.", again.account)
    assertNull("nothing changed, so nothing to undo", again.receipt)
  }

  @Test
  fun `the user is told when notifications are off, since the reminder could not show`() = runTest {
    notificationsOn = false
    val outcome = tool.execute(args("check_in", "21:00", said = "remind me to check in at 9 pm"))
    assertEquals(
      "Done: your daily check-in will come at 9:00 pm, every day. Notifications are off for BodyFitness, so allow them under Settings → Reminders, or it cannot show.",
      outcome.account,
    )
  }

  @Test
  fun `a change can be taken back, unless the reminder was changed again in between`() = runTest {
    val first = tool.execute(args("workout", "18:30", said = "remind me to train at 6:30 pm"))
    val moved = tool.execute(args("workout", "07:00", said = "move the workout reminder to 7 am"))

    // The first change is no longer what is set.
    assertEquals("That reminder has been changed since, so it was left as it is.", tool.undo(first.receipt!!).message)

    val undone = tool.undo(moved.receipt!!)
    assertTrue(undone.undone)
    assertEquals("The workout reminder is back to 6:30 pm.", undone.message)
    assertEquals(LocalTime.of(18, 30), world.reminders.get(ReminderKind.WORKOUT).time)

    val gone = tool.undo(first.receipt!!)
    assertEquals("The workout reminder is off again.", gone.message)
    assertNull(world.alarms.set[ReminderKind.WORKOUT])
    assertFalse(tool.undo("nonsense").undone)
  }

  @Test
  fun `days picked on the Reminders screen survive a change of time by chat`() = runTest {
    val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
    world.reminders.save(world.reminders.get(ReminderKind.WORKOUT).copy(enabled = true, days = weekend))

    val outcome = tool.execute(args("workout", "08:00", said = "move the workout reminder to 8 am"))

    assertEquals(weekend, world.reminders.get(ReminderKind.WORKOUT).days)
    assertTrue(outcome.account!!.contains("at 8:00 am, on Sat and Sun."))
    // Tuesday today, so the alarm is for Saturday the 19th.
    assertEquals(Fixtures.TODAY.plusDays(4).atTime(8, 0), world.alarms.set[ReminderKind.WORKOUT]!!.toLocalDateTime())
  }

  @Test
  fun `plain requests about the app's two reminders are understood without a model`() = runTest {
    val asked =
      mapOf(
        "Remind me to train at 6 pm" to mapOf("kind" to "workout", "time" to "at 6 pm"),
        "remind me to work out every day at 7:30 am" to mapOf("kind" to "workout", "time" to "at 7:30 am"),
        "Can you remind me to go to the gym at 18:00?" to mapOf("kind" to "workout", "time" to "at 18:00"),
        "remind me to check in at 9 pm" to mapOf("kind" to "check_in", "time" to "at 9 pm"),
        "set the workout reminder for 6:30 pm" to mapOf("kind" to "workout", "time" to "6:30 pm"),
        "move my daily check-in reminder to 10 pm" to mapOf("kind" to "check_in", "time" to "10 pm"),
        "turn off the workout reminder" to mapOf("kind" to "workout", "time" to "off"),
        "please switch the check-in reminder off" to mapOf("kind" to "check_in", "time" to "off"),
        "stop reminding me to train" to mapOf("kind" to "workout", "time" to "off"),
        "don't remind me to work out anymore" to mapOf("kind" to "workout", "time" to "off"),
      )
    for ((message, expected) in asked) assertEquals(message, expected, tool.direct(message))

    for (other in
      listOf(
        "remind me to drink water at 3 pm", // not one of this app's reminders
        "remind me to train", // no time: the coach asks
        "should I set a reminder to train at 6 pm?",
        "what time is my workout reminder?",
        "I train at 6 pm",
        "I forgot my reminder",
        "remind me what I ate at lunch",
      )) {
      assertNull(other, tool.direct(other))
    }
  }

  @Test
  fun `what a plain request claims is then set from the user's own words`() = runTest {
    val said = "Remind me to train at 6 pm"
    val outcome = tool.execute(ToolArgs(tool.direct(said)!!, Heard(said, said)))
    assertTrue(outcome.ok)
    assertEquals(LocalTime.of(18, 0), world.reminders.get(ReminderKind.WORKOUT).time)
  }

  @Test
  fun `asked plainly for a reminder the app does not have, it says so itself`() {
    for (other in
      listOf(
        "remind me to drink more water",
        "Remind me to take my vitamins at 9 pm.",
        "can you remind me to weigh myself every morning?",
        "set a reminder to stretch at 4 pm",
        "please remind me every day to drink water",
      )) {
      assertEquals(other, "I can only set two reminders: one to train, and a daily check-in. For anything else, use your phone's clock or calendar app.", tool.declines(other))
    }
    for (notDeclined in
      listOf(
        "remind me to train", // one of the two: the coach asks what time
        "remind me to go to the gym at 6 pm",
        "remind me to check in at 9 pm",
        "remind me to drink water and log 2 idli", // more to it than a reminder
        "remind me what I ate at lunch",
        "should I set a reminder to drink water?",
        "I keep forgetting to drink water",
      )) {
      assertNull(notDeclined, tool.declines(notDeclined))
    }
  }

  @Test
  fun `a model that reaches for the nearest reminder is turned down, without that counting as a failure`() = runTest {
    for (said in listOf("ping me at 9 pm to take my vitamins", "I need a nudge at 7 am to drink warm water", "remind me daily to take my vitamins at 9 pm")) {
      val outcome = tool.execute(ToolArgs(mapOf("kind" to "check_in", "time" to "21:00"), Heard(said, said)))
      assertFalse(said, outcome.ok)
      assertTrue(said, outcome.turnedDown)
      assertTrue(outcome.payload["error"].toString().startsWith("Not set: the user did not ask for this reminder."))
    }
    assertTrue(world.alarms.set.isEmpty())
    assertFalse(world.reminders.get(ReminderKind.CHECK_IN).enabled)
  }

  @Test
  fun `a time given after the user asked for a reminder sets it, but the coach's own words do not count as asking`() = runTest {
    val answered = tool.execute(ToolArgs(mapOf("kind" to "workout", "time" to "18:00"), Heard("6 pm", "remind me to train\nWhat time should it come?\n6 pm", "remind me to train\n6 pm")))
    assertTrue(answered.ok)

    // The app had said it can do "one to train, and a daily check-in"; the user only gave a time.
    val coachSaid = "remind me to drink water\nI can only set two reminders: one to train, and a daily check-in.\nok 10 am then"
    val offered = tool.execute(ToolArgs(mapOf("kind" to "check_in", "time" to "10:00"), Heard("ok 10 am then", coachSaid, "remind me to drink water\nok 10 am then")))
    assertFalse(offered.ok)
    assertFalse(world.reminders.get(ReminderKind.CHECK_IN).enabled)

    val moved = tool.execute(ToolArgs(mapOf("kind" to "workout", "time" to "07:00"), Heard("make it 7 am to be safe", "", "remind me to train at 6 pm\nmake it 7 am to be safe")))
    assertTrue("'to be' names no task of its own", moved.ok)
  }

  @Test
  fun `a reminder still waiting for its time is turned down, not failed`() = runTest {
    assertTrue(tool.execute(args("workout", "18:30", said = "remind me to train")).turnedDown)
    assertTrue(tool.execute(args("workout", "6", said = "remind me to train at 6")).turnedDown)
  }

  @Test
  fun `alarms are set again from what is stored`() = runTest {
    world.profiles.save(Fixtures.PROFILE) // trains 4 days a week, Tuesday among them
    tool.execute(args("workout", "18:30", said = "remind me to train at 6:30 pm"))
    world.alarms.set.clear() // as after the phone restarts

    world.reminders.rearm()

    assertEquals(Fixtures.TODAY.atTime(18, 30), world.alarms.set[ReminderKind.WORKOUT]!!.toLocalDateTime())
    assertNull("a reminder that was never switched on gets no alarm", world.alarms.set[ReminderKind.CHECK_IN])
  }
}
