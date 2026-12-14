package app.almanac.journal.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.almanac.journal.data.JournalRepository
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.DirtyChannel
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.data.db.OpenLoopEntity
import app.almanac.journal.ui.home.HomeViewModel
import app.almanac.journal.ui.search.SearchViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class HomeAndSearchViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var db: AlmanacDatabase
    private lateinit var repo: JournalRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        db = AlmanacDatabase.buildInMemory(
            ApplicationProvider.getApplicationContext<Context>(),
            executor = testDispatcher.asExecutor(),
        )
        repo = JournalRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun homeObservesSelectedDateOnThisDayAndOpenLoopQuickComplete() = runTest(testDispatcher) {
        repo.upsertEntry(EntryEntity.newLocal("e-25", "2025-10-20", "Last year", "Old note", 100L), emptyList(), null, setOf(DirtyChannel.TEXT))
        repo.upsertEntry(EntryEntity.newLocal("e-26", "2026-10-20", "Today", "New note", 200L), emptyList(), null, setOf(DirtyChannel.TEXT))
        repo.upsertOpenLoop(OpenLoopEntity("l-1", "e-26", "call dentist", "Book dentist", "open", null, null, null, 1, 200L, 200L, null))

        val vm = HomeViewModel(repo, db, initialDate = LocalDate.of(2026, 10, 20))
        val state = vm.uiState.first { it.selectedDayEntries.isNotEmpty() }
        assertEquals(listOf("e-26"), state.selectedDayEntries.map { it.entry.id })
        assertEquals(listOf("e-25"), state.onThisDay.map { it.id })
        assertEquals(listOf("l-1"), state.openLoops.map { it.id })

        vm.resolveLoop("l-1")
        advanceUntilIdle()
        assertEquals("resolved", db.openLoopDao().get("l-1")?.status)
        assertTrue(db.syncDao().pendingOutbox().any { it.entityType == "open_loop" && it.entityId == "l-1" })
    }

    @Test
    fun searchFiltersAcrossTypedMarkdownTranscriptAndPrivateToggle() = runTest(testDispatcher) {
        repo.upsertEntry(EntryEntity.newLocal("e-pub", "2026-10-20", "Public", "Cedar grove", 100L).copy(aiVisible = true), emptyList(), null, setOf(DirtyChannel.TEXT))
        repo.upsertEntry(EntryEntity.newLocal("e-priv", "2026-10-20", "Secret", "Cedar diary", 200L).copy(aiVisible = false), emptyList(), null, setOf(DirtyChannel.TEXT))

        val vm = SearchViewModel(repo)
        vm.onQueryChange("Cedar")
        val all = vm.results.first { it.size == 2 }
        assertEquals(setOf("e-pub", "e-priv"), all.map { it.entry.id }.toSet())

        vm.setIncludePrivate(false)
        val publicOnly = vm.results.first { it.size == 1 }
        assertEquals(listOf("e-pub"), publicOnly.map { it.entry.id })
    }
}
