package app.almanac.journal.data

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.DirtyChannel
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.data.db.EntrySearchResult
import app.almanac.journal.data.db.EntryTagEntity
import app.almanac.journal.data.db.EntryWithInk
import app.almanac.journal.data.db.EntryWithTags
import app.almanac.journal.data.db.InkBlobEntity
import app.almanac.journal.data.db.OpenLoopEntity
import app.almanac.journal.data.db.ProposalEntity
import app.almanac.journal.data.db.ReviewEntity
import app.almanac.journal.data.db.SyncOutboxEntity
import app.almanac.journal.ink.InkDocument
import app.almanac.journal.ink.InkFingerprint
import app.almanac.journal.ink.InkJson
import app.almanac.journal.ink.InkValidator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import java.util.UUID

class JournalRepository(private val db: AlmanacDatabase) {

    fun observeEntriesForDate(date: String): Flow<List<EntryWithTags>> =
        db.entryDao().observeForDate(date)

    fun observeDatesWithEntries(yearMonth: String): Flow<Set<String>> =
        db.entryDao().observeDatesForMonth("$yearMonth-%").map { it.toSet() }

    fun observeOnThisDay(monthDay: String, excludeYear: String): Flow<List<EntryEntity>> =
        db.entryDao().observeOnThisDay(monthDay, excludeYear)

    fun observeAllActiveTags(): Flow<List<String>> =
        db.entryDao().observeAllActiveTags()

    fun observeAllActiveEntries(): Flow<List<EntryWithTags>> =
        db.entryDao().observeAllActive()

    fun searchEntries(
        query: String,
        includePrivate: Boolean = true,
        hasInkOnly: Boolean = false,
        requiredTag: String? = null,
    ): Flow<List<EntrySearchResult>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return db.entryDao().observeAllActive().map { list ->
                list.filter { item ->
                    (includePrivate || item.entry.aiVisible) &&
                        (!hasInkOnly || item.entry.inkFingerprint != null) &&
                        (requiredTag == null || requiredTag in item.tags)
                }.map { item ->
                    EntrySearchResult(
                        entry = item.entry,
                        tags = item.tags,
                        snippet = buildSnippet(item.entry, ""),
                    )
                }
            }
        }

        val ftsQuery = buildFtsMatchQuery(trimmed)
        if (ftsQuery.isEmpty()) {
            return kotlinx.coroutines.flow.flowOf(emptyList())
        }
        val sql = buildString {
            append(
                """
                SELECT e.* FROM entries e
                INNER JOIN entries_fts f ON f.entry_id = e.id
                WHERE entries_fts MATCH ? AND e.deletedAt IS NULL
                """.trimIndent(),
            )
            if (!includePrivate) append(" AND e.aiVisible = 1")
            if (hasInkOnly) append(" AND e.inkFingerprint IS NOT NULL")
            if (db.isFts5Supported()) {
                append(" ORDER BY bm25(entries_fts), e.date DESC, e.updatedAt DESC LIMIT 100")
            } else {
                append(" ORDER BY e.date DESC, e.updatedAt DESC LIMIT 100")
            }
        }
        val supportQuery = SimpleSQLiteQuery(sql, arrayOf(ftsQuery))
        return combine(
            db.entryDao().searchFts(supportQuery),
            db.entryDao().observeAllActive(),
        ) { hits, allActive ->
            val tagsById = allActive.associate { it.entry.id to it.tags }
            hits.mapNotNull { entry ->
                val tags = tagsById[entry.id] ?: emptyList()
                if (requiredTag != null && requiredTag !in tags) return@mapNotNull null
                EntrySearchResult(
                    entry = entry,
                    tags = tags,
                    snippet = buildSnippet(entry, trimmed),
                )
            }
        }
    }

    suspend fun getEntry(id: String): EntryWithInk? {
        val withTags = db.entryDao().getWithTags(id) ?: return null
        val fp = withTags.entry.inkFingerprint
        val inkDoc = if (fp != null) {
            val blob = db.inkBlobDao().get(fp)
            if (blob != null) runCatching { InkJson.decodeFromString<InkDocument>(blob.payloadJson) }.getOrNull() else null
        } else {
            null
        }
        return EntryWithInk(
            entry = withTags.entry,
            tags = withTags.tags,
            inkDocument = inkDoc,
        )
    }

    suspend fun upsertEntry(
        entry: EntryEntity,
        tags: List<String>,
        inkDoc: InkDocument?,
        changedChannels: Set<DirtyChannel>,
    ) {
        val canonicalTags = tags
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()

        var preparedEntry = entry
        var blobToInsert: InkBlobEntity? = null

        if (inkDoc != null) {
            if (inkDoc.strokes.isEmpty()) {
                preparedEntry = preparedEntry.copy(
                    inkFingerprint = null,
                    inkStrokeCount = 0,
                )
            } else {
                val json = InkJson.encodeToString(inkDoc)
                val bytes = json.toByteArray(Charsets.UTF_8)
                InkValidator.validate(inkDoc, jsonByteSize = bytes.size)
                val fp = InkFingerprint.compute(inkDoc.strokes)
                preparedEntry = preparedEntry.copy(
                    inkFingerprint = fp,
                    inkStrokeCount = inkDoc.strokes.size,
                )
                blobToInsert = InkBlobEntity(
                    fingerprint = fp,
                    payloadJson = json,
                    byteSize = bytes.size,
                    strokeCount = inkDoc.strokes.size,
                    syncedToServer = false,
                    createdAt = preparedEntry.updatedAt,
                )
            }
        }

        db.withTransaction {
            if (blobToInsert != null) {
                db.inkBlobDao().insertIgnore(blobToInsert)
            }

            val existingOutbox = db.syncDao().findOutbox("entry", preparedEntry.id)
            val existingChannels = existingOutbox?.let { DirtyChannel.parseCsv(it.changedChannels) } ?: emptySet()
            val existingEntryChannels = DirtyChannel.parseCsv(preparedEntry.dirtyChannels)
            val mergedChannels = existingChannels + existingEntryChannels + changedChannels
            val channelCsv = DirtyChannel.formatCsv(mergedChannels)

            val finalEntry = preparedEntry.copy(
                dirtyChannels = channelCsv,
                syncState = when {
                    preparedEntry.deletedAt != null -> EntryEntity.SYNC_PENDING_DELETE
                    preparedEntry.syncState == EntryEntity.SYNC_CONFLICT -> EntryEntity.SYNC_CONFLICT
                    else -> EntryEntity.SYNC_PENDING_UPSERT
                },
            )
            db.entryDao().upsert(finalEntry)
            db.entryDao().clearTags(finalEntry.id)
            if (canonicalTags.isNotEmpty()) {
                db.entryDao().insertTags(canonicalTags.map { EntryTagEntity(finalEntry.id, it) })
            }

            if (mergedChannels.isNotEmpty() || finalEntry.deletedAt != null) {
                val outbox = SyncOutboxEntity(
                    mutationId = UUID.randomUUID().toString(),
                    entityType = "entry",
                    entityId = finalEntry.id,
                    changedChannels = channelCsv,
                    payloadJson = "{}",
                    createdAt = existingOutbox?.createdAt ?: finalEntry.updatedAt,
                    attempts = 0,
                    lastError = null,
                )
                if (existingOutbox != null && existingOutbox.mutationId != outbox.mutationId) {
                    db.syncDao().deleteOutboxByMutationId(existingOutbox.mutationId)
                }
                db.syncDao().upsertOutbox(outbox)
            }
        }
    }

    suspend fun softDeleteEntry(id: String, nowMs: Long = System.currentTimeMillis()) {
        db.withTransaction {
            val current = db.entryDao().getRaw(id) ?: return@withTransaction
            val existingOutbox = db.syncDao().findOutbox("entry", id)
            val existingChannels = existingOutbox?.let { DirtyChannel.parseCsv(it.changedChannels) } ?: emptySet()
            val mergedChannels = existingChannels + DirtyChannel.parseCsv(current.dirtyChannels) + setOf(DirtyChannel.META)
            val channelCsv = DirtyChannel.formatCsv(mergedChannels)

            val updated = current.copy(
                deletedAt = nowMs,
                updatedAt = nowMs,
                dirtyChannels = channelCsv,
                syncState = EntryEntity.SYNC_PENDING_DELETE,
            )
            db.entryDao().upsert(updated)
            if (existingOutbox != null) {
                db.syncDao().deleteOutboxByMutationId(existingOutbox.mutationId)
            }
            db.syncDao().upsertOutbox(
                SyncOutboxEntity(
                    mutationId = UUID.randomUUID().toString(),
                    entityType = "entry",
                    entityId = id,
                    changedChannels = channelCsv,
                    payloadJson = "{}",
                    createdAt = existingOutbox?.createdAt ?: nowMs,
                ),
            )
        }
    }

    fun observeOpenLoops(status: String? = null): Flow<List<OpenLoopEntity>> =
        if (status == null) db.openLoopDao().observeAll() else db.openLoopDao().observeByStatus(status)

    suspend fun upsertOpenLoop(loop: OpenLoopEntity) {
        db.withTransaction {
            db.openLoopDao().upsert(loop.copy(syncState = EntryEntity.SYNC_PENDING_UPSERT))
            val existing = db.syncDao().findOutbox("open_loop", loop.id)
            if (existing != null) {
                db.syncDao().deleteOutboxByMutationId(existing.mutationId)
            }
            db.syncDao().upsertOutbox(
                SyncOutboxEntity(
                    mutationId = UUID.randomUUID().toString(),
                    entityType = "open_loop",
                    entityId = loop.id,
                    changedChannels = "meta",
                    payloadJson = "{}",
                    createdAt = existing?.createdAt ?: loop.updatedAt,
                ),
            )
        }
    }

    fun observeReviews(): Flow<List<ReviewEntity>> = db.reviewDao().observeAll()

    suspend fun upsertReview(review: ReviewEntity) {
        db.withTransaction {
            val finalState = if (review.syncState == EntryEntity.SYNC_CONFLICT) {
                EntryEntity.SYNC_CONFLICT
            } else {
                EntryEntity.SYNC_PENDING_UPSERT
            }
            db.reviewDao().upsert(review.copy(syncState = finalState))
            val existing = db.syncDao().findOutbox("review", review.id)
            if (existing != null) {
                db.syncDao().deleteOutboxByMutationId(existing.mutationId)
            }
            db.syncDao().upsertOutbox(
                SyncOutboxEntity(
                    mutationId = UUID.randomUUID().toString(),
                    entityType = "review",
                    entityId = review.id,
                    changedChannels = "text",
                    payloadJson = "{}",
                    createdAt = existing?.createdAt ?: review.updatedAt,
                ),
            )
        }
    }

    fun observePendingProposals(): Flow<List<ProposalEntity>> =
        db.proposalDao().observePending()

    fun observeAllProposals(): Flow<List<ProposalEntity>> =
        db.proposalDao().observeAll()

    companion object {
        internal fun buildFtsMatchQuery(raw: String): String {
            val tokens = raw.trim()
                .split(Regex("\\s+"))
                .map { it.replace(Regex("[^\\p{L}\\p{N}_-]"), "") }
                .filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return ""
            return tokens.joinToString(" AND ") { "\"$it\"*" }
        }

        private fun buildSnippet(entry: EntryEntity, query: String): String {
            val candidates = listOfNotNull(
                entry.bodyMd.takeIf { it.isNotBlank() },
                entry.transcriptText?.takeIf { it.isNotBlank() },
                entry.title.takeIf { it.isNotBlank() },
            )
            if (candidates.isEmpty()) return ""
            if (query.isBlank()) return candidates.first().take(140)
            val term = query.trim().split(Regex("\\s+")).firstOrNull()?.lowercase() ?: ""
            val matched = candidates.firstOrNull { it.lowercase().contains(term) } ?: candidates.first()
            val idx = matched.lowercase().indexOf(term)
            if (idx < 0) return matched.take(140)
            val start = (idx - 35).coerceAtLeast(0)
            val end = (idx + 105).coerceAtMost(matched.length)
            val prefix = if (start > 0) "…" else ""
            val suffix = if (end < matched.length) "…" else ""
            return prefix + matched.substring(start, end).trim() + suffix
        }
    }
}
