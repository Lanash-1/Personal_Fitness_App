package com.bodyfitness.app.coach

import com.bodyfitness.app.coach.tools.CreatePlanTool
import com.bodyfitness.app.coach.tools.FakePlanKeeper
import com.bodyfitness.app.coach.tools.LogWeightTool
import com.bodyfitness.app.coach.tools.RememberTool
import com.bodyfitness.app.coach.tools.SummaryTool
import com.bodyfitness.app.data.Fixtures
import com.bodyfitness.app.data.Fixtures.CLOCK
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.llm.EngineState
import com.bodyfitness.app.llm.FakeLlmEngine
import com.bodyfitness.app.llm.Step
import com.bodyfitness.app.llm.ToolCallRequest
import com.bodyfitness.app.llm.ToolProfile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolEvalTest {

  private val world = Fixtures.World()
  private val engine = FakeLlmEngine()
  private val tools: Set<CoachTool> =
    setOf(
      LogWeightTool(world.body, CLOCK),
      SummaryTool(world.user, { Nutrients.ZERO }, world.progress, CLOCK),
      RememberTool(world.coach),
      CreatePlanTool(FakePlanKeeper(), world.profiles),
    )
  private val eval = ToolEval(engine, CoachToolRegistry(tools), ContextBuilder(CLOCK), world.user, { null }, world.coach)

  private fun ready(profile: ToolProfile): EngineState.Ready {
    engine.makeReady(toolProfile = profile)
    return engine.state.value as EngineState.Ready
  }

  @Test
  fun `details are compared the way a person would`() {
    assertTrue(ToolEval.matches("60", 60.0))
    assertTrue(ToolEval.matches("60", "60"))
    assertTrue(ToolEval.matches("12.5", 12.5))
    assertTrue("pounds, or the kilograms they come to", ToolEval.matches("172|78", 78.02))
    assertTrue(ToolEval.matches("172|78", "172"))
    assertTrue(ToolEval.matches("idli+vada", "3 idli and a Vada"))
    assertTrue(ToolEval.matches("squat", "Barbell Squats"))
    assertTrue(ToolEval.matches("build_muscle", "BUILD_MUSCLE"))

    assertFalse("a number is not matched as text", ToolEval.matches("3", 30.0))
    assertFalse(ToolEval.matches("60", 62.5))
    assertFalse(ToolEval.matches("idli+vada", "3 idli"))
    assertFalse(ToolEval.matches("5", null))
  }

  @Test
  fun `what the app understands by itself is scored without asking the model`() = runTest {
    val cases =
      listOf(
        EvalCase("weight 79", "log_weight", mapOf("weight_kg" to "79")),
        EvalCase("how am I doing?", "get_summary"),
        EvalCase("remember that my left knee hurts on lunges", "remember", mapOf("note" to "knee")),
        // Only proposed in the chat, but the right card comes up without the model.
        EvalCase("make me a new plan with 30 minute workouts", "create_plan", mapOf("minutes" to "30")),
      )
    val progress = mutableListOf<Pair<Int, Int>>()

    val report = eval.run(ready(ToolProfile.LITE), cases) { done, total, _ -> progress += done to total }

    assertEquals(List(4) { EvalRoute.APP }, report.results.map { it.route })
    assertTrue(report.results.all { it.right })
    assertEquals(listOf(1 to 4, 2 to 4, 3 to 4, 4 to 4), progress)
    assertTrue("no model was asked", engine.sessions.isEmpty())
    assertTrue("nothing was saved", world.body.latestWeight() == null && world.coach.notes().isEmpty())
  }

  @Test
  fun `a request the app turns down itself is scored as the app choosing no tool`() = runTest {
    val declining =
      object : CoachTool {
        override val spec = com.bodyfitness.app.llm.ToolSpec("set_reminder", "Set a reminder.")
        override val risk = ToolRisk.WRITE_LOW
        override val profile = ToolProfile.FULL
        override val label = "Setting a reminder"

        override suspend fun execute(args: com.bodyfitness.app.llm.ToolArgs) = ToolOutcome(emptyMap())

        override fun declines(said: String) = if ("water" in said) "I can only remind you to train." else null
      }
    val eval = ToolEval(engine, CoachToolRegistry(tools + declining), ContextBuilder(CLOCK), world.user, { null }, world.coach)

    val report = eval.run(ready(ToolProfile.FULL), listOf(EvalCase("remind me to drink more water", null)))

    val result = report.results.single()
    assertEquals(EvalRoute.APP, result.route)
    assertTrue(result.right)
    assertEquals("I can only remind you to train.", result.reply)
    assertTrue(engine.sessions.isEmpty())
  }

  @Test
  fun `the model's first move is scored, and nothing it asks for is run`() = runTest {
    val cases =
      listOf(
        EvalCase("this morning the scale said 77.9 kg", "log_weight", mapOf("weight_kg" to "77.9")),
        EvalCase("the scale showed 80 point 2", "log_weight", mapOf("weight_kg" to "80.2")),
        EvalCase("why is protein important?", null),
        EvalCase("I want to weigh 70 kg by summer", null),
        EvalCase("my scale broke", "log_weight"),
      )
    engine.script += Step.Reply(calls = listOf(ToolCallRequest("log_weight", mapOf("weight_kg" to 77.9))))
    engine.script += Step.Reply(calls = listOf(ToolCallRequest("log_weight", mapOf("weight_kg" to 82.0))))
    engine.script += Step.Reply("Protein repairs and builds muscle.")
    engine.script += Step.Reply("Logging that.", calls = listOf(ToolCallRequest("log_weight", mapOf("weight_kg" to 70))))
    engine.script += Step.Reply("Sorry to hear that.")

    val report = eval.run(ready(ToolProfile.LITE), cases)

    assertEquals(listOf(true, false, true, false, false), report.results.map { it.right })
    assertEquals(listOf("weight_kg"), report.results[1].wrongArgs)
    assertTrue("a save where there should be none is counted apart", report.results[3].strayWrite)
    assertFalse(report.results[4].strayWrite)
    assertEquals(3, report.toolRight)
    assertEquals(1, report.detailsRight)
    assertEquals(1, report.strayWrites)
    assertTrue(world.body.latestWeight() == null)
    // Every message gets a conversation of its own, set up like the chat's.
    assertEquals(5, engine.configs.size)
    assertEquals(listOf("get_summary", "log_weight"), engine.configs.first().tools.map { it.name })
    assertTrue(engine.sessions.all { it.closed })

    assertEquals(
      """
      Coach check: Test model, lite tools
      Right tool: 3 of 5 (60%)
      Right details: 1 of 2 (50%)
      Would have saved something it should not: 1
      Understood by the app itself: 0. Left to the model: 5, right tool 3 of 5 (60%)
      """
        .trimIndent(),
      report.text().lines().take(5).joinToString("\n"),
    )
    val misses = report.text().substringAfter("Misses:\n").lines()
    assertEquals("- \"the scale showed 80 point 2\": weight_kg should be 80.2, the model gave log_weight{weight_kg=82.0}", misses[0])
    assertEquals("- \"I want to weigh 70 kg by summer\": wanted no tool, the model chose log_weight{weight_kg=70}", misses[1])
    assertEquals("- \"my scale broke\": wanted log_weight, the model chose no tool (\"Sorry to hear that.\")", misses[2])
  }

  @Test
  fun `a tool the model is not offered is left out of the count`() = runTest {
    val cases = listOf(EvalCase("could we rework my training so it fits 5 days?", "create_plan", mapOf("days" to "5")), EvalCase("thanks, that helps", null))
    engine.script += Step.Reply("You're welcome.")

    val lite = eval.run(ready(ToolProfile.LITE), cases)

    assertEquals(listOf("could we rework my training so it fits 5 days?"), lite.skipped.map { it.say })
    assertEquals(1, lite.results.size)
    assertTrue(lite.text().contains("Not counted, their tool is not offered to this model: 1"))

    // With the full set the same message is put to the model.
    engine.script += Step.Reply(calls = listOf(ToolCallRequest("create_plan", mapOf("days" to 5))))
    engine.script += Step.Reply("You're welcome.")
    val full = eval.run(ready(ToolProfile.FULL), cases)
    assertTrue(full.skipped.isEmpty())
    assertTrue(full.results.all { it.right })
  }

  @Test
  fun `the built-in set names only tools that exist and stays the promised size`() {
    val known = setOf("log_food", "log_sets", "log_weight", "get_summary", "remember", "log_measurement", "get_plan", "get_workout_history", "get_food_info", "search_exercise", "create_plan", "set_goal", "set_reminder")
    assertTrue(ToolEval.CASES.size >= 40)
    assertEquals(emptyList<String>(), ToolEval.CASES.mapNotNull { it.tool }.filter { it !in known })
    assertEquals("no message twice", ToolEval.CASES.size, ToolEval.CASES.map { it.say }.toSet().size)
  }
}
