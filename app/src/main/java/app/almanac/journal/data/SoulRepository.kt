package app.almanac.journal.data

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.ConnectorSnapshotEntity
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.data.db.ExternalLinkEntity
import app.almanac.journal.data.db.SoulDirtyChannel
import app.almanac.journal.data.db.SoulRecordEntity
import app.almanac.journal.data.db.SyncOutboxEntity
import app.almanac.journal.sync.SyncJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import java.util.UUID

object SoulDomains {
    const val IDENTITY = "identity"
    const val CAREER = "career"
    const val PEOPLE = "people"
    const val HEALTH = "health"

    val ALL = listOf(IDENTITY, CAREER, PEOPLE, HEALTH)

    val KINDS_BY_DOMAIN: Map<String, List<String>> = mapOf(
        IDENTITY to listOf("bio", "value", "principle", "chapter", "working_style", "communication_pref", "heuristic", "goal"),
        CAREER to listOf("role", "skill", "achievement", "goal", "compensation", "credential", "project_context"),
        PEOPLE to listOf("person", "organization", "circle"),
        HEALTH to listOf("baseline", "habit", "routine", "rhythm", "medical_note"),
    )

    val ENTITY_TYPES_BY_APP: Map<String, List<String>> = mapOf(
        "sapphire" to listOf("note", "work_item", "project", "meeting", "folder"),
        "tally" to listOf("account", "holding", "loan", "card", "subscription", "salary_fy", "budget", "money_flow"),
        "almanac" to listOf("entry", "open_loop", "review", "entity"),
    )
}

class SoulRepository(private val db: AlmanacDatabase) {

    fun observeAllActiveRecords(): Flow<List<SoulRecordEntity>> =
        db.soulRecordDao().observeAllActive()

    fun observeAllLinks(): Flow<List<ExternalLinkEntity>> =
        db.externalLinkDao().observeAllActive()

    fun observeConnectorSnapshots(): Flow<List<ConnectorSnapshotEntity>> =
        db.connectorSnapshotDao().observeAll()

    fun searchRecords(query: String): Flow<List<SoulRecordEntity>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return observeAllActiveRecords()
        val tokens = trimmed.split(Regex("\\s+"))
            .map { it.replace(Regex("[^\\p{L}\\p{N}_-]"), "") }
            .filter { it.isNotEmpty() }
            .map { "$it*" }
        if (tokens.isEmpty()) return observeAllActiveRecords().map { emptyList() }
        val ftsQuery = tokens.joinToString(" ")
        val sql = """
            SELECT s.* FROM soul_records s
            INNER JOIN soul_records_fts f ON f.record_id = s.id
            WHERE soul_records_fts MATCH ? AND s.deletedAt IS NULL
            ORDER BY s.pinned DESC, s.updatedAt DESC
            LIMIT 100
        """.trimIndent()
        return db.soulRecordDao().searchFts(SimpleSQLiteQuery(sql, arrayOf(ftsQuery)))
    }

    suspend fun upsertRecord(
        record: SoulRecordEntity,
        changedChannels: Set<SoulDirtyChannel> = setOf(SoulDirtyChannel.CONTENT, SoulDirtyChannel.META),
    ) {
        db.withTransaction {
            val existingOutbox = db.syncDao().findOutbox("soul_record", record.id)
            val existingChannels = existingOutbox?.let { SoulDirtyChannel.parseCsv(it.changedChannels) } ?: emptySet()
            val mergedChannels = existingChannels + SoulDirtyChannel.parseCsv(record.dirtyChannels) + changedChannels
            val channelCsv = SoulDirtyChannel.formatCsv(mergedChannels)

            val prepared = record.copy(
                dirtyChannels = channelCsv,
                syncState = if (record.deletedAt != null) {
                    EntryEntity.SYNC_PENDING_DELETE
                } else {
                    EntryEntity.SYNC_PENDING_UPSERT
                },
            )
            db.soulRecordDao().upsert(prepared)

            val outbox = SyncOutboxEntity(
                mutationId = UUID.randomUUID().toString(),
                entityType = "soul_record",
                entityId = prepared.id,
                changedChannels = channelCsv,
                payloadJson = "{}",
                createdAt = existingOutbox?.createdAt ?: prepared.updatedAt,
            )
            if (existingOutbox != null) {
                db.syncDao().deleteOutboxByMutationId(existingOutbox.mutationId)
            }
            db.syncDao().upsertOutbox(outbox)
        }
    }

    suspend fun archiveRecord(id: String, nowMs: Long = System.currentTimeMillis()) {
        val existing = db.soulRecordDao().getRaw(id) ?: return
        upsertRecord(
            record = existing.copy(deletedAt = nowMs, updatedAt = nowMs),
            changedChannels = setOf(SoulDirtyChannel.META),
        )
    }

    suspend fun upsertExternalLink(link: ExternalLinkEntity) {
        db.withTransaction {
            val prepared = link.copy(
                syncState = if (link.deletedAt != null) EntryEntity.SYNC_PENDING_DELETE else EntryEntity.SYNC_PENDING_UPSERT,
            )
            db.externalLinkDao().upsert(prepared)
            val existingOutbox = db.syncDao().findOutbox("external_link", prepared.id)
            if (existingOutbox != null) {
                db.syncDao().deleteOutboxByMutationId(existingOutbox.mutationId)
            }
            db.syncDao().upsertOutbox(
                SyncOutboxEntity(
                    mutationId = UUID.randomUUID().toString(),
                    entityType = "external_link",
                    entityId = prepared.id,
                    changedChannels = "",
                    payloadJson = "{}",
                    createdAt = existingOutbox?.createdAt ?: prepared.updatedAt,
                ),
            )
        }
    }

    suspend fun deleteExternalLink(id: String, nowMs: Long = System.currentTimeMillis()) {
        val existing = db.externalLinkDao().get(id) ?: return
        upsertExternalLink(existing.copy(deletedAt = nowMs, updatedAt = nowMs))
    }

    fun compileSoulMarkdown(
        records: List<SoulRecordEntity>,
        links: List<ExternalLinkEntity>,
        scope: String = "all",
        includePrivate: Boolean = false,
    ): String {
        val visible = records.filter { r ->
            r.deletedAt == null &&
                r.status != "archived" &&
                (includePrivate || r.aiVisibility != "private") &&
                (scope == "all" || r.scope == scope || r.scope == "shared")
        }
        val linksBySource = links.filter { it.deletedAt == null && it.sourceType == "soul_record" }
            .groupBy { it.sourceId }

        val sb = StringBuilder()
        sb.appendLine("# SOUL.md — User Context Profile")
        sb.appendLine()
        sb.appendLine("- **Scope:** $scope")
        sb.appendLine("- **Included Records:** ${visible.size}")
        sb.appendLine()

        val headings = mapOf(
            SoulDomains.IDENTITY to "Identity, Values & Operating Principles",
            SoulDomains.CAREER to "Professional & Career Context",
            SoulDomains.PEOPLE to "People & Key Relationships",
            SoulDomains.HEALTH to "Health, Habits & Rhythms",
        )

        for (domain in SoulDomains.ALL) {
            val list = visible.filter { it.domain == domain }
            if (list.isEmpty()) continue
            sb.appendLine("## ${headings[domain]}")
            sb.appendLine()
            for (r in list) {
                val pin = if (r.pinned) " ★" else ""
                sb.appendLine("### ${r.title}$pin `${r.kind}` · `${r.scope}`")
                if (r.summary.isNotBlank()) {
                    sb.appendLine("> ${r.summary}")
                }
                val showBody = includePrivate || r.aiVisibility == "public_to_ai"
                if (showBody && r.bodyMarkdown.isNotBlank()) {
                    sb.appendLine()
                    sb.appendLine(r.bodyMarkdown)
                }
                val tags = runCatching { SyncJson.decodeFromString<List<String>>(r.tagsJson) }.getOrDefault(emptyList())
                if (tags.isNotEmpty()) {
                    sb.appendLine()
                    sb.appendLine("Tags: ${tags.joinToString(" ") { "#$it" }}")
                }
                val recLinks = linksBySource[r.id].orEmpty()
                if (recLinks.isNotEmpty()) {
                    sb.appendLine("Links: ${recLinks.joinToString("; ") { "[${it.app}:${it.entityType}] ${it.label} (${it.externalId})" }}")
                }
                sb.appendLine()
            }
        }
        return sb.toString().trim() + "\n"
    }

    companion object {
        fun encodeTags(tags: List<String>): String =
            SyncJson.encodeToString(
                tags.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().sorted(),
            )

        fun decodeTags(json: String): List<String> =
            runCatching { SyncJson.decodeFromString<List<String>>(json) }.getOrDefault(emptyList())
    }
}
