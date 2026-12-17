package app.almanac.journal.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import app.almanac.journal.ink.InkDocument
import java.util.UUID

enum class DirtyChannel(val wire: String) {
    TEXT("text"),
    INK("ink"),
    TRANSCRIPT("transcript"),
    META("meta"),
    ;

    companion object {
        fun parseCsv(csv: String): Set<DirtyChannel> =
            csv.split(',')
                .mapNotNull { token -> entries.firstOrNull { it.wire == token.trim() } }
                .toSet()

        fun formatCsv(channels: Set<DirtyChannel>): String =
            entries.filter { it in channels }.joinToString(",") { it.wire }
    }
}

@Entity(
    tableName = "entries",
    indices = [
        Index(value = ["date"]),
        Index(value = ["authorType", "date"]),
    ],
)
data class EntryEntity(
    @PrimaryKey val id: String,
    val date: String,
    val title: String,
    val bodyMd: String,
    val inkFingerprint: String? = null,
    val inkStrokeCount: Int = 0,
    val transcriptText: String? = null,
    val transcriptFingerprint: String? = null,
    val transcriptLang: String = "en-US",
    val transcriptEngine: String = "manual",
    val transcriptEdited: Boolean = false,
    val transcriptUpdatedAt: Long? = null,
    val mood: String? = null,
    val energy: Int? = null,
    val starred: Boolean = false,
    val aiVisible: Boolean = true,
    val authorType: String = AUTHOR_HUMAN,
    val authorName: String? = null,
    val referencedEntryIdsJson: String = "[]",
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val serverRevision: Long = 0,
    val baseRevision: Long = 0,
    val dirtyChannels: String = "",
    val syncState: String = SYNC_PENDING_UPSERT,
    val conflictOfId: String? = null,
    val textRev: Int = 1,
    val inkRev: Int = 1,
    val transcriptRev: Int = 1,
    val metaRev: Int = 1,
) {
    val isAiEntry: Boolean
        get() = authorType == AUTHOR_AI

    val transcriptStatus: String
        get() = when {
            inkFingerprint == null || transcriptText == null -> "none"
            transcriptFingerprint == inkFingerprint -> "fresh"
            else -> "stale"
        }

    companion object {
        const val AUTHOR_HUMAN = "human"
        const val AUTHOR_AI = "ai"

        const val SYNC_SYNCED = "SYNCED"
        const val SYNC_PENDING_UPSERT = "PENDING_UPSERT"
        const val SYNC_PENDING_DELETE = "PENDING_DELETE"
        const val SYNC_CONFLICT = "CONFLICT"

        fun newLocal(
            id: String = UUID.randomUUID().toString(),
            date: String,
            title: String,
            bodyMd: String,
            nowMs: Long = System.currentTimeMillis(),
            authorType: String = AUTHOR_HUMAN,
            authorName: String? = null,
            referencedEntryIdsJson: String = "[]",
        ): EntryEntity = EntryEntity(
            id = id,
            date = date,
            title = title,
            bodyMd = bodyMd,
            authorType = authorType,
            authorName = authorName,
            referencedEntryIdsJson = referencedEntryIdsJson,
            createdAt = nowMs,
            updatedAt = nowMs,
        )
    }
}

@Entity(
    tableName = "entry_tags",
    primaryKeys = ["entryId", "tag"],
    indices = [Index(value = ["tag"])],
)
data class EntryTagEntity(
    val entryId: String,
    val tag: String,
)

data class EntryWithTags(
    @Embedded val entry: EntryEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "entryId",
        entity = EntryTagEntity::class,
        projection = ["tag"],
    )
    val tags: List<String>,
)

data class EntryWithInk(
    val entry: EntryEntity,
    val tags: List<String>,
    val inkDocument: InkDocument?,
)

data class EntrySearchResult(
    val entry: EntryEntity,
    val tags: List<String>,
    val snippet: String,
)

@Entity(tableName = "ink_blobs")
data class InkBlobEntity(
    @PrimaryKey val fingerprint: String,
    val payloadJson: String,
    val byteSize: Int,
    val strokeCount: Int,
    val syncedToServer: Boolean,
    val createdAt: Long,
)

@Entity(tableName = "open_loops")
data class OpenLoopEntity(
    @PrimaryKey val id: String,
    val sourceEntryId: String?,
    val quote: String,
    val title: String,
    val status: String,
    val revisitDate: String?,
    val resolvedByEntryId: String?,
    val resolutionNote: String?,
    val revision: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
    val syncState: String = EntryEntity.SYNC_PENDING_UPSERT,
)

@Entity(tableName = "reviews")
data class ReviewEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val periodKey: String,
    val status: String,
    val title: String,
    val bodyMarkdown: String,
    val citedEntryIdsJson: String = "[]",
    val focusIntentionsJson: String = "[]",
    val conflictOfId: String? = null,
    val revision: Long = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: String = EntryEntity.SYNC_PENDING_UPSERT,
)

@Entity(tableName = "proposals")
data class ProposalEntity(
    @PrimaryKey val id: String,
    val summary: String,
    val rationale: String?,
    val changesJson: String,
    val status: String,
    val source: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "sync_outbox",
    indices = [Index(value = ["entityType", "entityId"], unique = true)],
)
data class SyncOutboxEntity(
    @PrimaryKey val mutationId: String,
    val entityType: String,
    val entityId: String,
    val changedChannels: String,
    val payloadJson: String,
    val createdAt: Long,
    val attempts: Int = 0,
    val lastError: String? = null,
)

@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val id: Int = 1,
    val lastPullSeq: Long = 0,
    val lastSyncedAt: Long? = null,
    val lastError: String? = null,
)

enum class SoulDirtyChannel(val wire: String) {
    CONTENT("content"),
    META("meta"),
    ;

    companion object {
        fun parseCsv(csv: String): Set<SoulDirtyChannel> =
            csv.split(',')
                .mapNotNull { token -> entries.firstOrNull { it.wire == token.trim() } }
                .toSet()

        fun formatCsv(channels: Set<SoulDirtyChannel>): String =
            entries.filter { it in channels }.joinToString(",") { it.wire }
    }
}

@Entity(
    tableName = "soul_records",
    indices = [
        Index(value = ["domain", "scope"]),
        Index(value = ["pinned"]),
    ],
)
data class SoulRecordEntity(
    @PrimaryKey val id: String,
    val domain: String,
    val kind: String,
    val scope: String = "personal",
    val title: String,
    val summary: String = "",
    val bodyMarkdown: String = "",
    val attributesJson: String = "{}",
    val tagsJson: String = "[]",
    val status: String = "active",
    val confidence: String = "self",
    val pinned: Boolean = false,
    val aiVisibility: String = "public_to_ai",
    val effectiveFrom: String? = null,
    val effectiveTo: String? = null,
    val conflictOfId: String? = null,
    val contentRev: Int = 1,
    val metaRev: Int = 1,
    val serverRevision: Long = 0,
    val baseRevision: Long = 0,
    val dirtyChannels: String = "",
    val syncState: String = EntryEntity.SYNC_PENDING_UPSERT,
    val source: String = "android",
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Entity(
    tableName = "external_links",
    indices = [
        Index(value = ["sourceType", "sourceId"]),
        Index(value = ["app", "entityType"]),
    ],
)
data class ExternalLinkEntity(
    @PrimaryKey val id: String,
    val sourceType: String,
    val sourceId: String,
    val app: String,
    val entityType: String,
    val externalId: String,
    val relation: String = "related",
    val label: String,
    val urlPath: String = "",
    val metadataJson: String = "{}",
    val notes: String = "",
    val revision: Long = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: String = EntryEntity.SYNC_PENDING_UPSERT,
)

@Entity(tableName = "vault_keyring")
data class VaultKeyringEntity(
    @PrimaryKey val id: Int = 1,
    val version: Int = 1,
    val kdf: String = "pbkdf2-sha256",
    val kdfIterations: Int = 310_000,
    val saltB64: String,
    val wrappedVmkB64: String,
    val vmkNonceB64: String,
    val keyCheckB64: String,
    val keyCheckNonceB64: String,
    val recoverySaltB64: String,
    val recoveryWrappedVmkB64: String,
    val recoveryNonceB64: String,
    val revision: Long = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: String = EntryEntity.SYNC_PENDING_UPSERT,
)

@Entity(
    tableName = "vault_items",
    indices = [Index(value = ["category"])],
)
data class VaultItemEntity(
    @PrimaryKey val id: String,
    val category: String,
    val scope: String = "personal",
    val starred: Boolean = false,
    val expiresOn: String? = null,
    val encryptedEnvelopeJson: String,
    val attachmentFingerprintsJson: String = "[]",
    val conflictOfId: String? = null,
    val revision: Long = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: String = EntryEntity.SYNC_PENDING_UPSERT,
)

@Entity(tableName = "vault_blobs")
data class VaultBlobEntity(
    @PrimaryKey val sha256: String,
    val localPath: String,
    val byteSize: Int,
    val syncedToServer: Boolean,
    val createdAt: Long,
)

@Entity(tableName = "connector_snapshots")
data class ConnectorSnapshotEntity(
    @PrimaryKey val app: String,
    val status: String,
    val summaryJson: String,
    val errorMessage: String? = null,
    val fetchedAt: Long,
    val updatedAt: Long,
)
