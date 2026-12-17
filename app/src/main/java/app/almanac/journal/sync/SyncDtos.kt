package app.almanac.journal.sync

import app.almanac.journal.vault.VaultEncryptedEnvelope
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.format.DateTimeFormatter

val SyncJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

object IsoTime {
    fun toIsoUtc(epochMs: Long): String =
        DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(epochMs))

    fun fromIsoUtc(iso: String): Long =
        Instant.parse(iso).toEpochMilli()
}

@Serializable
data class TranscriptDto(
    val text: String,
    val engine: String,
    val language: String,
    val editedByUser: Boolean,
    val inkFingerprint: String,
    val updatedAt: String,
)

@Serializable
data class ChannelRevsDto(
    val text: Int = 1,
    val ink: Int = 1,
    val transcript: Int = 1,
    val meta: Int = 1,
)

@Serializable
data class SyncEntryDto(
    val id: String,
    val entryDate: String,
    val title: String,
    val bodyMarkdown: String,
    val tags: List<String> = emptyList(),
    val mood: String? = null,
    val energy: Int? = null,
    val starred: Boolean = false,
    val aiVisible: Boolean = true,
    val authorType: String = "human",
    val authorName: String? = null,
    val referencedEntryIds: List<String> = emptyList(),
    val source: String = "web",
    val inkFingerprint: String? = null,
    val inkStrokeCount: Int = 0,
    val transcript: TranscriptDto? = null,
    val conflictOfId: String? = null,
    val revision: Long = 1,
    val syncSeq: Long = 0,
    val channelRevs: ChannelRevsDto = ChannelRevsDto(),
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
)

@Serializable
data class SyncOpenLoopDto(
    val id: String,
    val sourceEntryId: String? = null,
    val quote: String = "",
    val title: String,
    val status: String,
    val revisitDate: String? = null,
    val resolvedByEntryId: String? = null,
    val resolutionNote: String? = null,
    val revision: Long = 1,
    val syncSeq: Long = 0,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
)

@Serializable
data class SyncReviewDto(
    val id: String,
    val kind: String,
    val periodKey: String,
    val status: String,
    val title: String,
    val bodyMarkdown: String,
    val citedEntryIds: List<String> = emptyList(),
    val focusIntentions: List<String> = emptyList(),
    val conflictOfId: String? = null,
    val revision: Long = 1,
    val syncSeq: Long = 0,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
)

@Serializable
data class SyncProposalDto(
    val id: String,
    val summary: String,
    val rationale: String? = null,
    val changes: JsonArray = JsonArray(emptyList()),
    val status: String,
    val source: String,
    val syncSeq: Long = 0,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class SoulChannelRevsDto(
    val content: Int = 1,
    val meta: Int = 1,
)

@Serializable
data class SyncSoulRecordDto(
    val id: String,
    val domain: String,
    val kind: String,
    val scope: String = "personal",
    val title: String,
    val summary: String = "",
    val bodyMarkdown: String = "",
    val attributes: JsonObject = JsonObject(emptyMap()),
    val tags: List<String> = emptyList(),
    val status: String = "active",
    val confidence: String = "self",
    val pinned: Boolean = false,
    val aiVisibility: String = "public_to_ai",
    val effectiveFrom: String? = null,
    val effectiveTo: String? = null,
    val conflictOfId: String? = null,
    val channelRevs: SoulChannelRevsDto = SoulChannelRevsDto(),
    val revision: Long = 1,
    val syncSeq: Long = 0,
    val source: String = "web",
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
)

@Serializable
data class SyncExternalLinkDto(
    val id: String,
    val sourceType: String,
    val sourceId: String,
    val app: String,
    val entityType: String,
    val externalId: String,
    val relation: String = "related",
    val label: String,
    val urlPath: String = "",
    val metadata: JsonObject = JsonObject(emptyMap()),
    val notes: String = "",
    val revision: Long = 1,
    val syncSeq: Long = 0,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
)

@Serializable
data class SyncVaultKeyringDto(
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
    val revision: Long = 1,
    val syncSeq: Long = 0,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class SyncVaultItemDto(
    val id: String,
    val category: String,
    val scope: String = "personal",
    val starred: Boolean = false,
    val expiresOn: String? = null,
    val encryptedEnvelope: VaultEncryptedEnvelope,
    val attachmentFingerprints: List<String> = emptyList(),
    val conflictOfId: String? = null,
    val revision: Long = 1,
    val syncSeq: Long = 0,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String? = null,
)

@Serializable
data class SyncConnectorSnapshotDto(
    val app: String,
    val status: String,
    val summary: JsonObject = JsonObject(emptyMap()),
    val errorMessage: String? = null,
    val fetchedAt: String,
    val syncSeq: Long = 0,
    val updatedAt: String,
)

@Serializable
data class SyncPullResponseDto(
    val ok: Boolean = true,
    val cursor: Long,
    val hasMore: Boolean,
    val serverTime: String = "",
    val entries: List<SyncEntryDto> = emptyList(),
    val openLoops: List<SyncOpenLoopDto> = emptyList(),
    val reviews: List<SyncReviewDto> = emptyList(),
    val proposals: List<SyncProposalDto> = emptyList(),
    val soulRecords: List<SyncSoulRecordDto> = emptyList(),
    val externalLinks: List<SyncExternalLinkDto> = emptyList(),
    val vaultKeyring: SyncVaultKeyringDto? = null,
    val vaultItems: List<SyncVaultItemDto> = emptyList(),
    val connectorSnapshots: List<SyncConnectorSnapshotDto> = emptyList(),
)

@Serializable
data class SoulRecordPushPayloadDto(
    val domain: String,
    val kind: String,
    val scope: String,
    val title: String,
    val summary: String,
    val bodyMarkdown: String,
    val attributes: JsonObject,
    val tags: List<String>,
    val status: String,
    val confidence: String,
    val pinned: Boolean,
    val aiVisibility: String,
    val effectiveFrom: String?,
    val effectiveTo: String?,
    val clearConflict: Boolean = false,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String?,
)

@Serializable
data class ExternalLinkPushPayloadDto(
    val sourceType: String,
    val sourceId: String,
    val app: String,
    val entityType: String,
    val externalId: String,
    val relation: String = "related",
    val label: String,
    val urlPath: String,
    val metadata: JsonObject,
    val notes: String,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String?,
)

@Serializable
data class VaultKeyringPushPayloadDto(
    val version: Int = 1,
    val kdf: String = "pbkdf2-sha256",
    val kdfIterations: Int,
    val saltB64: String,
    val wrappedVmkB64: String,
    val vmkNonceB64: String,
    val keyCheckB64: String,
    val keyCheckNonceB64: String,
    val recoverySaltB64: String,
    val recoveryWrappedVmkB64: String,
    val recoveryNonceB64: String,
)

@Serializable
data class VaultItemPushPayloadDto(
    val category: String,
    val scope: String,
    val starred: Boolean,
    val expiresOn: String?,
    val encryptedEnvelope: VaultEncryptedEnvelope,
    val attachmentFingerprints: List<String>,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String?,
)

@Serializable
data class PutVaultBlobResponseDto(
    val ok: Boolean = true,
    val sha256: String,
    val byteSize: Int,
    val existing: Boolean = false,
)

@Serializable
data class EntryPushPayloadDto(
    val id: String,
    val entryDate: String,
    val title: String,
    val bodyMarkdown: String,
    val tags: List<String>,
    val mood: String?,
    val energy: Int?,
    val starred: Boolean,
    val aiVisible: Boolean,
    val authorType: String = "human",
    val authorName: String? = null,
    val referencedEntryIds: List<String> = emptyList(),
    val clearConflict: Boolean = false,
    val inkFingerprint: String?,
    val inkStrokeCount: Int,
    val transcript: TranscriptDto?,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String?,
)

@Serializable
data class OpenLoopPushPayloadDto(
    val id: String,
    val sourceEntryId: String?,
    val quote: String,
    val title: String,
    val status: String,
    val revisitDate: String?,
    val resolvedByEntryId: String?,
    val resolutionNote: String?,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String?,
)

@Serializable
data class ReviewPushPayloadDto(
    val id: String,
    val kind: String,
    val periodKey: String,
    val status: String,
    val title: String,
    val bodyMarkdown: String,
    val citedEntryIds: List<String>,
    val focusIntentions: List<String>,
    val clearConflict: Boolean = false,
    val createdAt: String,
    val updatedAt: String,
    val deletedAt: String?,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SyncPushMutationDto(
    val mutationId: String,
    val entity: String,
    val id: String,
    val baseRevision: Long,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val dirtyChannels: List<String>? = null,
    val payload: JsonElement,
)

@Serializable
data class SyncPushRequestDto(
    val deviceId: String,
    val mutations: List<SyncPushMutationDto>,
)

@Serializable
data class ApiErrorDto(
    val code: String = "unknown",
    val message: String = "",
)

@Serializable
data class ApiErrorEnvelopeDto(
    val ok: Boolean = false,
    val error: ApiErrorDto? = null,
)

@Serializable
data class SyncPushResultItemDto(
    val mutationId: String,
    val entity: String,
    val id: String,
    val status: String,
    val record: JsonElement? = null,
    val conflictCopy: JsonElement? = null,
    val error: ApiErrorDto? = null,
)

@Serializable
data class SyncPushResponseDto(
    val ok: Boolean = true,
    val results: List<SyncPushResultItemDto> = emptyList(),
)

@Serializable
data class PutInkResponseDto(
    val ok: Boolean = true,
    val fingerprint: String,
    val strokeCount: Int,
    val byteSize: Int,
)

@Serializable
data class HealthDto(
    val ok: Boolean = true,
    val status: String = "",
    val version: Int = 0,
)

@Serializable
data class StatusDto(
    val ok: Boolean = true,
    val version: Int = 0,
    val today: String = "",
    val syncWatermark: Long = 0,
)
