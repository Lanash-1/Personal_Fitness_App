package com.bodyfitness.app.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.bodyfitness.app.data.ReminderAlarms
import com.bodyfitness.app.data.ReminderRepository
import com.bodyfitness.app.di.ApplicationScope
import com.bodyfitness.app.domain.ReminderKind
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Sets reminders with Android's alarm clock for apps. The alarms are inexact on purpose: a
 * reminder a few minutes late is fine, and exact alarms need a permission that Android and
 * Google Play reserve for clocks and calendars.
 *
 * Each reminder gets two alarms, because Android offers no single inexact one that is both
 * prompt and sure to arrive. The first comes within ten minutes of the time but is held back
 * while the phone lies unused (Doze). The second gets through Doze but may be up to an hour
 * late, so it is set to follow the first. Whichever fires sets both again for the next day
 * (see [ReminderReceiver]), which cancels the other: a reminder is never shown twice.
 */
@Singleton
class AlarmReminderAlarms @Inject constructor(@ApplicationContext private val context: Context) : ReminderAlarms {

  override fun set(kind: ReminderKind, at: ZonedDateTime?) {
    val manager = context.getSystemService(AlarmManager::class.java) ?: return
    val prompt = alarm(kind, backstop = false)
    val sure = alarm(kind, backstop = true)
    if (at == null) {
      manager.cancel(prompt)
      manager.cancel(sure)
      return
    }
    val due = at.toInstant().toEpochMilli()
    manager.setWindow(AlarmManager.RTC_WAKEUP, due, WINDOW_MILLIS, prompt)
    manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due + WINDOW_MILLIS, sure)
  }

  /** One alarm per kind and role: setting it again replaces the last one. */
  private fun alarm(kind: ReminderKind, backstop: Boolean): PendingIntent =
    PendingIntent.getBroadcast(
      context,
      kind.ordinal + if (backstop) BACKSTOP_CODES else 0,
      Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION).putExtra(ReminderReceiver.EXTRA_KIND, kind.name),
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

  private companion object {
    /** The shortest window Android accepts for an inexact alarm. */
    const val WINDOW_MILLIS = 10 * 60 * 1000L
    const val BACKSTOP_CODES = 100
  }
}

/** Woken by the alarm when a reminder is due: shows it and sets the alarm for the next time. */
@AndroidEntryPoint
class ReminderReceiver : BroadcastReceiver() {

  @Inject lateinit var notifier: ReminderNotifier
  @Inject lateinit var reminders: ReminderRepository
  @Inject @ApplicationScope lateinit var scope: CoroutineScope

  override fun onReceive(context: Context, intent: Intent) {
    val kind = ReminderKind.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_KIND) }
    val pending = goAsync()
    scope.launch {
      try {
        // Read again rather than trusted from the alarm: it may have been switched off since.
        if (kind != null && reminders.get(kind).enabled) notifier.show(kind)
        reminders.rearm()
      } catch (error: Exception) {
        Log.e(TAG, "Reminder failed", error)
      } finally {
        pending.finish()
      }
    }
  }

  companion object {
    const val ACTION = "com.bodyfitness.app.REMINDER_DUE"
    const val EXTRA_KIND = "kind"
    private const val TAG = "Reminders"
  }
}

/**
 * Sets the alarms again after the things that lose or shift them: the phone restarting, the
 * app being updated, the clock or the time zone being changed.
 */
@AndroidEntryPoint
class ReminderRefreshReceiver : BroadcastReceiver() {

  @Inject lateinit var reminders: ReminderRepository
  @Inject @ApplicationScope lateinit var scope: CoroutineScope

  override fun onReceive(context: Context, intent: Intent) {
    if (intent.action !in ACTIONS) return
    val pending = goAsync()
    scope.launch {
      try {
        reminders.rearm()
      } catch (error: Exception) {
        Log.e(TAG, "Could not set reminders again", error)
      } finally {
        pending.finish()
      }
    }
  }

  private companion object {
    const val TAG = "Reminders"
    val ACTIONS = setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)
  }
}
