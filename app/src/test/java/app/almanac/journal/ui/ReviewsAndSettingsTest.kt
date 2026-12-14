package app.almanac.journal.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.almanac.journal.data.JournalRepository
import app.almanac.journal.data.MarkdownExporter
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.data.db.EntryWithTags
import app.almanac.journal.data.db.ProposalEntity
import app.almanac.journal.security.SecureConfigStore
import app.almanac.journal.sync.AlmanacApiClient
import app.almanac.journal.sync.SyncEngine
import app.almanac.journal.ui.reviews.ReviewsViewModel
import app.almanac.journal.ui.settings.ConnectionStatus
import app.almanac.journal.ui.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ReviewsAndSettingsTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var server: MockWebServer
    private lateinit var db: AlmanacDatabase
    private lateinit var repo: JournalRepository
    private lateinit var store: SecureConfigStore
    private lateinit var api: AlmanacApiClient
    private lateinit var engine: SyncEngine

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        server = MockWebServer().apply { start() }
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = AlmanacDatabase.buildInMemory(ctx, executor = testDispatcher.asExecutor())
        repo = JournalRepository(db)
        store = SecureConfigStore.inMemory(server.url("/journal").toString(), "test-bearer-token-24-chars-ok", syncEnabled = true)
        api = AlmanacApiClient(store, allowTestCleartext = true, ioDispatcher = testDispatcher)
        engine = SyncEngine(db, repo, api, store)
    }

    @After
    fun tearDown() {
        db.close()
        server.shutdown()
        Dispatchers.resetMain()
    }

    @Test
    fun applyProposalCallsCanonicalEndpointAndTriggersSync() = runTest(testDispatcher) {
        db.proposalDao().upsertAll(
            listOf(
                ProposalEntity("p-1", "Track 2 open loops", "From weekly notes", "[]", "pending", "assistant", 100L, 100L),
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"cursor":1,"hasMore":false,"serverTime":"2026-10-20T00:00:00.000Z","entries":[],"openLoops":[],"reviews":[],"proposals":[]}"""))

        val vm = ReviewsViewModel(repo, db, api, engine, store)
        vm.applyProposal("p-1")
        advanceUntilIdle()

        val req = server.takeRequest()
        assertEquals("/journal/api/v3/proposals/p-1/apply", req.path)
        assertEquals("applied", db.proposalDao().get("p-1")?.status)
    }

    @Test
    fun testConnectionChecksHealthAndAuthStatusAndExportNotesStaleTranscript() = runTest(testDispatcher) {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"status":"ready","version":3}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"ok":false,"error":{"code":"unauthorized","message":"Bad token"}}"""))

        val vm = SettingsViewModel(ApplicationProvider.getApplicationContext(), repo, db, api, engine, store)
        vm.testConnection()
        advanceUntilIdle()
        assertEquals(ConnectionStatus.AuthFailed, vm.uiState.value.connectionStatus)

        val staleEntry = EntryWithTags(
            entry = EntryEntity.newLocal("e-1", "2026-10-20", "Ink day", "Typed prose", 100L)
                .copy(inkFingerprint = "a".repeat(64), inkStrokeCount = 2, transcriptText = "Draft text", transcriptFingerprint = "b".repeat(64)),
            tags = listOf("sketch"),
        )
        val md = MarkdownExporter.export(listOf(staleEntry))
        assertTrue(md.contains("Typed prose"))
        assertTrue(md.contains("STALE"))
    }
}
