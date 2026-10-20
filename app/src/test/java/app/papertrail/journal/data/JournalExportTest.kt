package app.papertrail.journal.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class JournalExportTest {
    private fun page(id: String="one", text: String="A peaceful morning") = JournalPage(id,"2026-10-20","Morning",text,emptyList(),1000,2000)
    @Test fun sameDayEntriesKeepStableIdentityAndDeterministicPayload() {
        val pages=listOf(page(),page("two"))
        val first=JournalExport.agnes(pages)
        assertEquals(first,JournalExport.agnes(pages))
        val records=JSONObject(first).getJSONArray("records")
        assertEquals(2,records.length())
        assertEquals("one",records.getJSONObject(0).getJSONObject("payload").getString("source_entry_id"))
        assertEquals("two",records.getJSONObject(1).getJSONObject("payload").getString("source_entry_id"))
        assertFalse(records.getJSONObject(0).getJSONObject("payload").has("mood"))
    }
    @Test fun handwritingOnlyHasHonestNonblankContent() {
        val page=page(text="").copy(strokes=listOf(InkStroke(listOf(InkPoint(1f,2f,1f)),0,2f)))
        val payload=JSONObject(JournalExport.agnes(listOf(page))).getJSONArray("records").getJSONObject(0).getJSONObject("payload")
        assertTrue(payload.getString("content").contains("Handwritten journal entry"))
        assertTrue(payload.getBoolean("handwriting_in_backup"))
        assertTrue(JournalExport.markdown(listOf(page)).contains("Entry ID: one"))
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsTooManyRecords() { JournalExport.agnes(List(1001) { page(it.toString()) }) }
    @Test(expected=IllegalArgumentException::class) fun rejectsOversizedUtf8Payload() { JournalExport.agnes(listOf(page(text="é".repeat(500_001)))) }
    @Test fun blankEntriesAndReadableTextAreNotDropped() {
        val pages=listOf(page(text=""),page("two","私の一日\nA second line"))
        assertEquals(2,JSONObject(JournalExport.agnes(pages)).getJSONArray("records").length())
        assertTrue(JournalExport.markdown(pages).contains("私の一日\nA second line"))
    }
}
