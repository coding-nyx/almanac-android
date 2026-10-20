package app.papertrail.journal.data

import android.test.AndroidTestCase
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@Suppress("DEPRECATION")
class JournalRepositoryTest : AndroidTestCase() {
    private lateinit var repository: JournalRepository
    override fun setUp() {
        super.setUp()
        context.deleteDatabase("papertrail.db")
        repository = JournalRepository(context)
    }
    override fun tearDown() {
        repository.close()
        context.deleteDatabase("papertrail.db")
        super.tearDown()
    }
    private fun page(id: String = "first", text: String = "My words") = JournalPage(
        id, "2026-10-19", "Monday", text,
        listOf(InkStroke(listOf(InkPoint(12f, 24f, 0.75f)), 0xff123456.toInt(), 3f)), 1L, 2L
    )
    private fun backup(vararg pages: JournalPage) = ByteArrayInputStream(JournalBackup.encode(pages.toList()).toByteArray(Charsets.UTF_8))

    fun testPersistenceAcrossReopen() {
        repository.savePage(page())
        repository.close()
        repository = JournalRepository(context)
        assertEquals(page(), repository.getPage("first"))
        assertEquals(listOf("2026-10-19"), repository.listDates())
        assertEquals(listOf(page()), repository.listPages("2026-10-19"))
    }
    fun testConflictPreservesBothAndRepeatedImportIsIdempotent() {
        repository.savePage(page())
        val changed = page(text = "Different words")
        val result = repository.importBackup(backup(changed))
        assertEquals(ImportResult(1, 0, 1), result)
        assertEquals(page(), repository.getPage("first"))
        val pages = repository.listPages()
        assertEquals(2, pages.size)
        assertTrue(pages.any { it.id != "first" && it.copy(id = "first") == changed })
        assertEquals(ImportResult(0, 1, 0), repository.importBackup(backup(changed)))
        assertEquals(2, repository.listPages().size)
    }
    fun testRepeatedIdenticalBackupIsSkipped() {
        assertEquals(ImportResult(1, 0, 0), repository.importBackup(backup(page())))
        assertEquals(ImportResult(0, 1, 0), repository.importBackup(backup(page())))
        assertEquals(1, repository.listPages().size)
    }
    fun testMalformedImportDoesNotPartiallyWrite() {
        repository.savePage(page())
        val json = JournalBackup.encode(listOf(page("second"), page("third")))
            .replace("2026-10-19", "2026-02-30")
        try {
            repository.importBackup(ByteArrayInputStream(json.toByteArray(Charsets.UTF_8)))
            fail("Expected invalid backup")
        } catch (_: InvalidBackupException) { }
        assertEquals(listOf(page()), repository.listPages())
    }
    fun testValidPageBeforeInvalidPageDoesNotPartiallyWrite() {
        repository.savePage(page())
        val json = org.json.JSONObject(JournalBackup.encode(listOf(page("second"), page("third"))))
        json.getJSONArray("pages").getJSONObject(1).put("date", "2026-02-30")
        try {
            repository.importBackup(ByteArrayInputStream(json.toString().toByteArray(Charsets.UTF_8)))
            fail("Expected invalid backup")
        } catch (_: InvalidBackupException) { }
        assertEquals(listOf(page()), repository.listPages())
    }
    fun testLargePageSurvivesReopenAndExport() {
        // UTF-8 body alone is 2.7 MB; ink adds another multi-megabyte payload.
        val large = page().copy(text = "日".repeat(900_000), strokes = listOf(
            InkStroke(List(120_000) { InkPoint(it.toFloat() / 10f, 24.125f, 0.875f) }, 0xff123456.toInt(), 3f)
        ))
        repository.savePage(large)
        repository.close()
        repository = JournalRepository(context)
        assertEquals(large, repository.getPage(large.id))
        val output = ByteArrayOutputStream()
        repository.exportBackup(output)
        assertTrue(output.size() > 2 * 1024 * 1024)
        assertEquals(listOf(large), JournalBackup.decode(ByteArrayInputStream(output.toByteArray())))
        // Updating a chunked page must remove old trailing chunks.
        repository.savePage(page())
        assertEquals(page(), repository.getPage(page().id))
    }
    fun testExportRoundTripAndDeletion() {
        repository.savePage(page())
        val output = ByteArrayOutputStream()
        repository.exportBackup(output)
        assertTrue(repository.deletePage("first"))
        assertFalse(repository.deletePage("first"))
        assertEquals(ImportResult(1, 0, 0), repository.importBackup(ByteArrayInputStream(output.toByteArray())))
        assertEquals(page(), repository.getPage("first"))
    }
}
