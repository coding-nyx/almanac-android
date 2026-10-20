package app.papertrail.journal

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings as AndroidSettings
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Opt-in, device-only reminders. Each delivery schedules a new local-calendar-day alarm:
 * a fixed 24-hour repeating alarm would drift when daylight saving time changes.
 *
 * These are deliberately inexact, battery-friendly alarms, not server push or alarm-clock
 * alerts. Android may delay delivery, particularly after force-stop or battery restrictions.
 * Call [reschedule] from Activity.onResume to recover after permission/settings changes
 * and force-stop. No notification permission request is made without an explicit UI action.
 */
object CheckInReminders {
    internal const val PREFERENCES = "check_in_reminders"
    internal const val ACTION_CHECK_IN = "app.papertrail.journal.CHECK_IN"
    internal const val EXTRA_SCHEDULED_FOR = "scheduled_for"
    internal const val CHANNEL_ID = "daily_check_in"
    internal const val NOTIFICATION_ID = 2401
    private const val ALARM_REQUEST = 2401
    private const val OPEN_REQUEST = 2402
    private const val KEY_ENABLED = "enabled"
    private const val KEY_HOUR = "hour"
    private const val KEY_MINUTE = "minute"
    private const val KEY_SCHEDULED_FOR = "scheduled_for"
    private const val KEY_LAST_DELIVERED_DATE = "last_delivered_date"

    data class Settings(val enabled: Boolean = false, val hour: Int = 20, val minute: Int = 0) {
        init {
            require(hour in 0..23) { "Hour must be between 0 and 23." }
            require(minute in 0..59) { "Minute must be between 0 and 59." }
        }
    }

    enum class ScheduleResult {
        SCHEDULED, DISABLED, PERMISSION_REQUIRED, NOTIFICATIONS_DISABLED, FAILED
    }

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun settings(context: Context): Settings {
        val prefs = preferences(context)
        // Treat malformed preferences as off rather than unexpectedly enabling notifications.
        return try {
            Settings(
                prefs.getBoolean(KEY_ENABLED, false),
                prefs.getInt(KEY_HOUR, 20),
                prefs.getInt(KEY_MINUTE, 0)
            )
        } catch (_: ClassCastException) {
            Settings()
        } catch (_: IllegalArgumentException) {
            Settings()
        }
    }

    /** Returns whether the user's preference was saved, not whether Android can deliver it. */
    fun save(context: Context, enabled: Boolean, hour: Int, minute: Int): Boolean {
        val choice = Settings(enabled, hour, minute)
        if (!preferences(context).edit()
                .putBoolean(KEY_ENABLED, choice.enabled)
                .putInt(KEY_HOUR, choice.hour)
                .putInt(KEY_MINUTE, choice.minute)
                .commit()
        ) return false
        reschedule(context)
        return true
    }

    fun needsNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    /** Invoke only in response to the user's explicit Enable check-in action. */
    fun requestNotificationPermission(activity: Activity, requestCode: Int) {
        if (needsNotificationPermission(activity)) {
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), requestCode)
        }
    }

    fun notificationsAllowed(context: Context): Boolean {
        if (needsNotificationPermission(context)) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun notificationSettingsIntent(context: Context): Intent =
        Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)

    /**
     * Replaces the sole pending alarm. Disabled/blocked reminders never leave an alarm armed.
     * Does not prompt for permission or alter the user's enabled preference.
     */
    fun reschedule(context: Context): ScheduleResult {
        val app = context.applicationContext
        val choice = settings(app)
        if (!choice.enabled) {
            cancel(app)
            return ScheduleResult.DISABLED
        }
        if (needsNotificationPermission(app)) {
            cancel(app)
            return ScheduleResult.PERMISSION_REQUIRED
        }
        ensureChannel(app)
        if (!notificationsAllowed(app)) {
            cancel(app)
            return ScheduleResult.NOTIFICATIONS_DISABLED
        }
        val manager = app.getSystemService(AlarmManager::class.java) ?: return ScheduleResult.FAILED
        val prefs = preferences(app)
        val lastDate = runCatching {
            LocalDate.parse(prefs.getString(KEY_LAST_DELIVERED_DATE, null))
        }.getOrNull()
        val trigger = nextTrigger(Instant.now(), choice.hour, choice.minute, ZoneId.systemDefault(), lastDate)
            .toEpochMilli()
        // Persist before arming; an obsolete broadcast must not produce an early check-in.
        if (!prefs.edit().putLong(KEY_SCHEDULED_FOR, trigger).commit()) {
            cancel(app)
            return ScheduleResult.FAILED
        }
        return try {
            manager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                trigger,
                alarmIntent(app, PendingIntent.FLAG_UPDATE_CURRENT, trigger)!!
            )
            ScheduleResult.SCHEDULED
        } catch (_: RuntimeException) {
            cancel(app)
            ScheduleResult.FAILED
        }
    }

    /** Cancels the pending alarm and visible check-in. Use save(..., false, ...) to opt out. */
    fun cancel(context: Context) {
        val app = context.applicationContext
        val pending = alarmIntent(app, PendingIntent.FLAG_NO_CREATE)
        if (pending != null) {
            app.getSystemService(AlarmManager::class.java)?.cancel(pending)
            pending.cancel()
        }
        preferences(app).edit().remove(KEY_SCHEDULED_FOR).apply()
        app.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    /**
     * Always returns a future instant at the requested local time.
     * Spring gaps move forward by the gap; fall overlaps use the first occurrence only.
     * Remembering the delivered date prevents duplicates if clocks/time zones change.
     */
    internal fun nextTrigger(
        now: Instant,
        hour: Int,
        minute: Int,
        zone: ZoneId,
        lastDeliveredDate: LocalDate? = null
    ): Instant {
        require(hour in 0..23 && minute in 0..59)
        var date = now.atZone(zone).toLocalDate()
        var trigger = date.atTime(hour, minute).atZone(zone).toInstant()
        while (!trigger.isAfter(now) || date == lastDeliveredDate) {
            date = date.plusDays(1)
            trigger = date.atTime(hour, minute).atZone(zone).toInstant()
        }
        return trigger
    }

    private fun alarmIntent(context: Context, flags: Int, scheduledFor: Long = 0): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST,
            Intent(context, CheckInReceiver::class.java)
                .setAction(ACTION_CHECK_IN)
                .putExtra(EXTRA_SCHEDULED_FOR, scheduledFor),
            flags or PendingIntent.FLAG_IMMUTABLE
        )

    private fun ensureChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL_ID, "Daily check-in", NotificationManager.IMPORTANCE_DEFAULT)
            .apply {
                description = "An optional daily reminder to take a moment for yourself."
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                setShowBadge(false)
            }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission") // Runtime and app/channel permission are checked immediately below.
    internal fun deliver(context: Context, intent: Intent) {
        val app = context.applicationContext
        val prefs = preferences(app)
        val expected = runCatching { prefs.getLong(KEY_SCHEDULED_FOR, 0) }.getOrDefault(0)
        val scheduledFor = intent.getLongExtra(EXTRA_SCHEDULED_FOR, 0)
        if (!settings(app).enabled || !notificationsAllowed(app)) {
            cancel(app)
            return
        }
        val now = Instant.now()
        if (expected <= 0 || scheduledFor != expected || now.toEpochMilli() < expected) {
            reschedule(app)
            return
        }
        val localDate = now.atZone(ZoneId.systemDefault()).toLocalDate().toString()
        val lastDate = runCatching { prefs.getString(KEY_LAST_DELIVERED_DATE, null) }.getOrNull()
        try {
            if (localDate == lastDate) return
            // Commit the date first, avoiding repeated alerts from duplicate/stale broadcasts.
            if (!prefs.edit().putString(KEY_LAST_DELIVERED_DATE, localDate).commit()) return
            ensureChannel(app)
            val openApp = PendingIntent.getActivity(
                app,
                OPEN_REQUEST,
                Intent(app, MainActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val publicVersion = Notification.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_journal)
                .setContentTitle("Papertrail")
                .setContentText("A quiet moment is waiting.")
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setLocalOnly(true)
                .build()
            val notification = Notification.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_journal)
                .setContentTitle("A moment for you")
                .setContentText("Pause, reflect, and check in with yourself.")
                .setContentIntent(openApp)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setLocalOnly(true)
                .setOnlyAlertOnce(true)
                .build()
            // No page IDs, titles, text, mood, or unlock state enter this intent/notification.
            app.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission may be revoked between the check and notify. Remain opted-in but paused.
        } finally {
            reschedule(app)
        }
    }
}

/** Non-exported manifest receiver; only system lifecycle events or our immutable alarm reach it. */
class CheckInReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            CheckInReminders.ACTION_CHECK_IN -> CheckInReminders.deliver(context, intent)
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> CheckInReminders.reschedule(context)
        }
    }
}
