package app.papertrail.journal.data

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.time.LocalDate

/** Versioned, portable backup. Nothing is written until the entire input has passed validation. */
object JournalBackup {
    const val VERSION = 1
    const val MAX_BYTES = 20 * 1024 * 1024
    const val MAX_PAGES = 10_000
    const val MAX_POINTS = 500_000
    private const val MAX_STROKES = 20_000

    fun encode(pages: List<JournalPage>): String {
        validatePages(pages)
        val array = JSONArray()
        pages.forEach { array.put(pageToJson(it)) }
        val result = JSONObject().put("format", "papertrail-journal")
            .put("version", VERSION).put("pages", array).toString()
        checkBackup(result.toByteArray(Charsets.UTF_8).size <= MAX_BYTES, "Backup exceeds 20 MB. Export fewer pages.")
        return result
    }

    fun decode(input: InputStream): List<JournalPage> {
        try {
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                checkBackup(bytes.size() + read <= MAX_BYTES, "Backup exceeds 20 MB.")
                bytes.write(buffer, 0, read)
            }
            val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val text = decoder.decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
            JsonSyntax(text).validate()
            val tokener = JSONTokener(text)
            val root = tokener.nextValue() as? JSONObject ?: fail("Expected a backup object.")
            checkBackup(tokener.nextClean() == '\u0000', "Unexpected content after backup.")
            checkBackup(string(root, "format") == "papertrail-journal", "Not a Papertrail backup.")
            checkBackup(integer(root, "version") == VERSION.toLong(), "Unsupported backup version.")
            val array = root.get("pages") as? JSONArray ?: fail("Pages must be an array.")
            checkBackup(array.length() <= MAX_PAGES, "Too many pages.")
            var points = 0
            val pages = ArrayList<JournalPage>(array.length())
            for (i in 0 until array.length()) {
                val page = pageFromJson(array.get(i) as? JSONObject ?: fail("Invalid page."))
                points += page.strokes.sumOf { it.points.size }
                checkBackup(points <= MAX_POINTS, "Too many ink points in backup.")
                pages.add(page)
            }
            validatePages(pages)
            return pages
        } catch (e: InvalidBackupException) {
            throw e
        } catch (e: Exception) {
            throw InvalidBackupException("The backup is damaged or has invalid fields.", e)
        }
    }

    fun validatePage(page: JournalPage) {
        checkBackup(page.id.isNotBlank() && page.id.length <= 128 && page.id.none { it.isISOControl() }, "Invalid page ID.")
        validateDate(page.date)
        checkBackup(page.title.length <= 10_000, "Page title is too long.")
        checkBackup(page.text.length <= 1_000_000, "Page text is too long.")
        page.transcript?.let { transcript ->
            checkBackup(transcript.text.length <= 1_000_000, "Transcript is too long.")
            checkBackup(Regex("[0-9a-f]{64}").matches(transcript.inkFingerprint), "Invalid transcript ink fingerprint.")
            checkBackup(transcript.languageTag.isNotBlank() && transcript.languageTag.length <= 128 &&
                transcript.languageTag.none { it.isISOControl() }, "Invalid transcript language.")
            checkBackup(transcript.engine.isNotBlank() && transcript.engine.length <= 256 &&
                transcript.engine.none { it.isISOControl() }, "Invalid transcript engine.")
        }
        checkBackup(page.createdAt >= 0 && page.updatedAt >= page.createdAt, "Invalid page timestamps.")
        checkBackup(page.strokes.size <= MAX_STROKES, "Too many strokes on a page.")
        var points = 0
        for (stroke in page.strokes) {
            checkBackup(stroke.width.isFinite() && stroke.width > 0f && stroke.width <= 200f, "Invalid pen width.")
            checkBackup(stroke.points.isNotEmpty(), "An ink stroke cannot be empty.")
            points += stroke.points.size
            checkBackup(points <= MAX_POINTS, "Too many ink points on a page.")
            for (point in stroke.points) {
                checkBackup(point.x.isFinite() && point.y.isFinite() && kotlin.math.abs(point.x) <= 100_000f && kotlin.math.abs(point.y) <= 100_000f, "Invalid ink coordinates.")
                checkBackup(point.pressure.isFinite() && point.pressure in 0f..1f, "Invalid pen pressure.")
            }
        }
    }

    fun validateDate(date: String) {
        checkBackup(Regex("\\d{4}-\\d{2}-\\d{2}").matches(date), "Date must be YYYY-MM-DD.")
        try { LocalDate.parse(date) } catch (e: Exception) { throw InvalidBackupException("Invalid calendar date.", e) }
    }

    private fun validatePages(pages: List<JournalPage>) {
        checkBackup(pages.size <= MAX_PAGES, "Too many pages.")
        val ids = HashSet<String>()
        var points = 0
        pages.forEach {
            validatePage(it)
            checkBackup(ids.add(it.id), "Duplicate page IDs in backup.")
            points += it.strokes.sumOf { stroke -> stroke.points.size }
            checkBackup(points <= MAX_POINTS, "Too many ink points in backup.")
        }
    }

    internal fun pageToJson(page: JournalPage): JSONObject = JSONObject()
        .put("id", page.id).put("date", page.date).put("title", page.title).put("text", page.text)
        .put("createdAt", page.createdAt).put("updatedAt", page.updatedAt).put("strokes", strokesToJson(page.strokes))
        .apply { page.transcript?.let { put("transcript", transcriptToJson(it)) } }

    internal fun transcriptToJson(transcript: InkTranscript): JSONObject = JSONObject()
        .put("text", transcript.text).put("inkFingerprint", transcript.inkFingerprint)
        .put("languageTag", transcript.languageTag).put("engine", transcript.engine).put("edited", transcript.edited)

    /** Absence/null is the original v1 payload; malformed supplied annotations are rejected. */
    internal fun transcriptFromJson(page: JSONObject): InkTranscript? {
        if (!page.has("transcript") || page.isNull("transcript")) return null
        val transcript = page.get("transcript") as? JSONObject ?: fail("Invalid transcript.")
        val edited = if (transcript.has("edited")) transcript.get("edited") as? Boolean
            ?: fail("Invalid transcript edited flag.") else false
        return InkTranscript(string(transcript, "text"), string(transcript, "inkFingerprint"),
            string(transcript, "languageTag"), string(transcript, "engine"), edited)
    }

    internal fun strokesToJson(strokes: List<InkStroke>): JSONArray {
        val array = JSONArray()
        for (stroke in strokes) {
            val points = JSONArray()
            for (p in stroke.points) points.put(JSONArray().put(p.x.toDouble()).put(p.y.toDouble()).put(p.pressure.toDouble()))
            array.put(JSONObject().put("color", stroke.color).put("width", stroke.width.toDouble()).put("points", points))
        }
        return array
    }

    internal fun strokesFromJson(array: JSONArray): List<InkStroke> {
        checkBackup(array.length() <= MAX_STROKES, "Too many strokes on a page.")
        var count = 0
        return (0 until array.length()).map { i ->
            val stroke = array.get(i) as? JSONObject ?: fail("Invalid stroke.")
            val color = integer(stroke, "color")
            checkBackup(color in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong(), "Invalid ink color.")
            val points = stroke.get("points") as? JSONArray ?: fail("Invalid ink points.")
            count += points.length()
            checkBackup(count <= MAX_POINTS, "Too many ink points on a page.")
            InkStroke((0 until points.length()).map { j ->
                val p = points.get(j) as? JSONArray ?: fail("Invalid ink point.")
                checkBackup(p.length() == 3, "Invalid ink point dimensions.")
                InkPoint(number(p.get(0)), number(p.get(1)), number(p.get(2)))
            }, color.toInt(), number(stroke.get("width")))
        }
    }

    private fun pageFromJson(page: JSONObject): JournalPage = JournalPage(
        string(page, "id"), string(page, "date"), string(page, "title"), string(page, "text"),
        strokesFromJson(page.get("strokes") as? JSONArray ?: fail("Invalid strokes.")),
        integer(page, "createdAt"), integer(page, "updatedAt"), transcriptFromJson(page)
    ).also { validatePage(it) }

    private fun string(obj: JSONObject, key: String): String = obj.get(key) as? String ?: fail("Invalid $key.")
    private fun integer(obj: JSONObject, key: String): Long {
        val value = obj.get(key)
        checkBackup(value is Int || value is Long, "Invalid integer: $key.")
        return (value as Number).toLong()
    }
    private fun number(value: Any): Float {
        checkBackup(value is Number, "Ink values must be numeric.")
        return (value as Number).toFloat().also { checkBackup(it.isFinite(), "Non-finite ink value.") }
    }
    private fun checkBackup(condition: Boolean, message: String) { if (!condition) fail(message) }
    private fun fail(message: String): Nothing = throw InvalidBackupException(message)
}
