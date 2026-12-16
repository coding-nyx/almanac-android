package app.almanac.journal.ui.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.almanac.journal.data.JournalRepository
import app.almanac.journal.data.db.DirtyChannel
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.ink.InkDocument
import app.almanac.journal.ink.InkFingerprint
import app.almanac.journal.ink.InkStroke
import app.almanac.journal.ink.TranscriptionController
import app.almanac.journal.sync.SyncJson
import app.almanac.journal.sync.SyncMerger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

sealed interface ConflictResolution {
    data object KEEP_BOTH : ConflictResolution
    data object KEEP_THIS_COPY : ConflictResolution
    data object DISCARD_COPY : ConflictResolution
    data class MERGE_BOTH(val mergedTitle: String, val mergedBody: String) : ConflictResolution
}

data class ReferencedEntrySummary(
    val id: String,
    val date: String,
    val title: String,
)

data class EditorUiState(
    val entryId: String,
    val date: String,
    val title: String = "",
    val bodyMd: String = "",
    val strokes: List<InkStroke> = emptyList(),
    val tags: List<String> = emptyList(),
    val mood: String? = null,
    val energy: Int? = null,
    val starred: Boolean = false,
    val aiVisible: Boolean = true,
    val authorType: String = EntryEntity.AUTHOR_HUMAN,
    val authorName: String? = null,
    val referencedEntries: List<ReferencedEntrySummary> = emptyList(),
    val transcriptText: String? = null,
    val transcriptFingerprint: String? = null,
    val transcriptLang: String = "en-US",
    val transcriptEngine: String = "manual",
    val transcriptEdited: Boolean = false,
    val transcriptUpdatedAt: Long? = null,
    val currentInkFingerprint: String? = null,
    val inkModifiedSinceTranscript: Boolean = false,
    val conflictOfId: String? = null,
    val syncState: String = EntryEntity.SYNC_PENDING_UPSERT,
    val conflictingEntry: EntryEntity? = null,
    val conflictingTags: List<String> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val lastSavedAt: Long? = null,
    val isDeleted: Boolean = false,
    val showConsentDialog: Boolean = false,
    val showReplaceTranscriptConfirm: Boolean = false,
) {
    val isAiEntry: Boolean
        get() = authorType == EntryEntity.AUTHOR_AI

    val isTranscriptStale: Boolean
        get() = strokes.isNotEmpty() &&
            transcriptText != null &&
            (inkModifiedSinceTranscript || (currentInkFingerprint != null && transcriptFingerprint != currentInkFingerprint))
}

class EditorViewModel(
    private val repo: JournalRepository,
    entryId: String?,
    initialDate: String = LocalDate.now().toString(),
    private val transcriptionController: TranscriptionController? = null,
    private val onSaved: () -> Unit = {},
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val resolvedId = entryId ?: UUID.randomUUID().toString()
    private var loadedEntity: EntryEntity? = null
    private var existedInDb: Boolean = false
    private val dirtyChannels = linkedSetOf<DirtyChannel>()
    private var inkChangedSinceSave = false
    private var clearConflictOnNextSave = false
    private var debounceJob: Job? = null
    private var fingerprintJob: Job? = null

    private val _uiState = MutableStateFlow(
        EditorUiState(
            entryId = resolvedId,
            date = initialDate,
            isLoading = entryId != null,
        ),
    )
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    init {
        if (entryId != null) {
            viewModelScope.launch {
                val loaded = repo.getEntry(entryId)
                if (loaded != null) {
                    val e = loaded.entry
                    loadedEntity = e
                    existedInDb = true
                    val conflictTargetWithInk = e.conflictOfId?.let { repo.getEntry(it) }
                    val refIds = runCatching { SyncJson.decodeFromString<List<String>>(e.referencedEntryIdsJson) }
                        .getOrDefault(emptyList())
                    val refSummaries = refIds.mapNotNull { refId ->
                        repo.getEntry(refId)?.entry?.let { ref ->
                            ReferencedEntrySummary(
                                id = ref.id,
                                date = ref.date,
                                title = ref.title.ifBlank { ref.date },
                            )
                        }
                    }
                    _uiState.update {
                        it.copy(
                            entryId = e.id,
                            date = e.date,
                            title = e.title,
                            bodyMd = e.bodyMd,
                            strokes = loaded.inkDocument?.strokes ?: emptyList(),
                            tags = loaded.tags,
                            mood = e.mood,
                            energy = e.energy,
                            starred = e.starred,
                            aiVisible = e.aiVisible,
                            authorType = e.authorType,
                            authorName = e.authorName,
                            referencedEntries = refSummaries,
                            transcriptText = e.transcriptText,
                            transcriptFingerprint = e.transcriptFingerprint,
                            transcriptLang = e.transcriptLang,
                            transcriptEngine = e.transcriptEngine,
                            transcriptEdited = e.transcriptEdited,
                            transcriptUpdatedAt = e.transcriptUpdatedAt,
                            currentInkFingerprint = e.inkFingerprint,
                            inkModifiedSinceTranscript = false,
                            conflictOfId = e.conflictOfId,
                            syncState = e.syncState,
                            conflictingEntry = conflictTargetWithInk?.entry,
                            conflictingTags = conflictTargetWithInk?.tags ?: emptyList(),
                            isLoading = false,
                            lastSavedAt = e.updatedAt,
                        )
                    }
                } else {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    fun updateTitle(title: String) {
        val clamped = SyncMerger.sanitizeTitle(title)
        if (clamped == _uiState.value.title) return
        _uiState.update { it.copy(title = clamped) }
        markDirty(DirtyChannel.TEXT)
    }

    fun updateBody(body: String) {
        if (body == _uiState.value.bodyMd) return
        _uiState.update { it.copy(bodyMd = body) }
        markDirty(DirtyChannel.TEXT)
    }

    fun insertMarkdownSnippet(prefix: String) {
        val current = _uiState.value.bodyMd
        val separator = if (current.isEmpty() || current.endsWith('\n')) "" else "\n"
        updateBody("$current$separator$prefix")
    }

    fun updateStrokes(strokes: List<InkStroke>) {
        fingerprintJob?.cancel()
        val isEmpty = strokes.isEmpty()
        _uiState.update {
            it.copy(
                strokes = strokes,
                currentInkFingerprint = if (isEmpty) null else it.currentInkFingerprint,
                inkModifiedSinceTranscript = !isEmpty && it.transcriptText != null,
            )
        }
        inkChangedSinceSave = true
        markDirty(DirtyChannel.INK, debounceMs = INK_DEBOUNCE_MS)
        if (!isEmpty) {
            val snapshot = strokes
            fingerprintJob = viewModelScope.launch {
                val fp = withContext(computeDispatcher) {
                    InkFingerprint.compute(snapshot)
                }
                _uiState.update { cur ->
                    if (cur.strokes === snapshot) {
                        cur.copy(
                            currentInkFingerprint = fp,
                            inkModifiedSinceTranscript = cur.transcriptText != null && cur.transcriptFingerprint != fp,
                        )
                    } else {
                        cur
                    }
                }
            }
        }
    }

    fun updateDate(date: String) {
        if (date == _uiState.value.date) return
        _uiState.update { it.copy(date = date) }
        markDirty(DirtyChannel.META)
    }

    fun updateMood(mood: String?) {
        val next = if (_uiState.value.mood == mood) null else mood
        _uiState.update { it.copy(mood = next) }
        markDirty(DirtyChannel.META)
    }

    fun updateEnergy(energy: Int?) {
        val next = if (_uiState.value.energy == energy) null else energy
        _uiState.update { it.copy(energy = next) }
        markDirty(DirtyChannel.META)
    }

    fun toggleStarred() {
        _uiState.update { it.copy(starred = !it.starred) }
        markDirty(DirtyChannel.META)
    }

    fun togglePrivate() {
        _uiState.update { it.copy(aiVisible = !it.aiVisible) }
        markDirty(DirtyChannel.META)
    }

    fun updateTags(tags: List<String>) {
        val normalized = SyncMerger.sanitizeTags(tags)
        _uiState.update { it.copy(tags = normalized) }
        markDirty(DirtyChannel.META)
    }

    fun addTag(rawTag: String) {
        val slug = SyncMerger.sanitizeTag(rawTag) ?: return
        updateTags(_uiState.value.tags + slug)
    }

    fun removeTag(tag: String) {
        updateTags(_uiState.value.tags - tag)
    }

    fun saveTranscript(text: String) {
        transcriptionController?.cancelInFlight()
        val now = System.currentTimeMillis()
        val state = _uiState.value
        val preservedFp = state.transcriptFingerprint ?: state.currentInkFingerprint
        _uiState.update {
            it.copy(
                transcriptText = text,
                transcriptFingerprint = preservedFp,
                transcriptEngine = "manual",
                transcriptEdited = true,
                transcriptUpdatedAt = now,
            )
        }
        markDirty(DirtyChannel.TRANSCRIPT)
    }

    fun requestTranscription(forceReplace: Boolean = false) {
        val ctrl = transcriptionController ?: return
        val state = _uiState.value
        if (state.strokes.isEmpty()) return
        if (!ctrl.hasConsent()) {
            _uiState.update { it.copy(showConsentDialog = true) }
            return
        }
        if (!forceReplace && !state.transcriptText.isNullOrBlank()) {
            _uiState.update { it.copy(showReplaceTranscriptConfirm = true) }
            return
        }
        _uiState.update { it.copy(showConsentDialog = false, showReplaceTranscriptConfirm = false) }
        ctrl.start(state.entryId, state.strokes, state.transcriptLang) { result ->
            _uiState.update {
                it.copy(
                    transcriptText = result.text,
                    transcriptFingerprint = result.inkFingerprint,
                    transcriptEngine = result.engine,
                    transcriptLang = result.language,
                    transcriptEdited = false,
                    transcriptUpdatedAt = result.updatedAt,
                    currentInkFingerprint = result.inkFingerprint,
                    inkModifiedSinceTranscript = false,
                )
            }
            dirtyChannels += DirtyChannel.TRANSCRIPT
            persistCurrentState()
        }
    }

    fun grantTranscriptionConsentAndRun() {
        transcriptionController?.grantConsent()
        _uiState.update { it.copy(showConsentDialog = false) }
        requestTranscription(forceReplace = false)
    }

    fun dismissTranscriptionDialogs() {
        _uiState.update {
            it.copy(
                showConsentDialog = false,
                showReplaceTranscriptConfirm = false,
            )
        }
    }

    fun resolveConflict(resolution: ConflictResolution) {
        when (resolution) {
            ConflictResolution.KEEP_BOTH -> {
                _uiState.update {
                    it.copy(
                        conflictOfId = null,
                        syncState = EntryEntity.SYNC_PENDING_UPSERT,
                        title = it.title.removeSuffix(" (Conflict copy)"),
                    )
                }
                clearConflictOnNextSave = true
                dirtyChannels += DirtyChannel.TEXT
                dirtyChannels += DirtyChannel.META
                flushNow()
            }
            is ConflictResolution.MERGE_BOTH -> {
                val targetId = _uiState.value.conflictOfId
                if (targetId == null) {
                    _uiState.update {
                        it.copy(
                            title = SyncMerger.sanitizeTitle(resolution.mergedTitle),
                            bodyMd = resolution.mergedBody,
                        )
                    }
                    resolveConflict(ConflictResolution.KEEP_BOTH)
                    return
                }
                viewModelScope.launch {
                    withContext(NonCancellable) {
                        val canonicalWithInk = repo.getEntry(targetId)
                        val canonical = canonicalWithInk?.entry
                        val now = System.currentTimeMillis()
                        val s = _uiState.value
                        if (canonical != null) {
                            val combinedTags = SyncMerger.sanitizeTags(canonicalWithInk.tags + s.tags)
                            val updatedCanonical = canonical.copy(
                                title = SyncMerger.sanitizeTitle(resolution.mergedTitle),
                                bodyMd = resolution.mergedBody,
                                mood = canonical.mood ?: s.mood,
                                energy = canonical.energy ?: s.energy,
                                starred = canonical.starred || s.starred,
                                updatedAt = now,
                            )
                            val inkDoc = if (canonical.inkFingerprint == null && s.strokes.isNotEmpty()) {
                                InkDocument(strokes = s.strokes)
                            } else {
                                null
                            }
                            val dirty = buildSet {
                                add(DirtyChannel.TEXT)
                                add(DirtyChannel.META)
                                if (inkDoc != null) add(DirtyChannel.INK)
                            }
                            repo.upsertEntry(
                                entry = updatedCanonical,
                                tags = combinedTags,
                                inkDoc = inkDoc,
                                changedChannels = dirty,
                                clearConflict = true,
                            )
                            repo.softDeleteEntry(s.entryId, now)
                        } else {
                            _uiState.update {
                                it.copy(
                                    title = SyncMerger.sanitizeTitle(resolution.mergedTitle),
                                    bodyMd = resolution.mergedBody,
                                )
                            }
                            resolveConflict(ConflictResolution.KEEP_BOTH)
                            return@withContext
                        }
                        _uiState.update { it.copy(conflictOfId = null, syncState = EntryEntity.SYNC_PENDING_UPSERT, isDeleted = true) }
                        onSaved()
                    }
                }
            }
            ConflictResolution.KEEP_THIS_COPY -> {
                val targetId = _uiState.value.conflictOfId
                if (targetId == null) {
                    resolveConflict(ConflictResolution.KEEP_BOTH)
                    return
                }
                viewModelScope.launch {
                    withContext(NonCancellable) {
                        val canonical = repo.getEntry(targetId)?.entry
                        val now = System.currentTimeMillis()
                        val s = _uiState.value
                        if (canonical != null) {
                            val updatedCanonical = canonical.copy(
                                date = s.date,
                                title = SyncMerger.sanitizeTitle(s.title.removeSuffix(" (Conflict copy)")),
                                bodyMd = s.bodyMd,
                                inkFingerprint = s.currentInkFingerprint,
                                inkStrokeCount = s.strokes.size,
                                transcriptText = s.transcriptText,
                                transcriptFingerprint = s.transcriptFingerprint,
                                transcriptLang = s.transcriptLang,
                                transcriptEngine = s.transcriptEngine,
                                transcriptEdited = s.transcriptEdited,
                                transcriptUpdatedAt = s.transcriptUpdatedAt,
                                mood = s.mood,
                                energy = s.energy,
                                starred = s.starred,
                                aiVisible = s.aiVisible,
                                updatedAt = now,
                            )
                            val inkDoc = if (s.strokes.isEmpty()) InkDocument(strokes = emptyList()) else InkDocument(strokes = s.strokes)
                            repo.upsertEntry(
                                updatedCanonical,
                                s.tags,
                                inkDoc,
                                setOf(DirtyChannel.TEXT, DirtyChannel.INK, DirtyChannel.TRANSCRIPT, DirtyChannel.META),
                                clearConflict = true,
                            )
                            repo.softDeleteEntry(s.entryId, now)
                        } else {
                            resolveConflict(ConflictResolution.KEEP_BOTH)
                            return@withContext
                        }
                        _uiState.update { it.copy(conflictOfId = null, syncState = EntryEntity.SYNC_PENDING_UPSERT, isDeleted = true) }
                        onSaved()
                    }
                }
            }
            ConflictResolution.DISCARD_COPY -> {
                softDelete()
            }
        }
    }

    fun softDelete() {
        debounceJob?.cancel()
        viewModelScope.launch {
            withContext(NonCancellable) {
                if (existedInDb) {
                    repo.softDeleteEntry(_uiState.value.entryId, System.currentTimeMillis())
                    onSaved()
                }
                _uiState.update { it.copy(isDeleted = true) }
            }
        }
    }

    fun flushNow() {
        debounceJob?.cancel()
        viewModelScope.launch {
            withContext(NonCancellable) {
                persistCurrentState()
            }
        }
    }

    private fun markDirty(channel: DirtyChannel, debounceMs: Long = TEXT_DEBOUNCE_MS) {
        dirtyChannels += channel
        debounceJob?.cancel()
        debounceJob = viewModelScope.launch {
            delay(debounceMs)
            persistCurrentState()
        }
    }

    private suspend fun persistCurrentState() {
        val state = _uiState.value
        if (state.isDeleted || state.isLoading) return
        val channels = dirtyChannels.toSet()
        if (channels.isEmpty()) return

        val hasAnyContent = existedInDb ||
            state.title.isNotBlank() ||
            state.bodyMd.isNotBlank() ||
            state.strokes.isNotEmpty() ||
            state.tags.isNotEmpty() ||
            state.mood != null ||
            state.energy != null ||
            state.starred ||
            !state.aiVisible
        if (!hasAnyContent) return

        _uiState.update { it.copy(isSaving = true) }
        val now = System.currentTimeMillis()
        val base = loadedEntity ?: EntryEntity.newLocal(
            id = state.entryId,
            date = state.date,
            title = state.title,
            bodyMd = state.bodyMd,
            nowMs = now,
        )
        val inkDoc = if (inkChangedSinceSave) {
            InkDocument(strokes = state.strokes)
        } else {
            null
        }
        val toSave = base.copy(
            date = state.date,
            title = state.title,
            bodyMd = state.bodyMd,
            inkFingerprint = state.currentInkFingerprint,
            inkStrokeCount = state.strokes.size,
            transcriptText = state.transcriptText,
            transcriptFingerprint = state.transcriptFingerprint,
            transcriptLang = state.transcriptLang,
            transcriptEngine = state.transcriptEngine,
            transcriptEdited = state.transcriptEdited,
            transcriptUpdatedAt = state.transcriptUpdatedAt,
            mood = state.mood,
            energy = state.energy,
            starred = state.starred,
            aiVisible = state.aiVisible,
            conflictOfId = state.conflictOfId,
            syncState = state.syncState,
            updatedAt = now,
        )
        dirtyChannels.clear()
        val didInkChange = inkChangedSinceSave
        inkChangedSinceSave = false
        val shouldClearConflict = clearConflictOnNextSave
        clearConflictOnNextSave = false

        val saved = repo.upsertEntry(
            entry = toSave,
            tags = state.tags,
            inkDoc = if (didInkChange) inkDoc else null,
            changedChannels = channels,
            clearConflict = shouldClearConflict,
        )
        loadedEntity = saved
        existedInDb = true
        _uiState.update {
            it.copy(
                isSaving = false,
                lastSavedAt = now,
                currentInkFingerprint = saved.inkFingerprint,
                inkModifiedSinceTranscript = saved.inkFingerprint != null && saved.transcriptText != null && saved.transcriptFingerprint != saved.inkFingerprint,
            )
        }
        onSaved()
    }

    override fun onCleared() {
        debounceJob?.cancel()
        fingerprintJob?.cancel()
        super.onCleared()
    }

    companion object {
        private const val TEXT_DEBOUNCE_MS = 450L
        private const val INK_DEBOUNCE_MS = 800L
    }
}
