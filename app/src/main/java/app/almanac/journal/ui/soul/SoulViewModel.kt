package app.almanac.journal.ui.soul

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.almanac.journal.data.SoulDomains
import app.almanac.journal.data.SoulRepository
import app.almanac.journal.data.db.ConnectorSnapshotEntity
import app.almanac.journal.data.db.ExternalLinkEntity
import app.almanac.journal.data.db.SoulDirtyChannel
import app.almanac.journal.data.db.SoulRecordEntity
import app.almanac.journal.sync.AlmanacApiClient
import app.almanac.journal.sync.SyncEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

data class SoulUiState(
    val selectedTab: String = "dossier",
    val selectedScope: String = "all",
    val query: String = "",
    val records: List<SoulRecordEntity> = emptyList(),
    val linksBySource: Map<String, List<ExternalLinkEntity>> = emptyMap(),
    val snapshots: Map<String, ConnectorSnapshotEntity> = emptyMap(),
    val compiledSoulMd: String = "",
    val statusMessage: String? = null,
    val isRefreshingEcosystem: Boolean = false,
)

class SoulViewModel(
    private val repo: SoulRepository,
    private val api: AlmanacApiClient,
    private val syncEngine: SyncEngine,
    private val onSyncRequested: () -> Unit,
) : ViewModel() {
    private val selectedTab = MutableStateFlow("dossier")
    private val selectedScope = MutableStateFlow("all")
    private val query = MutableStateFlow("")
    private val statusMessage = MutableStateFlow<String?>(null)
    private val refreshing = MutableStateFlow(false)

    private val filtersFlow = combine(selectedTab, selectedScope, query, statusMessage, refreshing) { t, s, q, msg, ref ->
        FilterBundle(t, s, q, msg, ref)
    }

    val uiState: StateFlow<SoulUiState> = combine(
        filtersFlow,
        repo.observeAllActiveRecords(),
        repo.observeAllLinks(),
        repo.observeConnectorSnapshots(),
    ) { f, records, links, snaps ->
        val filtered = records.filter { r ->
            val domainOk = f.tab == "dossier" || f.tab == "ecosystem" || r.domain == f.tab
            val scopeOk = f.scope == "all" || r.scope == f.scope || r.scope == "shared"
            val q = f.query.trim().lowercase()
            val queryOk = q.isEmpty() ||
                r.title.lowercase().contains(q) ||
                r.summary.lowercase().contains(q) ||
                r.bodyMarkdown.lowercase().contains(q)
            domainOk && scopeOk && queryOk
        }
        val linksMap = links.filter { it.sourceType == "soul_record" }.groupBy { it.sourceId }
        SoulUiState(
            selectedTab = f.tab,
            selectedScope = f.scope,
            query = f.query,
            records = filtered,
            linksBySource = linksMap,
            snapshots = snaps.associateBy { it.app },
            compiledSoulMd = repo.compileSoulMarkdown(records, links, scope = f.scope),
            statusMessage = f.statusMessage,
            isRefreshingEcosystem = f.refreshing,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SoulUiState())

    fun selectTab(tab: String) {
        selectedTab.value = tab
    }

    fun selectScope(scope: String) {
        selectedScope.value = scope
    }

    fun updateQuery(q: String) {
        query.value = q
    }

    fun clearStatus() {
        statusMessage.value = null
    }

    fun saveRecord(
        existing: SoulRecordEntity?,
        domain: String,
        kind: String,
        scope: String,
        title: String,
        summary: String,
        bodyMarkdown: String,
        tags: List<String>,
        aiVisibility: String,
        pinned: Boolean,
        effectiveFrom: String?,
        effectiveTo: String?,
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val entity = if (existing != null) {
                existing.copy(
                    domain = domain,
                    kind = kind,
                    scope = scope,
                    title = cleanTitle,
                    summary = summary.trim(),
                    bodyMarkdown = bodyMarkdown,
                    tagsJson = SoulRepository.encodeTags(tags),
                    aiVisibility = aiVisibility,
                    pinned = pinned,
                    effectiveFrom = effectiveFrom?.takeIf { it.isNotBlank() },
                    effectiveTo = effectiveTo?.takeIf { it.isNotBlank() },
                    updatedAt = now,
                )
            } else {
                SoulRecordEntity(
                    id = UUID.randomUUID().toString(),
                    domain = domain,
                    kind = kind,
                    scope = scope,
                    title = cleanTitle,
                    summary = summary.trim(),
                    bodyMarkdown = bodyMarkdown,
                    tagsJson = SoulRepository.encodeTags(tags),
                    aiVisibility = aiVisibility,
                    pinned = pinned,
                    effectiveFrom = effectiveFrom?.takeIf { it.isNotBlank() },
                    effectiveTo = effectiveTo?.takeIf { it.isNotBlank() },
                    createdAt = now,
                    updatedAt = now,
                )
            }
            repo.upsertRecord(entity, setOf(SoulDirtyChannel.CONTENT, SoulDirtyChannel.META))
            statusMessage.value = if (existing != null) "Updated Soul record" else "Saved Soul record"
            onSyncRequested()
        }
    }

    fun cycleVisibility(record: SoulRecordEntity) {
        val order = listOf("public_to_ai", "summary_only", "private")
        val next = order[(order.indexOf(record.aiVisibility) + 1) % order.size]
        viewModelScope.launch {
            repo.upsertRecord(
                record.copy(aiVisibility = next, updatedAt = System.currentTimeMillis()),
                setOf(SoulDirtyChannel.META),
            )
            statusMessage.value = "Visibility set to ${visibilityLabel(next)}"
            onSyncRequested()
        }
    }

    fun archiveRecord(id: String) {
        viewModelScope.launch {
            repo.archiveRecord(id)
            statusMessage.value = "Archived Soul record"
            onSyncRequested()
        }
    }

    fun attachLink(
        sourceId: String,
        app: String,
        entityType: String,
        externalId: String,
        label: String,
        urlPath: String,
    ) {
        if (externalId.isBlank() || label.isBlank()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            repo.upsertExternalLink(
                ExternalLinkEntity(
                    id = UUID.randomUUID().toString(),
                    sourceType = "soul_record",
                    sourceId = sourceId,
                    app = app,
                    entityType = entityType,
                    externalId = externalId.trim(),
                    label = label.trim(),
                    urlPath = urlPath.trim(),
                    createdAt = now,
                    updatedAt = now,
                ),
            )
            statusMessage.value = "Linked ${app.replaceFirstChar { it.uppercase() }} entity"
            onSyncRequested()
        }
    }

    fun removeLink(linkId: String) {
        viewModelScope.launch {
            repo.deleteExternalLink(linkId)
            statusMessage.value = "Removed external link"
            onSyncRequested()
        }
    }

    fun refreshConnector(app: String) {
        viewModelScope.launch {
            refreshing.value = true
            try {
                val res = api.refreshConnectorSnapshot(app)
                if (res.isSuccess) {
                    syncEngine.syncNow()
                    statusMessage.value = "Refreshed ${app.replaceFirstChar { it.uppercase() }} snapshot"
                } else {
                    statusMessage.value = "Refresh failed: ${res.exceptionOrNull()?.message ?: "hub offline"}"
                }
            } finally {
                refreshing.value = false
            }
        }
    }

    private data class FilterBundle(
        val tab: String,
        val scope: String,
        val query: String,
        val statusMessage: String?,
        val refreshing: Boolean,
    )

    companion object {
        fun visibilityLabel(vis: String): String = when (vis) {
            "public_to_ai" -> "AI Visible"
            "summary_only" -> "Summary Only"
            "private" -> "Private"
            else -> vis
        }

        fun defaultKind(domain: String): String =
            SoulDomains.KINDS_BY_DOMAIN[domain]?.firstOrNull() ?: "principle"
    }
}
