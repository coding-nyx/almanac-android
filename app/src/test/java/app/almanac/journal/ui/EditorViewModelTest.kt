package app.almanac.journal.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.almanac.journal.data.JournalRepository
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.DirtyChannel
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.ink.InkColorToken
import app.almanac.journal.ink.InkDocument
import app.almanac.journal.ink.InkFingerprint
import app.almanac.journal.ink.InkPoint
import app.almanac.journal.ink.InkStroke
import app.almanac.journal.ui.editor.ConflictResolution
import app.almanac.journal.ui.editor.EditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class EditorViewModelTest {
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
        repo = JournalRepository(db, computeDispatcher = testDispatcher)
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun debouncedAutosaveAndImmediatePauseFlushNeverDropEdits() = runTest(testDispatcher) {
        val vm = EditorViewModel(repo, entryId = null, initialDate = "2026-10-20", computeDispatcher = testDispatcher)
        vm.updateTitle("Evening thoughts")
        vm.updateBody("Quiet rain outside.")
        vm.flushNow()
        advanceUntilIdle()

        val saved = db.entryDao().getRaw(vm.uiState.value.entryId)!!
        assertEquals("Evening thoughts", saved.title)
        assertEquals("Quiet rain outside.", saved.bodyMd)
        assertTrue(db.syncDao().pendingOutbox().single().changedChannels.contains("text"))
    }

    @Test
    fun editingInkMarksExistingTranscriptStaleAndEnqueuesInkChannel() = runTest(testDispatcher) {
        val stroke1 = InkStroke("s1", InkColorToken.INK, 3f, listOf(InkPoint(10f, 10f, 0.5f, 0)))
        val fp1 = InkFingerprint.compute(listOf(stroke1))
        val entry = EntryEntity.newLocal("e-ink", "2026-10-20", "Sketch", "Typed note", 100L)
            .copy(inkFingerprint = fp1, inkStrokeCount = 1, transcriptText = "Old transcription", transcriptFingerprint = fp1)
        repo.upsertEntry(entry, emptyList(), InkDocument(strokes = listOf(stroke1)), setOf(DirtyChannel.INK))

        val vm = EditorViewModel(repo, entryId = "e-ink", initialDate = "2026-10-20", computeDispatcher = testDispatcher)
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isTranscriptStale)

        val stroke2 = InkStroke("s2", InkColorToken.TEAL, 4f, listOf(InkPoint(30f, 40f, 0.7f, 12)))
        vm.updateStrokes(listOf(stroke1, stroke2))
        vm.flushNow()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isTranscriptStale)
        val reloaded = db.entryDao().getRaw("e-ink")!!
        assertEquals("Typed note", reloaded.bodyMd)
        assertEquals(2, reloaded.inkStrokeCount)
        assertNotNull(db.inkBlobDao().get(reloaded.inkFingerprint!!))
    }

    @Test
    fun privateToggleFlipsAiVisibleAndConflictResolutionClearsBadge() = runTest(testDispatcher) {
        val copy = EntryEntity.newLocal("e-copy", "2026-10-20", "Note (Conflict copy)", "Local", 100L)
            .copy(conflictOfId = "e-orig", syncState = "CONFLICT")
        repo.upsertEntry(copy, emptyList(), null, setOf(DirtyChannel.TEXT))

        val vm = EditorViewModel(repo, entryId = "e-copy", initialDate = "2026-10-20", computeDispatcher = testDispatcher)
        advanceUntilIdle()
        vm.togglePrivate()
        vm.resolveConflict(ConflictResolution.KEEP_BOTH)
        vm.flushNow()
        advanceUntilIdle()

        val updated = db.entryDao().getRaw("e-copy")!!
        assertFalse(updated.aiVisible)
        assertNull(updated.conflictOfId)
        assertEquals("PENDING_UPSERT", updated.syncState)
    }

    @Test
    fun mergeBothResolutionCombinesIntoCanonicalAndArchivesConflictCopy() = runTest(testDispatcher) {
        val canonical = EntryEntity.newLocal("e-orig", "2026-12-16", "Original", "Server notes", 100L)
            .copy(serverRevision = 2, baseRevision = 2, syncState = EntryEntity.SYNC_SYNCED)
        db.entryDao().upsert(canonical)
        val copy = EntryEntity.newLocal("e-copy-2", "2026-12-16", "Original (Conflict copy)", "Local notes", 200L)
            .copy(conflictOfId = "e-orig", syncState = EntryEntity.SYNC_CONFLICT)
        repo.upsertEntry(copy, listOf("android"), null, setOf(DirtyChannel.TEXT, DirtyChannel.META))

        val vm = EditorViewModel(repo, entryId = "e-copy-2", initialDate = "2026-12-16", computeDispatcher = testDispatcher)
        advanceUntilIdle()
        vm.resolveConflict(ConflictResolution.MERGE_BOTH("Combined Title", "Server notes\n\n---\n\nLocal notes"))
        advanceUntilIdle()

        val updatedCanonical = db.entryDao().getRaw("e-orig")!!
        assertEquals("Combined Title", updatedCanonical.title)
        assertEquals("Server notes\n\n---\n\nLocal notes", updatedCanonical.bodyMd)
        assertEquals(2L, updatedCanonical.baseRevision)
        assertEquals(listOf("android"), db.entryDao().getTags("e-orig"))
        assertNotNull(db.entryDao().getRaw("e-copy-2")?.deletedAt)
    }
}
