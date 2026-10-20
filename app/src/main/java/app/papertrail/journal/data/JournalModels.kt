package app.papertrail.journal.data

data class InkPoint(val x: Float, val y: Float, val pressure: Float)
data class InkStroke(val points: List<InkPoint>, val color: Int, val width: Float)
/** Recognition is an annotation over a specific immutable ink snapshot, never typed text. */
data class InkTranscript(
    val text: String,
    val inkFingerprint: String,
    val languageTag: String,
    val engine: String,
    val edited: Boolean = false
) {
    fun isStale(strokes: List<InkStroke>): Boolean = inkFingerprint != fingerprint(strokes)

    companion object {
        /** Versioned binary SHA-256; preserves point/stroke order and every ink attribute. */
        fun fingerprint(strokes: List<InkStroke>): String {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            fun integer(value: Int) {
                digest.update(byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(),
                    (value ushr 8).toByte(), value.toByte()))
            }
            // JSON may round-trip -0.0 as integer zero; both represent the same ink position.
            fun floatBits(value: Float) = if (value == 0f) 0 else value.toBits()
            integer(1)
            integer(strokes.size)
            strokes.forEach { stroke ->
                integer(stroke.color)
                integer(floatBits(stroke.width))
                integer(stroke.points.size)
                stroke.points.forEach { point ->
                    integer(floatBits(point.x)); integer(floatBits(point.y)); integer(floatBits(point.pressure))
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
    }
}
data class JournalPage(
    val id: String,
    val date: String,
    val title: String,
    val text: String,
    val strokes: List<InkStroke>,
    val createdAt: Long,
    val updatedAt: Long,
    val transcript: InkTranscript? = null
)
data class ImportResult(val imported: Int, val skipped: Int, val conflicts: Int)
class InvalidBackupException(message: String, cause: Throwable? = null) :
    IllegalArgumentException(message, cause)
