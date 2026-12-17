package com.bodyfitness.app.data

import com.bodyfitness.app.data.db.ReminderDao
import com.bodyfitness.app.data.db.ReminderEntity
import com.bodyfitness.app.domain.Reminder
import com.bodyfitness.app.domain.ReminderKind
import com.bodyfitness.app.domain.ReminderSchedule
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** The phone's alarm for each reminder. Behind an interface so the rules can be tested without one. */
fun interface ReminderAlarms {
  /** Wakes the app for [kind] at [at]; null clears the alarm. Replaces whatever was set before. */
  fun set(kind: ReminderKind, at: ZonedDateTime?)
}

/** What the user's reminders are, and the one place that keeps the phone's alarms in step with them. */
@Singleton
class ReminderRepository
@Inject
constructor(
  private val dao: ReminderDao,
  private val profiles: ProfileRepository,
  private val alarms: ReminderAlarms,
  private val clock: Clock,
) {

  /** Every kind of reminder, in a fixed order; those never touched come as their starting values. */
  val reminders: Flow<List<Reminder>> =
    combine(dao.observeAll(), profiles.profile) { rows, profile -> ReminderKind.entries.map { kind -> rows.find(kind) ?: Reminder.initial(kind, profile?.trainingDays) } }

  suspend fun get(kind: ReminderKind): Reminder = dao.all().find(kind) ?: Reminder.initial(kind, profiles.current()?.trainingDays)

  /** Saves [reminder] and sets or clears its alarm to match. */
  suspend fun save(reminder: Reminder) {
    dao.put(ReminderEntity(reminder.kind.name, reminder.enabled, reminder.time.toSecondOfDay() / SECONDS_PER_MINUTE, reminder.days.sumOf { 1 shl it.ordinal }))
    arm(reminder)
  }

  /**
   * Sets every alarm afresh. Alarms do not survive a restart of the phone and go stale when its
   * clock or time zone changes, and each one fires only once: this is called after all of those.
   */
  suspend fun rearm() {
    val stored = dao.all()
    for (kind in ReminderKind.entries) arm(stored.find(kind) ?: continue)
  }

  private fun arm(reminder: Reminder) = alarms.set(reminder.kind, ReminderSchedule.next(reminder, ZonedDateTime.now(clock)))

  private fun List<ReminderEntity>.find(kind: ReminderKind): Reminder? =
    firstOrNull { it.kind == kind.name }
      ?.let { row ->
        Reminder(
          kind = kind,
          enabled = row.enabled,
          time = LocalTime.ofSecondOfDay(row.minuteOfDay.coerceIn(0, MINUTES_PER_DAY - 1) * SECONDS_PER_MINUTE.toLong()),
          days = DayOfWeek.entries.filter { row.days and (1 shl it.ordinal) != 0 }.toSet(),
        )
      }

  private companion object {
    const val SECONDS_PER_MINUTE = 60
    const val MINUTES_PER_DAY = 24 * 60
  }
}
