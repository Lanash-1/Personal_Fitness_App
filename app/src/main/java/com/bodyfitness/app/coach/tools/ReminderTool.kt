package com.bodyfitness.app.coach.tools

import com.bodyfitness.app.coach.CoachTool
import com.bodyfitness.app.coach.ToolOutcome
import com.bodyfitness.app.coach.ToolRisk
import com.bodyfitness.app.coach.UndoResult
import com.bodyfitness.app.data.ReminderRepository
import com.bodyfitness.app.domain.ClockTime
import com.bodyfitness.app.domain.Reminder
import com.bodyfitness.app.domain.ReminderKind
import com.bodyfitness.app.domain.ReminderSchedule
import com.bodyfitness.app.domain.SaidTime
import com.bodyfitness.app.llm.Heard
import com.bodyfitness.app.llm.ParamType
import com.bodyfitness.app.llm.ToolArgs
import com.bodyfitness.app.llm.ToolParam
import com.bodyfitness.app.llm.ToolProfile
import com.bodyfitness.app.llm.ToolSpec
import com.bodyfitness.app.notifications.NotificationGate
import java.time.LocalTime
import javax.inject.Inject

/**
 * Turns the workout reminder or the daily check-in on or off, or moves it to another time.
 * Which days it comes on is left to the Reminders screen.
 */
class SetReminderTool @Inject constructor(private val reminders: ReminderRepository, private val notifications: NotificationGate) : CoachTool {

  override val spec =
    ToolSpec(
      name = "set_reminder",
      description =
        "Turn one of the app's two reminders on at a time of day, or off: the reminder to train, or the daily check-in. " +
          "The app has no reminders for anything else, such as water or medicine.",
      parameters =
        listOf(
          ToolParam("kind", ParamType.STRING, "Which reminder", allowed = listOf("workout", "check_in")),
          ToolParam("time", ParamType.STRING, "The time of day the user said, on a 24-hour clock such as 18:30. Or off, to turn the reminder off"),
        ),
    )

  override val risk = ToolRisk.WRITE_LOW
  override val profile = ToolProfile.FULL

  // "Remind me to train at 6 pm" needs no model to be understood.
  override val directForAnyModel = true
  override val label = "Setting a reminder"

  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val kind =
      KINDS[args.string("kind").orEmpty().lowercase().replace('-', '_').replace(' ', '_')]
        ?: return ToolOutcome.error(
          "kind must be workout or check_in.",
          account = "I can set two reminders: one to train, and a daily check-in. Which one do you mean?",
          turnedDown = true,
        )
    val asked = args.string("time").orEmpty().lowercase()
    val heard = args.heard?.userMessage
    val before = reminders.get(kind)

    val after =
      if (asked in OFF) {
        if (heard != null && !TURN_OFF.containsMatchIn(heard.lowercase())) {
          return ToolOutcome.error("Not changed: the user did not ask to turn a reminder off.", turnedDown = true)
        }
        before.copy(enabled = false)
      } else {
        if (args.heard?.let { asksFor(kind, it) } == false) return ToolOutcome.error(NOT_OURS, account = ONLY_TWO, turnedDown = true)
        when (val time = timeFor(asked, heard)) {
          is Chosen.At -> before.copy(enabled = true, time = time.time)
          is Chosen.Refused -> return time.outcome
        }
      }

    if (after == before) {
      val state = if (after.enabled) "set for ${ReminderSchedule.clock(after.time)} already" else "off already"
      return ToolOutcome(mapOf("changed" to false), account = "${name(kind).replaceFirstChar { it.uppercase() }} is $state.")
    }
    reminders.save(after)
    return ToolOutcome(
      mapOf("set" to true, "kind" to kind.name.lowercase(), "enabled" to after.enabled, "time" to after.time.toString(), "days" to ReminderSchedule.describe(after.days)),
      account = account(after),
      receipt = listOf(kind.name, before.enabled, minuteOf(before.time), after.enabled, minuteOf(after.time)).joinToString("|"),
    )
  }

  override suspend fun undo(receipt: String): UndoResult {
    val parts = receipt.split('|')
    val kind = ReminderKind.entries.firstOrNull { it.name == parts.getOrNull(0) }
    if (parts.size != RECEIPT_PARTS || kind == null) return UndoResult(false, "That can no longer be undone.")
    val now = reminders.get(kind)
    val set = now.copy(enabled = parts[3].toBoolean(), time = timeOf(parts[4]))
    // Only what this call set is taken back: a change made on the Reminders screen since stands.
    if (now != set) return UndoResult(false, "That reminder has been changed since, so it was left as it is.")
    val earlier = now.copy(enabled = parts[1].toBoolean(), time = timeOf(parts[2]))
    reminders.save(earlier)
    val state = if (earlier.enabled) "back to ${ReminderSchedule.clock(earlier.time)}" else "off again"
    return UndoResult(true, "${name(kind).replaceFirstChar { it.uppercase() }} is $state.")
  }

  /**
   * "Remind me to train at 6 pm", "set the check-in reminder for 9 pm", "turn off the workout
   * reminder". Reminders about anything else ("remind me to drink water") are not this app's
   * to set and are left to the conversation.
   */
  override suspend fun direct(said: String): Map<String, Any?>? {
    val text = request(said) ?: return null
    for (pattern in TURNING_OFF) {
      val match = pattern.matchEntire(text) ?: continue
      return mapOf("kind" to kindSaid(match.groupValues[1]), "time" to "off")
    }
    for (pattern in SETTING) {
      val match = pattern.matchEntire(text) ?: continue
      // What time exactly is read from the user's words when the reminder is set.
      return mapOf("kind" to kindSaid(match.groupValues[1]), "time" to match.groupValues[2].trim())
    }
    return null
  }

  /**
   * "Remind me to drink more water": plainly a reminder, plainly neither of this app's two. Not
   * "remind me to train", nor anything with more to it than the reminder, which the model reads.
   */
  override fun declines(said: String): String? {
    val subject = SOMETHING_TO_DO.matchEntire(request(said) ?: return null)?.groupValues?.get(1) ?: return null
    if (MORE_TO_IT.containsMatchIn(subject) || SUBJECTS.values.any { it.containsMatchIn(subject) }) return null
    return ONLY_TWO
  }

  /** [said] in lower case without its closing punctuation, or null if it is a question rather than a request. */
  private fun request(said: String): String? {
    val text = said.trim().lowercase().replace('’', '\'').replace(SPACES, " ").trimEnd('.', '!').trim()
    if (text.endsWith("?") && !POLITE.containsMatchIn(text)) return null
    return text.trimEnd('?').trim().takeIf { '?' !in it }
  }

  /**
   * True if the user means the reminder [kind]. A model asked for a reminder to take vitamins
   * reaches for the nearest one there is, and the user would believe theirs had been set.
   */
  private fun asksFor(kind: ReminderKind, heard: Heard): Boolean {
    val subject = SUBJECTS.getValue(kind)
    val message = heard.userMessage.lowercase()
    if (subject.containsMatchIn(message)) return true
    // "At 6 pm then", about a reminder they were already talking of. Their words only: the
    // coach's own mention of the two reminders is not the user asking for one.
    return !NAMES_A_TASK.containsMatchIn(message) && subject.containsMatchIn(heard.fromUser.lowercase())
  }

  private sealed interface Chosen {
    data class At(val time: LocalTime) : Chosen

    data class Refused(val outcome: ToolOutcome) : Chosen
  }

  /**
   * The time to set. With the user's own message at hand, a time they wrote wins over the
   * model's rendering of it; the model's is taken only where theirs leaves it open.
   */
  private fun timeFor(asked: String, heard: String?): Chosen {
    val given = ClockTime.parse(asked) ?: ClockTime.mentioned(asked).singleOrNull()
    if (heard == null) {
      return when (given) {
        is SaidTime.Exact -> Chosen.At(given.time)
        is SaidTime.Open -> Chosen.Refused(whichHalf(given))
        null -> Chosen.Refused(ToolOutcome.error("time must be a time of day on a 24-hour clock, such as 18:30, or off.", account = WHAT_TIME, turnedDown = true))
      }
    }
    val said = ClockTime.mentioned(heard)
    return when (val theirs = said.singleOrNull()) {
      is SaidTime.Exact -> Chosen.At(theirs.time)
      is SaidTime.Open ->
        if (given is SaidTime.Exact && theirs.allows(given.time)) Chosen.At(given.time) else Chosen.Refused(whichHalf(theirs))
      null ->
        Chosen.Refused(
          if (said.isEmpty()) ToolOutcome.error("Not set: the user did not say a time. Ask them what time they want it.", account = WHAT_TIME, turnedDown = true)
          else ToolOutcome.error("Not set: the user mentioned more than one time. Ask them which one.", account = "Which of those times should it be?", turnedDown = true)
        )
    }
  }

  private fun whichHalf(time: SaidTime.Open): ToolOutcome {
    val morning = ReminderSchedule.clock(time.morning)
    val evening = ReminderSchedule.clock(time.evening)
    return ToolOutcome.error(
      "Not set: it is not clear whether the user means $morning or $evening. Ask them.",
      account = "Do you mean $morning or $evening?",
      turnedDown = true,
    )
  }

  private fun account(reminder: Reminder): String {
    val name = name(reminder.kind)
    if (!reminder.enabled) return "Done: $name is off."
    val days = ReminderSchedule.describe(reminder.days)
    val set =
      when (reminder.kind) {
        ReminderKind.WORKOUT -> "Done: I will remind you to train at ${ReminderSchedule.clock(reminder.time)}, $days. You can change the days under Settings → Reminders."
        ReminderKind.CHECK_IN -> "Done: your daily check-in will come at ${ReminderSchedule.clock(reminder.time)}, $days."
      }
    return if (notifications.allowed()) set else "$set Notifications are off for BodyFitness, so allow them under Settings → Reminders, or it cannot show."
  }

  private fun name(kind: ReminderKind): String =
    when (kind) {
      ReminderKind.WORKOUT -> "the workout reminder"
      ReminderKind.CHECK_IN -> "the daily check-in"
    }

  private fun kindSaid(words: String): String = if (CHECK_IN_WORDS.containsMatchIn(words)) "check_in" else "workout"

  private fun minuteOf(time: LocalTime): Int = time.toSecondOfDay() / SECONDS_PER_MINUTE

  private fun timeOf(minute: String): LocalTime = LocalTime.ofSecondOfDay((minute.toIntOrNull() ?: 0).coerceIn(0, MINUTES_PER_DAY - 1) * SECONDS_PER_MINUTE.toLong())

  private companion object {
    const val RECEIPT_PARTS = 5
    const val SECONDS_PER_MINUTE = 60
    const val MINUTES_PER_DAY = 24 * 60
    const val WHAT_TIME = "What time should it come? For example 6:30 pm."
    const val ONLY_TWO = "I can only set two reminders: one to train, and a daily check-in. For anything else, use your phone's clock or calendar app."
    const val NOT_OURS =
      "Not set: the user did not ask for this reminder. The app has only two: workout, to train, and check_in, the daily look at their food and training. " +
        "If they want to be reminded of anything else, tell them the app cannot do that and suggest their phone's clock or calendar app."
    val SPACES = Regex("\\s+")
    val POLITE = Regex("^(?:please )?(?:can|could|will|would) you\\b")
    val OFF = setOf("off", "none", "no", "never", "disable", "disabled", "stop", "cancel")

    val KINDS =
      mapOf(
        "workout" to ReminderKind.WORKOUT,
        "training" to ReminderKind.WORKOUT,
        "train" to ReminderKind.WORKOUT,
        "gym" to ReminderKind.WORKOUT,
        "exercise" to ReminderKind.WORKOUT,
        "check_in" to ReminderKind.CHECK_IN,
        "checkin" to ReminderKind.CHECK_IN,
        "daily_check_in" to ReminderKind.CHECK_IN,
        "daily" to ReminderKind.CHECK_IN,
      )

    private const val ASK = "(?:please )?(?:(?:can|could|will|would) you )?(?:please )?"
    private const val TRAINING = "train|work out|workout|exercise|go to the gym|hit the gym|do my workout"
    private const val CHECKING_IN = "check in|check-in|do my check-in|do my check in"
    private const val REMINDER = "(workout|training|gym|exercise|check-in|check in|checkin|daily check-in|daily check in|daily) reminders?"
    private const val OFTEN = "(?: every day| daily| each day| every evening| every morning)?"
    val CHECK_IN_WORDS = Regex("check|daily")

    /** Group 1: what the reminder is for. Group 2: everything said about when. */
    val SETTING =
      listOf(
        Regex("${ASK}remind me to ($TRAINING|$CHECKING_IN)$OFTEN ((?:at|around) .+)"),
        Regex("$ASK(?:set|put|make|move|change|turn on|switch on)(?: up)? (?:a |an |the |my )?$REMINDER (?:for|at|to) (.+)"),
      )

    /** Group 1: what they want to be reminded to do, and when if they said so. */
    val SOMETHING_TO_DO = Regex("$ASK(?:remind me|(?:set|create|add)(?: up)? (?:a |an |me a )?(?:daily )?reminder)$OFTEN to (.+)")

    /** Signs of a second request in the same message. */
    val MORE_TO_IT = Regex("\\b(?:and|also|then|but)\\b|[,;.] ")

    /** Words that show which of the two reminders is meant. */
    val SUBJECTS =
      mapOf(
        ReminderKind.WORKOUT to Regex("\\b(?:train|training|trainings|work ?outs?|working out|exercis\\w*|gym|lift\\w*|run|running|jog\\w*|sessions?)\\b"),
        ReminderKind.CHECK_IN to
          Regex("\\b(?:check(?:ing)?[ -]?ins?|daily reminders?(?! to)|summary|recap|progress|how (?:i'm|im|i am|am i) doing)\\b"),
      )

    /** "... to take my vitamins", but not "... to 7 pm" or "I want it to come at 7". */
    val NAMES_A_TASK = Regex("\\bto (?!(?:be|come|noon|midnight|the)\\b)[a-z]")

    /** Group 1: which reminder. */
    val TURNING_OFF =
      listOf(
        Regex("$ASK(?:turn off|switch off|stop|cancel|disable|remove) (?:the |my )?$REMINDER"),
        Regex("$ASK(?:turn|switch) (?:the |my )?$REMINDER off"),
        Regex("$ASK(?:don't|do not|stop) remind(?:ing)? me to ($TRAINING|$CHECKING_IN)(?: any ?more| any longer)?"),
      )

    /** Words in the user's message that show they want a reminder gone. */
    val TURN_OFF = Regex("\\b(?:off|stop|cancel|disable|remove|no more|don't remind|do not remind)\\b")
  }
}
