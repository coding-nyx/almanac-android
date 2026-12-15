package app.almanac.journal.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.almanac.journal.data.JournalRepository
import app.almanac.journal.data.SoulDomains
import app.almanac.journal.data.SoulRepository
import app.almanac.journal.data.VaultRepository
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.data.db.SoulRecordEntity
import app.almanac.journal.security.SecureConfigStore
import app.almanac.journal.vault.VaultItemPlaintext
import app.almanac.journal.vault.VaultSessionManager
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncEngineSoulVaultTest {
    private lateinit var ctx: Context
    private lateinit var db: AlmanacDatabase
    private lateinit var server: MockWebServer
    private lateinit var session: VaultSessionManager

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = AlmanacDatabase.buildInMemory(ctx)
        session = VaultSessionManager(context = null)
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        session.lock()
        server.shutdown()
        db.close()
    }

    @Test
    fun uploadsEncryptedVaultBlobBeforePushingAndPullsConnectorSnapshots() = runTest {
        val soulRepo = SoulRepository(db)
        val vaultRepo = VaultRepository(ctx, db, session)
        val journalRepo = JournalRepository(db)

        val now = System.currentTimeMillis()
        soulRepo.upsertRecord(
            SoulRecordEntity(
                id = "11111111-1111-4111-8111-111111111111",
                domain = SoulDomains.CAREER,
                kind = "role",
                scope = "professional",
                title = "Staff Engineer",
                summary = "Android & Systems",
                createdAt = now,
                updatedAt = now,
            ),
        )
        vaultRepo.setupVault("strong-sync-pass-123")
        val att = vaultRepo.storeEncryptedAttachment("pan.pdf", "application/pdf", "PAN-PDF".toByteArray())
        val vItem = vaultRepo.saveItem(
            id = "22222222-2222-4222-8222-222222222222",
            category = "gov_id",
            plaintext = VaultItemPlaintext(title = "PAN Card", identifier = "ABCDE1234F", attachments = listOf(att)),
        )

        val seenPaths = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                seenPaths += "${request.method} $path"
                return when {
                    path.startsWith("/api/v3/vault/blobs/") && request.method == "PUT" -> {
                        val sha = path.substringAfterLast("/")
                        MockResponse().setBody("""{"ok":true,"sha256":"$sha","byteSize":${request.bodySize},"existing":false}""")
                    }
                    path == "/api/v3/sync/push" -> {
                        val req = SyncJson.decodeFromString<SyncPushRequestDto>(request.body.readUtf8())
                        val resultsJson = req.mutations.joinToString(",") { m ->
                            """{"mutationId":"${m.mutationId}","entity":"${m.entity}","id":"${m.id}","status":"applied"}"""
                        }
                        MockResponse().setBody("""{"ok":true,"results":[$resultsJson]}""")
                    }
                    path.startsWith("/api/v3/sync/pull") -> {
                        val ts = IsoTime.toIsoUtc(now)
                        MockResponse().setBody(
                            """
                            {
                              "ok": true,
                              "cursor": 10,
                              "hasMore": false,
                              "serverTime": "$ts",
                              "entries": [],
                              "openLoops": [],
                              "reviews": [],
                              "proposals": [],
                              "soulRecords": [],
                              "externalLinks": [],
                              "vaultKeyring": null,
                              "vaultItems": [],
                              "connectorSnapshots": [
                                {
                                  "app": "sapphire",
                                  "status": "ok",
                                  "summary": {"projectsCount": 3, "openItemsCount": 12, "recentMeetingsCount": 2},
                                  "errorMessage": null,
                                  "fetchedAt": "$ts",
                                  "syncSeq": 9,
                                  "updatedAt": "$ts"
                                },
                                {
                                  "app": "tally",
                                  "status": "ok",
                                  "summary": {"currency": "INR", "netWorthMinor": 150000000, "accountsCount": 5, "activeSubscriptionsCount": 4},
                                  "errorMessage": null,
                                  "fetchedAt": "$ts",
                                  "syncSeq": 10,
                                  "updatedAt": "$ts"
                                }
                              ]
                            }
                            """.trimIndent(),
                        )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val config = SecureConfigStore.inMemory(
            hubBaseUrl = server.url("/").toString(),
            bearerToken = "test-token-12345678901234567890",
            syncEnabled = true,
        )
        val api = AlmanacApiClient(configStore = config, allowTestCleartext = true)
        val engine = SyncEngine(db, journalRepo, api, config)

        val outcome = engine.syncNow()
        assertTrue("Expected Synced, got $outcome", outcome is SyncOutcome.Synced)
        val synced = outcome as SyncOutcome.Synced
        assertEquals(3, synced.pushed) // soul_record + vault_keyring + vault_item
        assertEquals(2, synced.pulled) // sapphire + tally snapshots

        // Vault blob PUT happened BEFORE /api/v3/sync/push
        val blobIdx = seenPaths.indexOfFirst { it.startsWith("PUT /api/v3/vault/blobs/${att.sha256}") }
        val pushIdx = seenPaths.indexOfFirst { it == "POST /api/v3/sync/push" }
        assertTrue("Expected blob PUT before push: $seenPaths", blobIdx in 0 until pushIdx)
        assertTrue(db.vaultDao().getBlob(att.sha256)?.syncedToServer == true)

        // Snapshots persisted locally for offline viewing
        assertNotNull(db.connectorSnapshotDao().get("sapphire"))
        assertNotNull(db.connectorSnapshotDao().get("tally"))
        assertEquals(0, db.syncDao().pendingOutbox().size)
        assertEquals(EntryEntity.SYNC_PENDING_UPSERT, db.vaultDao().getItem(vItem.id)?.syncState) // server response omitted record field in mock
    }
}
