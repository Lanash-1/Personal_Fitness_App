package com.bodyfitness.app.coach.tools

import com.bodyfitness.app.coach.CoachTool
import com.bodyfitness.app.coach.ToolOutcome
import com.bodyfitness.app.coach.ToolRisk
import com.bodyfitness.app.coach.UndoResult
import com.bodyfitness.app.data.FoodRepository
import com.bodyfitness.app.data.InvalidEntryException
import com.bodyfitness.app.data.NutritionRepository
import com.bodyfitness.app.data.UserSnapshotSource
import com.bodyfitness.app.data.db.EntrySource
import com.bodyfitness.app.domain.Diet
import com.bodyfitness.app.domain.Food
import com.bodyfitness.app.domain.FoodBasis
import com.bodyfitness.app.domain.FoodChoice
import com.bodyfitness.app.domain.FoodIndex
import com.bodyfitness.app.domain.FoodMatch
import com.bodyfitness.app.domain.FoodMatcher
import com.bodyfitness.app.domain.FoodPhrase
import com.bodyfitness.app.domain.FoodTaste
import com.bodyfitness.app.domain.MealEntry
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.describeAmount
import com.bodyfitness.app.llm.ParamType
import com.bodyfitness.app.llm.Heard
import com.bodyfitness.app.llm.ToolArgs
import com.bodyfitness.app.llm.ToolParam
import com.bodyfitness.app.llm.ToolProfile
import com.bodyfitness.app.llm.ToolSpec
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.roundToInt

/** What the coach knows about the user's eating when it looks a food up. */
internal suspend fun foodTaste(nutrition: NutritionRepository, diet: Diet?) = FoodTaste(nutrition.recentFoodIds(), diet)

private fun oneDecimal(value: Double): Double = (value * 10).roundToInt() / 10.0

/**
 * Saves what the user says they ate. The model only passes the words on; the amounts are read
 * and the foods looked up here, so every number comes from the food list and none from the
 * model's memory.
 */
class LogFoodTool
@Inject
constructor(
  private val foods: FoodRepository,
  private val nutrition: NutritionRepository,
  private val user: UserSnapshotSource,
  private val clock: Clock,
) : CoachTool {
  override val spec =
    ToolSpec(
      name = "log_food",
      // Small models need the example to recognise when to call this. They also tend to
      // copy it into the call, which is why the arguments are checked against the user's
      // own words before anything is saved (see grounded()).
      description = "Save food or drink the user says they had. Call it whenever the user tells you what they ate or drank, for example: I had 2 idli and a coffee.",
      parameters =
        listOf(
          ToolParam("food", ParamType.STRING, "What the user had, copied from their message with the amounts they gave."),
          ToolParam("meal", ParamType.STRING, "breakfast, lunch, snack or dinner. Leave out if the user did not say.", required = false),
          ToolParam("date", ParamType.STRING, "Day it was eaten as YYYY-MM-DD. Leave out for today.", required = false),
        ),
    )

  override val risk = ToolRisk.WRITE_LOW
  override val profile = ToolProfile.LITE
  override val label = "Saving your food"

  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val text =
      args.string("food") ?: args.string("foods") ?: args.string("items")
        ?: return ToolOutcome.error("food is required: what the user had, in their words.")
    val date =
      // A model often leaves the day out even when the user said "yesterday".
      when (val parsed = ToolDates.entryDate(args.string("date") ?: "yesterday".takeIf { args.heard?.userMessage?.let(FoodPhrase::saysYesterday) == true }, LocalDate.now(clock))) {
        is ToolDates.EntryDate.Ok -> parsed.date
        is ToolDates.EntryDate.Rejected -> return ToolOutcome.error(parsed.message)
      }
    val snapshot = user.current()
    val index = foods.index()
    val matcher = FoodMatcher(index, foodTaste(nutrition, snapshot?.profile?.diet))
    val match =
      when (val checked = grounded(matcher.match(text), args.heard, matcher, index)) {
        null -> return ToolOutcome.error("Nothing saved: the user did not say they had that. Save only what the user says they ate or drank. If you are not sure what they had, ask them.")
        else -> checked
      }
    val problems =
      match.unknown.map { "$it: not in the food list" } +
        match.unweighed.map { "$it: its weight is not known, so ask the user how many servings instead of grams" } +
        match.unclear.map { (name, options) -> "$name: could be ${options.joinToString(", ") { it.name }}. Ask the user which one." }
    if (match.items.isEmpty()) {
      return ToolOutcome.error(
        if (problems.isEmpty()) "No food was named. Pass what the user had, in their words."
        else "Nothing saved. ${problems.joinToString("; ")}. The user can also add it on the Food tab."
      )
    }
    // The words come first: "for dinner" in what was said outranks a meal the model filled in.
    val meal = match.meal ?: mealFrom(args.string("meal")) ?: nutrition.mealNow()
    return saveAll(match.items, meal, date, problems)
  }

  /**
   * Saves foods the user chose themselves, such as from the list offered for a photo. Reported
   * and undone like a save the coach made.
   */
  suspend fun save(items: List<FoodChoice>, meal: MealType, date: LocalDate = LocalDate.now(clock)): ToolOutcome = saveAll(items, meal, date, emptyList())

  private suspend fun saveAll(items: List<FoodChoice>, meal: MealType, date: LocalDate, problems: List<String>): ToolOutcome {
    val snapshot = user.current()
    val logged = items.fold(Nutrients.ZERO) { sum, item -> sum + item.nutrients }
    // A model can misread "200" grams as 200 plates. Nobody eats this much at one sitting.
    if (logged.kcal > MAX_KCAL_AT_ONCE) {
      return ToolOutcome.error(
        "Nothing saved: that comes to ${logged.kcal.roundToInt()} kcal at once, which looks like a wrong amount. Check the amounts with the user.",
        account = "I did not save that: it comes to ${logged.kcal.roundToInt()} kcal at once, which looks like a wrong amount. You can add it on the Food tab if it is right.",
      )
    }
    val entries =
      try {
        nutrition.logAll(items, meal, date, EntrySource.COACH)
      } catch (invalid: InvalidEntryException) {
        return ToolOutcome.error("Nothing saved. ${invalid.message}", account = invalid.message?.let { "I did not save that. $it" })
      }
    // Reported from what the diary now holds, so the coach and the Food tab say the same.
    val saved = entries.fold(Nutrients.ZERO) { sum, entry -> sum + entry.nutrients }

    val payload = linkedMapOf<String, Any?>("saved" to true, "meal" to meal.name.lowercase(), "date" to date.toString())
    payload["items"] = entries.map { "${it.name}, ${describeAmount(it.quantity, it.portion)}: ${it.nutrients.kcal.roundToInt()} kcal" }
    payload["calories_saved"] = saved.kcal.roundToInt()
    payload["protein_saved_g"] = oneDecimal(saved.proteinG)
    if (problems.isNotEmpty()) payload["not_saved"] = problems
    val eaten = nutrition.eatenOn(date)
    payload["calories_that_day"] = eaten.kcal.roundToInt()
    snapshot?.targets?.let {
      payload["calorie_target"] = it.calories
      payload["calories_left_that_day"] = it.calories - eaten.kcal.roundToInt()
    }
    return ToolOutcome(
      payload,
      account = account(entries, saved, meal, date, eaten, snapshot?.targets?.calories, problems),
      receipt = entries.joinToString(",") { it.id.toString() },
    )
  }

  override suspend fun undo(receipt: String): UndoResult {
    val removed = receipt.split(',').mapNotNull { it.toLongOrNull() }.count { nutrition.delete(it) }
    return when (removed) {
      0 -> UndoResult(false, "It was already gone from your food diary.")
      1 -> UndoResult(true, "Removed it from your food diary.")
      else -> UndoResult(true, "Removed those $removed entries from your food diary.")
    }
  }

  /** What was saved, as it could be said to the user. */
  private fun account(entries: List<MealEntry>, saved: Nutrients, meal: MealType, date: LocalDate, eaten: Nutrients, target: Int?, problems: List<String>): String {
    val today = LocalDate.now(clock)
    val day =
      when (date) {
        today -> "today's"
        today.minusDays(1) -> "yesterday's"
        else -> "the $date"
      }
    val lines = entries.joinToString(", ") { "${describeAmount(it.quantity, it.portion)} of ${it.name} (${it.nutrients.kcal.roundToInt()} kcal)" }
    val total = "${saved.kcal.roundToInt()} kcal and ${oneDecimal(saved.proteinG)} g protein"
    val soFar = if (date == today) "today so far" else "that day"
    val dayTotal =
      if (target == null) "Eaten $soFar: ${eaten.kcal.roundToInt()} kcal."
      else {
        val left = target - eaten.kcal.roundToInt()
        "Eaten $soFar: ${eaten.kcal.roundToInt()} of $target kcal, ${if (left >= 0) "$left kcal left" else "${-left} kcal over"}."
      }
    val missing = if (problems.isEmpty()) "" else " Not saved: ${problems.joinToString("; ")}."
    return "Saved to $day ${meal.name.lowercase()}: $lines. That is $total. $dayTotal$missing"
  }

  /** Only a plain report in which every food and amount is understood is saved without the model. */
  override suspend fun direct(said: String): Map<String, Any?>? {
    if (!FoodPhrase.statesEating(said)) return null
    val match = FoodMatcher(foods.index(), foodTaste(nutrition, user.current()?.profile?.diet)).match(said)
    if (match.items.isEmpty() || match.unknown.isNotEmpty() || match.unclear.isNotEmpty() || match.unweighed.isNotEmpty()) return null
    return buildMap {
      put("food", said)
      if (FoodPhrase.saysYesterday(said)) put("date", "yesterday")
    }
  }

  /**
   * Holds what the model asked to save against what the user said. The model chooses to call
   * this tool and may tidy up loose wording; it does not get to decide what was eaten.
   *
   * @return what to save, or null if the model named food that nobody mentioned and the
   *   user's own message names none either.
   */
  private fun grounded(asked: FoodMatch, heard: Heard?, matcher: FoodMatcher, index: FoodIndex): FoodMatch? {
    if (heard == null) return asked
    val said = matcher.match(heard.userMessage)
    val saidByFood = said.items.associateBy { it.food.id }
    // Food that came from nowhere, often the example in a tool description: the user's own
    // message is then the only record worth trusting.
    val unheard = asked.items.filter { it.food.id !in saidByFood && !index.names(heard.recent, it.food) }
    if (unheard.isNotEmpty()) return said.takeIf { it.items.isNotEmpty() }?.copy(meal = said.meal ?: asked.meal)

    val askedFoods = asked.items.map { it.food.id }.toSet()
    val items =
      // An amount the user stated outranks the model's; an amount only assumed does not.
      asked.items.map { item -> saidByFood[item.food.id]?.takeIf { !it.assumed || item.assumed } ?: item } +
        // What the user named and the model left out.
        said.items.filter { it.food.id !in askedFoods }
    val saved = items.map { it.food.id }.toSet()
    return asked.copy(
      items = items,
      unclear = said.unclear.filter { (_, options) -> options.none { it.id in saved } } + asked.unclear,
      unweighed = (asked.unweighed + said.unweighed).distinct(),
      meal = said.meal ?: asked.meal,
    )
  }

  private fun mealFrom(text: String?): MealType? {
    val said = text?.lowercase() ?: return null
    return when {
      "breakfast" in said || "morning" in said -> MealType.BREAKFAST
      "lunch" in said -> MealType.LUNCH
      "snack" in said || "evening" in said -> MealType.SNACK
      "dinner" in said || "supper" in said || "night" in said -> MealType.DINNER
      else -> null
    }
  }

  private companion object {
    const val MAX_KCAL_AT_ONCE = 4000
  }
}

/** Looks a food up, so the coach quotes the app's numbers instead of remembering its own. */
class FoodInfoTool
@Inject
constructor(private val foods: FoodRepository, private val nutrition: NutritionRepository, private val user: UserSnapshotSource) : CoachTool {
  override val spec =
    ToolSpec(
      name = "get_food_info",
      description = "Look up the calories and protein of a food or dish.",
      parameters = listOf(ToolParam("food", ParamType.STRING, "Name of the food, for example masala dosa")),
    )

  override val risk = ToolRisk.READ
  override val profile = ToolProfile.FULL
  override val label = "Looking up that food"

  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val name = args.string("food") ?: return ToolOutcome.error("food is required: the name of the food.")
    val found = foods.index().lookup(name, foodTaste(nutrition, user.current()?.profile?.diet))
    val food = found.best ?: return ToolOutcome.error("There is no food called $name in the food list.")
    val portion = food.defaultPortion
    val one = food.nutrients(1.0, portion)
    val payload = linkedMapOf<String, Any?>("food" to food.name, "amount" to describeAmount(1.0, portion))
    payload["calories"] = one.kcal.roundToInt()
    payload["protein_g"] = oneDecimal(one.proteinG)
    payload["carbs_g"] = oneDecimal(one.carbsG)
    payload["fat_g"] = oneDecimal(one.fatG)
    if (food.weighable) payload["calories_per_100g"] = food.per100g.kcal.roundToInt()
    if (food.basis == FoodBasis.ESTIMATE) payload["note"] = "Estimate: restaurant and packaged food varies."
    val others = found.options.filter { it.id != food.id }.map { it.name }
    if (others.isNotEmpty()) payload["similar"] = others
    return ToolOutcome(payload)
  }
}
