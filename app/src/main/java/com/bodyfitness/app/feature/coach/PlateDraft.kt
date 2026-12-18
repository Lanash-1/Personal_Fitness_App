package com.bodyfitness.app.feature.coach

import com.bodyfitness.app.coach.CoachMessage
import com.bodyfitness.app.coach.CoachOrchestrator
import com.bodyfitness.app.coach.ToolActivity
import com.bodyfitness.app.domain.Food
import com.bodyfitness.app.domain.FoodChoice
import com.bodyfitness.app.domain.MealType
import com.bodyfitness.app.domain.Nutrients
import com.bodyfitness.app.domain.Portion
import com.bodyfitness.app.domain.SeenFood
import com.bodyfitness.app.llm.ChatRole

/**
 * The foods the user is picking for a photo the coach described, shown under its reply. Each
 * line the coach wrote is a row of dishes it may be; nothing is saved until the user says so.
 */
data class PlateDraft(
  /** The coach's reply this belongs under. */
  val replyId: Long,
  val rows: List<PlateRow>,
  val meal: MealType,
  val saving: Boolean = false,
  val error: String? = null,
) {
  val picked: List<FoodChoice>
    get() = rows.mapNotNull { it.choice }

  val total: Nutrients
    get() = picked.fold(Nutrients.ZERO) { sum, item -> sum + item.nutrients }

  /** Picks option [option] of row [row], or drops it if it was the one picked. */
  fun toggle(row: Int, option: Int): PlateDraft = change(row) { it.copy(chosen = if (it.chosen == option) null else option) }

  /** Sets the amount of the food picked in row [row]. */
  fun amount(row: Int, quantity: Double, portion: Portion): PlateDraft =
    change(row) { current ->
      val at = current.chosen ?: return@change current
      current.copy(options = current.options.mapIndexed { index, choice -> if (index == at) choice.copy(quantity = quantity, portion = portion, assumed = false) else choice })
    }

  /**
   * Puts [food] in row [row], picked, ahead of what the coach's words led to; or in a row of its
   * own for something the coach missed, when [row] is null.
   */
  fun add(food: Food, row: Int?): PlateDraft {
    val choice = FoodChoice(food, 1.0, food.defaultPortion, assumed = true)
    if (row == null) return copy(rows = rows + PlateRow(null, listOf(choice), 0), error = null)
    return change(row) { current -> current.copy(options = listOf(choice) + current.options.filter { it.food.id != food.id }, chosen = 0) }
  }

  private fun change(row: Int, how: (PlateRow) -> PlateRow): PlateDraft =
    if (row !in rows.indices) this else copy(rows = rows.mapIndexed { index, it -> if (index == row) how(it) else it }, error = null)

  companion object {
    /** A draft from what the coach said it saw; a food it named outright starts picked. */
    fun from(replyId: Long, seen: List<SeenFood>, meal: MealType) =
      PlateDraft(replyId, seen.map { PlateRow(it.seen, it.options, if (it.sure) 0 else null) }, meal)

    /**
     * The coach's reply to the newest photo, if its foods are still to be picked: it is
     * complete, and nothing has been saved for it, by picking or by the coach afterwards.
     */
    fun openReply(messages: List<CoachMessage>): CoachMessage? {
      val asked = messages.indexOfLast { it.role == ChatRole.USER && it.photo != null }
      val reply = messages.getOrNull(asked + 1)?.takeIf { asked >= 0 && it.role == ChatRole.ASSISTANT } ?: return null
      if (reply.streaming || reply.error != null || reply.text.isBlank()) return null
      if (reply.tools.any { it.name == CoachOrchestrator.PHOTO_PICK && it.status == ToolActivity.Status.DONE }) return null
      val savedLater = messages.drop(asked + 2).any { message -> message.tools.any { it.name == LOG_FOOD && it.status == ToolActivity.Status.DONE } }
      return reply.takeUnless { savedLater }
    }

    private const val LOG_FOOD = "log_food"
  }
}

/**
 * One thing on the plate.
 *
 * @param seen the coach's words for it, or null for a food the user added.
 * @param chosen which of [options] the user picked, if any.
 */
data class PlateRow(val seen: String?, val options: List<FoodChoice>, val chosen: Int?) {
  val choice: FoodChoice?
    get() = chosen?.let { options.getOrNull(it) }
}
