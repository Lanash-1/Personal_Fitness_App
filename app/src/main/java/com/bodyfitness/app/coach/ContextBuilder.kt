package com.bodyfitness.app.coach

import com.bodyfitness.app.data.TrainingBrief
import com.bodyfitness.app.data.UserSnapshot
import com.bodyfitness.app.domain.ActivityLevel
import com.bodyfitness.app.domain.Diet
import com.bodyfitness.app.domain.Equipment
import com.bodyfitness.app.domain.Goal
import com.bodyfitness.app.domain.Pace
import com.bodyfitness.app.domain.Sex
import com.bodyfitness.app.domain.TrainingPlace
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs

/**
 * Builds the instructions the model starts every conversation with. Kept short on purpose: on a
 * phone the system prompt is re-read whenever a conversation is rebuilt, and every token of it is
 * context the user's own messages can no longer use.
 */
class ContextBuilder @Inject constructor(private val clock: Clock) {

  fun today(): LocalDate = LocalDate.now(clock)

  fun systemPrompt(toolsEnabled: Boolean, user: UserSnapshot? = null, training: TrainingBrief? = null, notes: List<String> = emptyList()): String = buildString {
    appendLine("You are Coach, a personal fitness assistant inside the BodyFitness app. You run entirely on the user's phone.")
    appendLine("Be warm, direct and brief: two to five short sentences unless the user asks for more. Use metric units.")
    if (toolsEnabled) {
      appendLine(
        "When the user tells you something they did, ate or weighed, call the matching tool to save it. " +
          "Only a tool call saves anything: never say something is logged or saved unless a tool just confirmed it. " +
          "For questions about their own data, use a tool too. Never invent facts or numbers about the user. " +
          "After a tool returns, answer in plain words."
      )
    } else {
      appendLine("You cannot see or change the user's data in this conversation. Give general guidance and say so if asked about their logs.")
    }
    appendLine(
      "You are not a doctor. For pain, injury, illness or medication, give general guidance only and suggest seeing a professional."
    )
    if (user != null) append(aboutUser(user, training))
    if (notes.isNotEmpty()) {
      appendLine("The user asked you to keep this in mind:")
      // The newest matter most, and there is only so much room.
      notes.takeLast(MAX_NOTES).forEach { appendLine("- ${it.take(MAX_NOTE_CHARS)}") }
    }
    // Both forms: the readable one for conversation, the ISO one for tool arguments.
    append("Today is ${today().format(LONG_DATE)} (${today()}).")
  }

  /** The facts the coach should never have to ask for. Numbers come from the app, not the model. */
  private fun aboutUser(user: UserSnapshot, training: TrainingBrief?): String = buildString {
    val profile = user.profile
    appendLine("About the user:")
    append("- ")
    if (profile.name.isNotBlank()) append("${profile.name}, ")
    append("${if (profile.sex == Sex.MALE) "male" else "female"}, ${profile.age(today())} years old, ${number(profile.heightCm)} cm")
    user.weight?.let { append(", ${number(it.kg)} kg (weighed ${it.date.format(SHORT_DATE)})") }
    appendLine(".")

    append("- Goal: ${goalPhrase(profile.goal, profile.pace)}")
    user.targets?.weeklyChangeKg?.takeIf { abs(it) >= 0.05 }?.let { append(", about ${number(abs(it))} kg a week") }
    appendLine(".")

    user.targets?.let {
      appendLine("- Daily targets: ${it.calories} kcal, ${it.proteinG} g protein, ${it.carbsG} g carbs, ${it.fatG} g fat.")
    }

    append("- Training: ${profile.experience.name.lowercase()}, ${profile.trainingDays} days a week, about ${profile.sessionMinutes} minutes, ")
    appendLine("${placePhrase(profile.place, profile.homeEquipment)}. Daily life: ${activityPhrase(profile.activity)}.")
    appendLine(planLine(training))
    appendLine("- Food: ${dietPhrase(profile.diet)}, mostly South Indian.")
    appendLine("Use these facts; do not ask for them again.")
  }

  private fun planLine(training: TrainingBrief?): String = buildString {
    if (training == null) {
      append("- Training plan: none yet. The user can create one on the Train tab.")
      return@buildString
    }
    append("- Training plan: ${training.planName}.")
    training.inProgress?.let { append(" A workout is in progress now: $it.") }
    training.nextWorkout?.let { next ->
      append(" Next workout: $next")
      if (training.nextExercises.isNotEmpty()) append(" (${training.nextExercises.joinToString(", ")})")
      append(".")
    }
    val lastDate = training.lastWorkoutDate
    if (training.lastWorkout != null && lastDate != null) append(" Last workout: ${training.lastWorkout} on ${lastDate.format(SHORT_DATE)}.")
  }

  private fun goalPhrase(goal: Goal, pace: Pace): String {
    val speed =
      when (pace) {
        Pace.GENTLE -> "gentle"
        Pace.STEADY -> "steady"
        Pace.FAST -> "fast"
      }
    return when (goal) {
      Goal.LOSE_FAT -> "lose fat at a $speed pace"
      Goal.BUILD_MUSCLE -> "build muscle at a $speed pace"
      Goal.MAINTAIN -> "stay at the current weight and get fitter"
    }
  }

  private fun placePhrase(place: TrainingPlace, equipment: Set<Equipment>): String {
    val home =
      if (equipment.isEmpty()) "at home with no equipment"
      else "at home with ${equipment.sortedBy { it.ordinal }.joinToString(", ") { it.name.lowercase().replace('_', ' ') }}"
    return when (place) {
      TrainingPlace.GYM -> "at a gym"
      TrainingPlace.HOME -> home
      TrainingPlace.BOTH -> "at a gym and $home"
    }
  }

  private fun activityPhrase(activity: ActivityLevel) =
    when (activity) {
      ActivityLevel.SEDENTARY -> "mostly sitting"
      ActivityLevel.LIGHT -> "lightly active"
      ActivityLevel.MODERATE -> "on their feet much of the day"
      ActivityLevel.ACTIVE -> "physically demanding"
    }

  private fun dietPhrase(diet: Diet) =
    when (diet) {
      Diet.VEGETARIAN -> "vegetarian"
      Diet.EGGETARIAN -> "vegetarian plus eggs"
      Diet.NON_VEGETARIAN -> "eats meat and fish"
      Diet.VEGAN -> "vegan"
    }

  /** 80.0 -> "80", 72.5 -> "72.5". */
  private fun number(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.1f", value)

  private companion object {
    const val MAX_NOTES = 10
    const val MAX_NOTE_CHARS = 160
    val LONG_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)
    val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
  }
}
