package app.almanac.journal.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.almanac.journal.data.JournalRepository
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.data.db.EntryWithTags
import app.almanac.journal.data.db.OpenLoopEntity
import app.almanac.journal.data.db.SyncStateEntity
import app.almanac.journal.sync.SyncEngine
import app.almanac.journal.sync.SyncOutcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

data class HomeUiState(
    val selectedDate: LocalDate = LocalDate.now(),
    val displayedMonth: YearMonth = YearMonth.from(LocalDate.now()),
    val datesWithEntries: Set<String> = emptySet(),
    val selectedDayEntries: List<EntryWithTags> = emptyList(),
    val onThisDay: List<EntryEntity> = emptyList(),
    val openLoops: List<OpenLoopEntity> = emptyList(),
    val conflictEntries: List<EntryWithTags> = emptyList(),
    val pendingProposalsCount: Int = 0,
    val syncState: SyncStateEntity? = null,
    val outboxCount: Int = 0,
    val isSyncingNow: Boolean = false,
    val syncFeedback: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val repo: JournalRepository,
    private val db: AlmanacDatabase,
    initialDate: LocalDate = LocalDate.now(),
    private val syncEngine: SyncEngine? = null,
    private val onSyncRequested: () -> Unit = {},
) : ViewModel() {

    private val selectedDate = MutableStateFlow(initialDate)
    private val displayedMonth = MutableStateFlow(YearMonth.from(initialDate))
    private val isSyncingNow = MutableStateFlow(false)
    private val syncFeedback = MutableStateFlow<String?>(null)

    private val dayEntriesFlow = selectedDate.flatMapLatest { d ->
        repo.observeEntriesForDate(d.toString())
    }

    private val onThisDayFlow = selectedDate.flatMapLatest { d ->
        val monthDay = "%02d-%02d".format(d.monthValue, d.dayOfMonth)
        repo.observeOnThisDay(monthDay, excludeYear = d.year.toString())
    }

    private val monthDatesFlow = displayedMonth.flatMapLatest { ym ->
        repo.observeDatesWithEntries(ym.toString())
    }

    val uiState: StateFlow<HomeUiState> = combine(
        selectedDate,
        displayedMonth,
        monthDatesFlow,
        dayEntriesFlow,
        onThisDayFlow,
    ) { selDate, month, dates, entries, memories ->
        HomeUiState(
            selectedDate = selDate,
            displayedMonth = month,
            datesWithEntries = dates,
            selectedDayEntries = entries,
            onThisDay = memories,
        )
    }.combine(repo.observeOpenLoops("open")) { state, loops ->
        state.copy(openLoops = loops)
    }.combine(repo.observePendingProposals()) { state, proposals ->
        state.copy(pendingProposalsCount = proposals.size)
    }.combine(db.syncDao().observeSyncState()) { state, sync ->
        state.copy(syncState = sync)
    }.combine(db.syncDao().observeOutboxCount()) { state, outbox ->
        state.copy(outboxCount = outbox)
    }.combine(repo.observeConflictEntries()) { state, conflicts ->
        state.copy(conflictEntries = conflicts)
    }.combine(isSyncingNow) { state, syncing ->
        state.copy(isSyncingNow = syncing)
    }.combine(syncFeedback) { state, msg ->
        state.copy(syncFeedback = msg)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = HomeUiState(
            selectedDate = initialDate,
            displayedMonth = YearMonth.from(initialDate),
        ),
    )

    fun selectDate(date: LocalDate) {
        selectedDate.value = date
        displayedMonth.value = YearMonth.from(date)
    }

    fun previousMonth() {
        displayedMonth.value = displayedMonth.value.minusMonths(1)
    }

    fun nextMonth() {
        displayedMonth.value = displayedMonth.value.plusMonths(1)
    }

    fun jumpToToday() {
        val today = LocalDate.now()
        selectedDate.value = today
        displayedMonth.value = YearMonth.from(today)
    }

    fun syncNow() {
        val engine = syncEngine
        if (engine == null) {
            onSyncRequested()
            return
        }
        viewModelScope.launch {
            isSyncingNow.value = true
            syncFeedback.value = null
            when (val outcome = engine.syncNow()) {
                is SyncOutcome.Synced -> {
                    val parts = buildList {
                        add("${outcome.pushed} pushed")
                        add("${outcome.pulled} pulled")
                        if (outcome.merged > 0) add("${outcome.merged} auto-merged")
                        if (outcome.conflicts > 0) add("${outcome.conflicts} conflict(s)")
                        if (outcome.rejected > 0) add("${outcome.rejected} item warning(s)")
                    }
                    syncFeedback.value = "Synced: ${parts.joinToString(", ")}"
                }
                SyncOutcome.Unconfigured -> syncFeedback.value = "Configure Almanac Hub in Settings first."
                SyncOutcome.AuthFailed -> syncFeedback.value = "Authentication failed (401). Check bearer token."
                is SyncOutcome.TransientError -> syncFeedback.value = outcome.message
            }
            isSyncingNow.value = false
        }
    }

    fun resolveLoop(loopId: String) {
        viewModelScope.launch {
            val current = db.openLoopDao().get(loopId) ?: return@launch
            repo.upsertOpenLoop(
                current.copy(
                    status = "resolved",
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            onSyncRequested()
        }
    }
}
