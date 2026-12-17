package app.almanac.journal.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.ExternalLinkEntity
import app.almanac.journal.data.db.SoulDirtyChannel
import app.almanac.journal.data.db.SoulRecordEntity
import app.almanac.journal.vault.VaultField
import app.almanac.journal.vault.VaultItemPlaintext
import app.almanac.journal.vault.VaultSessionManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SoulVaultDatabaseTest {
    private lateinit var ctx: Context
    private lateinit var db: AlmanacDatabase
    private lateinit var soulRepo: SoulRepository
    private lateinit var session: VaultSessionManager
    private lateinit var vaultRepo: VaultRepository

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = AlmanacDatabase.buildInMemory(ctx)
        soulRepo = SoulRepository(db)
        session = VaultSessionManager(context = null)
        vaultRepo = VaultRepository(ctx, db, session)
    }

    @After
    fun tearDown() {
        session.lock()
        db.close()
    }

    @Test
    fun soulUpsertCoalescesOutboxIndexesFtsAndCompilesSoulMdWithPrivacyGates() = runTest {
        val pub = SoulRecordEntity(
            id = "s-1",
            domain = SoulDomains.IDENTITY,
            kind = "principle",
            scope = "shared",
            title = "Write clearly",
            summary = "Clarity beats verbosity",
            bodyMarkdown = "PublicBodyAlpha",
            pinned = true,
            aiVisibility = "public_to_ai",
            createdAt = 100L,
            updatedAt = 100L,
        )
        val sumOnly = SoulRecordEntity(
            id = "s-2",
            domain = SoulDomains.PEOPLE,
            kind = "person",
            scope = "personal",
            title = "Asha",
            summary = "Sister in Bengaluru",
            bodyMarkdown = "SummaryOnlySecretBody",
            aiVisibility = "summary_only",
            createdAt = 200L,
            updatedAt = 200L,
        )
        val priv = SoulRecordEntity(
            id = "s-3",
            domain = SoulDomains.HEALTH,
            kind = "medical_note",
            scope = "personal",
            title = "Private Checkup",
            summary = "PrivateHiddenSummary",
            bodyMarkdown = "PrivateHiddenBody",
            aiVisibility = "private",
            createdAt = 300L,
            updatedAt = 300L,
        )

        soulRepo.upsertRecord(pub, setOf(SoulDirtyChannel.CONTENT))
        soulRepo.upsertRecord(pub.copy(pinned = true, updatedAt = 150L), setOf(SoulDirtyChannel.META))
        soulRepo.upsertRecord(sumOnly)
        soulRepo.upsertRecord(priv)

        // Coalesced outbox entry for s-1 contains both content & meta
        val outboxS1 = db.syncDao().findOutbox("soul_record", "s-1")
        assertEquals("content,meta", outboxS1?.changedChannels)

        // FTS5 search finds matching record
        val hits = soulRepo.searchRecords("Clarity").first()
        assertEquals(listOf("s-1"), hits.map { it.id })

        // Attach Sapphire link (default relation = "related") and typed relation ("promotes_to")
        soulRepo.upsertExternalLink(
            ExternalLinkEntity(
                id = "l-1",
                sourceType = "soul_record",
                sourceId = "s-1",
                app = "sapphire",
                entityType = "project",
                externalId = "proj-1",
                label = "Almanac Core",
                createdAt = 400L,
                updatedAt = 400L,
            ),
        )
        soulRepo.upsertExternalLink(
            ExternalLinkEntity(
                id = "l-2",
                sourceType = "open_loop",
                sourceId = "loop-1",
                app = "sapphire",
                entityType = "work_item",
                externalId = "SAP-42",
                relation = "promotes_to",
                label = "Ship Ecosystem Sync",
                createdAt = 410L,
                updatedAt = 410L,
            ),
        )
        assertEquals("related", db.externalLinkDao().get("l-1")?.relation)
        assertEquals("promotes_to", db.externalLinkDao().get("l-2")?.relation)

        val md = soulRepo.compileSoulMarkdown(
            records = db.soulRecordDao().getAllActive(),
            links = soulRepo.observeAllLinks().first(),
            scope = "all",
            includePrivate = false,
        )
        assertTrue(md.contains("PublicBodyAlpha"))
        assertTrue(md.contains("Sister in Bengaluru"))
        assertTrue(md.contains("[sapphire:project] Almanac Core"))
        assertFalse(md.contains("SummaryOnlySecretBody"))
        assertFalse(md.contains("PrivateHiddenSummary"))
    }

    @Test
    fun vaultStoresZeroPlaintextInSqliteAndRoundTripsAttachments() = runTest {
        val recoveryKey = vaultRepo.setupVault("very-strong-passphrase-123")
        assertTrue(recoveryKey.length >= 32)
        assertTrue(session.state.value.isUnlocked)

        val secretFile = "TOP-SECRET-INSURANCE-PDF".toByteArray(Charsets.UTF_8)
        val attRef = vaultRepo.storeEncryptedAttachment("policy.pdf", "application/pdf", secretFile)

        val saved = vaultRepo.saveItem(
            category = "insurance",
            scope = "personal",
            starred = true,
            expiresOn = "2028-01-01",
            plaintext = VaultItemPlaintext(
                title = "Health Insurance",
                issuer = "Star Health",
                identifier = "POL-99887766",
                fields = listOf(VaultField("Claim Helpline", "1800-111-222", sensitive = false)),
                notesMarkdown = "Family floater policy",
                attachments = listOf(attRef),
            ),
        )

        // Verify zero plaintext exists in the raw SQLite row
        val raw = db.vaultDao().getItem(saved.id)!!
        assertFalse(raw.encryptedEnvelopeJson.contains("POL-99887766"))
        assertFalse(raw.encryptedEnvelopeJson.contains("Health Insurance"))
        assertFalse(raw.encryptedEnvelopeJson.contains("policy.pdf"))

        // Lock & unlock via recovery key, then decrypt item & attachment
        session.lock()
        assertTrue(vaultRepo.unlockWithRecoveryKey(recoveryKey))
        val decrypted = vaultRepo.decryptItems(listOf(raw)).single()
        assertEquals("POL-99887766", decrypted.plaintext?.identifier)
        val recoveredFile = vaultRepo.readDecryptedAttachment(decrypted.plaintext!!.attachments.single())
        assertArrayEquals(secretFile, recoveredFile)
    }
}
