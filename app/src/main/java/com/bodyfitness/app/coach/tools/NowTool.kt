package com.bodyfitness.app.coach.tools

import com.bodyfitness.app.coach.CoachTool
import com.bodyfitness.app.coach.ToolOutcome
import com.bodyfitness.app.coach.ToolRisk
import com.bodyfitness.app.llm.ToolArgs
import com.bodyfitness.app.llm.ToolProfile
import com.bodyfitness.app.llm.ToolSpec
import java.time.Clock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject

/** The model has no clock; this gives it the current date and time. */
class NowTool @Inject constructor(private val clock: Clock) : CoachTool {

  override val spec =
    ToolSpec(
      name = "get_current_time",
      description = "Get the current date, weekday and time on the user's phone.",
    )

  override val risk = ToolRisk.READ
  override val profile = ToolProfile.LITE
  override val label = "Checking the time"

  override suspend fun execute(args: ToolArgs): ToolOutcome {
    val now = LocalDateTime.now(clock)
    return ToolOutcome(
      mapOf(
        "date" to now.toLocalDate().toString(),
        "weekday" to now.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH),
        "time" to now.format(TIME),
      )
    )
  }

  private companion object {
    val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
  }
}
