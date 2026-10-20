package app.papertrail.journal.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InkTranscriptTest {
    private val ink = listOf(InkStroke(listOf(InkPoint(1f, 2f, .5f), InkPoint(3f, 4f, 1f)), 42, 3f))
    private fun transcript() = InkTranscript("Recognized café", InkTranscript.fingerprint(ink), "en-US", "test-engine", true)
    private fun page() = JournalPage("one", "2026-10-20", "Title", "Typed words", ink, 1, 2, transcript())
    private fun decode(root: JSONObject) = JournalBackup.decode(root.toString().byteInputStream())
    @Test fun fingerprintIsDeterministicAndSensitiveToEveryInkAttribute() {
        val original = InkTranscript.fingerprint(ink)
        assertEquals(original, InkTranscript.fingerprint(ink.map { it.copy(points = it.points.map { p -> p.copy() }) }))
        val stroke = ink.single()
        val point = stroke.points.first()
        val variants = listOf(emptyList(), ink + stroke, listOf(stroke.copy(color = 43)),
            listOf(stroke.copy(width = 4f)), listOf(stroke.copy(points = stroke.points.reversed())),
            listOf(stroke.copy(points = listOf(point.copy(x = 2f), stroke.points.last()))),
            listOf(stroke.copy(points = listOf(point.copy(y = 3f), stroke.points.last()))),
            listOf(stroke.copy(points = listOf(point.copy(pressure = .6f), stroke.points.last()))))
        variants.forEach { assertNotEquals(original, InkTranscript.fingerprint(it)) }
        assertFalse(transcript().isStale(ink))
        assertTrue(transcript().isStale(emptyList()))
    }
    @Test fun signedZeroCannotMakeTranscriptStaleAfterJsonRoundTrip() {
        val zeroInk = listOf(InkStroke(listOf(InkPoint(-0f, 0f, -0f)), 0, 1f))
        val zeroPage = page().copy(strokes = zeroInk, transcript = transcript().copy(inkFingerprint = InkTranscript.fingerprint(zeroInk)))
        val restored = JournalBackup.decode(JournalBackup.encode(listOf(zeroPage)).byteInputStream()).single()
        assertFalse(restored.transcript!!.isStale(restored.strokes))
    }
    @Test fun freshEditedAndStaleTranscriptsRoundTripLosslessly() {
        val pages = listOf(page(), page().copy(id = "stale", strokes = emptyList()),
            page().copy(id = "fresh", transcript = transcript().copy(edited = false)))
        assertEquals(pages, JournalBackup.decode(JournalBackup.encode(pages).byteInputStream()))
    }
    @Test fun originalVersionOneAndNullTranscriptRemainCompatible() {
        val root = JSONObject(JournalBackup.encode(listOf(page())))
        val jsonPage = root.getJSONArray("pages").getJSONObject(0)
        jsonPage.remove("transcript")
        assertEquals(listOf(page().copy(transcript = null)), decode(root))
        jsonPage.put("transcript", JSONObject.NULL)
        assertNull(decode(root).single().transcript)
    }
    @Test fun missingEditedFlagDefaultsFalseButWrongTypesAreRejected() {
        val root = JSONObject(JournalBackup.encode(listOf(page())))
        val transcript = root.getJSONArray("pages").getJSONObject(0).getJSONObject("transcript")
        transcript.remove("edited")
        assertFalse(decode(root).single().transcript!!.edited)
        transcript.put("edited", "true")
        assertThrows(InvalidBackupException::class.java) { decode(root) }
    }
    @Test fun rejectsInvalidFingerprintAndOversizeTranscript() {
        assertThrows(InvalidBackupException::class.java) {
            JournalBackup.encode(listOf(page().copy(transcript = transcript().copy(inkFingerprint = "invalid"))))
        }
        assertThrows(InvalidBackupException::class.java) {
            JournalBackup.encode(listOf(page().copy(transcript = transcript().copy(text = "a".repeat(1_000_001)))))
        }
    }
    @Test fun exportsSeparateTypedAndRecognizedTextWithProvenanceAndStaleWarning() {
        val stale = page().copy(strokes = emptyList())
        val payload = JSONObject(JournalExport.agnes(listOf(stale))).getJSONArray("records").getJSONObject(0).getJSONObject("payload")
        val content = payload.getString("content")
        assertTrue(content.startsWith("Typed words\n\n[Handwriting transcript; user-edited]"))
        assertTrue(content.contains("STALE"))
        assertEquals(1, Regex("Recognized café").findAll(payload.toString()).count())
        val provenance = payload.getJSONObject("handwriting_transcript")
        assertEquals("test-engine", provenance.getString("engine"))
        assertEquals("en-US", provenance.getString("language_tag"))
        assertEquals(transcript().inkFingerprint, provenance.getString("ink_fingerprint"))
        assertTrue(provenance.getBoolean("stale"))
        assertTrue(provenance.getBoolean("edited"))
        assertFalse(provenance.has("text"))
        assertTrue(JournalExport.markdown(listOf(stale)).contains(content))
        assertFalse(JournalExport.markdown(listOf(stale)).contains("No handwriting has been transcribed"))
    }
    @Test fun handwritingOnlyExportsRecognitionWithoutClaimingItIsTyped() {
        val content = JournalExport.content(page().copy(text = ""))
        assertTrue(content.startsWith("[Handwriting transcript"))
        assertTrue(content.contains("Recognized café"))
        assertFalse(content.contains("STALE"))
    }
}
