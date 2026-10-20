package app.papertrail.journal.data

import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RepositoryRuntimeTest {
    private lateinit var repository: JournalRepository
    @Before fun setup() {
        RuntimeEnvironment.getApplication().deleteDatabase("papertrail.db")
        repository = JournalRepository(RuntimeEnvironment.getApplication())
    }
    @After fun cleanup() { repository.close() }
    private fun page(id: String = "first", text: String = "Words") = JournalPage(id, "2026-10-19", "Monday", text,
        listOf(InkStroke(listOf(InkPoint(12f, 24f, 0.75f)), 0xff123456.toInt(), 3f)), 1L, 2L)
    private fun backup(vararg pages: JournalPage) = ByteArrayInputStream(JournalBackup.encode(pages.toList()).toByteArray())

    @Test fun persistsTextAndInkAcrossDatabaseReopen() {
        repository.savePage(page())
        repository.close()
        repository = JournalRepository(RuntimeEnvironment.getApplication())
        assertEquals(page(), repository.getPage("first"))
        assertEquals(listOf("2026-10-19"), repository.listDates())
        assertEquals(listOf(page()), repository.listPages("2026-10-19"))
    }

    @Test fun transcriptPersistsAcrossReopenAndInkChangesRemainStale() {
        val original = page().copy(transcript = InkTranscript("Recognized", InkTranscript.fingerprint(page().strokes), "en-US", "test", true))
        repository.savePage(original)
        repository.close()
        repository = JournalRepository(RuntimeEnvironment.getApplication())
        assertEquals(original, repository.getPage(original.id))
        val stale = original.copy(strokes = emptyList())
        repository.savePage(stale)
        assertTrue(repository.getPage(original.id)!!.transcript!!.isStale(emptyList()))
        val output = ByteArrayOutputStream()
        repository.exportBackup(output)
        assertEquals(listOf(stale), JournalBackup.decode(output.toByteArray().inputStream()))
    }

    @Test fun transcriptOnlyConflictIsPreservedAndReimportIsIdempotent() {
        repository.savePage(page())
        val annotated = page().copy(transcript = InkTranscript("Recognized", InkTranscript.fingerprint(page().strokes), "en-US", "test"))
        assertEquals(ImportResult(1, 0, 1), repository.importBackup(backup(annotated)))
        assertEquals(ImportResult(0, 1, 0), repository.importBackup(backup(annotated)))
        assertEquals(2, repository.listPages().size)
        assertNull(repository.getPage("first")!!.transcript)
    }

    @Test fun conflictingImportsPreserveBothAndRepeatIsIdempotent() {
        repository.savePage(page())
        val changed = page(text = "Changed")
        assertEquals(ImportResult(1, 0, 1), repository.importBackup(backup(changed)))
        assertEquals(page(), repository.getPage("first"))
        assertEquals(2, repository.listPages().size)
        assertEquals(ImportResult(0, 1, 0), repository.importBackup(backup(changed)))
        assertEquals(2, repository.listPages().size)
    }

    @Test fun invalidSecondPageCannotPartiallyImport() {
        repository.savePage(page())
        val json = org.json.JSONObject(JournalBackup.encode(listOf(page("second"), page("third"))))
        json.getJSONArray("pages").getJSONObject(1).put("date", "2026-02-30")
        try {
            repository.importBackup(ByteArrayInputStream(json.toString().toByteArray()))
            fail("Invalid date should reject the backup")
        } catch (_: InvalidBackupException) { }
        assertEquals(listOf(page()), repository.listPages())
    }

    @Test fun multiMegabyteUnicodePageSurvivesChunkingExportAndShortReplacement() {
        val large = page(text = "日".repeat(900_000))
        repository.savePage(large)
        repository.close()
        repository = JournalRepository(RuntimeEnvironment.getApplication())
        assertEquals(large, repository.getPage("first"))
        val output = ByteArrayOutputStream()
        repository.exportBackup(output)
        assertEquals(listOf(large), JournalBackup.decode(ByteArrayInputStream(output.toByteArray())))
        repository.savePage(page())
        assertEquals(page(), repository.getPage("first"))
        assertTrue(repository.deletePage("first"))
        assertTrue(repository.listPages().isEmpty())
    }
}
