package app.almanac.journal.sync

import androidx.room.withTransaction
import app.almanac.journal.data.JournalRepository
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.ConnectorSnapshotEntity
import app.almanac.journal.data.db.DirtyChannel
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.data.db.EntryTagEntity
import app.almanac.journal.data.db.ExternalLinkEntity
import app.almanac.journal.data.db.InkBlobEntity
import app.almanac.journal.data.db.OpenLoopEntity
import app.almanac.journal.data.db.ProposalEntity
import app.almanac.journal.data.db.ReviewEntity
import app.almanac.journal.data.db.SoulDirtyChannel
import app.almanac.journal.data.db.SoulRecordEntity
import app.almanac.journal.data.db.SyncOutboxEntity
import app.almanac.journal.data.db.SyncStateEntity
import app.almanac.journal.data.db.VaultItemEntity
import app.almanac.journal.data.db.VaultKeyringEntity
import app.almanac.journal.ink.InkDocument
import app.almanac.journal.ink.InkFingerprint
import app.almanac.journal.ink.InkJson
import app.almanac.journal.ink.InkValidator
import app.almanac.journal.security.SecureConfigStore
import app.almanac.journal.vault.VaultEncryptedEnvelope
import app.almanac.journal.vault.VaultJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import java.io.File
import java.util.UUID

sealed interface SyncOutcome {
    data class Synced(
        val pushed: Int,
        val pulled: Int,
        val conflicts: Int,
        val merged: Int = 0,
        val rejected: Int = 0,
        val warningMessage: String? = null,
    ) : SyncOutcome

    data object Unconfigured : SyncOutcome
    data object AuthFailed : SyncOutcome
    data class TransientError(val message: String) : SyncOutcome
}

class SyncEngine(
    private val db: AlmanacDatabase,
    private val repo: JournalRepository,
    private val api: AlmanacApiClient,
    private val configStore: SecureConfigStore,
) {
    private val mutex = Mutex()

    suspend fun syncNow(): SyncOutcome = mutex.withLock {
        val cfg = configStore.config.value
        if (!cfg.isConfigured) return SyncOutcome.Unconfigured

        var pushed = 0
        var pulled = 0
        var conflicts = 0
        var merged = 0
        var rejectedCount = 0
        var lastRejectionMessage: String? = null

        try {
            // 1. Upload all unsynced ink blobs and encrypted vault blobs before pushing mutations.
            uploadUnsyncedBlobs()?.let { return it }

            // 2. Push outbox mutations in dependency-ordered batches of 50 with per-item isolation.
            val skippedPermanent = mutableSetOf<String>()
            val blobRetried = mutableSetOf<String>()
            while (true) {
                val allPending = db.syncDao().pendingOutbox()
                    .filterNot { it.mutationId in skippedPermanent }
                    .sortedWith(compareBy<SyncOutboxEntity>({ entityDependencyRank(it.entityType) }, { it.createdAt }))
                val batch = allPending.take(50)
                if (batch.isEmpty()) break

                val mutations = batch.mapNotNull { buildPushMutation(it) }
                if (mutations.isEmpty()) {
                    batch.forEach { db.syncDao().deleteOutboxByMutationId(it.mutationId) }
                    continue
                }

                val pushResp = api.push(
                    SyncPushRequestDto(
                        deviceId = configStore.deviceId(),
                        mutations = mutations,
                    ),
                ).getOrElse { return mapFailure(it) }

                val missingBlobFingerprints = mutableListOf<String>()
                var retryBlobsNeeded = false

                db.withTransaction {
                    val byMutationId = batch.associateBy { it.mutationId }
                    for (item in pushResp.results) {
                        val outbox = byMutationId[item.mutationId]
                        when (item.status) {
                            "applied" -> {
                                applyPushRecord(item)
                                db.syncDao().deleteOutboxByMutationId(item.mutationId)
                                pushed++
                            }
                            "merged" -> {
                                applyPushRecord(item)
                                db.syncDao().deleteOutboxByMutationId(item.mutationId)
                                pushed++
                                merged++
                            }
                            "conflict_copy" -> {
                                applyPushRecord(item)
                                item.conflictCopy?.let { applyPushConflictCopy(item.entity, it) }
                                db.syncDao().deleteOutboxByMutationId(item.mutationId)
                                pushed++
                                conflicts++
                            }
                            "rejected" -> {
                                val code = item.error?.code
                                val msg = item.error?.message ?: "Rejected ($code)"
                                db.syncDao().markOutboxAttempt(item.mutationId, msg)
                                var canRetryInCycle = false
                                if (code == "missing_ink_blob" && outbox?.entityType == "entry") {
                                    db.entryDao().getRaw(outbox.entityId)?.inkFingerprint?.let { fp ->
                                        missingBlobFingerprints += fp
                                        if (blobRetried.add(item.mutationId)) {
                                            canRetryInCycle = true
                                            retryBlobsNeeded = true
                                        }
                                    }
                                }
                                if (code == "missing_vault_blob" && outbox?.entityType == "vault_item") {
                                    db.vaultDao().getItem(outbox.entityId)?.let { vi ->
                                        val fps = runCatching {
                                            SyncJson.decodeFromString<List<String>>(vi.attachmentFingerprintsJson)
                                        }.getOrDefault(emptyList())
                                        for (fp in fps) {
                                            db.vaultDao().setBlobSynced(fp, false)
                                        }
                                        if (fps.isNotEmpty() && blobRetried.add(item.mutationId)) {
                                            canRetryInCycle = true
                                            retryBlobsNeeded = true
                                        }
                                    }
                                }
                                if (!canRetryInCycle) {
                                    skippedPermanent += item.mutationId
                                    rejectedCount++
                                    lastRejectionMessage = msg
                                }
                            }
                        }
                    }
                }

                for (fp in missingBlobFingerprints) {
                    db.inkBlobDao().setSynced(fp, false)
                }
                if (retryBlobsNeeded) {
                    uploadUnsyncedBlobs()?.let { return it }
                }
            }

            // 3. Delta pull loop (always runs even if individual push items were rejected).
            var cursor = db.syncDao().getSyncState()?.lastPullSeq ?: 0L
            while (true) {
                val page = api.pull(cursor = cursor, limit = 200).getOrElse { return mapFailure(it) }

                // Pre-fetch and cryptographically verify every referenced unknown ink blob BEFORE DB transaction.
                val fetchedBlobs = mutableListOf<InkBlobEntity>()
                for (entry in page.entries) {
                    val fp = entry.inkFingerprint ?: continue
                    if (db.inkBlobDao().get(fp) != null || fetchedBlobs.any { it.fingerprint == fp }) continue
                    val rawBytes = api.getInk(fp).getOrElse { return mapFailure(it) }
                    val verified = withContext(Dispatchers.Default) {
                        val jsonText = rawBytes.toString(Charsets.UTF_8)
                        val doc = runCatching { InkJson.decodeFromString<InkDocument>(jsonText) }
                            .getOrElse { return@withContext Result.failure<InkBlobEntity>(IllegalArgumentException("Invalid ink JSON for $fp")) }
                        runCatching { InkValidator.validate(doc, jsonByteSize = rawBytes.size) }
                            .getOrElse { return@withContext Result.failure<InkBlobEntity>(IllegalArgumentException("Invalid ink bounds for $fp: ${it.message}")) }
                        val computed = InkFingerprint.compute(doc.strokes)
                        val legacy = if (computed != fp) InkFingerprint.computeFloat32Legacy(doc.strokes) else computed
                        if (computed != fp && legacy != fp) {
                            return@withContext Result.failure<InkBlobEntity>(
                                IllegalArgumentException("Ink fingerprint mismatch for $fp (got $computed)"),
                            )
                        }
                        Result.success(
                            InkBlobEntity(
                                fingerprint = fp,
                                payloadJson = jsonText,
                                byteSize = rawBytes.size,
                                strokeCount = doc.strokes.size,
                                syncedToServer = true,
                                createdAt = System.currentTimeMillis(),
                            ),
                        )
                    }
                    val blob = verified.getOrElse {
                        return recordErrorAndReturn(SyncOutcome.TransientError(it.message ?: "Ink verification failed"))
                    }
                    fetchedBlobs += blob
                }

                db.withTransaction {
                    for (blob in fetchedBlobs) {
                        db.inkBlobDao().upsert(blob)
                    }
                    for (dto in page.entries) {
                        when (applyPulledEntry(dto)) {
                            PullReconcileResult.CONFLICT -> conflicts++
                            PullReconcileResult.MERGED -> merged++
                            PullReconcileResult.APPLIED -> {}
                        }
                        pulled++
                    }
                    for (dto in page.openLoops) {
                        applyPulledOpenLoop(dto)
                        pulled++
                    }
                    for (dto in page.reviews) {
                        if (applyPulledReview(dto)) conflicts++
                        pulled++
                    }
                    for (dto in page.proposals) {
                        db.proposalDao().upsert(dto.toEntity())
                        pulled++
                    }
                    for (dto in page.soulRecords) {
                        if (applyPulledSoulRecord(dto)) conflicts++
                        pulled++
                    }
                    for (dto in page.externalLinks) {
                        applyPulledExternalLink(dto)
                        pulled++
                    }
                    page.vaultKeyring?.let { kr ->
                        db.vaultDao().upsertKeyring(kr.toEntity())
                        pulled++
                    }
                    for (dto in page.vaultItems) {
                        if (applyPulledVaultItem(dto)) conflicts++
                        pulled++
                    }
                    for (dto in page.connectorSnapshots) {
                        db.connectorSnapshotDao().upsert(dto.toEntity())
                        pulled++
                    }
                    cursor = page.cursor
                    db.syncDao().upsertSyncState(
                        SyncStateEntity(
                            id = 1,
                            lastPullSeq = cursor,
                            lastSyncedAt = System.currentTimeMillis(),
                            lastError = lastRejectionMessage,
                        ),
                    )
                }

                if (!page.hasMore) break
            }

            return SyncOutcome.Synced(
                pushed = pushed,
                pulled = pulled,
                conflicts = conflicts,
                merged = merged,
                rejected = rejectedCount,
                warningMessage = lastRejectionMessage,
            )
        } catch (t: Throwable) {
            return mapFailure(t)
        }
    }

    private suspend fun uploadUnsyncedBlobs(): SyncOutcome? {
        val unsyncedBlobs = db.inkBlobDao().unsynced()
        for (blob in unsyncedBlobs) {
            val rawBytes = blob.payloadJson.toByteArray(Charsets.UTF_8)
            val res = api.putInk(blob.fingerprint, rawBytes)
            val err = res.exceptionOrNull()
            if (err is ApiHttpException && err.statusCode == 400 && err.errorCode == "fingerprint_mismatch") {
                // Self-heal legacy float32 fingerprints against older hubs by migrating to JSON-decimal canonical hash.
                val healed = healMismatchedInkBlob(blob, rawBytes)
                if (healed != null) {
                    val retryRes = api.putInk(healed.fingerprint, rawBytes)
                    retryRes.getOrElse { return mapFailure(it) }
                    db.inkBlobDao().setSynced(healed.fingerprint, true)
                    continue
                }
            }
            res.getOrElse { return mapFailure(it) }
            db.inkBlobDao().setSynced(blob.fingerprint, true)
        }
        val unsyncedVaultBlobs = db.vaultDao().unsyncedBlobs()
        for (vBlob in unsyncedVaultBlobs) {
            val file = File(vBlob.localPath)
            if (!file.exists()) continue
            val res = api.putVaultBlob(vBlob.sha256, file.readBytes())
            res.getOrElse { return mapFailure(it) }
            db.vaultDao().setBlobSynced(vBlob.sha256, true)
        }
        return null
    }

    private suspend fun healMismatchedInkBlob(oldBlob: InkBlobEntity, rawBytes: ByteArray): InkBlobEntity? {
        val recomputed = withContext(Dispatchers.Default) {
            runCatching {
                val doc = InkJson.decodeFromString<InkDocument>(oldBlob.payloadJson)
                InkValidator.validate(doc, jsonByteSize = rawBytes.size)
                InkFingerprint.compute(doc.strokes)
            }.getOrNull()
        } ?: return null
        if (recomputed == oldBlob.fingerprint) return null

        val newBlob = oldBlob.copy(fingerprint = recomputed, syncedToServer = false)
        db.withTransaction {
            db.inkBlobDao().upsert(newBlob)
            db.inkBlobDao().setSynced(oldBlob.fingerprint, true)
            val activeEntries = db.entryDao().getAllActive()
            for (ewt in activeEntries) {
                val e = ewt.entry
                if (e.inkFingerprint == oldBlob.fingerprint || e.transcriptFingerprint == oldBlob.fingerprint) {
                    db.entryDao().upsert(
                        e.copy(
                            inkFingerprint = if (e.inkFingerprint == oldBlob.fingerprint) recomputed else e.inkFingerprint,
                            transcriptFingerprint = if (e.transcriptFingerprint == oldBlob.fingerprint) recomputed else e.transcriptFingerprint,
                        ),
                    )
                }
            }
        }
        return newBlob
    }

    private fun entityDependencyRank(entityType: String): Int = when (entityType) {
        "vault_keyring" -> 0
        "entry" -> 1
        "soul_record" -> 2
        "review" -> 3
        "open_loop" -> 4
        "external_link" -> 5
        "vault_item" -> 6
        else -> 7
    }

    private enum class PullReconcileResult { APPLIED, MERGED, CONFLICT }

    private suspend fun buildPushMutation(outbox: SyncOutboxEntity): SyncPushMutationDto? {
        return when (outbox.entityType) {
            "entry" -> {
                val withTags = db.entryDao().getWithTags(outbox.entityId) ?: return null
                val e = withTags.entry
                val channels = DirtyChannel.parseCsv(outbox.changedChannels)
                    .ifEmpty { setOf(DirtyChannel.TEXT, DirtyChannel.META) }
                    .map { it.wire }
                val refs = runCatching { SyncJson.decodeFromString<List<String>>(e.referencedEntryIdsJson) }
                    .getOrDefault(emptyList())
                val clearConflict = outbox.payloadJson.contains("clearConflict") && e.conflictOfId == null
                val payload = EntryPushPayloadDto(
                    id = e.id,
                    entryDate = e.date,
                    title = SyncMerger.sanitizeTitle(e.title),
                    bodyMarkdown = e.bodyMd,
                    tags = SyncMerger.sanitizeTags(withTags.tags),
                    mood = e.mood,
                    energy = e.energy,
                    starred = e.starred,
                    aiVisible = e.aiVisible,
                    authorType = if (e.authorType == EntryEntity.AUTHOR_AI) EntryEntity.AUTHOR_AI else EntryEntity.AUTHOR_HUMAN,
                    authorName = e.authorName?.take(80),
                    referencedEntryIds = refs,
                    clearConflict = clearConflict,
                    inkFingerprint = e.inkFingerprint,
                    inkStrokeCount = e.inkStrokeCount,
                    transcript = if (e.transcriptText != null && e.transcriptFingerprint != null) {
                        TranscriptDto(
                            text = e.transcriptText,
                            engine = e.transcriptEngine,
                            language = e.transcriptLang,
                            editedByUser = e.transcriptEdited,
                            inkFingerprint = e.transcriptFingerprint,
                            updatedAt = IsoTime.toIsoUtc(e.transcriptUpdatedAt ?: e.updatedAt),
                        )
                    } else {
                        null
                    },
                    createdAt = IsoTime.toIsoUtc(e.createdAt),
                    updatedAt = IsoTime.toIsoUtc(e.updatedAt),
                    deletedAt = e.deletedAt?.let { IsoTime.toIsoUtc(it) },
                )
                SyncPushMutationDto(
                    mutationId = outbox.mutationId,
                    entity = "entry",
                    id = e.id,
                    baseRevision = e.baseRevision,
                    dirtyChannels = channels,
                    payload = SyncJson.encodeToJsonElement(payload),
                )
            }
            "open_loop" -> {
                val loop = db.openLoopDao().get(outbox.entityId) ?: return null
                val payload = OpenLoopPushPayloadDto(
                    id = loop.id,
                    sourceEntryId = loop.sourceEntryId,
                    quote = loop.quote,
                    title = loop.title,
                    status = loop.status,
                    revisitDate = loop.revisitDate,
                    resolvedByEntryId = loop.resolvedByEntryId,
                    resolutionNote = loop.resolutionNote,
                    createdAt = IsoTime.toIsoUtc(loop.createdAt),
                    updatedAt = IsoTime.toIsoUtc(loop.updatedAt),
                    deletedAt = loop.deletedAt?.let { IsoTime.toIsoUtc(it) },
                )
                SyncPushMutationDto(
                    mutationId = outbox.mutationId,
                    entity = "open_loop",
                    id = loop.id,
                    baseRevision = loop.revision,
                    payload = SyncJson.encodeToJsonElement(payload),
                )
            }
            "review" -> {
                val rev = db.reviewDao().get(outbox.entityId) ?: return null
                val cited = runCatching { SyncJson.decodeFromString<List<String>>(rev.citedEntryIdsJson) }.getOrDefault(emptyList())
                val intentions = runCatching { SyncJson.decodeFromString<List<String>>(rev.focusIntentionsJson) }.getOrDefault(emptyList())
                val payload = ReviewPushPayloadDto(
                    id = rev.id,
                    kind = rev.kind,
                    periodKey = rev.periodKey,
                    status = rev.status,
                    title = rev.title,
                    bodyMarkdown = rev.bodyMarkdown,
                    citedEntryIds = cited,
                    focusIntentions = intentions,
                    createdAt = IsoTime.toIsoUtc(rev.createdAt),
                    updatedAt = IsoTime.toIsoUtc(rev.updatedAt),
                    deletedAt = rev.deletedAt?.let { IsoTime.toIsoUtc(it) },
                )
                SyncPushMutationDto(
                    mutationId = outbox.mutationId,
                    entity = "review",
                    id = rev.id,
                    baseRevision = rev.revision,
                    payload = SyncJson.encodeToJsonElement(payload),
                )
            }
            "soul_record" -> {
                val rec = db.soulRecordDao().getRaw(outbox.entityId) ?: return null
                val channels = SoulDirtyChannel.parseCsv(outbox.changedChannels)
                    .ifEmpty { setOf(SoulDirtyChannel.CONTENT, SoulDirtyChannel.META) }
                    .map { it.wire }
                val attrs = runCatching { SyncJson.decodeFromString<JsonObject>(rec.attributesJson) }
                    .getOrDefault(JsonObject(emptyMap()))
                val tags = runCatching { SyncJson.decodeFromString<List<String>>(rec.tagsJson) }
                    .getOrDefault(emptyList())
                val payload = SoulRecordPushPayloadDto(
                    domain = rec.domain,
                    kind = rec.kind,
                    scope = rec.scope,
                    title = rec.title,
                    summary = rec.summary,
                    bodyMarkdown = rec.bodyMarkdown,
                    attributes = attrs,
                    tags = tags,
                    status = rec.status,
                    confidence = rec.confidence,
                    pinned = rec.pinned,
                    aiVisibility = rec.aiVisibility,
                    effectiveFrom = rec.effectiveFrom,
                    effectiveTo = rec.effectiveTo,
                    createdAt = IsoTime.toIsoUtc(rec.createdAt),
                    updatedAt = IsoTime.toIsoUtc(rec.updatedAt),
                    deletedAt = rec.deletedAt?.let { IsoTime.toIsoUtc(it) },
                )
                SyncPushMutationDto(
                    mutationId = outbox.mutationId,
                    entity = "soul_record",
                    id = rec.id,
                    baseRevision = rec.baseRevision,
                    dirtyChannels = channels,
                    payload = SyncJson.encodeToJsonElement(payload),
                )
            }
            "external_link" -> {
                val link = db.externalLinkDao().get(outbox.entityId) ?: return null
                val meta = runCatching { SyncJson.decodeFromString<JsonObject>(link.metadataJson) }
                    .getOrDefault(JsonObject(emptyMap()))
                val payload = ExternalLinkPushPayloadDto(
                    sourceType = link.sourceType,
                    sourceId = link.sourceId,
                    app = link.app,
                    entityType = link.entityType,
                    externalId = link.externalId,
                    relation = link.relation,
                    label = link.label,
                    urlPath = link.urlPath,
                    metadata = meta,
                    notes = link.notes,
                    createdAt = IsoTime.toIsoUtc(link.createdAt),
                    updatedAt = IsoTime.toIsoUtc(link.updatedAt),
                    deletedAt = link.deletedAt?.let { IsoTime.toIsoUtc(it) },
                )
                SyncPushMutationDto(
                    mutationId = outbox.mutationId,
                    entity = "external_link",
                    id = link.id,
                    baseRevision = link.revision,
                    payload = SyncJson.encodeToJsonElement(payload),
                )
            }
            "vault_keyring" -> {
                val kr = db.vaultDao().getKeyring() ?: return null
                val payload = VaultKeyringPushPayloadDto(
                    version = kr.version,
                    kdf = kr.kdf,
                    kdfIterations = kr.kdfIterations,
                    saltB64 = kr.saltB64,
                    wrappedVmkB64 = kr.wrappedVmkB64,
                    vmkNonceB64 = kr.vmkNonceB64,
                    keyCheckB64 = kr.keyCheckB64,
                    keyCheckNonceB64 = kr.keyCheckNonceB64,
                    recoverySaltB64 = kr.recoverySaltB64,
                    recoveryWrappedVmkB64 = kr.recoveryWrappedVmkB64,
                    recoveryNonceB64 = kr.recoveryNonceB64,
                )
                SyncPushMutationDto(
                    mutationId = outbox.mutationId,
                    entity = "vault_keyring",
                    id = "keyring",
                    baseRevision = kr.revision,
                    payload = SyncJson.encodeToJsonElement(payload),
                )
            }
            "vault_item" -> {
                val vi = db.vaultDao().getItem(outbox.entityId) ?: return null
                val env = VaultJson.decodeFromString<VaultEncryptedEnvelope>(vi.encryptedEnvelopeJson)
                val fps = runCatching { SyncJson.decodeFromString<List<String>>(vi.attachmentFingerprintsJson) }
                    .getOrDefault(emptyList())
                val payload = VaultItemPushPayloadDto(
                    category = vi.category,
                    scope = vi.scope,
                    starred = vi.starred,
                    expiresOn = vi.expiresOn,
                    encryptedEnvelope = env,
                    attachmentFingerprints = fps,
                    createdAt = IsoTime.toIsoUtc(vi.createdAt),
                    updatedAt = IsoTime.toIsoUtc(vi.updatedAt),
                    deletedAt = vi.deletedAt?.let { IsoTime.toIsoUtc(it) },
                )
                SyncPushMutationDto(
                    mutationId = outbox.mutationId,
                    entity = "vault_item",
                    id = vi.id,
                    baseRevision = vi.revision,
                    payload = SyncJson.encodeToJsonElement(payload),
                )
            }
            else -> null
        }
    }

    private suspend fun applyPushRecord(item: SyncPushResultItemDto) {
        val recordJson = item.record ?: return
        when (item.entity) {
            "entry" -> {
                val dto = SyncJson.decodeFromJsonElement<SyncEntryDto>(recordJson)
                upsertSyncedEntryDto(dto, syncState = EntryEntity.SYNC_SYNCED)
            }
            "open_loop" -> {
                val dto = SyncJson.decodeFromJsonElement<SyncOpenLoopDto>(recordJson)
                db.openLoopDao().upsert(dto.toEntity(syncState = EntryEntity.SYNC_SYNCED))
            }
            "review" -> {
                val dto = SyncJson.decodeFromJsonElement<SyncReviewDto>(recordJson)
                db.reviewDao().upsert(dto.toEntity(syncState = EntryEntity.SYNC_SYNCED))
            }
            "soul_record" -> {
                val dto = SyncJson.decodeFromJsonElement<SyncSoulRecordDto>(recordJson)
                db.soulRecordDao().upsert(dto.toEntity(syncState = EntryEntity.SYNC_SYNCED))
            }
            "external_link" -> {
                val dto = SyncJson.decodeFromJsonElement<SyncExternalLinkDto>(recordJson)
                db.externalLinkDao().upsert(dto.toEntity(syncState = EntryEntity.SYNC_SYNCED))
            }
            "vault_keyring" -> {
                val dto = SyncJson.decodeFromJsonElement<SyncVaultKeyringDto>(recordJson)
                db.vaultDao().upsertKeyring(dto.toEntity())
            }
            "vault_item" -> {
                val dto = SyncJson.decodeFromJsonElement<SyncVaultItemDto>(recordJson)
                db.vaultDao().upsertItem(dto.toEntity(syncState = EntryEntity.SYNC_SYNCED))
            }
        }
    }

    private suspend fun applyPushConflictCopy(entityType: String, copyJson: kotlinx.serialization.json.JsonElement) {
        when (entityType) {
            "entry" -> {
                val dto = SyncJson.decodeFromJsonElement<SyncEntryDto>(copyJson)
                upsertSyncedEntryDto(dto, syncState = EntryEntity.SYNC_CONFLICT)
            }
            "review" -> {
                val dto = SyncJson.decodeFromJsonElement<SyncReviewDto>(copyJson)
                db.reviewDao().upsert(dto.toEntity(syncState = EntryEntity.SYNC_CONFLICT))
            }
            "soul_record" -> {
                val dto = SyncJson.decodeFromJsonElement<SyncSoulRecordDto>(copyJson)
                db.soulRecordDao().upsert(dto.toEntity(syncState = EntryEntity.SYNC_CONFLICT))
            }
            "vault_item" -> {
                val dto = SyncJson.decodeFromJsonElement<SyncVaultItemDto>(copyJson)
                db.vaultDao().upsertItem(dto.toEntity(syncState = EntryEntity.SYNC_CONFLICT))
            }
        }
    }

    private suspend fun applyPulledEntry(dto: SyncEntryDto): PullReconcileResult {
        val local = db.entryDao().getRaw(dto.id)
        if (local == null || local.syncState == EntryEntity.SYNC_SYNCED || local.dirtyChannels.isBlank()) {
            val state = if (dto.conflictOfId != null) EntryEntity.SYNC_CONFLICT else EntryEntity.SYNC_SYNCED
            upsertSyncedEntryDto(dto, syncState = state)
            return if (dto.conflictOfId != null) PullReconcileResult.CONFLICT else PullReconcileResult.APPLIED
        }

        // Local row still has unpushed edits: attempt deterministic Smart Auto-Merge before falling back to conflict copy.
        val localDirty = DirtyChannel.parseCsv(local.dirtyChannels)
        val remoteDirty = buildSet {
            if (dto.channelRevs.text > local.textRev) add(DirtyChannel.TEXT)
            if (dto.channelRevs.ink > local.inkRev) add(DirtyChannel.INK)
            if (dto.channelRevs.transcript > local.transcriptRev) add(DirtyChannel.TRANSCRIPT)
            if (dto.channelRevs.meta > local.metaRev) add(DirtyChannel.META)
        }

        val localTags = db.entryDao().getTags(local.id)
        val localRefs = runCatching { SyncJson.decodeFromString<List<String>>(local.referencedEntryIdsJson) }
            .getOrDefault(emptyList())
        val localTranscript = if (local.transcriptText != null && local.transcriptFingerprint != null) {
            TranscriptDto(
                text = local.transcriptText,
                engine = local.transcriptEngine,
                language = local.transcriptLang,
                editedByUser = local.transcriptEdited,
                inkFingerprint = local.transcriptFingerprint,
                updatedAt = IsoTime.toIsoUtc(local.transcriptUpdatedAt ?: local.updatedAt),
            )
        } else {
            null
        }
        val localSnap = EntryMergeSnapshot(
            entryDate = local.date,
            title = local.title,
            bodyMarkdown = local.bodyMd,
            tags = localTags,
            mood = local.mood,
            energy = local.energy,
            starred = local.starred,
            aiVisible = local.aiVisible,
            authorType = local.authorType,
            authorName = local.authorName,
            referencedEntryIds = localRefs,
            inkFingerprint = local.inkFingerprint,
            inkStrokeCount = local.inkStrokeCount,
            transcript = localTranscript,
            deletedAt = local.deletedAt,
        )
        val remoteSnap = EntryMergeSnapshot(
            entryDate = dto.entryDate,
            title = dto.title,
            bodyMarkdown = dto.bodyMarkdown,
            tags = dto.tags,
            mood = dto.mood,
            energy = dto.energy,
            starred = dto.starred,
            aiVisible = dto.aiVisible,
            authorType = if (dto.authorType == EntryEntity.AUTHOR_AI) EntryEntity.AUTHOR_AI else EntryEntity.AUTHOR_HUMAN,
            authorName = dto.authorName,
            referencedEntryIds = dto.referencedEntryIds,
            inkFingerprint = dto.inkFingerprint,
            inkStrokeCount = dto.inkStrokeCount,
            transcript = dto.transcript,
            deletedAt = dto.deletedAt?.let { IsoTime.fromIsoUtc(it) },
        )

        when (val outcome = SyncMerger.smartMergeOnPull(remoteSnap, localSnap, localDirty, remoteDirty)) {
            is SmartMergeOutcome.Merged -> {
                val m = outcome.merged
                val remainingDirtyCsv = DirtyChannel.formatCsv(outcome.localStillDirtyChannels)
                val converged = outcome.localStillDirtyChannels.isEmpty()
                val mergedEntity = local.copy(
                    date = m.entryDate,
                    title = m.title,
                    bodyMd = m.bodyMarkdown,
                    inkFingerprint = m.inkFingerprint,
                    inkStrokeCount = m.inkStrokeCount,
                    transcriptText = m.transcript?.text,
                    transcriptFingerprint = m.transcript?.inkFingerprint,
                    transcriptLang = m.transcript?.language ?: "en-US",
                    transcriptEngine = m.transcript?.engine ?: "manual",
                    transcriptEdited = m.transcript?.editedByUser ?: false,
                    transcriptUpdatedAt = m.transcript?.updatedAt?.let { IsoTime.fromIsoUtc(it) },
                    mood = m.mood,
                    energy = m.energy,
                    starred = m.starred,
                    aiVisible = m.aiVisible,
                    authorType = m.authorType,
                    authorName = m.authorName,
                    referencedEntryIdsJson = SyncJson.encodeToString(m.referencedEntryIds),
                    serverRevision = dto.revision,
                    baseRevision = dto.revision,
                    textRev = dto.channelRevs.text,
                    inkRev = dto.channelRevs.ink,
                    transcriptRev = dto.channelRevs.transcript,
                    metaRev = dto.channelRevs.meta,
                    dirtyChannels = remainingDirtyCsv,
                    syncState = if (converged) EntryEntity.SYNC_SYNCED else EntryEntity.SYNC_PENDING_UPSERT,
                )
                db.entryDao().upsert(mergedEntity)
                db.entryDao().clearTags(dto.id)
                val cleanTags = SyncMerger.sanitizeTags(m.tags)
                if (cleanTags.isNotEmpty()) {
                    db.entryDao().insertTags(cleanTags.map { EntryTagEntity(dto.id, it) })
                }
                if (converged) {
                    db.syncDao().deleteOutboxForEntity("entry", dto.id)
                } else {
                    val existingOutbox = db.syncDao().findOutbox("entry", dto.id)
                    if (existingOutbox != null) {
                        db.syncDao().upsertOutbox(
                            existingOutbox.copy(changedChannels = remainingDirtyCsv, lastError = null),
                        )
                    }
                }
                return PullReconcileResult.MERGED
            }
            is SmartMergeOutcome.Conflict -> {
                // Overlapping unmergeable edit: preserve local snapshot as conflict copy and accept remote canonical row.
                val conflictId = UUID.randomUUID().toString()
                val copyEntry = local.copy(
                    id = conflictId,
                    title = if (local.title.endsWith("(Conflict copy)")) local.title else SyncMerger.sanitizeTitle("${local.title} (Conflict copy)"),
                    conflictOfId = dto.id,
                    deletedAt = null,
                    serverRevision = 0,
                    baseRevision = 0,
                    syncState = EntryEntity.SYNC_CONFLICT,
                    dirtyChannels = "text,ink,transcript,meta",
                )
                db.entryDao().upsert(copyEntry)
                if (localTags.isNotEmpty()) {
                    db.entryDao().insertTags(localTags.map { EntryTagEntity(conflictId, it) })
                }
                db.syncDao().deleteOutboxForEntity("entry", local.id)
                upsertSyncedEntryDto(dto, syncState = EntryEntity.SYNC_SYNCED)
                return PullReconcileResult.CONFLICT
            }
        }
    }

    private suspend fun applyPulledOpenLoop(dto: SyncOpenLoopDto) {
        val local = db.openLoopDao().get(dto.id)
        val remoteUpdated = IsoTime.fromIsoUtc(dto.updatedAt)
        if (local != null && local.syncState != EntryEntity.SYNC_SYNCED && local.updatedAt > remoteUpdated) {
            return
        }
        db.openLoopDao().upsert(dto.toEntity(syncState = EntryEntity.SYNC_SYNCED))
    }

    private suspend fun applyPulledReview(dto: SyncReviewDto): Boolean {
        val local = db.reviewDao().get(dto.id)
        if (local != null && local.syncState != EntryEntity.SYNC_SYNCED && local.bodyMarkdown != dto.bodyMarkdown) {
            val copyId = UUID.randomUUID().toString()
            db.reviewDao().upsert(
                local.copy(
                    id = copyId,
                    title = "${local.title} (Conflict copy)",
                    conflictOfId = dto.id,
                    deletedAt = null,
                    revision = 0,
                    syncState = EntryEntity.SYNC_CONFLICT,
                ),
            )
            db.syncDao().deleteOutboxForEntity("review", local.id)
            db.reviewDao().upsert(dto.toEntity(syncState = EntryEntity.SYNC_SYNCED))
            return true
        }
        val state = if (dto.conflictOfId != null) EntryEntity.SYNC_CONFLICT else EntryEntity.SYNC_SYNCED
        db.reviewDao().upsert(dto.toEntity(syncState = state))
        return dto.conflictOfId != null
    }

    private suspend fun upsertSyncedEntryDto(dto: SyncEntryDto, syncState: String) {
        val entity = EntryEntity(
            id = dto.id,
            date = dto.entryDate,
            title = dto.title,
            bodyMd = dto.bodyMarkdown,
            inkFingerprint = dto.inkFingerprint,
            inkStrokeCount = dto.inkStrokeCount,
            transcriptText = dto.transcript?.text,
            transcriptFingerprint = dto.transcript?.inkFingerprint,
            transcriptLang = dto.transcript?.language ?: "en-US",
            transcriptEngine = dto.transcript?.engine ?: "manual",
            transcriptEdited = dto.transcript?.editedByUser ?: false,
            transcriptUpdatedAt = dto.transcript?.updatedAt?.let { IsoTime.fromIsoUtc(it) },
            mood = dto.mood,
            energy = dto.energy,
            starred = dto.starred,
            aiVisible = dto.aiVisible,
            authorType = if (dto.authorType == EntryEntity.AUTHOR_AI) EntryEntity.AUTHOR_AI else EntryEntity.AUTHOR_HUMAN,
            authorName = dto.authorName,
            referencedEntryIdsJson = SyncJson.encodeToString(dto.referencedEntryIds),
            createdAt = IsoTime.fromIsoUtc(dto.createdAt),
            updatedAt = IsoTime.fromIsoUtc(dto.updatedAt),
            deletedAt = dto.deletedAt?.let { IsoTime.fromIsoUtc(it) },
            serverRevision = dto.revision,
            baseRevision = dto.revision,
            dirtyChannels = "",
            syncState = syncState,
            conflictOfId = dto.conflictOfId,
            textRev = dto.channelRevs.text,
            inkRev = dto.channelRevs.ink,
            transcriptRev = dto.channelRevs.transcript,
            metaRev = dto.channelRevs.meta,
        )
        db.entryDao().upsert(entity)
        db.entryDao().clearTags(dto.id)
        val tags = dto.tags.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().sorted()
        if (tags.isNotEmpty()) {
            db.entryDao().insertTags(tags.map { EntryTagEntity(dto.id, it) })
        }
    }

    private fun SyncOpenLoopDto.toEntity(syncState: String): OpenLoopEntity = OpenLoopEntity(
        id = id,
        sourceEntryId = sourceEntryId,
        quote = quote,
        title = title,
        status = status,
        revisitDate = revisitDate,
        resolvedByEntryId = resolvedByEntryId,
        resolutionNote = resolutionNote,
        revision = revision,
        createdAt = IsoTime.fromIsoUtc(createdAt),
        updatedAt = IsoTime.fromIsoUtc(updatedAt),
        deletedAt = deletedAt?.let { IsoTime.fromIsoUtc(it) },
        syncState = syncState,
    )

    private fun SyncReviewDto.toEntity(syncState: String): ReviewEntity = ReviewEntity(
        id = id,
        kind = kind,
        periodKey = periodKey,
        status = status,
        title = title,
        bodyMarkdown = bodyMarkdown,
        citedEntryIdsJson = SyncJson.encodeToString(citedEntryIds),
        focusIntentionsJson = SyncJson.encodeToString(focusIntentions),
        conflictOfId = conflictOfId,
        revision = revision,
        createdAt = IsoTime.fromIsoUtc(createdAt),
        updatedAt = IsoTime.fromIsoUtc(updatedAt),
        deletedAt = deletedAt?.let { IsoTime.fromIsoUtc(it) },
        syncState = syncState,
    )

    private fun SyncProposalDto.toEntity(): ProposalEntity = ProposalEntity(
        id = id,
        summary = summary,
        rationale = rationale,
        changesJson = SyncJson.encodeToString(changes),
        status = status,
        source = source,
        createdAt = IsoTime.fromIsoUtc(createdAt),
        updatedAt = IsoTime.fromIsoUtc(updatedAt),
    )

    private suspend fun applyPulledSoulRecord(dto: SyncSoulRecordDto): Boolean {
        val local = db.soulRecordDao().getRaw(dto.id)
        if (local == null || local.syncState == EntryEntity.SYNC_SYNCED || local.dirtyChannels.isBlank()) {
            val state = if (dto.conflictOfId != null) EntryEntity.SYNC_CONFLICT else EntryEntity.SYNC_SYNCED
            db.soulRecordDao().upsert(dto.toEntity(syncState = state))
            return dto.conflictOfId != null
        }
        val localDirty = SoulDirtyChannel.parseCsv(local.dirtyChannels)
        val remoteDirty = buildSet {
            if (dto.channelRevs.content > local.contentRev) add(SoulDirtyChannel.CONTENT)
            if (dto.channelRevs.meta > local.metaRev) add(SoulDirtyChannel.META)
        }
        val deleteOverlap = (local.deletedAt != null) xor (dto.deletedAt != null)
        val overlap = (localDirty intersect remoteDirty).isNotEmpty() || deleteOverlap
        if (!overlap) {
            val merged = local.copy(
                title = if (SoulDirtyChannel.CONTENT in localDirty) local.title else dto.title,
                summary = if (SoulDirtyChannel.CONTENT in localDirty) local.summary else dto.summary,
                bodyMarkdown = if (SoulDirtyChannel.CONTENT in localDirty) local.bodyMarkdown else dto.bodyMarkdown,
                attributesJson = if (SoulDirtyChannel.CONTENT in localDirty) local.attributesJson else SyncJson.encodeToString(dto.attributes),
                domain = if (SoulDirtyChannel.META in localDirty) local.domain else dto.domain,
                kind = if (SoulDirtyChannel.META in localDirty) local.kind else dto.kind,
                scope = if (SoulDirtyChannel.META in localDirty) local.scope else dto.scope,
                tagsJson = if (SoulDirtyChannel.META in localDirty) local.tagsJson else SyncJson.encodeToString(dto.tags),
                status = if (SoulDirtyChannel.META in localDirty) local.status else dto.status,
                confidence = if (SoulDirtyChannel.META in localDirty) local.confidence else dto.confidence,
                pinned = if (SoulDirtyChannel.META in localDirty) local.pinned else dto.pinned,
                aiVisibility = if (SoulDirtyChannel.META in localDirty) local.aiVisibility else dto.aiVisibility,
                effectiveFrom = if (SoulDirtyChannel.META in localDirty) local.effectiveFrom else dto.effectiveFrom,
                effectiveTo = if (SoulDirtyChannel.META in localDirty) local.effectiveTo else dto.effectiveTo,
                serverRevision = dto.revision,
                baseRevision = dto.revision,
                contentRev = dto.channelRevs.content,
                metaRev = dto.channelRevs.meta,
            )
            db.soulRecordDao().upsert(merged)
            return false
        }
        val conflictId = UUID.randomUUID().toString()
        db.soulRecordDao().upsert(
            local.copy(
                id = conflictId,
                title = if (local.title.endsWith("(Conflict copy)")) local.title else "${local.title} (Conflict copy)",
                conflictOfId = dto.id,
                deletedAt = null,
                serverRevision = 0,
                baseRevision = 0,
                syncState = EntryEntity.SYNC_CONFLICT,
                dirtyChannels = "content,meta",
            ),
        )
        db.syncDao().deleteOutboxForEntity("soul_record", local.id)
        db.soulRecordDao().upsert(dto.toEntity(syncState = EntryEntity.SYNC_SYNCED))
        return true
    }

    private suspend fun applyPulledExternalLink(dto: SyncExternalLinkDto) {
        val local = db.externalLinkDao().get(dto.id)
        val remoteUpdated = IsoTime.fromIsoUtc(dto.updatedAt)
        if (local != null && local.syncState != EntryEntity.SYNC_SYNCED && local.updatedAt > remoteUpdated) {
            return
        }
        db.externalLinkDao().upsert(dto.toEntity(syncState = EntryEntity.SYNC_SYNCED))
    }

    private suspend fun applyPulledVaultItem(dto: SyncVaultItemDto): Boolean {
        val local = db.vaultDao().getItem(dto.id)
        if (local != null && local.syncState != EntryEntity.SYNC_SYNCED && local.revision < dto.revision) {
            val copyId = UUID.randomUUID().toString()
            db.vaultDao().upsertItem(
                local.copy(
                    id = copyId,
                    conflictOfId = dto.id,
                    deletedAt = null,
                    revision = 0,
                    syncState = EntryEntity.SYNC_CONFLICT,
                ),
            )
            db.syncDao().deleteOutboxForEntity("vault_item", local.id)
            db.vaultDao().upsertItem(dto.toEntity(syncState = EntryEntity.SYNC_SYNCED))
            return true
        }
        val state = if (dto.conflictOfId != null) EntryEntity.SYNC_CONFLICT else EntryEntity.SYNC_SYNCED
        db.vaultDao().upsertItem(dto.toEntity(syncState = state))
        return dto.conflictOfId != null
    }

    private fun SyncSoulRecordDto.toEntity(syncState: String): SoulRecordEntity = SoulRecordEntity(
        id = id,
        domain = domain,
        kind = kind,
        scope = scope,
        title = title,
        summary = summary,
        bodyMarkdown = bodyMarkdown,
        attributesJson = SyncJson.encodeToString(attributes),
        tagsJson = SyncJson.encodeToString(tags.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().sorted()),
        status = status,
        confidence = confidence,
        pinned = pinned,
        aiVisibility = aiVisibility,
        effectiveFrom = effectiveFrom,
        effectiveTo = effectiveTo,
        conflictOfId = conflictOfId,
        contentRev = channelRevs.content,
        metaRev = channelRevs.meta,
        serverRevision = revision,
        baseRevision = revision,
        dirtyChannels = "",
        syncState = syncState,
        source = source,
        createdAt = IsoTime.fromIsoUtc(createdAt),
        updatedAt = IsoTime.fromIsoUtc(updatedAt),
        deletedAt = deletedAt?.let { IsoTime.fromIsoUtc(it) },
    )

    private fun SyncExternalLinkDto.toEntity(syncState: String): ExternalLinkEntity = ExternalLinkEntity(
        id = id,
        sourceType = sourceType,
        sourceId = sourceId,
        app = app,
        entityType = entityType,
        externalId = externalId,
        relation = relation,
        label = label,
        urlPath = urlPath,
        metadataJson = SyncJson.encodeToString(metadata),
        notes = notes,
        revision = revision,
        createdAt = IsoTime.fromIsoUtc(createdAt),
        updatedAt = IsoTime.fromIsoUtc(updatedAt),
        deletedAt = deletedAt?.let { IsoTime.fromIsoUtc(it) },
        syncState = syncState,
    )

    private fun SyncVaultKeyringDto.toEntity(): VaultKeyringEntity = VaultKeyringEntity(
        id = 1,
        version = version,
        kdf = kdf,
        kdfIterations = kdfIterations,
        saltB64 = saltB64,
        wrappedVmkB64 = wrappedVmkB64,
        vmkNonceB64 = vmkNonceB64,
        keyCheckB64 = keyCheckB64,
        keyCheckNonceB64 = keyCheckNonceB64,
        recoverySaltB64 = recoverySaltB64,
        recoveryWrappedVmkB64 = recoveryWrappedVmkB64,
        recoveryNonceB64 = recoveryNonceB64,
        revision = revision,
        createdAt = IsoTime.fromIsoUtc(createdAt),
        updatedAt = IsoTime.fromIsoUtc(updatedAt),
        syncState = EntryEntity.SYNC_SYNCED,
    )

    private fun SyncVaultItemDto.toEntity(syncState: String): VaultItemEntity = VaultItemEntity(
        id = id,
        category = category,
        scope = scope,
        starred = starred,
        expiresOn = expiresOn,
        encryptedEnvelopeJson = VaultJson.encodeToString(encryptedEnvelope),
        attachmentFingerprintsJson = SyncJson.encodeToString(attachmentFingerprints),
        conflictOfId = conflictOfId,
        revision = revision,
        createdAt = IsoTime.fromIsoUtc(createdAt),
        updatedAt = IsoTime.fromIsoUtc(updatedAt),
        deletedAt = deletedAt?.let { IsoTime.fromIsoUtc(it) },
        syncState = syncState,
    )

    private fun SyncConnectorSnapshotDto.toEntity(): ConnectorSnapshotEntity = ConnectorSnapshotEntity(
        app = app,
        status = status,
        summaryJson = SyncJson.encodeToString(summary),
        errorMessage = errorMessage,
        fetchedAt = IsoTime.fromIsoUtc(fetchedAt),
        updatedAt = IsoTime.fromIsoUtc(updatedAt),
    )

    private suspend fun mapFailure(t: Throwable): SyncOutcome {
        if (t is ApiHttpException && (t.statusCode == 401 || t.statusCode == 403)) {
            val current = db.syncDao().getSyncState() ?: SyncStateEntity()
            db.syncDao().upsertSyncState(current.copy(lastError = "Authentication failed (${t.statusCode})"))
            return SyncOutcome.AuthFailed
        }
        val msg = t.message ?: t::class.java.simpleName
        return recordErrorAndReturn(SyncOutcome.TransientError(msg))
    }

    private suspend fun recordErrorAndReturn(err: SyncOutcome.TransientError): SyncOutcome {
        val current = db.syncDao().getSyncState() ?: SyncStateEntity()
        db.syncDao().upsertSyncState(current.copy(lastError = err.message))
        return err
    }
}
