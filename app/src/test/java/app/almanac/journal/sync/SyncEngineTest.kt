package app.almanac.journal.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.almanac.journal.data.JournalRepository
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.DirtyChannel
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.ink.InkColorToken
import app.almanac.journal.ink.InkDocument
import app.almanac.journal.ink.InkFingerprint
import app.almanac.journal.ink.InkJson
import app.almanac.journal.ink.InkPoint
import app.almanac.journal.ink.InkStroke
import app.almanac.journal.security.SecureConfigStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncEngineTest {
    private lateinit var server: MockWebServer
    private lateinit var db: AlmanacDatabase
    private lateinit var repo: JournalRepository
    private lateinit var engine: SyncEngine

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AlmanacDatabase.buildInMemory(ctx)
        repo = JournalRepository(db)
        val store = SecureConfigStore.inMemory(server.url("/journal").toString(), "test-bearer-token-24-chars-ok", syncEnabled = true)
        engine = SyncEngine(db, repo, AlmanacApiClient(store, allowTestCleartext = true), store)
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
    }

    @Test
    fun uploadsInkBlobBeforePushAndVerifiesHashOnPull() = runTest {
        val localDoc = InkDocument(strokes = listOf(InkStroke("s1", InkColorToken.TEAL, 3f, listOf(InkPoint(10f, 20f, 0.5f, 0)))))
        val localFp = InkFingerprint.compute(localDoc.strokes)
        val localEntry = EntryEntity.newLocal("e-1", "2026-10-20", "Local", "Body", 1000L).copy(inkFingerprint = localFp, inkStrokeCount = 1)
        repo.upsertEntry(localEntry, emptyList(), localDoc, setOf(DirtyChannel.TEXT, DirtyChannel.INK, DirtyChannel.META))

        val remoteDoc = InkDocument(strokes = listOf(InkStroke("s2", InkColorToken.INK, 2f, listOf(InkPoint(50f, 60f, 0.5f, 0)))))
        val remoteFp = InkFingerprint.compute(remoteDoc.strokes)
        val remoteJson = InkJson.encodeToString(remoteDoc)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"fingerprint":"$localFp","strokeCount":1,"byteSize":120}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"ok":true,"results":[{"mutationId":"${db.syncDao().pendingOutbox().single().mutationId}","entity":"entry","id":"e-1","status":"applied","record":{"id":"e-1","entryDate":"2026-10-20","title":"Local","bodyMarkdown":"Body","tags":[],"mood":null,"energy":null,"starred":false,"aiVisible":true,"inkFingerprint":"$localFp","inkStrokeCount":1,"transcript":null,"conflictOfId":null,"revision":1,"syncSeq":10,"channelRevs":{"text":1,"ink":1,"transcript":1,"meta":1},"createdAt":"2026-10-20T00:00:01.000Z","updatedAt":"2026-10-20T00:00:01.000Z","deletedAt":null}}]}
                """.trimIndent(),
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"ok":true,"cursor":11,"hasMore":false,"serverTime":"2026-10-20T00:00:02.000Z","entries":[{"id":"e-2","entryDate":"2026-10-20","title":"Remote","bodyMarkdown":"Hello","tags":["work"],"mood":"focused","energy":4,"starred":true,"aiVisible":true,"inkFingerprint":"$remoteFp","inkStrokeCount":1,"transcript":null,"conflictOfId":null,"revision":1,"syncSeq":11,"channelRevs":{"text":1,"ink":1,"transcript":1,"meta":1},"createdAt":"2026-10-20T00:00:02.000Z","updatedAt":"2026-10-20T00:00:02.000Z","deletedAt":null}],"openLoops":[],"reviews":[],"proposals":[]}
                """.trimIndent(),
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(remoteJson))

        val outcome = engine.syncNow()
        assertTrue(outcome is SyncOutcome.Synced)
        assertTrue(db.syncDao().pendingOutbox().isEmpty())
        assertEquals(11L, db.syncDao().getSyncState()?.lastPullSeq)
        assertEquals(true, db.inkBlobDao().get(localFp)?.syncedToServer)
        assertEquals(remoteFp, db.inkBlobDao().get(remoteFp)?.fingerprint)
        assertEquals(true, db.entryDao().getRaw("e-2")?.starred)
    }

    @Test
    fun orthogonalMergeAndServerConflictCopyAreAppliedWithoutDataLoss() = runTest {
        val orig = EntryEntity.newLocal("e-1", "2026-10-20", "Draft", "Local edit", 1000L).copy(baseRevision = 1, serverRevision = 1)
        repo.upsertEntry(orig, emptyList(), null, setOf(DirtyChannel.TEXT))
        val mid = db.syncDao().pendingOutbox().single().mutationId

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"ok":true,"results":[{"mutationId":"$mid","entity":"entry","id":"e-1","status":"conflict_copy","record":{"id":"e-1","entryDate":"2026-10-20","title":"Draft","bodyMarkdown":"Web edit","tags":[],"mood":null,"energy":null,"starred":false,"aiVisible":true,"inkFingerprint":null,"inkStrokeCount":0,"transcript":null,"conflictOfId":null,"revision":2,"syncSeq":20,"channelRevs":{"text":2,"ink":1,"transcript":1,"meta":1},"createdAt":"2026-10-20T00:00:01.000Z","updatedAt":"2026-10-20T00:00:05.000Z","deletedAt":null},"conflictCopy":{"id":"e-1-copy","entryDate":"2026-10-20","title":"Draft (Conflict copy)","bodyMarkdown":"Local edit","tags":[],"mood":null,"energy":null,"starred":false,"aiVisible":true,"inkFingerprint":null,"inkStrokeCount":0,"transcript":null,"conflictOfId":"e-1","revision":1,"syncSeq":21,"channelRevs":{"text":1,"ink":1,"transcript":1,"meta":1},"createdAt":"2026-10-20T00:00:06.000Z","updatedAt":"2026-10-20T00:00:06.000Z","deletedAt":null}}]}
                """.trimIndent(),
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"cursor":21,"hasMore":false,"serverTime":"2026-10-20T00:00:06.000Z","entries":[],"openLoops":[],"reviews":[],"proposals":[]}"""))

        val outcome = engine.syncNow() as SyncOutcome.Synced
        assertEquals(1, outcome.conflicts)
        assertEquals("Web edit", db.entryDao().getRaw("e-1")?.bodyMd)
        val copy = db.entryDao().getRaw("e-1-copy")!!
        assertEquals("Local edit", copy.bodyMd)
        assertEquals("e-1", copy.conflictOfId)
        assertEquals("CONFLICT", copy.syncState)
    }

    @Test
    fun pullRejectsCorruptedInkBlobWithMismatchedFingerprint() = runTest {
        val doc = InkDocument(strokes = listOf(InkStroke("s1", InkColorToken.INK, 2f, listOf(InkPoint(10f, 10f, 0.5f, 0)))))
        val expectedFp = InkFingerprint.compute(doc.strokes)
        val tamperedDoc = InkDocument(strokes = listOf(InkStroke("s1", InkColorToken.CRIMSON, 2f, listOf(InkPoint(10f, 10f, 0.5f, 0)))))

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {"ok":true,"cursor":5,"hasMore":false,"serverTime":"2026-10-20T00:00:02.000Z","entries":[{"id":"e-bad","entryDate":"2026-10-20","title":"Bad","bodyMarkdown":"","tags":[],"mood":null,"energy":null,"starred":false,"aiVisible":true,"inkFingerprint":"$expectedFp","inkStrokeCount":1,"transcript":null,"conflictOfId":null,"revision":1,"syncSeq":5,"channelRevs":{"text":1,"ink":1,"transcript":1,"meta":1},"createdAt":"2026-10-20T00:00:02.000Z","updatedAt":"2026-10-20T00:00:02.000Z","deletedAt":null}],"openLoops":[],"reviews":[],"proposals":[]}
                """.trimIndent(),
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(InkJson.encodeToString(tamperedDoc)))

        val outcome = engine.syncNow()
        assertTrue(outcome is SyncOutcome.TransientError)
        assertNull(db.inkBlobDao().get(expectedFp))
        assertEquals(0L, db.syncDao().getSyncState()?.lastPullSeq ?: 0L)
    }

    @Test
    fun unauthorized401StopsWithoutDroppingOutbox() = runTest {
        val entry = EntryEntity.newLocal("e-1", "2026-10-20", "Note", "Keep me", 1000L)
        repo.upsertEntry(entry, emptyList(), null, setOf(DirtyChannel.TEXT))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"ok":false,"error":{"code":"unauthorized","message":"Invalid token"}}"""))

        val outcome = engine.syncNow()
        assertEquals(SyncOutcome.AuthFailed, outcome)
        assertEquals(1, db.syncDao().pendingOutbox().size)
    }
}
