package app.almanac.journal.reminders

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings as AndroidSettings
import app.almanac.journal.MainActivity
import app.almanac.journal.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

object CheckInReminders {
    internal const val PREFERENCES = "almanac_check_in_reminders"
    internal const val ACTION_CHECK_IN = "app.almanac.journal.CHECK_IN"
    internal const val EXTRA_SCHEDULED_FOR = "scheduled_for"
    internal const val CHANNEL_ID = "almanac_daily_check_in"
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
        SCHEDULED,
        DISABLED,
        PERMISSION_REQUIRED,
        NOTIFICATIONS_DISABLED,
        FAILED,
    }

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun settings(context: Context): Settings {
        val prefs = preferences(context)
        return try {
            Settings(
                prefs.getBoolean(KEY_ENABLED, false),
                prefs.getInt(KEY_HOUR, 20),
                prefs.getInt(KEY_MINUTE, 0),
            )
        } catch (_: ClassCastException) {
            Settings()
        } catch (_: IllegalArgumentException) {
            Settings()
        }
    }

    fun save(context: Context, enabled: Boolean, hour: Int, minute: Int): Boolean {
        val choice = Settings(enabled, hour, minute)
        if (!preferences(context).edit()
                .putBoolean(KEY_ENABLED, choice.enabled)
                .putInt(KEY_HOUR, choice.hour)
                .putInt(KEY_MINUTE, choice.minute)
                .commit()
        ) {
            return false
        }
        reschedule(context)
        return true
    }

    fun needsNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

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
        if (!prefs.edit().putLong(KEY_SCHEDULED_FOR, trigger).commit()) {
            cancel(app)
            return ScheduleResult.FAILED
        }
        return try {
            manager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                trigger,
                alarmIntent(app, PendingIntent.FLAG_UPDATE_CURRENT, trigger)!!,
            )
            ScheduleResult.SCHEDULED
        } catch (_: RuntimeException) {
            cancel(app)
            ScheduleResult.FAILED
        }
    }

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

    internal fun nextTrigger(
        now: ZonedDateTime,
        hour: Int,
        minute: Int,
        lastDeliveredDate: LocalDate? = null,
    ): ZonedDateTime {
        require(hour in 0..23 && minute in 0..59)
        var date = now.toLocalDate()
        var trigger = date.atTime(hour, minute).atZone(now.zone)
        while (!trigger.isAfter(now) || date == lastDeliveredDate) {
            date = date.plusDays(1)
            trigger = date.atTime(hour, minute).atZone(now.zone)
        }
        return trigger
    }

    internal fun nextTrigger(
        now: Instant,
        hour: Int,
        minute: Int,
        zone: ZoneId,
        lastDeliveredDate: LocalDate? = null,
    ): Instant = nextTrigger(now.atZone(zone), hour, minute, lastDeliveredDate).toInstant()

    private fun alarmIntent(context: Context, flags: Int, scheduledFor: Long = 0L): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST,
            Intent(context, CheckInReceiver::class.java)
                .setAction(ACTION_CHECK_IN)
                .putExtra(EXTRA_SCHEDULED_FOR, scheduledFor),
            flags or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun ensureChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL_ID, "Daily check-in", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "An optional daily reminder to take a quiet moment in Almanac."
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission")
    internal fun deliver(context: Context, intent: Intent) {
        val app = context.applicationContext
        val prefs = preferences(app)
        if (!settings(app).enabled || !notificationsAllowed(app)) {
            cancel(app)
            return
        }
        val now = Instant.now()
        if (intent.hasExtra(EXTRA_SCHEDULED_FOR)) {
            val expected = runCatching { prefs.getLong(KEY_SCHEDULED_FOR, 0L) }.getOrDefault(0L)
            val scheduledFor = intent.getLongExtra(EXTRA_SCHEDULED_FOR, 0L)
            if (expected <= 0L || scheduledFor != expected || now.toEpochMilli() < expected) {
                reschedule(app)
                return
            }
        }
        val localDate = now.atZone(ZoneId.systemDefault()).toLocalDate().toString()
        val lastDate = runCatching { prefs.getString(KEY_LAST_DELIVERED_DATE, null) }.getOrNull()
        try {
            if (localDate == lastDate) return
            if (!prefs.edit().putString(KEY_LAST_DELIVERED_DATE, localDate).commit()) return
            ensureChannel(app)
            val openApp = PendingIntent.getActivity(
                app,
                OPEN_REQUEST,
                Intent(app, MainActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val publicVersion = Notification.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_almanac_notif)
                .setContentTitle("Almanac")
                .setContentText("A quiet moment is waiting.")
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setLocalOnly(true)
                .build()
            val notification = Notification.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_almanac_notif)
                .setContentTitle("Almanac")
                .setContentText("Take a quiet moment to check in with your day.")
                .setContentIntent(openApp)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
                .setLocalOnly(true)
                .setOnlyAlertOnce(true)
                .build()
            app.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked mid-delivery; remain opted-in.
        } finally {
            reschedule(app)
        }
    }
}
