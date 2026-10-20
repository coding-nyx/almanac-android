package app.papertrail.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class CheckInScheduleTest {
    @Test fun todayBeforeTimeOtherwiseTomorrowIncludingExactMinute() {
        val utc = ZoneId.of("UTC")
        assertEquals(Instant.parse("2026-10-20T20:00:00Z"),
            CheckInReminders.nextTrigger(Instant.parse("2026-10-20T19:59:59Z"), 20, 0, utc))
        assertEquals(Instant.parse("2026-10-21T20:00:00Z"),
            CheckInReminders.nextTrigger(Instant.parse("2026-10-20T20:00:00Z"), 20, 0, utc))
        assertEquals(Instant.parse("2027-01-01T00:00:00Z"),
            CheckInReminders.nextTrigger(Instant.parse("2026-12-31T23:59:59Z"), 0, 0, utc))
    }

    @Test fun springGapAdvancesByGapAndNextDayReturnsToChosenTime() {
        val zone = ZoneId.of("America/New_York")
        val gap = CheckInReminders.nextTrigger(Instant.parse("2026-03-08T05:00:00Z"), 2, 30, zone)
        assertEquals(Instant.parse("2026-03-08T07:30:00Z"), gap)
        assertEquals(3, gap.atZone(zone).hour)
        val next = CheckInReminders.nextTrigger(gap, 2, 30, zone)
        assertEquals(Instant.parse("2026-03-09T06:30:00Z"), next)
        assertEquals(2, next.atZone(zone).hour)
    }

    @Test fun fallOverlapUsesFirstOccurrenceAndNeverFiresTwiceThatDay() {
        val zone = ZoneId.of("America/New_York")
        assertEquals(Instant.parse("2026-11-01T05:30:00Z"),
            CheckInReminders.nextTrigger(Instant.parse("2026-11-01T04:00:00Z"), 1, 30, zone))
        assertEquals(Instant.parse("2026-11-02T06:30:00Z"),
            CheckInReminders.nextTrigger(Instant.parse("2026-11-01T05:31:00Z"), 1, 30, zone))
    }

    @Test fun localEveningTimeRemainsStableAcrossShortAndLongDays() {
        val zone = ZoneId.of("America/New_York")
        val beforeSpring = Instant.parse("2026-03-08T01:00:00Z")
        val afterSpring = CheckInReminders.nextTrigger(beforeSpring, 20, 0, zone)
        assertEquals(23, Duration.between(beforeSpring, afterSpring).toHours())
        assertEquals(20, afterSpring.atZone(zone).hour)
        val beforeFall = Instant.parse("2026-11-01T00:00:00Z")
        val afterFall = CheckInReminders.nextTrigger(beforeFall, 20, 0, zone)
        assertEquals(25, Duration.between(beforeFall, afterFall).toHours())
        assertEquals(20, afterFall.atZone(zone).hour)
    }

    @Test fun timezoneChangeUsesCurrentZoneIncludingFractionalOffsets() {
        val now = Instant.parse("2026-10-20T10:00:00Z")
        assertEquals(Instant.parse("2026-10-20T14:15:00Z"),
            CheckInReminders.nextTrigger(now, 20, 0, ZoneId.of("Asia/Kathmandu")))
        assertEquals(Instant.parse("2026-10-21T03:00:00Z"),
            CheckInReminders.nextTrigger(now, 20, 0, ZoneId.of("America/Los_Angeles")))
    }

    @Test fun previouslyDeliveredLocalDateIsSkippedAfterClockMovesBack() {
        val now = Instant.parse("2026-10-20T17:00:00Z")
        assertEquals(Instant.parse("2026-10-21T20:00:00Z"),
            CheckInReminders.nextTrigger(now, 20, 0, ZoneId.of("UTC"), LocalDate.of(2026, 10, 20)))
    }

    @Test fun dateLineSkipStillProducesFutureInstant() {
        val now = Instant.parse("2011-12-30T09:59:59Z")
        val next = CheckInReminders.nextTrigger(now, 20, 0, ZoneId.of("Pacific/Apia"))
        assertTrue(next.isAfter(now))
        assertEquals(20, next.atZone(ZoneId.of("Pacific/Apia")).hour)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidTimeCannotBeSaved() {
        CheckInReminders.Settings(true, 24, 0)
    }
}
