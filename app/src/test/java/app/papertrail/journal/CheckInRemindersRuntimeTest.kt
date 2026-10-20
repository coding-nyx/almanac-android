package app.papertrail.journal

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone

/** Simulated Android behavior, not a physical-device delivery/timing guarantee. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CheckInRemindersRuntimeTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val alarmManager get() = app.getSystemService(AlarmManager::class.java)
    private val notifications get() = app.getSystemService(NotificationManager::class.java)
    private val prefs get() = app.getSharedPreferences(CheckInReminders.PREFERENCES, Context.MODE_PRIVATE)
    private lateinit var previousZone: TimeZone

    @Before fun setup() {
        previousZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        CheckInReminders.cancel(app)
        prefs.edit().clear().commit()
        shadowOf(notifications).setNotificationsEnabled(true)
    }

    @After fun cleanup() {
        CheckInReminders.cancel(app)
        prefs.edit().clear().commit()
        TimeZone.setDefault(previousZone)
    }

    @Test fun startsOffWithoutAnyAlarmOrNotification() {
        assertEquals(CheckInReminders.Settings(false, 20, 0), CheckInReminders.settings(app))
        assertEquals(CheckInReminders.ScheduleResult.DISABLED, CheckInReminders.reschedule(app))
        assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
        assertEquals(0, shadowOf(notifications).size())
    }

    @Test fun timeAndEnabledPreferencePersistAndOnlyOneAlarmIsArmed() {
        assertTrue(CheckInReminders.save(app, true, 9, 15))
        assertEquals(CheckInReminders.Settings(true, 9, 15), CheckInReminders.settings(app))
        assertEquals(1, shadowOf(alarmManager).scheduledAlarms.size)
        val first = shadowOf(alarmManager).scheduledAlarms.single()
        assertEquals(AlarmManager.RTC_WAKEUP, first.type)
        assertEquals(CheckInReminders.nextTrigger(Instant.now(), 9, 15, ZoneId.of("UTC")).toEpochMilli(),
            first.triggerAtTime)
        assertTrue(CheckInReminders.save(app, true, 21, 45))
        assertEquals(CheckInReminders.Settings(true, 21, 45), CheckInReminders.settings(app))
        assertEquals(1, shadowOf(alarmManager).scheduledAlarms.size)
        assertEquals(CheckInReminders.nextTrigger(Instant.now(), 21, 45, ZoneId.of("UTC")).toEpochMilli(),
            shadowOf(alarmManager).scheduledAlarms.single().triggerAtTime)
        val freshContext = app.createConfigurationContext(app.resources.configuration)
        assertEquals(CheckInReminders.Settings(true, 21, 45), CheckInReminders.settings(freshContext))
    }

    @Test fun disableCancelsAlarmAndRemembersPreferredTime() {
        CheckInReminders.save(app, true, 8, 30)
        assertTrue(CheckInReminders.save(app, false, 8, 30))
        assertEquals(CheckInReminders.Settings(false, 8, 30), CheckInReminders.settings(app))
        assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
        assertEquals(0, shadowOf(notifications).size())
    }

    @Test fun lifecycleBroadcastsRearmButNeverEnableAnOptedOutReminder() {
        val receiver = CheckInReceiver()
        val actions = listOf(
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED
        )
        for (action in actions) {
            receiver.onReceive(app, Intent(action))
            assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
        }
        CheckInReminders.save(app, true, 20, 0)
        for (action in actions) {
            CheckInReminders.cancel(app)
            assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
            receiver.onReceive(app, Intent(action))
            assertEquals(1, shadowOf(alarmManager).scheduledAlarms.size)
        }
        CheckInReminders.cancel(app)
        receiver.onReceive(app, Intent("unrelated.action"))
        assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
    }

    @Test fun blockedAppNotificationsCancelSchedulingWithoutLosingOptIn() {
        CheckInReminders.save(app, true, 20, 0)
        shadowOf(notifications).setNotificationsEnabled(false)
        assertFalse(CheckInReminders.notificationsAllowed(app))
        assertEquals(CheckInReminders.ScheduleResult.NOTIFICATIONS_DISABLED, CheckInReminders.reschedule(app))
        assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
        assertTrue(CheckInReminders.settings(app).enabled)
        shadowOf(notifications).setNotificationsEnabled(true)
        assertEquals(CheckInReminders.ScheduleResult.SCHEDULED, CheckInReminders.reschedule(app))
    }

    @Test fun blockedNotificationChannelAlsoCancelsScheduling() {
        CheckInReminders.save(app, true, 20, 0)
        val channel = notifications.getNotificationChannel(CheckInReminders.CHANNEL_ID)
        channel.importance = NotificationManager.IMPORTANCE_NONE
        notifications.createNotificationChannel(channel)
        assertFalse(CheckInReminders.notificationsAllowed(app))
        assertEquals(CheckInReminders.ScheduleResult.NOTIFICATIONS_DISABLED, CheckInReminders.reschedule(app))
        assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
    }

    @Test fun deliveryContainsNoJournalDetailsAndTapOpensNormalActivity() {
        CheckInReminders.save(app, true, 20, 0)
        val due = Instant.now().minusSeconds(60).toEpochMilli()
        prefs.edit().putLong("scheduled_for", due).commit()
        CheckInReceiver().onReceive(app, Intent(CheckInReminders.ACTION_CHECK_IN)
            .putExtra(CheckInReminders.EXTRA_SCHEDULED_FOR, due))
        val notification = shadowOf(notifications).getNotification(CheckInReminders.NOTIFICATION_ID)
        assertNotNull(notification)
        assertEquals("A moment for you", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Pause, reflect, and check in with yourself.",
            notification.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertNotNull(notification.publicVersion)
        assertEquals("Papertrail", notification.publicVersion.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(notification.flags and Notification.FLAG_LOCAL_ONLY != 0)
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        val open = shadowOf(notification.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, open.component!!.className)
        assertEquals(Intent.ACTION_MAIN, open.action)
        assertTrue(open.extras == null || open.extras!!.isEmpty)
        assertEquals(1, shadowOf(alarmManager).scheduledAlarms.size)
        val nextDate = Instant.ofEpochMilli(shadowOf(alarmManager).scheduledAlarms.single().triggerAtTime)
            .atZone(ZoneId.of("UTC")).toLocalDate()
        assertEquals(Instant.now().atZone(ZoneId.of("UTC")).toLocalDate().plusDays(1), nextDate)
    }

    @Test fun staleAndEarlyAlarmBroadcastsCannotPostNotifications() {
        CheckInReminders.save(app, true, 20, 0)
        val scheduled = prefs.getLong("scheduled_for", 0)
        CheckInReceiver().onReceive(app, Intent(CheckInReminders.ACTION_CHECK_IN)
            .putExtra(CheckInReminders.EXTRA_SCHEDULED_FOR, scheduled))
        assertEquals(0, shadowOf(notifications).size())
        CheckInReceiver().onReceive(app, Intent(CheckInReminders.ACTION_CHECK_IN)
            .putExtra(CheckInReminders.EXTRA_SCHEDULED_FOR, scheduled - 60_000))
        assertEquals(0, shadowOf(notifications).size())
        CheckInReminders.save(app, false, 20, 0)
        CheckInReceiver().onReceive(app, Intent(CheckInReminders.ACTION_CHECK_IN)
            .putExtra(CheckInReminders.EXTRA_SCHEDULED_FOR, scheduled))
        assertEquals(0, shadowOf(notifications).size())
        assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
    }

    @Test fun sameLocalDayIsNotNotifiedTwiceEvenIfClockMovesBack() {
        CheckInReminders.save(app, true, 20, 0)
        val due = Instant.now().minusSeconds(60).toEpochMilli()
        prefs.edit().putLong("scheduled_for", due)
            .putString("last_delivered_date", Instant.now().atZone(ZoneId.of("UTC")).toLocalDate().toString())
            .commit()
        CheckInReceiver().onReceive(app, Intent(CheckInReminders.ACTION_CHECK_IN)
            .putExtra(CheckInReminders.EXTRA_SCHEDULED_FOR, due))
        assertEquals(0, shadowOf(notifications).size())
        assertEquals(1, shadowOf(alarmManager).scheduledAlarms.size)
    }

    @Test fun malformedPreferencesFailClosedAndSettingsIntentTargetsOnlyThisApp() {
        prefs.edit().putBoolean("enabled", true).putInt("hour", 25).commit()
        assertEquals(CheckInReminders.Settings(), CheckInReminders.settings(app))
        assertEquals(CheckInReminders.ScheduleResult.DISABLED, CheckInReminders.reschedule(app))
        prefs.edit().putString("enabled", "true").commit()
        assertEquals(CheckInReminders.Settings(), CheckInReminders.settings(app))
        val intent = CheckInReminders.notificationSettingsIntent(app)
        assertEquals(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS, intent.action)
        assertEquals(app.packageName, intent.getStringExtra(AndroidSettings.EXTRA_APP_PACKAGE))
    }

    @Test
    @Config(sdk = [35])
    fun android13PlusRequiresNotificationPermissionBeforeScheduling() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(CheckInReminders.needsNotificationPermission(app))
        assertTrue(CheckInReminders.save(app, true, 20, 0))
        assertEquals(CheckInReminders.ScheduleResult.PERMISSION_REQUIRED, CheckInReminders.reschedule(app))
        assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(CheckInReminders.needsNotificationPermission(app))
        assertEquals(CheckInReminders.ScheduleResult.SCHEDULED, CheckInReminders.reschedule(app))
        assertEquals(1, shadowOf(alarmManager).scheduledAlarms.size)
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertEquals(CheckInReminders.ScheduleResult.PERMISSION_REQUIRED, CheckInReminders.reschedule(app))
        assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
    }
}
