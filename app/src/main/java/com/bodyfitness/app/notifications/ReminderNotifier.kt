package com.bodyfitness.app.notifications

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bodyfitness.app.R
import com.bodyfitness.app.core.LaunchRequests
import com.bodyfitness.app.data.TodayOverviewSource
import com.bodyfitness.app.domain.ReminderKind
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Whether the phone will show this app's notifications at all. */
fun interface NotificationGate {
  fun allowed(): Boolean
}

/** Puts a reminder on screen, worded from the day's numbers at the moment it is due. */
@Singleton
class ReminderNotifier @Inject constructor(@ApplicationContext private val context: Context, private val overview: TodayOverviewSource) : NotificationGate {

  override fun allowed(): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

  /**
   * Shows the reminder for [kind].
   *
   * @param sample true when the user asked to see what it looks like: it then shows even on a
   *   day it would have stayed quiet.
   * @return what was shown, or null if nothing was: notifications are off, there is no profile
   *   yet, or the reminder had nothing to say today.
   */
  @SuppressLint("MissingPermission") // areNotificationsEnabled covers the permission on Android 13 and up.
  suspend fun show(kind: ReminderKind, sample: Boolean = false): ReminderMessage? {
    if (!allowed()) return null
    val day = overview.now()
    if (!day.setUp) return null
    val message =
      when (kind) {
        ReminderKind.WORKOUT -> ReminderTexts.workout(day, evenIfDone = sample)
        ReminderKind.CHECK_IN -> ReminderTexts.checkIn(day)
      } ?: return null

    val manager = NotificationManagerCompat.from(context)
    manager.createNotificationChannel(
      NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
        .setName("Reminders")
        .setDescription("Workout reminders and the daily check-in")
        .build()
    )
    val open =
      when (kind) {
        ReminderKind.WORKOUT -> LaunchRequests.intent(context, LaunchRequests.SECTION_TRAIN)
        ReminderKind.CHECK_IN -> LaunchRequests.intent(context, LaunchRequests.SECTION_COACH, LaunchRequests.CHECK_IN_QUESTION)
      }
    val notification =
      NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_reminder)
        .setContentTitle(message.title)
        .setContentText(message.text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(message.text))
        .setContentIntent(PendingIntent.getActivity(context, kind.ordinal, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        .setAutoCancel(true)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        // What was eaten is nobody else's business: on a locked phone only the title shows,
        // if the user has asked Android to hide sensitive notifications.
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .build()
    return try {
      manager.notify(FIRST_ID + kind.ordinal, notification)
      message
    } catch (denied: SecurityException) {
      null
    }
  }

  private companion object {
    const val CHANNEL_ID = "reminders"
    const val FIRST_ID = 2000
  }
}
