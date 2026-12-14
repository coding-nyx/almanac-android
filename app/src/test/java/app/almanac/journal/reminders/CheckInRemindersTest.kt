package app.almanac.journal.reminders

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class CheckInRemindersTest {
    @Test
    fun dstSpringForwardAndFallBackNeverSkipOrDuplicateDay() {
        val ny = ZoneId.of("America/New_York")
        val springBefore = ZonedDateTime.of(2026, 3, 7, 21, 0, 0, 0, ny)
        val springNext = CheckInReminders.nextTrigger(springBefore, hour = 20, minute = 0)
        assertEquals(LocalDate.of(2026, 3, 8), springNext.toLocalDate())
        assertEquals(20, springNext.hour)

        val fallBefore = ZonedDateTime.of(2026, 10, 31, 21, 0, 0, 0, ny)
        val fallNext = CheckInReminders.nextTrigger(fallBefore, hour = 20, minute = 0)
        assertEquals(LocalDate.of(2026, 11, 1), fallNext.toLocalDate())
        assertEquals(20, fallNext.hour)
    }

    @Test
    fun deliveredNotificationContainsZeroJournalContentAndIsPrivate() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(ctx).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        CheckInReminders.save(ctx, enabled = true, hour = 20, minute = 30)
        CheckInReminders.deliver(ctx, Intent(CheckInReminders.ACTION_CHECK_IN))
        val nm = shadowOf(ctx.getSystemService(NotificationManager::class.java))
        val notification = nm.allNotifications.single()
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertTrue((notification.flags and Notification.FLAG_LOCAL_ONLY) != 0)
        val title = notification.extras.getString(Notification.EXTRA_TITLE) ?: ""
        assertEquals("Almanac", title)
    }
}
