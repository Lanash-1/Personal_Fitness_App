package com.bodyfitness.app.coach

import com.bodyfitness.app.coach.tools.CreatePlanTool
import com.bodyfitness.app.coach.tools.FakePlanKeeper
import com.bodyfitness.app.coach.tools.RememberTool
import com.bodyfitness.app.data.Fixtures
import com.bodyfitness.app.data.TrainingBrief
import com.bodyfitness.app.data.UserSnapshot
import com.bodyfitness.app.data.WebFindings
import com.bodyfitness.app.data.WebLink
import com.bodyfitness.app.data.WebResult
import com.bodyfitness.app.data.WebSearch
import com.bodyfitness.app.data.WebSearchException
import com.bodyfitness.app.data.WeightEntry
import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.domain.Goal
import com.bodyfitness.app.domain.NutritionCalculator
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.llm.ChatRole
import com.bodyfitness.app.llm.ChatTurn
import com.bodyfitness.app.llm.FakeLlmEngine
import com.bodyfitness.app.llm.Heard
import com.bodyfitness.app.llm.ParamType
import com.bodyfitness.app.llm.Step
import com.bodyfitness.app.llm.ToolArgs
import com.bodyfitness.app.llm.ToolCallRequest
import com.bodyfitness.app.llm.ToolParam
import com.bodyfitness.app.llm.ToolProfile
import com.bodyfitness.app.llm.ToolSpec
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import com.bodyfitness.app.llm.ToolMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoachOrchestratorTest {

  private val engine = FakeLlmEngine()

  /** Records the weights it was asked to save. */
  private class LogWeightTool : CoachTool {
    val saved = mutableListOf<Double?>()
    val heard = mutableListOf<Heard?>()
    override val spec = ToolSpec("log_weight", "Save body weight.", listOf(ToolParam("weight_kg", ParamType.NUMBER, "Weight in kg")))
    override val risk = ToolRisk.WRITE_LOW
    override val profile = ToolProfile.LITE
    override val label = "Saving your weight"

    override suspend fun execute(args: ToolArgs): ToolOutcome {
      heard += args.heard
      val weight = args.double("weight_kg") ?: return ToolOutcome.error("weight_kg is required")
      if (weight > 400) return ToolOutcome.error("That cannot be a body weight.", account = "I did not save that: $weight kg cannot be right.".takeIf { plainSpoken })
      saved += weight
      return ToolOutcome(
        mapOf("saved" to true, "weight_kg" to weight),
        account = "Saved today's weight: $weight kg.".takeIf { plainSpoken },
        receipt = weight.toString().takeIf { undoable },
      )
    }

    /** Whether saves can be taken back, as with the real tools. */
    var undoable = false

    override suspend fun undo(receipt: String): UndoResult {
      if (!saved.remove(receipt.toDouble())) return UndoResult(false, "It was already gone.")
      return UndoResult(true, "Removed the weigh-in of $receipt kg.")
    }

    /** Whether the tool words its own result, as the real ones that act directly do. */
    var plainSpoken = false

    /** Claims only the plainest way of saying it: "weight 72.5". */
    override suspend fun direct(said: String): Map<String, Any?>? =
      Regex("^weight (\\d+(?:\\.\\d+)?)$").find(said)?.let { mapOf("weight_kg" to it.groupValues[1].toDouble()) }
  }

  private class BrokenTool : CoachTool {
    override val spec = ToolSpec("get_plan", "Read the plan.")
    override val risk = ToolRisk.READ
    override val profile = ToolProfile.FULL
    override val label = "Reading your plan"

    override suspend fun execute(args: ToolArgs): ToolOutcome = throw IllegalStateException("database is locked")
  }

  /** A summary the app can fetch by itself when the question is plainly about it. */
  private class StandingTool(private val works: Boolean = true, private val ownWords: String? = null) : CoachTool {
    var runs = 0
    override val spec = ToolSpec("get_summary", "Where the user stands.")
    override val risk = ToolRisk.READ
    override val profile = ToolProfile.LITE
    override val label = "Looking at your progress"

    val asked = mutableListOf<String?>()

    override suspend fun execute(args: ToolArgs): ToolOutcome {
      runs++
      asked += args.string("about")
      if (!works) return ToolOutcome.error("The user has not set up their profile yet.")
      return ToolOutcome(
        linkedMapOf("weight_kg" to 80.0, "weight_trend" to mapOf("kg_per_week" to -0.4, "verdict" to "On track: down 0.4 kg a week."), "tags" to listOf("a", "b")),
        account = ownWords,
      )
    }

    override fun answers(said: String) = if (said.contains("how am i doing", ignoreCase = true)) mapOf("about" to "weight") else null
  }

  /** A substantial change, which the user has to agree to before it happens. */
  private class NewPlanTool : CoachTool {
    val made = mutableListOf<Int?>()
    override val spec = ToolSpec("create_plan", "Make a new training plan.", listOf(ToolParam("days", ParamType.INTEGER, "Training days a week")))
    override val risk = ToolRisk.WRITE_HIGH
    override val profile = ToolProfile.FULL
    override val label = "Making a new plan"

    override suspend fun preview(args: ToolArgs): ToolOutcome {
      val days = args.int("days") ?: return ToolOutcome.error("days is required")
      if (days > 6) return ToolOutcome.error("Nobody should train $days days a week.")
      return ToolOutcome(emptyMap(), account = "Replace your plan with a $days-day plan?")
    }

    override suspend fun execute(args: ToolArgs): ToolOutcome {
      made += args.int("days")
      return ToolOutcome(mapOf("created" to true), account = "Your new ${args.int("days")}-day plan is ready on the Train tab.", receipt = "plan")
    }
  }

  private val logWeight = LogWeightTool()

  /** Records what it was asked to look up; finds what a test tells it to. */
  private class FakeWebSearch : WebSearch {
    override val sources = "Wikipedia and Open Food Facts"
    val asked = mutableListOf<List<String>>()
    var results: List<WebResult> = emptyList()
    var unreachable: List<String> = emptyList()
    var failure: String? = null

    override suspend fun search(words: List<String>): WebFindings {
      asked += words
      failure?.let { throw WebSearchException(it) }
      return WebFindings(words, results, unreachable)
    }
  }

  private val webSearch = FakeWebSearch()

  private val creatine = WebResult("Wikipedia", "Creatine", "https://en.wikipedia.org/wiki/Creatine", "Creatine is an organic compound. … made in the liver and kidneys …")
  private val bhujia = WebResult("Open Food Facts", "Aloo Bhujia (Haldiram's)", "https://world.openfoodfacts.org/product/1", "per 100 g: 562 kcal, protein 8.7 g, carbs 46.1 g, fat 38.1 g")

  /** What the coach keeps between runs of the app; a test that "restarts" builds a second coach over it. */
  private val world = Fixtures.World()
  private val journal = world.coach

  /** What the app knows about the user; tests change it to simulate edits and weigh-ins. */
  private var user: UserSnapshot? = null
  private var training: TrainingBrief? = null
  private var clock: Clock = Clock.fixed(Instant.parse("2026-12-15T10:00:00Z"), ZoneOffset.UTC)

  private fun TestScope.orchestrator(tools: Set<CoachTool> = setOf(logWeight, BrokenTool())) =
    CoachOrchestrator(
      engine = engine,
      registry = CoachToolRegistry(tools),
      // Reads the clock on every call, so a test can move to the next day.
      contextBuilder = ContextBuilder(object : Clock() {
        override fun getZone() = clock.zone
        override fun withZone(zone: java.time.ZoneId?) = clock.withZone(zone)
        override fun instant() = clock.instant()
      }),
      user = { user },
      training = { training },
      journal = journal,
      web = webSearch,
      dispatcher = StandardTestDispatcher(testScheduler),
    )

  private fun snapshot(profile: Profile = Fixtures.PROFILE, kg: Double = 80.0): UserSnapshot {
    val weight = WeightEntry(Fixtures.TODAY, kg, EntrySource.MANUAL)
    return UserSnapshot(profile, weight, weight, NutritionCalculator.targets(profile, kg, Fixtures.TODAY))
  }

  private fun call(name: String, vararg args: Pair<String, Any?>) = ToolCallRequest(name, mapOf(*args))

  @Test
  fun `a plain reply is streamed into the transcript`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("Aim for 1.6 g per kg.")
    val coach = orchestrator()

    coach.send("  How much protein?  ")

    val (question, answer) = coach.transcript.value
    assertEquals(ChatRole.USER, question.role)
    assertEquals("How much protein?", question.text)
    assertEquals(ChatRole.ASSISTANT, answer.role)
    assertEquals("Aim for 1.6 g per kg.", answer.text)
    assertFalse(answer.streaming)
    assertNull(answer.error)
    assertEquals(listOf("How much protein?"), engine.sessions.single().userMessages)
  }

  @Test
  fun `a question about the user's own standing is answered from what the app looked up`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("You are on track: down 0.4 kg a week.")
    val standing = StandingTool()
    val coach = orchestrator(setOf(logWeight, standing))

    coach.send("How am I doing?")

    assertEquals(1, standing.runs)
    // The tool is run with what it said the question is about.
    assertEquals(listOf<String?>("weight"), standing.asked)
    assertEquals(
      "[The app looked this up to answer the user. Answer from these facts and use no other numbers:\n" +
        "weight kg: 80.0\n" +
        "weight trend: kg per week -0.4, verdict On track: down 0.4 kg a week.\n" +
        "tags: a; b\n" +
        "]\n\n" +
        "How am I doing?",
      engine.sessions.single().userMessages.single(),
    )
    val (question, answer) = coach.transcript.value
    // The user sees their own words, and that the app looked something up.
    assertEquals("How am I doing?", question.text)
    assertEquals(listOf("Looking at your progress" to ToolActivity.Status.DONE), answer.tools.map { it.label to it.status })
    assertEquals("You are on track: down 0.4 kg a week.", answer.text)
    assertNull(answer.notice)
  }

  @Test
  fun `with a small model the app answers such a question in its own words`() = runTest {
    engine.makeReady(toolProfile = ToolProfile.LITE)
    val standing = StandingTool(ownWords = "Weight: 80 kg today. On track: down 0.4 kg a week.")
    val coach = orchestrator(setOf(logWeight, standing))

    coach.send("How am I doing?")

    val answer = coach.transcript.value.last()
    assertEquals("Weight: 80 kg today. On track: down 0.4 kg a week.", answer.text)
    assertEquals(listOf("Looking at your progress" to ToolActivity.Status.DONE), answer.tools.map { it.label to it.status })
    assertFalse(answer.streaming)
    // The model was not asked, so it had no chance to retype a number wrongly.
    assertTrue(engine.sessions.isEmpty())

    // It hears about the exchange when it is next asked something: here as the history its
    // conversation starts from.
    engine.script += Step.Reply("Keep it up.")
    coach.send("Anything to change?")
    assertEquals(
      listOf(ChatTurn(ChatRole.USER, "How am I doing?"), ChatTurn(ChatRole.ASSISTANT, "Weight: 80 kg today. On track: down 0.4 kg a week.")),
      engine.configs.single().history,
    )
    assertEquals(listOf("Anything to change?"), engine.sessions.single().userMessages)

    // And once it has a conversation going, as a note in front of the next message.
    engine.script += Step.Reply("Good.")
    coach.send("how am i doing now")
    coach.send("ok")
    assertEquals(
      "[Since your last reply the app handled this by itself:\nUser: how am i doing now\nApp: Weight: 80 kg today. On track: down 0.4 kg a week.]\n\nok",
      engine.sessions.single().userMessages.last(),
    )
  }

  @Test
  fun `a larger model words the answer itself, from the facts`() = runTest {
    engine.makeReady(toolProfile = ToolProfile.FULL)
    engine.script += Step.Reply("You are right on plan, down 0.4 kg a week.")
    val coach = orchestrator(setOf(logWeight, StandingTool(ownWords = "Weight: 80 kg today.")))

    coach.send("How am I doing?")

    assertEquals("You are right on plan, down 0.4 kg a week.", coach.transcript.value.last().text)
    assertTrue(engine.sessions.single().userMessages.single().startsWith("[The app looked this up"))
  }

  @Test
  fun `other questions are left to the model, which can still look things up itself`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply(calls = listOf(call("get_summary")))
    engine.script += Step.Reply("80 kg.")
    val standing = StandingTool()
    val coach = orchestrator(setOf(logWeight, standing))

    coach.send("What do I weigh?")

    assertEquals("What do I weigh?", engine.sessions.single().userMessages.first())
    assertEquals(1, standing.runs)
    assertEquals("80 kg.", coach.transcript.value.last().text)
  }

  @Test
  fun `a lookup that fails leaves no trace and the model answers as before`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("Set up your profile first and I can tell you.")
    val coach = orchestrator(setOf(logWeight, StandingTool(works = false)))

    coach.send("how am i doing")

    assertEquals(listOf("how am i doing"), engine.sessions.single().userMessages)
    assertTrue(coach.transcript.value.last().tools.isEmpty())
  }

  @Test
  fun `a model that cannot be trusted with tools is not handed looked-up data either`() = runTest {
    engine.makeReady(toolProfile = ToolProfile.NONE)
    engine.script += Step.Reply("I cannot see your data.")
    val standing = StandingTool()
    val coach = orchestrator(setOf(logWeight, standing))

    coach.send("How am I doing?")

    assertEquals(0, standing.runs)
    assertEquals(listOf("How am I doing?"), engine.sessions.single().userMessages)
  }

  @Test
  fun `with a small model the app says itself why it would not save something`() = runTest {
    engine.makeReady(toolProfile = ToolProfile.LITE)
    logWeight.plainSpoken = true
    val coach = orchestrator()

    coach.send("weight 725")

    val answer = coach.transcript.value.last()
    assertEquals("I did not save that: 725.0 kg cannot be right.", answer.text)
    assertEquals(listOf("Saving your weight" to ToolActivity.Status.FAILED), answer.tools.map { it.label to it.status })
    assertTrue(logWeight.saved.isEmpty())
    assertTrue("the model was not given the chance to say it was saved", engine.sessions.isEmpty())
  }

  @Test
  fun `a reply worded like the app's own report of a save is checked too`() = runTest {
    engine.makeReady(toolProfile = ToolProfile.NONE)
    engine.script += Step.Reply("Saved 3 sets of 10 squats at 60 kg.")
    val coach = orchestrator()

    coach.send("I did 3 sets of 10 squats at 60 kg")

    assertEquals(CoachOrchestrator.UNSAVED_NOTICE, coach.transcript.value.last().notice)
  }

  @Test
  fun `the conversation is still there after the app restarts`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply(calls = listOf(call("log_weight", "weight_kg" to 72.5)))
    engine.script += Step.Reply("Logged 72.5 kg.")
    logWeight.undoable = true
    orchestrator().send("I weigh 72.5")

    // A new process: nothing in memory, the same storage.
    val restarted = orchestrator()
    assertTrue(restarted.transcript.value.isEmpty())
    restarted.open()

    val (question, answer) = restarted.transcript.value
    assertEquals("I weigh 72.5", question.text)
    assertEquals("Logged 72.5 kg.", answer.text)
    assertFalse(answer.streaming)
    assertEquals(ToolActivity.Status.DONE, answer.tools.single().status)
    assertNotNull("still undoable", answer.tools.single().actionId)

    // The model picks the thread up from the saved exchange, and new messages follow the old.
    engine.script += Step.Reply("Yes.")
    restarted.send("Is that on track?")
    assertEquals(listOf(ChatTurn(ChatRole.USER, "I weigh 72.5"), ChatTurn(ChatRole.ASSISTANT, "Logged 72.5 kg.")), engine.configs.last().history)
    assertEquals(4, restarted.transcript.value.size)
    assertEquals(restarted.transcript.value.map { it.id }.sorted(), restarted.transcript.value.map { it.id })
    assertEquals(4, journal.messages().size)
  }

  @Test
  fun `a reply that was stopped is saved as far as it got`() = runTest {
    engine.makeReady()
    engine.script += Step.Hang(textBefore = "Start with a warm-up")
    val coach = orchestrator()

    val job = launch { coach.send("Plan my workout") }
    advanceUntilIdle()
    job.cancel()
    advanceUntilIdle()

    assertEquals(listOf("Plan my workout", "Start with a warm-up"), journal.messages().map { it.text })
  }

  @Test
  fun `a new chat forgets the saved conversation too`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("Hello.")
    val coach = orchestrator()
    coach.send("Hi")

    coach.clear()

    assertTrue(journal.messages().isEmpty())
    val restarted = orchestrator()
    restarted.open()
    assertTrue(restarted.transcript.value.isEmpty())
  }

  @Test
  fun `what the coach saved can be undone, and the model hears of it`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply(calls = listOf(call("log_weight", "weight_kg" to 72.5)))
    engine.script += Step.Reply("Logged 72.5 kg.")
    logWeight.undoable = true
    val coach = orchestrator()
    coach.send("I weigh 72.5")
    val saved = coach.transcript.value.last().tools.single()
    val actionId = saved.actionId!!
    assertEquals(listOf<Double?>(72.5), logWeight.saved)

    coach.undo(actionId)

    assertTrue(logWeight.saved.isEmpty())
    val undone = coach.transcript.value.last().tools.single()
    assertEquals(ToolActivity.Status.UNDONE, undone.status)
    assertEquals("Removed the weigh-in of 72.5 kg.", undone.note)
    assertTrue(journal.action(actionId)!!.undone)
    assertEquals(ToolActivity.Status.UNDONE, journal.messages().last().tools.single().status)

    // A second tap changes nothing.
    coach.undo(actionId)
    assertEquals("Removed the weigh-in of 72.5 kg.", coach.transcript.value.last().tools.single().note)

    engine.script += Step.Reply("Understood.")
    coach.send("ok")
    assertEquals(
      "[Since your last reply the app handled this by itself:\nUser: (tapped Undo on: Saving your weight)\nApp: Removed the weigh-in of 72.5 kg.]\n\nok",
      engine.sessions.single().userMessages.last(),
    )
  }

  @Test
  fun `an undo that cannot be done says why and leaves the action as it was`() = runTest {
    engine.makeReady()
    logWeight.undoable = true
    logWeight.plainSpoken = true
    val coach = orchestrator()
    coach.send("weight 72.5")
    val actionId = coach.transcript.value.last().tools.single().actionId!!
    logWeight.saved.clear()

    coach.undo(actionId)

    val activity = coach.transcript.value.last().tools.single()
    assertEquals(ToolActivity.Status.DONE, activity.status)
    assertEquals("It was already gone.", activity.note)
    assertFalse(journal.action(actionId)!!.undone)
  }

  @Test
  fun `a substantial change waits for the user and happens only when they confirm`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply(calls = listOf(call("create_plan", "days" to 3)))
    engine.script += Step.Reply("I suggest a 3-day plan. Tap Confirm if you want it.")
    val plans = NewPlanTool()
    val coach = orchestrator(setOf(logWeight, plans))

    coach.send("Make me a 3 day plan")

    val reply = coach.transcript.value.last()
    val card = reply.tools.single()
    assertEquals(ToolActivity.Status.NEEDS_CONFIRM, card.status)
    assertEquals("Replace your plan with a 3-day plan?", card.note)
    assertTrue("nothing happens before the user agrees", plans.made.isEmpty())
    // The model is told it is waiting, so it does not announce a finished plan.
    assertEquals(true, engine.sessions.single().toolResults.single().single().payload["waiting_for_user"])
    assertNull("speaking of the plan is not an unfounded claim", reply.notice)
    assertEquals(1, engine.sessions.single().userMessages.size)

    coach.decide(reply.id, "create_plan", accept = true)

    assertEquals(listOf<Int?>(3), plans.made)
    val done = coach.transcript.value.last().tools.single()
    assertEquals(ToolActivity.Status.DONE, done.status)
    assertEquals("Your new 3-day plan is ready on the Train tab.", done.note)
    assertNotNull(done.actionId)
    assertEquals(ToolActivity.Status.DONE, journal.messages().last().tools.single().status)

    // Confirming twice does not do it twice.
    coach.decide(reply.id, "create_plan", accept = true)
    assertEquals(1, plans.made.size)
  }

  @Test
  fun `a change the user declines is dropped`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply(calls = listOf(call("create_plan", "days" to 3)))
    engine.script += Step.Reply("Tap Confirm if you want it.")
    val plans = NewPlanTool()
    val coach = orchestrator(setOf(logWeight, plans))
    coach.send("Make me a 3 day plan")
    val reply = coach.transcript.value.last()

    coach.decide(reply.id, "create_plan", accept = false)

    assertTrue(plans.made.isEmpty())
    assertEquals(ToolActivity.Status.CANCELLED, coach.transcript.value.last().tools.single().status)
    coach.decide(reply.id, "create_plan", accept = true)
    assertTrue("a declined change cannot be confirmed afterwards", plans.made.isEmpty())

    engine.script += Step.Reply("No problem.")
    coach.send("never mind")
    assertTrue(engine.sessions.single().userMessages.last().contains("(tapped Cancel on: Replace your plan with a 3-day plan?)\nApp: Nothing was changed."))
  }

  @Test
  fun `a change that cannot be made is refused before the user is asked`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply(calls = listOf(call("create_plan", "days" to 9)))
    engine.script += Step.Reply("That is too many days.")
    val plans = NewPlanTool()
    val coach = orchestrator(setOf(logWeight, plans))

    coach.send("Make me a 9 day plan")

    assertEquals(ToolActivity.Status.FAILED, coach.transcript.value.last().tools.single().status)
    assertEquals("Nobody should train 9 days a week.", engine.sessions.single().toolResults.single().single().payload["error"])
  }

  @Test
  fun `a change waiting for the user survives a restart`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply(calls = listOf(call("create_plan", "days" to 3)))
    engine.script += Step.Reply("Tap Confirm if you want it.")
    val plans = NewPlanTool()
    orchestrator(setOf(logWeight, plans)).send("Make me a 3 day plan")

    val restarted = orchestrator(setOf(logWeight, plans))
    restarted.open()
    val reply = restarted.transcript.value.last()
    restarted.decide(reply.id, "create_plan", accept = true)

    assertEquals(listOf<Int?>(3), plans.made)
  }

  @Test
  fun `a plain request for a new plan is put to the user without the model, and only then carried out`() = runTest {
    engine.makeReady(toolProfile = ToolProfile.LITE)
    world.profiles.save(Fixtures.PROFILE)
    val plans = FakePlanKeeper()
    val coach = orchestrator(tools = setOf(logWeight, CreatePlanTool(plans, world.profiles)))

    coach.send("Make me a new plan with 3 days a week")

    val answer = coach.transcript.value.last()
    assertEquals(CoachOrchestrator.PROPOSED, answer.text)
    val card = answer.tools.single()
    assertEquals(ToolActivity.Status.NEEDS_CONFIRM, card.status)
    assertTrue(card.note, card.note!!.startsWith("A new training plan: Full body, 3x a week."))
    assertNull("nothing changes until the user says so", plans.plan())
    assertEquals(4, world.profiles.current()!!.trainingDays)
    assertTrue("no model was needed", engine.sessions.isEmpty())

    coach.decide(answer.id, "create_plan", accept = true)

    assertEquals("Full body, 3x a week", plans.plan()!!.name)
    assertEquals(3, world.profiles.current()!!.trainingDays)
    val done = coach.transcript.value.last().tools.single()
    assertEquals(ToolActivity.Status.DONE, done.status)
    // The app's own question gives way to how it ended, said once.
    assertEquals("Your new plan is in place: Full body, 3x a week. It starts with Full body A. You will find it on the Train tab.", coach.transcript.value.last().text)
    assertNull(done.note)

    coach.undo(done.actionId!!)
    assertNull(plans.plan())
    assertEquals(4, world.profiles.current()!!.trainingDays)
  }

  @Test
  fun `a change the app proposed and the user cancelled leaves everything as it was`() = runTest {
    engine.makeReady(toolProfile = ToolProfile.LITE)
    world.profiles.save(Fixtures.PROFILE)
    val plans = FakePlanKeeper()
    val coach = orchestrator(tools = setOf(logWeight, CreatePlanTool(plans, world.profiles)))
    coach.send("I want to train 5 days a week from now on")
    val answer = coach.transcript.value.last()

    coach.decide(answer.id, "create_plan", accept = false)

    val after = coach.transcript.value.last()
    assertEquals("Nothing was changed.", after.text)
    assertEquals(ToolActivity.Status.CANCELLED, after.tools.single().status)
    assertNull(plans.plan())
    assertEquals(4, world.profiles.current()!!.trainingDays)
    // It is still there, as it ended, after a restart.
    assertEquals("Nothing was changed.", journal.messages().last().text)
  }

  @Test
  fun `with a small model the app says itself why a plan cannot be made`() = runTest {
    engine.makeReady(toolProfile = ToolProfile.LITE)
    world.profiles.save(Fixtures.PROFILE)
    val coach = orchestrator(tools = setOf(logWeight, CreatePlanTool(FakePlanKeeper(), world.profiles)))

    coach.send("make me a new plan for 7 days a week")

    val answer = coach.transcript.value.last()
    assertEquals("A plan can have 1 to 6 workouts a week, with at least one day of rest. How many would you like?", answer.text)
    // Nothing was attempted, so there is nothing to mark as failed either.
    assertTrue(answer.tools.isEmpty())
    assertTrue(engine.sessions.isEmpty())
  }

  @Test
  fun `remember that works with a model too small to be offered the tool`() = runTest {
    engine.makeReady(toolProfile = ToolProfile.LITE)
    user = snapshot()
    engine.script += Step.Reply("Lunges are fine if they do not hurt.")
    val coach = orchestrator(tools = setOf(logWeight, RememberTool(journal)))

    coach.send("Remember that my left knee hurts on lunges")

    val answer = coach.transcript.value.last()
    assertEquals("Noted. I will keep in mind: \"My left knee hurts on lunges\". You can see and remove these notes under Settings → Coach notes.", answer.text)
    assertEquals(listOf("Making a note" to ToolActivity.Status.DONE), answer.tools.map { it.label to it.status })
    assertEquals(listOf("My left knee hurts on lunges"), journal.notes().map { it.text })
    assertTrue("no model was needed", engine.sessions.isEmpty())

    // The model is never offered the tool, but works from the note from then on.
    coach.send("What should I do for legs?")
    assertEquals(listOf("log_weight"), engine.configs.single().tools.map { it.name })
    assertTrue(engine.configs.single().systemPrompt.contains("- My left knee hurts on lunges\n"))

    coach.undo(answer.tools.single().actionId!!)
    assertTrue(journal.notes().isEmpty())
  }

  @Test
  fun `what the user asked the coach to keep in mind is in its instructions`() = runTest {
    engine.makeReady()
    user = snapshot()
    journal.addNote("Left knee hurts on lunges")
    engine.script += Step.Reply("Noted.")
    engine.script += Step.Reply("Still noted.")
    engine.script += Step.Reply("Both noted.")
    val coach = orchestrator()

    coach.send("What should I do for legs?")
    assertTrue(engine.configs.single().systemPrompt.contains("The user asked you to keep this in mind:\n- Left knee hurts on lunges\n"))

    // Unchanged notes do not restart the conversation; a new one does.
    coach.send("And for arms?")
    assertEquals(1, engine.configs.size)
    journal.addNote("Trains at 6 in the morning")
    coach.send("And for back?")
    assertEquals(2, engine.configs.size)
    assertTrue(engine.configs.last().systemPrompt.contains("- Trains at 6 in the morning\n"))
  }

  /** Turns down every call: the user never asked for what the model wanted done. */
  private class UnaskedNoteTool : CoachTool {
    override val spec = ToolSpec("remember", "Keep a fact.", listOf(ToolParam("note", ParamType.STRING, "The fact")))
    override val risk = ToolRisk.WRITE_LOW
    override val profile = ToolProfile.FULL
    override val label = "Making a note"

    override suspend fun execute(args: ToolArgs) = ToolOutcome.error("Not saved: the user did not say that.", turnedDown = true)

    override fun declines(said: String) = if (said == "remind me to drink water") "I can only remind you to train." else null
  }

  @Test
  fun `a call the tool turns down leaves no failure in the chat, and the model is told why`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply(calls = listOf(call("remember", "note" to "User wants a sleep tip")))
    engine.script += Step.Reply("Keep the same bedtime every night.")
    val coach = orchestrator(tools = setOf(logWeight, UnaskedNoteTool()))

    coach.send("give me a tip to sleep better")

    val answer = coach.transcript.value.last()
    assertEquals("Keep the same bedtime every night.", answer.text)
    assertTrue(answer.tools.isEmpty())
    assertNull(answer.notice)
    assertEquals("Not saved: the user did not say that.", engine.sessions.single().toolResults.single().single().payload["error"])
  }

  @Test
  fun `something the app cannot do is answered by the app, and the model hears of it later`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("Water helps recovery too.")
    val coach = orchestrator(tools = setOf(logWeight, UnaskedNoteTool()))

    coach.send("remind me to drink water")

    val answer = coach.transcript.value.last()
    assertEquals("I can only remind you to train.", answer.text)
    assertTrue(answer.tools.isEmpty())
    assertTrue("no model was needed", engine.sessions.isEmpty())

    coach.send("why does water matter?")
    assertEquals(
      listOf(ChatTurn(ChatRole.USER, "remind me to drink water"), ChatTurn(ChatRole.ASSISTANT, "I can only remind you to train.")),
      engine.configs.single().history,
    )
  }

  @Test
  fun `a reminder promised after the app turned it down is flagged`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply(calls = listOf(call("remember", "note" to "water at 9")))
    engine.script += Step.Reply("Done! I've set a reminder for 9 pm.")
    engine.script += Step.Reply(calls = listOf(call("remember", "note" to "water at 9")))
    engine.script += Step.Reply("I can set reminders to train. Want one?")
    val coach = orchestrator(tools = setOf(logWeight, UnaskedNoteTool()))

    coach.send("ping me at 9 to drink water")
    assertEquals(CoachOrchestrator.NO_REMINDER_NOTICE, coach.transcript.value.last().notice)

    coach.send("ping me at 9 to drink water please")
    assertNull("an offer is not a promise", coach.transcript.value.last().notice)
  }

  @Test
  fun `blank input is ignored`() = runTest {
    engine.makeReady()
    val coach = orchestrator()

    coach.send("   ")

    assertTrue(coach.transcript.value.isEmpty())
    assertTrue(engine.sessions.isEmpty())
  }

  @Test
  fun `a tool call is run and its result goes back to the model`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply(calls = listOf(call("log_weight", "weight_kg" to "72.5")))
    engine.script += Step.Reply("Logged 72.5 kg.")
    val coach = orchestrator()

    coach.send("I weighed 72.5 this morning")

    assertEquals(listOf<Double?>(72.5), logWeight.saved)
    val session = engine.sessions.single()
    val result = session.toolResults.single().single()
    assertEquals("log_weight", result.name)
    assertEquals(true, result.payload["saved"])
    val answer = coach.transcript.value.last()
    assertEquals("Logged 72.5 kg.", answer.text)
    assertEquals(listOf(ToolActivity("log_weight", "Saving your weight", ToolActivity.Status.DONE)), answer.tools)
  }

  @Test
  fun `a plain statement is saved and answered by the app itself`() = runTest {
    engine.makeReady()
    logWeight.plainSpoken = true
    val coach = orchestrator()

    coach.send("weight 72.5")

    assertEquals(listOf<Double?>(72.5), logWeight.saved)
    assertTrue("the model is not asked at all", engine.sessions.isEmpty())
    val transcript = coach.transcript.value
    assertEquals("weight 72.5", transcript.first().text)
    val answer = transcript.last()
    // The tool's own account, word for word: no model retypes the numbers.
    assertEquals("Saved today's weight: 72.5 kg.", answer.text)
    assertEquals(listOf(ToolActivity("log_weight", "Saving your weight", ToolActivity.Status.DONE)), answer.tools)
    assertFalse(answer.streaming)
    assertNull(answer.error)
    assertNull("a save that happened is not doubted", answer.notice)
  }

  @Test
  fun `a tool that does not word its result still gets a plain confirmation`() = runTest {
    engine.makeReady()
    val coach = orchestrator()

    coach.send("weight 72.5")

    assertEquals("Saved.", coach.transcript.value.last().text)
  }

  @Test
  fun `the model is caught up on what the app handled without it`() = runTest {
    engine.makeReady()
    logWeight.plainSpoken = true
    engine.script += Step.Reply("Morning!")
    engine.script += Step.Reply("You are down half a kilo.")
    engine.script += Step.Reply("Yes.")
    val coach = orchestrator()

    coach.send("Good morning")
    coach.send("weight 72.5")
    coach.send("How is that going?")
    coach.send("Really?")

    val session = engine.sessions.single()
    assertEquals(
      listOf(
        "Good morning",
        // Told once, in front of the next message, instead of rebuilding the conversation.
        "[Since your last reply the app handled this by itself:\nUser: weight 72.5\nApp: Saved today's weight: 72.5 kg.]\n\nHow is that going?",
        "Really?",
      ),
      session.userMessages,
    )
    assertEquals("the user's own words stay as they were typed", "How is that going?", coach.transcript.value[4].text)
  }

  @Test
  fun `a conversation started after a direct save has it in its history`() = runTest {
    engine.makeReady()
    logWeight.plainSpoken = true
    engine.script += Step.Reply("You are down half a kilo.")
    val coach = orchestrator()

    coach.send("weight 72.5")
    coach.send("How is that going?")

    // Built from the transcript, so nothing needs to be repeated in front of the message.
    assertEquals(listOf("How is that going?"), engine.sessions.single().userMessages)
    assertEquals(listOf("weight 72.5", "Saved today's weight: 72.5 kg."), engine.configs.single().history.map { it.text })
  }

  @Test
  fun `a plain statement the tool refuses goes to the model, which is told why`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("725 kg cannot be right. Did you mean 72.5?")
    val coach = orchestrator()

    coach.send("weight 725")

    assertTrue(logWeight.saved.isEmpty())
    val session = engine.sessions.single()
    assertEquals(
      listOf("[The app tried to save this by itself and did not, so nothing is saved yet: That cannot be a body weight.]\n\nweight 725"),
      session.userMessages,
    )
    assertEquals(listOf(ToolMode.AUTO), session.toolModes)
    assertEquals("725 kg cannot be right. Did you mean 72.5?", coach.transcript.value.last().text)
    assertTrue("the refused attempt leaves no trace in the chat", coach.transcript.value.last().tools.isEmpty())
    // The user sees their own words, not the note.
    assertEquals("weight 725", coach.transcript.value.first().text)
  }

  @Test
  fun `anything less than plain is left to the model`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("About 72.5 kg would be a healthy weight for you.")
    val coach = orchestrator()

    coach.send("should my weight be 72.5")

    assertTrue(logWeight.saved.isEmpty())
    assertEquals(listOf(ToolMode.AUTO), engine.sessions.single().toolModes)
  }

  @Test
  fun `a model without tools does not have things saved behind its back`() = runTest {
    engine.makeReady(toolProfile = ToolProfile.NONE)
    engine.script += Step.Reply("Noted.")
    val coach = orchestrator()

    coach.send("weight 72.5")

    assertTrue(logWeight.saved.isEmpty())
  }

  @Test
  fun `a tool is told what the user actually said`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("How was the session?")
    engine.script += Step.Reply(calls = listOf(call("log_weight", "weight_kg" to 80)))
    engine.script += Step.Reply("Saved.")
    val coach = orchestrator()

    coach.send("Did legs today")
    coach.send("Good. I weighed 72.5 after")

    val heard = logWeight.heard.single()!!
    assertEquals("the model's 80 can be held against this", "Good. I weighed 72.5 after", heard.userMessage)
    // Earlier messages from both sides are there for what the user refers back to.
    assertEquals("Did legs today\nHow was the session?\nGood. I weighed 72.5 after", heard.recent)
  }

  @Test
  fun `a tool called after a nudge still hears the user and not the nudge`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("I've logged that.")
    engine.script += Step.Reply(calls = listOf(call("log_weight", "weight_kg" to 72.5)))
    engine.script += Step.Reply("Saved: 72.5 kg.")
    val coach = orchestrator()

    coach.send("I weighed 72.5 this morning")

    assertEquals("I weighed 72.5 this morning", logWeight.heard.single()!!.userMessage)
  }

  @Test
  fun `a claim to have saved without a tool call is turned into a real tool call`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("Let's log this for your record.")
    engine.script += Step.Reply(calls = listOf(call("log_weight", "weight_kg" to 72.5)))
    engine.script += Step.Reply("Saved: 72.5 kg.")
    val coach = orchestrator()

    coach.send("I weighed 72.5 this morning")

    val session = engine.sessions.single()
    assertEquals(listOf("I weighed 72.5 this morning", CoachOrchestrator.SAVE_NUDGE), session.userMessages)
    assertEquals(listOf(ToolMode.AUTO, ToolMode.REQUIRED), session.toolModes)
    assertEquals(listOf<Double?>(72.5), logWeight.saved)
    val answer = coach.transcript.value.last()
    assertEquals("the empty promise is replaced by the real answer", "Saved: 72.5 kg.", answer.text)
    assertNull(answer.notice)
    // The nudge is the app's doing, not something the user said.
    assertEquals(listOf(ChatRole.USER, ChatRole.ASSISTANT), coach.transcript.value.map { it.role })
  }

  @Test
  fun `a save claimed twice without saving is flagged to the user`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("I have logged your weight.")
    engine.script += Step.Reply(calls = listOf(call("log_weight", "weight_kg" to "heavy")))
    engine.script += Step.Reply("Your weight has been saved.")
    val coach = orchestrator()

    coach.send("I weighed about the same")

    assertTrue(logWeight.saved.isEmpty())
    val answer = coach.transcript.value.last()
    assertEquals("Your weight has been saved.", answer.text)
    assertEquals(CoachOrchestrator.UNSAVED_NOTICE, answer.notice)
    assertNull(answer.error)
  }

  @Test
  fun `a model without tools that claims a save is flagged without a retry`() = runTest {
    engine.makeReady(toolProfile = ToolProfile.NONE)
    engine.script += Step.Reply("I\u2019ve saved that for you.")
    val coach = orchestrator()

    coach.send("I weighed 72.5 this morning")

    assertEquals(1, engine.sessions.single().userMessages.size)
    assertEquals(CoachOrchestrator.UNSAVED_NOTICE, coach.transcript.value.last().notice)
  }

  @Test
  fun `ordinary replies are not mistaken for save claims`() = runTest {
    engine.makeReady()
    val replies =
      listOf(
        "You logged three workouts this week. Nice work.",
        "Aim for 8 to 12 reps and log each set as you go.",
        "Your saved plan has four workouts.",
        "Tell me what you weighed and it can be recorded.",
      )
    replies.forEach { engine.script += Step.Reply(it) }
    val coach = orchestrator()

    replies.forEach { _ -> coach.send("How am I doing?") }

    assertEquals(replies.size, engine.sessions.single().userMessages.size)
    assertTrue(coach.transcript.value.all { it.notice == null })
  }

  @Test
  fun `a save that really happened is not second-guessed`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply(calls = listOf(call("log_weight", "weight_kg" to 72.5)))
    engine.script += Step.Reply("I've logged 72.5 kg for today.")
    val coach = orchestrator()

    coach.send("I weighed 72.5 this morning")

    assertEquals(1, engine.sessions.single().userMessages.size)
    assertNull(coach.transcript.value.last().notice)
  }

  @Test
  fun `a tool that throws is reported to the model instead of crashing the reply`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply(calls = listOf(call("get_plan")))
    engine.script += Step.Reply("I could not read your plan just now.")
    val coach = orchestrator()

    coach.send("What is my plan?")

    val payload = engine.sessions.single().toolResults.single().single().payload
    assertTrue(payload["error"].toString().contains("database is locked"))
    val answer = coach.transcript.value.last()
    assertEquals(ToolActivity.Status.FAILED, answer.tools.single().status)
    assertNull(answer.error)
  }

  @Test
  fun `an unknown tool name gets an error listing the real tools`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply(calls = listOf(call("save_weight", "kg" to 70)))
    engine.script += Step.Reply("Done.")
    val coach = orchestrator()

    coach.send("Log 70 kg")

    val error = engine.sessions.single().toolResults.single().single().payload["error"].toString()
    assertTrue(error.contains("save_weight"))
    assertTrue(error.contains("log_weight"))
    assertTrue(logWeight.saved.isEmpty())
  }

  @Test
  fun `a model that never stops calling tools is cut off`() = runTest {
    engine.makeReady()
    repeat(CoachOrchestrator.MAX_TOOL_STEPS + 1) { engine.script += Step.Reply(calls = listOf(call("log_weight", "weight_kg" to 70))) }
    val coach = orchestrator()

    coach.send("Log 70 kg")

    assertEquals(CoachOrchestrator.MAX_TOOL_STEPS, logWeight.saved.size)
    val answer = coach.transcript.value.last()
    assertNotNull(answer.error)
    assertFalse(answer.streaming)
    assertTrue("the stuck conversation is discarded", engine.sessions.single().closed)
  }

  @Test
  fun `sending without a loaded model fails the reply with a message`() = runTest {
    val coach = orchestrator()

    coach.send("Hello")

    val answer = coach.transcript.value.last()
    assertNotNull(answer.error)
    assertFalse(answer.streaming)
  }

  @Test
  fun `after a failed reply the conversation is rebuilt without the failed exchange`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("Squats are great.")
    engine.script += Step.Fail("out of memory", textBefore = "Well")
    engine.script += Step.Reply("Yes, three sets.")
    val coach = orchestrator()

    coach.send("Are squats good?")
    coach.send("How many?")
    coach.send("How many sets?")

    assertEquals("out of memory", coach.transcript.value[3].error)
    assertEquals(2, engine.sessions.size)
    assertTrue(engine.sessions[0].closed)
    // Only the completed exchange is replayed: the failed one would leave two user turns in a row.
    assertEquals(
      listOf(ChatTurn(ChatRole.USER, "Are squats good?"), ChatTurn(ChatRole.ASSISTANT, "Squats are great.")),
      engine.configs[1].history,
    )
    assertEquals(listOf("How many sets?"), engine.sessions[1].userMessages)
  }

  @Test
  fun `stopping a reply keeps what was written and discards the conversation`() = runTest {
    engine.makeReady()
    engine.script += Step.Hang(textBefore = "Start with a warm-up")
    val coach = orchestrator()

    val job = launch { coach.send("Plan my workout") }
    advanceUntilIdle()
    assertTrue(coach.transcript.value.last().streaming)
    job.cancel()
    advanceUntilIdle()

    val answer = coach.transcript.value.last()
    assertEquals("Start with a warm-up", answer.text)
    assertFalse(answer.streaming)
    assertNull(answer.error)
    assertTrue(engine.sessions.single().closed)
  }

  @Test
  fun `a stopped reply is still part of what the model remembers`() = runTest {
    engine.makeReady()
    engine.script += Step.Hang(textBefore = "Start with a warm-up")
    engine.script += Step.Reply("Then squats.")
    val coach = orchestrator()

    val job = launch { coach.send("Plan my workout") }
    advanceUntilIdle()
    job.cancel()
    advanceUntilIdle()
    coach.send("And then?")

    assertEquals(
      listOf(ChatTurn(ChatRole.USER, "Plan my workout"), ChatTurn(ChatRole.ASSISTANT, "Start with a warm-up")),
      engine.configs[1].history,
    )
  }

  @Test
  fun `the conversation is reused across messages`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("One.")
    engine.script += Step.Reply("Two.")
    val coach = orchestrator()

    coach.send("First")
    coach.send("Second")

    assertEquals(1, engine.sessions.size)
    assertEquals(listOf("First", "Second"), engine.sessions.single().userMessages)
  }

  @Test
  fun `a nearly full context is dropped and rebuilt from recent turns`() = runTest {
    engine.makeReady(maxTokens = 1000)
    val coach = orchestrator()
    repeat(5) { index ->
      engine.script += Step.Reply("Answer $index")
      coach.send("Question $index")
    }
    assertEquals(1, engine.sessions.size)

    engine.tokensInContext = 800
    engine.script += Step.Reply("Answer 5")
    coach.send("Question 5")
    assertTrue("over 70% full: the conversation is released", engine.sessions.single().closed)

    engine.tokensInContext = 100
    engine.script += Step.Reply("Answer 6")
    coach.send("Question 6")

    assertEquals(2, engine.sessions.size)
    val replayed = engine.configs[1].history
    assertEquals(CoachOrchestrator.REPLAYED_TURNS, replayed.size)
    assertEquals(ChatTurn(ChatRole.USER, "Question 3"), replayed.first())
    assertEquals(ChatTurn(ChatRole.ASSISTANT, "Answer 5"), replayed.last())
  }

  @Test
  fun `a reloaded model gets a fresh conversation with the history`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("Hi!")
    engine.script += Step.Reply("Still here.")
    val coach = orchestrator()

    coach.send("Hello")
    engine.unload()
    engine.makeReady()
    coach.send("Are you there?")

    assertEquals(2, engine.sessions.size)
    assertEquals(listOf(ChatTurn(ChatRole.USER, "Hello"), ChatTurn(ChatRole.ASSISTANT, "Hi!")), engine.configs[1].history)
  }

  @Test
  fun `tools offered depend on what the model can be trusted with`() = runTest {
    val coach = orchestrator()

    engine.makeReady(toolProfile = ToolProfile.FULL)
    engine.script += Step.Reply("a")
    coach.send("one")
    assertEquals(listOf("get_plan", "log_weight"), engine.configs[0].tools.map { it.name })

    coach.clear()
    engine.makeReady(toolProfile = ToolProfile.LITE, modelId = "small")
    engine.script += Step.Reply("b")
    coach.send("two")
    assertEquals(listOf("log_weight"), engine.configs[1].tools.map { it.name })

    coach.clear()
    engine.makeReady(supportsTools = false, modelId = "no-tools")
    engine.script += Step.Reply("c")
    coach.send("three")
    assertTrue(engine.configs[2].tools.isEmpty())
    assertTrue(engine.configs[2].systemPrompt.contains("cannot see or change"))
  }

  @Test
  fun `the coach is told who the user is and what to aim for`() = runTest {
    user = snapshot()
    engine.makeReady()
    engine.script += Step.Reply("Hi Asha.")
    val coach = orchestrator()

    coach.send("Hello")

    val prompt = engine.configs.single().systemPrompt
    assertTrue(prompt, prompt.contains("Asha, male, 30 years old, 175 cm, 80 kg (weighed 15 Dec)"))
    assertTrue(prompt, prompt.contains("Goal: lose fat at a steady pace, about 0.4 kg a week"))
    assertTrue(prompt, prompt.contains("Daily targets: 1970 kcal, 160 g protein, 210 g carbs, 55 g fat"))
    assertTrue(prompt, prompt.contains("at a gym and at home with dumbbells, bands"))
    assertTrue(prompt, prompt.contains("vegetarian, mostly South Indian"))
    assertTrue(prompt, prompt.contains("Today is Tuesday, 15 December 2026"))
  }

  @Test
  fun `the coach is told about the training plan and what comes next`() = runTest {
    user = snapshot()
    training =
      TrainingBrief(
        planName = "Upper / lower, 4x a week",
        nextWorkout = "Lower body A",
        nextExercises = listOf("Barbell Squat", "Romanian Deadlift", "Plank"),
        lastWorkout = "Upper body A",
        lastWorkoutDate = Fixtures.TODAY.minusDays(1),
        inProgress = null,
      )
    engine.makeReady()
    engine.script += Step.Reply("Legs today.")
    val coach = orchestrator()

    coach.send("What should I train today?")

    val prompt = engine.configs.single().systemPrompt
    assertTrue(
      prompt,
      prompt.contains(
        "Training plan: Upper / lower, 4x a week. Next workout: Lower body A (Barbell Squat, Romanian Deadlift, Plank). " +
          "Last workout: Upper body A on 14 Dec."
      ),
    )
  }

  @Test
  fun `without a plan the coach knows there is none and where to make one`() = runTest {
    user = snapshot()
    engine.makeReady()
    engine.script += Step.Reply("Let's make one.")
    val coach = orchestrator()

    coach.send("What should I train today?")

    assertTrue(engine.configs.single().systemPrompt.contains("Training plan: none yet. The user can create one on the Train tab."))
  }

  @Test
  fun `finishing a workout restarts the conversation so the coach knows what is next`() = runTest {
    user = snapshot()
    val before = TrainingBrief("Full body, 3x a week", "Full body A", listOf("Barbell Squat"), null, null, inProgress = "Full body A")
    training = before
    engine.makeReady()
    engine.script += Step.Reply("One.")
    engine.script += Step.Reply("Two.")
    engine.script += Step.Reply("Three.")
    val coach = orchestrator()

    coach.send("First")
    coach.send("Second")
    assertEquals(1, engine.sessions.size)
    assertTrue(engine.configs[0].systemPrompt.contains("A workout is in progress now: Full body A."))

    training = before.copy(nextWorkout = "Full body B", lastWorkout = "Full body A", lastWorkoutDate = Fixtures.TODAY, inProgress = null)
    coach.send("Third")

    assertEquals(2, engine.sessions.size)
    assertTrue(engine.configs[1].systemPrompt.contains("Next workout: Full body B"))
    assertTrue(engine.configs[1].systemPrompt.contains("Last workout: Full body A on 15 Dec."))
  }

  @Test
  fun `a changed profile restarts the conversation with the new facts`() = runTest {
    user = snapshot()
    engine.makeReady()
    engine.script += Step.Reply("One.")
    engine.script += Step.Reply("Two.")
    val coach = orchestrator()

    coach.send("First")
    user = snapshot(Fixtures.PROFILE.copy(goal = Goal.BUILD_MUSCLE))
    coach.send("Second")

    assertEquals(2, engine.sessions.size)
    assertTrue(engine.sessions[0].closed)
    assertTrue(engine.configs[1].systemPrompt.contains("build muscle"))
    assertEquals(listOf(ChatTurn(ChatRole.USER, "First"), ChatTurn(ChatRole.ASSISTANT, "One.")), engine.configs[1].history)
  }

  @Test
  fun `a new weigh-in alone does not restart the conversation`() = runTest {
    user = snapshot(kg = 80.0)
    engine.makeReady()
    engine.script += Step.Reply("One.")
    engine.script += Step.Reply("Two.")
    val coach = orchestrator()

    coach.send("First")
    user = snapshot(kg = 79.2)
    coach.send("Second")

    assertEquals(1, engine.sessions.size)
  }

  @Test
  fun `a new day restarts the conversation so the coach knows the date`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("One.")
    engine.script += Step.Reply("Two.")
    val coach = orchestrator()

    coach.send("First")
    clock = Clock.fixed(Instant.parse("2026-12-16T06:00:00Z"), ZoneOffset.UTC)
    coach.send("Second")

    assertEquals(2, engine.sessions.size)
    assertTrue(engine.configs[1].systemPrompt.contains("Wednesday, 16 December 2026"))
  }

  @Test
  fun `clear forgets the conversation`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("Hi!")
    engine.script += Step.Reply("Hello again.")
    val coach = orchestrator()

    coach.send("Hello")
    coach.clear()
    assertTrue(coach.transcript.value.isEmpty())
    coach.send("Hello")

    assertTrue(engine.configs[1].history.isEmpty())
  }

  private val plate = byteArrayOf(1, 2, 3)

  @Test
  fun `a photo goes to the model with the photo note and no tools`() = runTest {
    engine.makeReady(supportsImages = true)
    engine.script += Step.Reply("3 idli\n1 cup sambar\nShall I log this? Reply yes.")
    val coach = orchestrator()

    coach.send("", CoachOrchestrator.Photo("photo-1.jpg", plate))

    val session = engine.sessions.single()
    assertEquals(listOf(CoachOrchestrator.PHOTO_NOTE + CoachOrchestrator.PHOTO_QUESTION), session.userMessages)
    assertEquals(listOf(ToolMode.NONE), session.toolModes)
    assertTrue(plate.contentEquals(session.images.single()))
    val (question, answer) = coach.transcript.value
    // The user sees the photo they sent, without words they did not type.
    assertEquals("photo-1.jpg", question.photo)
    assertEquals("", question.text)
    assertEquals("photo-1.jpg", journal.messages().first().photo)
    assertEquals("3 idli\n1 cup sambar\nShall I log this? Reply yes.", answer.text)
    // An offer to log is not mistaken for a claim to have logged.
    assertNull(answer.notice)
  }

  @Test
  fun `words sent with a photo are about the photo, so the app does not act on them itself`() = runTest {
    engine.makeReady(supportsImages = true)
    engine.script += Step.Reply("That looks like a scale reading of 72.5.")
    val coach = orchestrator()

    coach.send("weight 72.5", CoachOrchestrator.Photo("photo-1.jpg", plate))

    assertTrue(logWeight.saved.isEmpty())
    assertEquals(listOf(CoachOrchestrator.PHOTO_NOTE + "weight 72.5"), engine.sessions.single().userMessages)
  }

  @Test
  fun `a model that cannot see photos says so instead of answering blind`() = runTest {
    engine.makeReady(supportsImages = false)
    val coach = orchestrator()

    coach.send("What is this?", CoachOrchestrator.Photo("photo-1.jpg", plate))

    assertEquals(CoachOrchestrator.NO_PHOTOS, coach.transcript.value.last().error)
    assertTrue(engine.sessions.isEmpty())
  }

  @Test
  fun `a reply that claims a photo's food was saved is flagged`() = runTest {
    engine.makeReady(supportsImages = true)
    engine.script += Step.Reply("I've logged your 3 idli.")
    val coach = orchestrator()

    coach.send("", CoachOrchestrator.Photo("photo-1.jpg", plate))

    assertEquals(CoachOrchestrator.UNSAVED_NOTICE, coach.transcript.value.last().notice)
  }

  @Test
  fun `a photo is replayed as words when the conversation is rebuilt`() = runTest {
    engine.makeReady(supportsImages = true)
    engine.script += Step.Reply("3 idli and sambar. Reply yes to log it.")
    val coach = orchestrator()
    coach.send("my breakfast", CoachOrchestrator.Photo("photo-1.jpg", plate))

    // Another model: the conversation starts again from the transcript.
    engine.makeReady(supportsImages = true, modelId = "other-model")
    engine.script += Step.Reply("Done.")
    coach.send("yes")

    assertEquals(
      listOf(ChatTurn(ChatRole.USER, "${CoachOrchestrator.PHOTO_SENT} my breakfast"), ChatTurn(ChatRole.ASSISTANT, "3 idli and sambar. Reply yes to log it.")),
      engine.configs.last().history,
    )
    assertEquals(listOf<ByteArray?>(null), engine.sessions.last().images)
  }

  @Test
  fun `the message after a photo goes to a conversation rebuilt without it`() = runTest {
    engine.makeReady(supportsImages = true)
    val coach = orchestrator()
    engine.script += Step.Reply("- 1 puttu (not sure)\n\nShall I log this?")
    coach.send("", CoachOrchestrator.Photo("photo-1.jpg", plate))

    engine.script += Step.Reply("Enjoy it.")
    coach.send("Yes, log it")

    // The photo's instructions are gone; what the coach saw is still there, in its own words.
    assertEquals(2, engine.sessions.size)
    assertTrue(engine.sessions.first().closed)
    assertEquals(
      listOf(ChatTurn(ChatRole.USER, CoachOrchestrator.PHOTO_SENT), ChatTurn(ChatRole.ASSISTANT, "- 1 puttu (not sure)\n\nShall I log this?")),
      engine.configs.last().history,
    )
    assertEquals(listOf("Yes, log it"), engine.sessions.last().userMessages)

    // And the conversation after that one carries on as usual.
    engine.script += Step.Reply("Good.")
    coach.send("Thanks")
    assertEquals(2, engine.sessions.size)
  }

  @Test
  fun `each photo gets a conversation of its own`() = runTest {
    engine.makeReady(supportsImages = true)
    val coach = orchestrator()
    engine.script += Step.Reply("Rice.")
    coach.send("", CoachOrchestrator.Photo("photo-1.jpg", plate))
    engine.script += Step.Reply("More rice.")
    coach.send("", CoachOrchestrator.Photo("photo-2.jpg", plate))

    assertEquals(2, engine.sessions.size)
    assertEquals(1, engine.sessions.last().images.count { it != null })
  }

  /** Stands in for the real food tool, which undoes what was picked for a photo. */
  private class FoodLog : CoachTool {
    val undone = mutableListOf<String>()
    override val spec = ToolSpec("log_food", "Save food.", listOf(ToolParam("food", ParamType.STRING, "What was eaten")))
    override val risk = ToolRisk.WRITE_LOW
    override val profile = ToolProfile.LITE
    override val label = "Saving your food"

    override suspend fun execute(args: ToolArgs) = ToolOutcome(mapOf("saved" to true))

    override suspend fun undo(receipt: String): UndoResult {
      undone += receipt
      return UndoResult(true, "Removed it from your food diary.")
    }
  }

  @Test
  fun `foods picked for a photo show under its reply with Undo, and the coach hears of them`() = runTest {
    engine.makeReady(supportsImages = true)
    val food = FoodLog()
    val coach = orchestrator(setOf(logWeight, food))
    engine.script += Step.Reply("- 1 puttu (not sure)")
    coach.send("", CoachOrchestrator.Photo("photo-1.jpg", plate))
    val reply = coach.transcript.value.last()

    val account = "Saved to today's breakfast: 1 piece (120 g) of Puttu (283 kcal)."
    coach.recordPicked(reply.id, ToolOutcome(mapOf("saved" to true), account = account, receipt = "41"))

    val shown = coach.transcript.value.last().tools.single()
    assertEquals(CoachOrchestrator.PHOTO_PICK, shown.name)
    assertEquals(ToolActivity.Status.DONE, shown.status)
    assertEquals(account, shown.note)
    assertEquals(shown, journal.messages().last().tools.single())

    // The next conversation is rebuilt from the transcript, with what was picked in it.
    engine.script += Step.Reply("Good choice.")
    coach.send("Thanks")
    assertTrue(engine.configs.last().history.last().text.endsWith("[Then the user picked what they ate from the list. $account]"))

    coach.undo(shown.actionId!!)
    assertEquals(listOf("41"), food.undone)
    assertEquals(ToolActivity.Status.UNDONE, coach.transcript.value.first { it.id == reply.id }.tools.single().status)
  }

  @Test
  fun `a save that failed is not recorded as picked`() = runTest {
    engine.makeReady(supportsImages = true)
    val coach = orchestrator()
    engine.script += Step.Reply("- 1 puttu (not sure)")
    coach.send("", CoachOrchestrator.Photo("photo-1.jpg", plate))

    coach.recordPicked(coach.transcript.value.last().id, ToolOutcome.error("Nothing saved."))

    assertTrue(coach.transcript.value.last().tools.isEmpty())
  }

  @Test
  fun `a message sent with the globe on is answered from what the web search found`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("Wikipedia says creatine is made in the liver and kidneys.")
    webSearch.results = listOf(creatine, bhujia)
    val coach = orchestrator()

    coach.send("Is creatine safe for my kidneys?", searchWeb = true)

    // Only the topic is sent, never the whole message.
    assertEquals(listOf(listOf("creatine", "safe", "kidneys")), webSearch.asked)
    assertEquals(
      "[The app searched Wikipedia and Open Food Facts for \"creatine safe kidneys\". " +
        "Answer the user from these results and use no other numbers. Say which source you used, such as \"Wikipedia says\". " +
        "Use only the results that are about the question. If none answers it, say the search did not find it.\n" +
        "1. Wikipedia, Creatine: Creatine is an organic compound. … made in the liver and kidneys …\n" +
        "2. Open Food Facts, Aloo Bhujia (Haldiram's): per 100 g: 562 kcal, protein 8.7 g, carbs 46.1 g, fat 38.1 g\n" +
        "]\n\n" +
        "Is creatine safe for my kidneys?",
      engine.sessions.single().userMessages.single(),
    )
    val (question, answer) = coach.transcript.value
    assertEquals("Is creatine safe for my kidneys?", question.text)
    assertEquals("Wikipedia says creatine is made in the liver and kidneys.", answer.text)
    // The user sees what was sent, and where the answer came from.
    val links = listOf(WebLink("Wikipedia: Creatine", creatine.url), WebLink("Open Food Facts: Aloo Bhujia (Haldiram's)", bhujia.url))
    assertEquals(
      listOf(ToolActivity(CoachOrchestrator.WEB_SEARCH, "Searched the web for \"creatine safe kidneys\"", ToolActivity.Status.DONE, links = links)),
      answer.tools,
    )
    // And still does after a restart.
    assertEquals(links, journal.messages().last().tools.single().links)
  }

  @Test
  fun `after a search, a lookup of its own that fails is not shown`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("", calls = listOf(call("get_plan")))
    engine.script += Step.Reply("Open Food Facts says 562 kcal per 100 g.")
    webSearch.results = listOf(bhujia)
    val coach = orchestrator()

    coach.send("calories in haldiram aloo bhujia", searchWeb = true)

    val answer = coach.transcript.value.last()
    assertEquals(listOf(CoachOrchestrator.WEB_SEARCH), answer.tools.map { it.name })
    assertEquals("Open Food Facts says 562 kcal per 100 g.", answer.text)
  }

  @Test
  fun `without the globe nothing is searched`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("Creatine is well studied.")
    val coach = orchestrator()

    coach.send("Is creatine safe for my kidneys?")

    assertTrue(webSearch.asked.isEmpty())
    assertEquals(listOf("Is creatine safe for my kidneys?"), engine.sessions.single().userMessages)
  }

  @Test
  fun `with the globe on the app does not act on the words by itself`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("Wikipedia does not say.")
    val coach = orchestrator()

    coach.send("weight 72.5", searchWeb = true)

    assertTrue(logWeight.saved.isEmpty())
    assertEquals(listOf(listOf("weight")), webSearch.asked)
  }

  @Test
  fun `a search that cannot be made is said so, and the model does not answer instead`() = runTest {
    engine.makeReady()
    webSearch.failure = "Could not reach the internet. Check your connection and try again."
    val coach = orchestrator()

    coach.send("Is creatine safe for my kidneys?", searchWeb = true)

    val answer = coach.transcript.value.last()
    assertEquals("I could not search the web just now, so I have not answered from it. Could not reach the internet. Check your connection and try again.", answer.text)
    assertEquals(
      listOf(ToolActivity(CoachOrchestrator.WEB_SEARCH, "Web search", ToolActivity.Status.FAILED)),
      answer.tools,
    )
    assertFalse(answer.streaming)
    assertTrue(engine.sessions.isEmpty())

    // The model hears about it with the next message.
    engine.script += Step.Reply("Sure.")
    coach.send("ok, from memory then")
    assertEquals(ChatTurn(ChatRole.USER, "Is creatine safe for my kidneys?"), engine.configs.single().history.first())
    assertEquals(answer.text, engine.configs.single().history[1].text)
  }

  @Test
  fun `a search that finds nothing lets the model say so`() = runTest {
    engine.makeReady()
    engine.script += Step.Reply("The search found nothing on that.")
    webSearch.unreachable = listOf("Open Food Facts")
    val coach = orchestrator()

    coach.send("glycemic index of ragi", searchWeb = true)

    assertEquals(
      "[The app searched Wikipedia and Open Food Facts for \"glycemic index ragi\" and found nothing. " +
        "Say that first, in one sentence. Then answer briefly from what you know, and say that this part is not from the search.]\n\n" +
        "glycemic index of ragi",
      engine.sessions.single().userMessages.single(),
    )
    val search = coach.transcript.value.last().tools.single()
    assertEquals(ToolActivity.Status.DONE, search.status)
    assertEquals("Nothing found on Wikipedia and Open Food Facts. Open Food Facts could not be reached.", search.note)
    assertTrue(search.links.isEmpty())
  }

  @Test
  fun `a message with nothing to look up is not searched`() = runTest {
    engine.makeReady()
    val coach = orchestrator()

    coach.send("search this on google", searchWeb = true)

    assertTrue(webSearch.asked.isEmpty())
    val answer = coach.transcript.value.last()
    assertEquals(CoachOrchestrator.NOTHING_TO_SEARCH, answer.text)
    assertTrue(answer.tools.isEmpty())
    assertTrue(engine.sessions.isEmpty())
  }

  @Test
  fun `a photo is never searched for`() = runTest {
    engine.makeReady(supportsImages = true)
    engine.script += Step.Reply("3 idli")
    val coach = orchestrator()

    coach.send("what is this", CoachOrchestrator.Photo("photo-1.jpg", plate), searchWeb = true)

    assertTrue(webSearch.asked.isEmpty())
    assertEquals(listOf(CoachOrchestrator.PHOTO_NOTE + "what is this"), engine.sessions.single().userMessages)
  }
}
