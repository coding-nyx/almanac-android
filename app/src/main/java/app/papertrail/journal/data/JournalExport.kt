package app.papertrail.journal.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/** Interchange exports, deliberately separate from the lossless Papertrail backup format. */
object JournalExport {
    const val MAX_RECORDS = 1000
    fun content(page: JournalPage): String = buildString {
        if (page.text.isNotBlank()) append(page.text)
        page.transcript?.let { transcript ->
            if (isNotEmpty()) append("\n\n")
            append("[Handwriting transcript")
            if (transcript.edited) append("; user-edited")
            append("]; recognition may contain errors.\n")
            if (transcript.isStale(page.strokes)) append("[STALE: Ink changed since transcription. Review against original handwriting.]\n")
            append(transcript.text.ifBlank { "[No recognized text.]" })
        }
        if (isEmpty()) append(if (page.strokes.isNotEmpty())
            "[Handwritten journal entry; see the matching Papertrail backup for original ink.]"
            else "[Empty journal entry.]")
    }
    fun agnes(pages: List<JournalPage>): String {
        require(pages.size <= MAX_RECORDS) { "Agnes accepts at most 1,000 records per import. Export a smaller part." }
        val records = JSONArray()
        pages.forEach { page ->
            val payload = JSONObject().put("title", page.title).put("content", content(page)).put("date", page.date)
                .put("source", "papertrail").put("source_entry_id", page.id)
                .put("source_created_at", Instant.ofEpochMilli(page.createdAt).toString())
                .put("source_updated_at", Instant.ofEpochMilli(page.updatedAt).toString())
                .put("handwriting_stroke_count", page.strokes.size)
                .put("handwriting_in_backup", page.strokes.isNotEmpty())
            page.transcript?.let { transcript ->
                // Text lives once in content. Metadata preserves recognition provenance separately.
                payload.put("handwriting_transcript", JSONObject()
                    .put("ink_fingerprint", transcript.inkFingerprint)
                    .put("language_tag", transcript.languageTag).put("engine", transcript.engine)
                    .put("edited", transcript.edited).put("stale", transcript.isStale(page.strokes)))
            }
            require(payload.toString().toByteArray(Charsets.UTF_8).size <= 1_000_000) { "Entry ${page.id} exceeds Agnes’s 1 MB payload limit. Use the readable journal export and split the entry before importing." }
            records.put(JSONObject().put("payload", payload))
        }
        return JSONObject().put("format", "agnes-journal-import-v1").put("module", "emotional").put("records", records).toString(2)
    }
    fun markdown(pages: List<JournalPage>): String = buildString {
        append("# Papertrail journal\n\n")
        append("This readable export contains typed entries and any saved handwriting transcripts, labeled separately. Recognition may contain errors. Original handwriting remains in your separate Papertrail JSON backup.\n\n")
        pages.forEach { page ->
            append("## ${page.date} · ${page.title.ifBlank { "Untitled entry" }.replace('\n', ' ')}\n\n")
            append("Entry ID: ${page.id}\n\n")
            append(content(page)); append("\n\n")
            if(page.strokes.isNotEmpty()) append("Handwriting: ${page.strokes.size} strokes. See the matching entry ID in your Papertrail backup.\n\n")
            append("---\n\n")
        }
    }
}
