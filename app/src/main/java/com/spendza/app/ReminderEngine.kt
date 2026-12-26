package com.spendza.app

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
import android.os.Build
import androidx.core.content.ContextCompat
import com.spendza.app.data.AppDatabase
import com.spendza.app.data.DbVault
import com.spendza.app.data.PrefsRepository
import com.spendza.app.data.Reminder
import com.spendza.app.data.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Local payment reminders. One alarm fires every morning, the engine reads subscriptions and EMIs
 * from the local database and posts a notification for anything due tomorrow. Dates are never
 * baked into alarms, so changing a date or cancelling needs no rescheduling of individual alarms.
 * Everything stays on the device; there is no network or cloud service involved.
 */
object ReminderEngine {
    const val CHANNEL = "payment_reminders"
    const val NOTIFY_HOUR = 9
    private const val PREFS = "spendza_reminders"
    private const val SENT = "sent"
    private const val REQUEST_CODE = 1001

    fun nextTriggerMillis(now: ZonedDateTime): Long {
        var t = now.toLocalDate().atTime(NOTIFY_HOUR, 0).atZone(now.zone)
        if (!t.isAfter(now)) t = t.plusDays(1)
        return t.toInstant().toEpochMilli()
    }

    /** Schedules the next morning check. Safe to call any number of times; it replaces the previous alarm. */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            ctx, REQUEST_CODE, Intent(ctx, ReminderReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTriggerMillis(ZonedDateTime.now()), pi)
    }

    private fun canNotify(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Payment reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Reminders one day before a subscription or EMI is due"
                },
            )
        }
    }

    private fun build(ctx: Context, reminder: Reminder, appLocked: Boolean): Notification {
        val r = forNotification(reminder, appLocked)
        val open = PendingIntent.getActivity(
            ctx, r.key.hashCode(), ctx.packageManager.getLaunchIntentForPackage(ctx.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_spendza)
            .setContentTitle(r.title)
            .setContentText(r.body)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            // On a secure lock screen that hides sensitive content, show no name or amount.
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(
                Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_stat_spendza)
                    .setContentTitle("Spendza payment reminder").build(),
            )
            .setContentIntent(open)
            .apply { if (r.subText.isNotBlank()) setSubText(r.subText) }
            .build()
    }

    /** With app lock on, a notification must not show what the lock is there to hide: no names, no amounts. */
    fun forNotification(r: Reminder, appLocked: Boolean): Reminder =
        if (appLocked) r.copy(title = "Spendza payment reminder", body = "A payment is due soon. Open Spendza to see it.", subText = "") else r

    /** Posts every reminder that is due today and has not been sent. Returns how many were posted. */
    suspend fun run(ctx: Context, db: AppDatabase, today: Long = LocalDate.now().toEpochDay()): Int = withContext(Dispatchers.IO) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val sent = (prefs.getStringSet(SENT, emptySet()) ?: emptySet()).toMutableSet()
        val due = Reminders.build(db.subscriptionDao().getAll(), db.loanDao().getAll(), today, sent)
        if (due.isEmpty() || !canNotify(ctx)) return@withContext 0
        ensureChannel(ctx)
        val appLocked = PrefsRepository(ctx.applicationContext).flow.first().appLock
        val nm = ctx.getSystemService(NotificationManager::class.java)
        for (r in due) {
            nm.notify(r.key.hashCode(), build(ctx, r, appLocked))
            sent.add(r.key)
        }
        // Keep the sent list small: forget reminders for dates more than 90 days old.
        val keep = Reminders.pruneSent(sent, today)
        prefs.edit().putStringSet(SENT, keep).apply()
        due.size
    }

    suspend fun refresh(ctx: Context, db: AppDatabase) {
        schedule(ctx)
        run(ctx, db)
    }
}

/** Fires every morning: reschedules itself for tomorrow, then posts anything due. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) = handle(this, context)
}

/** Restores the daily alarm after a restart, an app update, or a clock or time-zone change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) = handle(this, context)
}

private fun handle(receiver: BroadcastReceiver, context: Context) {
    val app = context.applicationContext
    ReminderEngine.schedule(app)
    val pending = receiver.goAsync()
    CoroutineScope(Dispatchers.IO).launch {
        try {
            ReminderEngine.run(app, AppDatabase.get(app))
        } catch (e: DbVault.Locked) {
            // Nothing can be read; opening the app explains why.
        } finally { pending?.finish() }
    }
}
