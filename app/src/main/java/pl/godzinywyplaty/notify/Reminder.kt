package pl.godzinywyplaty.notify

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import pl.godzinywyplaty.MainActivity
import pl.godzinywyplaty.R
import pl.godzinywyplaty.widget.MonthWidget
import java.time.ZonedDateTime

/**
 * One daily 19:30 nudge. setInexactRepeating needs no SCHEDULE_EXACT_ALARM permission,
 * and every call reuses the same PendingIntent, which the platform replaces instead of
 * stacking — that is what makes ensureScheduled idempotent.
 */
object Reminder {
    const val CHANNEL = "reminder"
    private const val HOUR = 19
    private const val MINUTE = 30
    private const val ALARM = 1

    fun ensureScheduled(context: Context) {
        val app = context.applicationContext
        app.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                app.getString(R.string.rem_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = app.getString(R.string.rem_channel_desc) }
        )
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val now = ZonedDateTime.now()
        var next = now.withHour(HOUR).withMinute(MINUTE).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        am.setInexactRepeating(
            AlarmManager.RTC_WAKEUP,
            next.toInstant().toEpochMilli(),
            AlarmManager.INTERVAL_DAY,
            alarm(app),
        )
    }

    private fun alarm(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        ALARM,
        Intent(context, ReminderReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // minSdk 33: the runtime grant exists, and a denied user just gets no nudge
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val app = context.applicationContext
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        val open = PendingIntent.getActivity(
            app,
            0,
            Intent(app, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(app, Reminder.CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(app.getString(R.string.rem_title))
            .setContentText(app.getString(R.string.rem_text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(1, notification)
    }
}

/**
 * BOOT_COMPLETED clears all alarms and the launcher may not send APPWIDGET_UPDATE after boot:
 * re-arm the daily reminder and the widget's midnight alarm, then repaint the widget now so a
 * month/day rollover while powered off is visible immediately (best-effort inside refresh).
 */
internal fun rearmAfterBoot(
    ensureReminder: () -> Unit,
    scheduleMidnight: () -> Unit,
    refreshWidget: () -> Unit,
) {
    ensureReminder()
    scheduleMidnight()
    refreshWidget()
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        rearmAfterBoot(
            ensureReminder = { Reminder.ensureScheduled(context) },
            scheduleMidnight = { MonthWidget.scheduleMidnight(context) },
            refreshWidget = { MonthWidget.refresh(context) },
        )
    }
}
