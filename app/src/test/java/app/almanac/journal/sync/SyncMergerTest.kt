package app.almanac.journal.sync

import app.almanac.journal.data.db.DirtyChannel
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.ink.InkColorToken
import app.almanac.journal.ink.InkFingerprint
import app.almanac.journal.ink.InkPoint
import app.almanac.journal.ink.InkStroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergerTest {
    @Test
    fun sanitizesTagsAndClampsTitleToMatchHubContract() {
        assertEquals(
            listOf("deep-work", "morning_walk", "q4-goals"),
            SyncMerger.sanitizeTags(listOf("  Deep Work  ", "#Q4 Goals!", "---morning_walk", "!!!", "")),
        )
        assertEquals(200, SyncMerger.sanitizeTitle("a".repeat(260)).length)
    }

    @Test
    fun smartMergesAppendOnlyTextAndTagUnionsWithoutConflict() {
        val base = EntryMergeSnapshot(
            entryDate = "2026-12-16",
            title = "Daily Log",
            bodyMarkdown = "Morning walk.",
            tags = listOf("health"),
            mood = "calm",
            energy = null,
            starred = false,
            aiVisible = true,
            authorType = EntryEntity.AUTHOR_HUMAN,
            authorName = null,
            referencedEntryIds = emptyList(),
            inkFingerprint = null,
            inkStrokeCount = 0,
            transcript = null,
            deletedAt = null,
        )
        val remote = base.copy(
            bodyMarkdown = "Morning walk.\n\nFinished review.",
            tags = listOf("health", "work"),
            energy = 4,
        )
        val local = base.copy(
            bodyMarkdown = "Morning walk.",
            tags = listOf("health", "android"),
            starred = true,
        )

        val outcome = SyncMerger.smartMergeOnPull(
            remote = remote,
            local = local,
            localDirty = setOf(DirtyChannel.TEXT, DirtyChannel.META),
            remoteDirty = setOf(DirtyChannel.TEXT, DirtyChannel.META),
        )
        assertTrue(outcome is SmartMergeOutcome.Merged)
        val merged = (outcome as SmartMergeOutcome.Merged).merged
        assertEquals("Morning walk.\n\nFinished review.", merged.bodyMarkdown)
        assertEquals(listOf("android", "health", "work"), merged.tags)
        assertEquals(4, merged.energy)
        assertTrue(merged.starred)
        assertEquals(setOf(DirtyChannel.META), outcome.localStillDirtyChannels)
    }

    @Test
    fun fallsBackToConflictOnDivergentBodyRewrites() {
        val base = EntryMergeSnapshot(
            entryDate = "2026-12-16",
            title = "Note",
            bodyMarkdown = "Original",
            tags = emptyList(),
            mood = null,
            energy = null,
            starred = false,
            aiVisible = true,
            authorType = EntryEntity.AUTHOR_HUMAN,
            authorName = null,
            referencedEntryIds = emptyList(),
            inkFingerprint = null,
            inkStrokeCount = 0,
            transcript = null,
            deletedAt = null,
        )
        val outcome = SyncMerger.smartMergeOnPull(
            remote = base.copy(bodyMarkdown = "Server rewrite A"),
            local = base.copy(bodyMarkdown = "Local rewrite B"),
            localDirty = setOf(DirtyChannel.TEXT),
            remoteDirty = setOf(DirtyChannel.TEXT),
        )
        assertTrue(outcome is SmartMergeOutcome.Conflict)
    }

    @Test
    fun inkFingerprintUsesJsonDecimalDoubleToAvoidFloat32HalfwayDivergence() {
        val stroke = InkStroke(
            id = "s1",
            colorToken = InkColorToken.INK,
            width = 3.5f,
            points = listOf(InkPoint(123.445f, 200.5f, 0.5f, 0)),
        )
        val canonical = InkFingerprint.compute(listOf(stroke))
        val legacyFloat32 = InkFingerprint.computeFloat32Legacy(listOf(stroke))
        assertEquals(64, canonical.length)
        assertEquals(64, legacyFloat32.length)
        // 123.445f widened to float32 double is 123.44499969... (rounds down to 12344),
        // whereas decimal-canonical ("123.445".toDouble()) rounds up to 12345 matching Node JSON.parse.
        assertNotEquals(canonical, legacyFloat32)
    }
}
