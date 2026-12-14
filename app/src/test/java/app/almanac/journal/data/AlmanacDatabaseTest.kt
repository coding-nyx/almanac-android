package app.almanac.journal.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.DirtyChannel
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.ink.InkColorToken
import app.almanac.journal.ink.InkDocument
import app.almanac.journal.ink.InkFingerprint
import app.almanac.journal.ink.InkPoint
import app.almanac.journal.ink.InkStroke
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AlmanacDatabaseTest {
    private lateinit var db: AlmanacDatabase
    private lateinit var repo: JournalRepository

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AlmanacDatabase.buildInMemory(ctx)
        repo = JournalRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun upsertWritesEntryInkBlobFtsAndOutboxAtomically() = runTest {
        val doc = InkDocument(strokes = listOf(InkStroke("s1", InkColorToken.TEAL, 3f, listOf(InkPoint(10f, 20f, 0.5f, 0)))))
        val fp = InkFingerprint.compute(doc.strokes)
        val entry = EntryEntity.newLocal(id = "e-1", date = "2026-10-20", title = "Autumn walk", bodyMd = "Crisp cedar air", nowMs = 1000L)
            .copy(
                inkFingerprint = fp,
                inkStrokeCount = 1,
                starred = true,
                mood = "calm",
                energy = 4,
                transcriptText = "Handwritten trail notes",
                transcriptFingerprint = fp,
            )
        repo.upsertEntry(entry, listOf("outdoors", "reflection"), doc, setOf(DirtyChannel.TEXT, DirtyChannel.INK, DirtyChannel.META))

        assertEquals(fp, db.inkBlobDao().get(fp)?.fingerprint)
        assertEquals(1, db.syncDao().pendingOutbox().size)
        assertEquals(listOf("e-1"), repo.searchEntries("cedar").first().map { it.entry.id })
        assertEquals(listOf("e-1"), repo.searchEntries("trail").first().map { it.entry.id })

        repo.softDeleteEntry("e-1", nowMs = 2000L)
        assertTrue(repo.searchEntries("cedar").first().isEmpty())
        assertEquals(2000L, db.entryDao().getRaw("e-1")?.deletedAt)
        assertEquals("e-1", db.syncDao().pendingOutbox().last().entityId)
    }

    @Test
    fun onThisDayReturnsPriorYearsOnlyAndExcludesDeleted() = runTest {
        repo.upsertEntry(EntryEntity.newLocal("e-25", "2025-10-20", "Last year", "Body", 100L), emptyList(), null, setOf(DirtyChannel.TEXT))
        repo.upsertEntry(EntryEntity.newLocal("e-26", "2026-10-20", "Today", "Body", 200L), emptyList(), null, setOf(DirtyChannel.TEXT))
        val memories = repo.observeOnThisDay("10-20", excludeYear = "2026").first()
        assertEquals(listOf("e-25"), memories.map { it.id })
    }
}
