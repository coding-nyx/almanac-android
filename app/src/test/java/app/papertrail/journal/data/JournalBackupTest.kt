package app.papertrail.journal.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class JournalBackupTest {
    private fun page() = JournalPage("page-1", "2026-10-19", "A day", "A note ☕",
        listOf(InkStroke(listOf(InkPoint(1f, 2f, 0.5f), InkPoint(3f, 4f, 1f)), 0xff123456.toInt(), 3f)), 1L, 2L)
    private fun decode(text: String) = JournalBackup.decode(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
    private fun invalid(block: () -> Unit) { assertThrows(InvalidBackupException::class.java, block) }

    @Test fun roundTripPreservesTextInkAndTimestamps() {
        val original = listOf(page(), page().copy(id = "page-2", strokes = emptyList()))
        assertEquals(original, decode(JournalBackup.encode(original)))
    }
    @Test fun emptyBackupIsValid() { assertEquals(emptyList<JournalPage>(), decode(JournalBackup.encode(emptyList()))) }
    @Test fun rejectsInvalidCalendarDate() { invalid { JournalBackup.encode(listOf(page().copy(date = "2026-02-30"))) } }
    @Test fun acceptsLeapDay() { JournalBackup.validatePage(page().copy(date = "2024-02-29")) }
    @Test fun rejectsInvalidDateFormat() { invalid { JournalBackup.validateDate("2026-2-03") } }
    @Test fun rejectsDuplicateIds() { invalid { JournalBackup.encode(listOf(page(), page())) } }
    @Test fun rejectsUnknownVersion() {
        val json = JSONObject(JournalBackup.encode(listOf(page()))).put("version", 2)
        invalid { decode(json.toString()) }
    }
    @Test fun rejectsStringVersion() {
        val json = JSONObject(JournalBackup.encode(listOf(page()))).put("version", "1")
        invalid { decode(json.toString()) }
    }
    @Test fun rejectsTrailingContent() { invalid { decode(JournalBackup.encode(emptyList()) + " garbage") } }
    @Test fun rejectsInvalidPressure() {
        invalid { JournalBackup.validatePage(page().copy(strokes = listOf(InkStroke(listOf(InkPoint(0f, 0f, 2f)), 0, 1f)))) }
    }
    @Test fun rejectsNonFiniteCoordinates() {
        invalid { JournalBackup.validatePage(page().copy(strokes = listOf(InkStroke(listOf(InkPoint(Float.NaN, 0f, 1f)), 0, 1f)))) }
    }
    @Test fun rejectsEmptyStroke() { invalid { JournalBackup.validatePage(page().copy(strokes = listOf(InkStroke(emptyList(), 0, 1f)))) } }
    @Test fun rejectsNegativeWidth() {
        invalid { JournalBackup.validatePage(page().copy(strokes = listOf(page().strokes.first().copy(width = -1f)))) }
    }
    @Test fun rejectsReversedTimestamps() { invalid { JournalBackup.validatePage(page().copy(updatedAt = 0)) } }
    @Test fun rejectsMissingField() {
        val json = JSONObject(JournalBackup.encode(listOf(page())))
        json.getJSONArray("pages").getJSONObject(0).remove("text")
        invalid { decode(json.toString()) }
    }
    @Test fun rejectsWrongPointDimensions() {
        val json = JSONObject(JournalBackup.encode(listOf(page())))
        json.getJSONArray("pages").getJSONObject(0).getJSONArray("strokes").getJSONObject(0)
            .getJSONArray("points").getJSONArray(0).put(99)
        invalid { decode(json.toString()) }
    }
    @Test fun rejectsJsonExtensions() {
        invalid { decode("{format:'papertrail-journal',version:1,pages:[]}") }
    }
    @Test fun rejectsDuplicateObjectKeys() {
        invalid { decode("{\"format\":\"papertrail-journal\",\"version\":1,\"version\":1,\"pages\":[]}") }
    }
    @Test fun rejectsExcessiveNesting() { invalid { decode("[".repeat(100) + "]".repeat(100)) } }
    @Test fun rejectsMalformedUtf8() {
        invalid { JournalBackup.decode(ByteArrayInputStream(byteArrayOf(0xc3.toByte(), 0x28))) }
    }
    @Test fun rejectsOversizedStreamWithoutReadingEverything() {
        var remaining = JournalBackup.MAX_BYTES + 8192
        val stream = object : InputStream() {
            override fun read(): Int = if (remaining-- > 0) 32 else -1
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (remaining <= 0) return -1
                val count = minOf(length, remaining)
                buffer.fill(32, offset, offset + count)
                remaining -= count
                return count
            }
        }
        invalid { JournalBackup.decode(stream) }
    }
}
