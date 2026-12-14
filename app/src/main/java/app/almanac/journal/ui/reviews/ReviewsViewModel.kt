package app.almanac.journal.ui.reviews

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.almanac.journal.data.JournalRepository
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.OpenLoopEntity
import app.almanac.journal.data.db.ProposalEntity
import app.almanac.journal.data.db.ReviewEntity
import app.almanac.journal.security.SecureConfigStore
import app.almanac.journal.sync.AlmanacApiClient
import app.almanac.journal.sync.SyncEngine
import app.almanac.journal.sync.SyncJson
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import java.util.UUID

data class ReviewsUiState(
    val reviews: List<ReviewEntity> = emptyList(),
    val openLoops: List<OpenLoopEntity> = emptyList(),
    val proposals: List<ProposalEntity> = emptyList(),
    val loopStatusFilter: String? = "open",
    val isHubConfigured: Boolean = false,
    val isWorking: Boolean = false,
    val message: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewsViewModel(
    private val repo: JournalRepository,
    private val db: AlmanacDatabase,
    private val api: AlmanacApiClient,
    private val engine: SyncEngine,
    private val configStore: SecureConfigStore,
    private val onSyncRequested: () -> Unit = {},
) : ViewModel() {

    private val loopFilter = MutableStateFlow<String?>("open")
    private val working = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    private val filteredLoopsFlow = loopFilter.flatMapLatest { status ->
        repo.observeOpenLoops(status)
    }

    val uiState: StateFlow<ReviewsUiState> = combine(
        repo.observeReviews(),
        filteredLoopsFlow,
        repo.observeAllProposals(),
        loopFilter,
        configStore.config,
    ) { reviews, loops, proposals, filter, cfg ->
        ReviewsUiState(
            reviews = reviews,
            openLoops = loops,
            proposals = proposals,
            loopStatusFilter = filter,
            isHubConfigured = cfg.isConfigured,
        )
    }.combine(working) { state, isWork ->
        state.copy(isWorking = isWork)
    }.combine(message) { state, msg ->
        state.copy(message = msg)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = ReviewsUiState(isHubConfigured = configStore.config.value.isConfigured),
    )

    fun setLoopFilter(status: String?) {
        loopFilter.value = status
    }

    fun clearMessage() {
        message.value = null
    }

    fun saveReview(
        id: String? = null,
        kind: String,
        periodKey: String,
        title: String,
        bodyMarkdown: String,
        focusIntentions: List<String>,
        finalized: Boolean,
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val existing = id?.let { db.reviewDao().get(it) }
            val entity = if (existing != null) {
                existing.copy(
                    kind = kind,
                    periodKey = periodKey.trim(),
                    status = if (finalized) "finalized" else "draft",
                    title = title.trim(),
                    bodyMarkdown = bodyMarkdown,
                    focusIntentionsJson = SyncJson.encodeToString(focusIntentions.filter { it.isNotBlank() }),
                    updatedAt = now,
                )
            } else {
                ReviewEntity(
                    id = UUID.randomUUID().toString(),
                    kind = kind,
                    periodKey = periodKey.trim(),
                    status = if (finalized) "finalized" else "draft",
                    title = title.trim(),
                    bodyMarkdown = bodyMarkdown,
                    citedEntryIdsJson = "[]",
                    focusIntentionsJson = SyncJson.encodeToString(focusIntentions.filter { it.isNotBlank() }),
                    conflictOfId = null,
                    revision = 0,
                    createdAt = now,
                    updatedAt = now,
                    deletedAt = null,
                )
            }
            repo.upsertReview(entity)
            onSyncRequested()
        }
    }

    fun createOpenLoop(title: String, quote: String = "", revisitDate: String? = null) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            repo.upsertOpenLoop(
                OpenLoopEntity(
                    id = UUID.randomUUID().toString(),
                    sourceEntryId = null,
                    quote = quote.trim(),
                    title = title.trim(),
                    status = "open",
                    revisitDate = revisitDate?.trim()?.takeIf { it.isNotEmpty() },
                    resolvedByEntryId = null,
                    resolutionNote = null,
                    revision = 0,
                    createdAt = now,
                    updatedAt = now,
                    deletedAt = null,
                ),
            )
            onSyncRequested()
        }
    }

    fun updateOpenLoopStatus(loopId: String, status: String) {
        viewModelScope.launch {
            val existing = db.openLoopDao().get(loopId) ?: return@launch
            repo.upsertOpenLoop(
                existing.copy(
                    status = status,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            onSyncRequested()
        }
    }

    fun applyProposal(id: String) {
        resolveProposal(id, apply = true)
    }

    fun rejectProposal(id: String) {
        resolveProposal(id, apply = false)
    }

    private fun resolveProposal(id: String, apply: Boolean) {
        if (!configStore.config.value.isConfigured) {
            message.value = "Connect to your Almanac hub to apply or dismiss proposals."
            return
        }
        viewModelScope.launch {
            working.value = true
            message.value = null
            val result = api.resolveProposal(id, apply = apply)
            result.fold(
                onSuccess = {
                    val now = System.currentTimeMillis()
                    db.proposalDao().setStatus(id, if (apply) "applied" else "rejected", now)
                    engine.syncNow()
                    message.value = if (apply) "Proposal applied." else "Proposal dismissed."
                },
                onFailure = { err ->
                    message.value = err.message ?: "Failed to update proposal."
                },
            )
            working.value = false
        }
    }
}
