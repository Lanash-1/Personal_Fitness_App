package com.bodyfitness.app.coach.tools

import com.bodyfitness.app.data.Fixtures
import com.bodyfitness.app.data.Fixtures.CLOCK
import com.bodyfitness.app.data.Fixtures.PROFILE
import com.bodyfitness.app.data.Fixtures.TODAY
import com.bodyfitness.app.data.PlanKeeper
import com.bodyfitness.app.data.db.MetricType
import com.bodyfitness.app.domain.Goal
import com.bodyfitness.app.domain.NutritionCalculator
import com.bodyfitness.app.domain.Pace
import com.bodyfitness.app.domain.Plan
import com.bodyfitness.app.domain.PlanDay
import com.bodyfitness.app.domain.PlanGenerator
import com.bodyfitness.app.domain.PlanSpec
import com.bodyfitness.app.domain.Profile
import com.bodyfitness.app.domain.formatCount
import com.bodyfitness.app.llm.ToolArgs
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plans kept in memory; built by the real generator. */
internal class FakePlanKeeper : PlanKeeper {
  val made = mutableListOf<Plan>()
  var activeId: Long? = null

  override suspend fun plan(): Plan? = made.firstOrNull { it.id == activeId }

  override suspend fun draftPlan(profile: Profile): PlanSpec = PlanGenerator.generate(profile, emptyList())

  override suspend fun createPlan(profile: Profile): Plan {
    val spec = draftPlan(profile)
    val plan = Plan(made.size + 1L, spec.name, spec.note, spec.days.mapIndexed { index, day -> PlanDay(index + 1L, day.name, emptyList()) })
    made += plan
    activeId = plan.id
    return plan
  }

  override suspend fun reactivate(planId: Long): Boolean {
    if (made.none { it.id == planId }) return false
    activeId = planId
    return true
  }

  override suspend fun retire(planId: Long) {
    if (activeId == planId) activeId = null
  }
}

class ChangeToolsTest {

  private val world = Fixtures.World()
  private val plans = FakePlanKeeper()
  private val createPlan = CreatePlanTool(plans, world.profiles)
  private val setGoal = SetGoalTool(world.profiles, world.body, CLOCK)

  private fun args(vararg pairs: Pair<String, Any?>) = ToolArgs(mapOf(*pairs))

  // ---------------------------------------------------------------- set_goal

  @Test
  fun `set_goal shows what would change without changing it`() = runTest {
    world.profiles.save(PROFILE)
    world.body.log(MetricType.WEIGHT_KG, 80.0, TODAY)
    val now = NutritionCalculator.targets(PROFILE, 80.0, TODAY)
    val then = NutritionCalculator.targets(PROFILE.copy(goal = Goal.BUILD_MUSCLE), 80.0, TODAY)

    val shown = setGoal.preview(args("goal" to "build_muscle"))

    assertTrue(shown.payload.toString(), shown.ok)
    assertEquals(
      "Change your goal from losing fat at a steady pace to building muscle at a steady pace. " +
        "Your daily targets would go from ${formatCount(now.calories.toLong())} kcal and ${now.proteinG} g protein " +
        "to ${formatCount(then.calories.toLong())} kcal and ${then.proteinG} g protein, which should gain about 0.2 kg a week. " +
        "Your training plan stays as it is.",
      shown.account,
    )
    assertNull(shown.receipt)
    assertEquals(Goal.LOSE_FAT, world.profiles.current()!!.goal)
  }

  @Test
  fun `set_goal changes the goal once agreed, and can be taken back`() = runTest {
    world.profiles.save(PROFILE)
    world.body.log(MetricType.WEIGHT_KG, 80.0, TODAY)
    val then = NutritionCalculator.targets(PROFILE.copy(goal = Goal.BUILD_MUSCLE, pace = Pace.GENTLE), 80.0, TODAY)

    val done = setGoal.execute(args("goal" to "Build muscle", "pace" to "slow"))

    assertTrue(done.payload.toString(), done.ok)
    assertEquals(Goal.BUILD_MUSCLE to Pace.GENTLE, world.profiles.current()!!.let { it.goal to it.pace })
    assertEquals(
      "Done: you are now working on building muscle at a gentle pace. " +
        "Daily targets: ${formatCount(then.calories.toLong())} kcal, ${then.proteinG} g protein, ${then.carbsG} g carbs, ${then.fatG} g fat.",
      done.account,
    )

    val undone = setGoal.undo(done.receipt!!)
    assertTrue(undone.undone)
    assertEquals("Your goal is back to losing fat at a steady pace.", undone.message)
    assertEquals(PROFILE, world.profiles.current())
  }

  @Test
  fun `set_goal leaves alone a goal the user has changed since`() = runTest {
    world.profiles.save(PROFILE)
    val done = setGoal.execute(args("pace" to "fast"))
    assertEquals(Pace.FAST, world.profiles.current()!!.pace)
    world.profiles.save(world.profiles.current()!!.copy(goal = Goal.MAINTAIN))

    val undone = setGoal.undo(done.receipt!!)

    assertFalse(undone.undone)
    assertEquals("Your goal has been changed since, so it was left as it is.", undone.message)
    assertEquals(Goal.MAINTAIN, world.profiles.current()!!.goal)
    assertFalse(setGoal.undo("nonsense").undone)
  }

  @Test
  fun `set_goal says when a pace is limited for safety and when there is no weight to go by`() = runTest {
    world.profiles.save(PROFILE)
    val unweighed = setGoal.preview(args("pace" to "fast"))
    assertEquals(
      "Change your goal from losing fat at a steady pace to losing fat at a fast pace. Log a weigh-in to get daily targets for it. Your training plan stays as it is.",
      unweighed.account,
    )

    // Heavy enough that the full pace would mean a deficit of more than a quarter of what is burned.
    world.body.log(MetricType.WEIGHT_KG, 150.0, TODAY)
    val limited = setGoal.preview(args("pace" to "fast"))
    assertTrue(limited.account, limited.account!!.contains(" That is slower than the pace asks for: the deficit is capped at a quarter of what you burn."))
  }

  @Test
  fun `set_goal refuses what is not a change`() = runTest {
    assertFalse("no profile yet", setGoal.preview(args("goal" to "maintain")).ok)
    world.profiles.save(PROFILE)

    assertEquals("Say which goal or pace to change to.", setGoal.preview(args()).payload["error"])
    assertEquals("goal must be one of lose_fat, maintain, build_muscle.", setGoal.preview(args("goal" to "run a marathon")).payload["error"])
    assertEquals("pace must be one of gentle, steady, fast.", setGoal.execute(args("pace" to "ludicrous")).payload["error"])
    assertEquals("That is already the user's goal and pace, so there is nothing to change.", setGoal.execute(args("goal" to "lose_fat")).payload["error"])
    // Holding a weight has no pace.
    world.profiles.save(PROFILE.copy(goal = Goal.MAINTAIN))
    assertFalse(setGoal.execute(args("pace" to "fast")).ok)
    assertEquals(PROFILE.copy(goal = Goal.MAINTAIN), world.profiles.current())
  }

  // ---------------------------------------------------------------- create_plan

  @Test
  fun `create_plan shows the plan it would make without making it`() = runTest {
    world.profiles.save(PROFILE)
    plans.createPlan(PROFILE)

    val shown = createPlan.preview(args("days" to 3, "minutes" to 40))

    assertTrue(shown.payload.toString(), shown.ok)
    assertEquals(
      "A new training plan: Full body, 3x a week. Workouts of about 45 minutes: Full body A and Full body B. " +
        "It replaces your current plan (Upper / lower, 4x a week). The workouts you have logged are kept. " +
        "Your profile changes from 4 to 3 training days a week, which also moves your calorie target a little.",
      shown.account,
    )
    assertEquals(1, plans.made.size)
    assertEquals(PROFILE, world.profiles.current())
  }

  @Test
  fun `create_plan replaces the plan once agreed, and undo brings the earlier one back`() = runTest {
    world.profiles.save(PROFILE)
    val earlier = plans.createPlan(PROFILE)

    val done = createPlan.execute(args("days" to 3))

    assertTrue(done.payload.toString(), done.ok)
    assertEquals("Your new plan is in place: Full body, 3x a week. It starts with Full body A. You will find it on the Train tab.", done.account)
    assertEquals("Full body, 3x a week", plans.plan()!!.name)
    assertEquals(3, world.profiles.current()!!.trainingDays)

    val undone = createPlan.undo(done.receipt!!)
    assertTrue(undone.undone)
    assertEquals("Your earlier plan is back: Upper / lower, 4x a week.", undone.message)
    assertEquals(earlier.id, plans.plan()!!.id)
    assertEquals(PROFILE, world.profiles.current())
  }

  @Test
  fun `undoing a first plan leaves none, and a plan changed since is left alone`() = runTest {
    world.profiles.save(PROFILE)

    val first = createPlan.execute(args())
    assertEquals("Upper / lower, 4x a week", plans.plan()!!.name)
    val undone = createPlan.undo(first.receipt!!)
    assertTrue(undone.undone)
    assertEquals("The new plan was removed. You have no plan now; you can make one on the Train tab.", undone.message)
    assertNull(plans.plan())

    val second = createPlan.execute(args("days" to 5))
    plans.createPlan(world.profiles.current()!!) // the user made another one themselves
    val late = createPlan.undo(second.receipt!!)
    assertFalse(late.undone)
    assertEquals("Your plan has changed since, so it was left as it is.", late.message)
    assertEquals(5, world.profiles.current()!!.trainingDays)
    assertFalse(createPlan.undo("1|2|x").undone)
  }

  @Test
  fun `undoing a plan keeps profile changes the user made afterwards`() = runTest {
    world.profiles.save(PROFILE)
    plans.createPlan(PROFILE)
    val done = createPlan.execute(args("days" to 3))
    world.profiles.save(world.profiles.current()!!.copy(trainingDays = 2))

    assertTrue(createPlan.undo(done.receipt!!).undone)

    assertEquals(2, world.profiles.current()!!.trainingDays)
  }

  @Test
  fun `create_plan refuses a week it cannot plan`() = runTest {
    assertFalse("no profile yet", createPlan.preview(args()).ok)
    world.profiles.save(PROFILE)

    assertEquals("days must be between 1 and 6. Ask the user how many days a week they want to train.", createPlan.preview(args("days" to 9)).payload["error"])
    assertEquals("days must be between 1 and 6. Ask the user how many days a week they want to train.", createPlan.execute(args("days" to 0)).payload["error"])
    assertEquals("minutes must be between 15 and 120. Ask the user how long a workout should be.", createPlan.execute(args("minutes" to 300)).payload["error"])
    assertNull(plans.plan())
    assertEquals(PROFILE, world.profiles.current())
  }

  // ---------------------------------------------------------------- asked for in plain words

  @Test
  fun `a plain request for a plan is understood without a model`() = runTest {
    val asked =
      mapOf(
        "Make me a new plan" to emptyMap(),
        "new plan please" to emptyMap(),
        "I need a new workout plan." to emptyMap(),
        "Can you create a training plan for me?" to null, // "for me" is left dangling: not plain enough
        "Can you make me a new plan?" to emptyMap(),
        "make me a 4-day plan" to mapOf("days" to 4),
        "create a new plan with 3 days a week and 30 minute workouts" to mapOf("days" to 3, "minutes" to 30),
        "give me a new routine, 45 minutes each" to mapOf("minutes" to 45),
        "I want to train 5 days a week from now on" to mapOf("days" to 5),
        "I can only train 2 times a week now" to mapOf("days" to 2),
        "change my plan to 3 days a week" to mapOf("days" to 3),
        "switch to 4 days a week" to mapOf("days" to 4),
      )
    for ((message, expected) in asked) assertEquals(message, expected, createPlan.direct(message))

    for (other in
      listOf(
        "what's my plan?",
        "plan",
        "my plan",
        "is 5 days a week too much?",
        "I want to train legs 2 days a week",
        "make me a meal plan",
        "I trained 5 days a week last year",
        "I want to train",
        "should I get a new plan?",
        "I did 3 sets of 10 squats",
        "I had 2 idli",
      )) {
      assertNull(other, createPlan.direct(other))
    }
  }

  @Test
  fun `a change of goal is understood only when asked for in so many words`() = runTest {
    val asked =
      mapOf(
        "Change my goal to building muscle" to mapOf("goal" to "build_muscle"),
        "please set my goal to lose weight at a gentle pace" to mapOf("goal" to "lose_fat", "pace" to "gentle"),
        "my new goal is to build muscle" to mapOf("goal" to "build_muscle"),
        "My goal is now maintenance." to mapOf("goal" to "maintain"),
        "switch to bulking" to mapOf("goal" to "build_muscle"),
        "I want to switch to a cut now" to mapOf("goal" to "lose_fat"),
        "Can you change my goal to maintain my weight?" to mapOf("goal" to "maintain"),
        "set my pace to fast" to mapOf("pace" to "fast"),
        "make my pace gentle" to mapOf("pace" to "gentle"),
      )
    for ((message, expected) in asked) assertEquals(message, expected, setGoal.direct(message))

    for (other in
      listOf(
        "I want to lose weight", // said in passing far more often than meant as an order
        "I want to build muscle in my arms",
        "what is my goal?",
        "my goal is to lose fat", // a statement of what is, not a change
        "should I switch to bulking?",
        "my goal weight is 72",
        "change my goal",
        "switch to dumbbells",
        "go faster",
      )) {
      assertNull(other, setGoal.direct(other))
    }
  }

  @Test
  fun `a refusal can be said to the user as it is`() = runTest {
    world.profiles.save(PROFILE)
    assertEquals("You are already working on losing fat at a steady pace, so there is nothing to change.", setGoal.preview(args("goal" to "lose_fat")).account)
    assertEquals("A plan can have 1 to 6 workouts a week, with at least one day of rest. How many would you like?", createPlan.preview(args("days" to 7)).account)
    assertEquals("A workout can be planned for 15 to 120 minutes. How long would you like yours?", createPlan.preview(args("minutes" to 5)).account)
  }
}
