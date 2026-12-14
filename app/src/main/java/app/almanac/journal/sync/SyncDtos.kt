package app.almanac.journal.sync

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
data class SyncPullResponseDto(
    val ok: Boolean = true,
    val cursor: Long,
    val hasMore: Boolean,
    val serverTime: String = "",
    val entries: List<SyncEntryDto> = emptyList(),
    val openLoops: List<SyncOpenLoopDto> = emptyList(),
    val reviews: List<SyncReviewDto> = emptyList(),
    val proposals: List<SyncProposalDto> = emptyList(),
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
