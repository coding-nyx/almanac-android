package app.almanac.journal.ink

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlin.math.floor

object InkFingerprint {
    private val HEADER = "ALMANAC_INK_V2\u0000".toByteArray(Charsets.US_ASCII)

    private fun q100(v: Double, lo: Double, hi: Double): Int {
        val c = v.coerceIn(lo, hi)
        return floor(c * 100.0 + 0.5).toInt()
    }

    private fun q10000(v: Double, lo: Double, hi: Double): Int {
        val c = v.coerceIn(lo, hi)
        return floor(c * 10000.0 + 0.5).toInt()
    }

    fun canonicalBytes(doc: InkDocument, float32Legacy: Boolean = false): ByteArray {
        fun asDouble(v: Float): Double = if (float32Legacy) v.toDouble() else v.toString().toDouble()
        val totalPoints = doc.strokes.sumOf { it.points.size }
        val out = ByteArrayOutputStream(15 + 12 + doc.strokes.size * 9 + totalPoints * 14)
        fun u8(v: Int) = out.write(v and 0xff)
        fun u16(v: Int) {
            u8(v ushr 8)
            u8(v)
        }
        fun u32(v: Int) {
            u8(v ushr 24)
            u8(v ushr 16)
            u8(v ushr 8)
            u8(v)
        }

        out.write(HEADER)
        u32(doc.pageWidth)
        u32(doc.pageHeight)
        u32(doc.strokes.size)
        for (stroke in doc.strokes) {
            require(stroke.width.isFinite()) { "Non-finite width" }
            u8(stroke.colorToken.code)
            u32(q100(asDouble(stroke.width), 0.5, 200.0))
            u32(stroke.points.size)
            for (p in stroke.points) {
                require(p.x.isFinite() && p.y.isFinite() && p.pressure.isFinite()) { "Non-finite point" }
                u32(q100(asDouble(p.x), 0.0, 1000.0))
                u32(q100(asDouble(p.y), 0.0, 1400.0))
                u16(q10000(asDouble(p.pressure), 0.0, 1.0))
                u32(p.dtMs.coerceIn(0, 86_400_000))
            }
        }
        return out.toByteArray()
    }

    fun compute(strokes: List<InkStroke>): String {
        val doc = InkDocument(version = 2, pageWidth = 1000, pageHeight = 1400, strokes = strokes)
        val digest = MessageDigest.getInstance("SHA-256").digest(canonicalBytes(doc, float32Legacy = false))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    /**
     * Legacy v1.1.0 float32-widened fingerprint for verifying blobs created by older Android builds.
     */
    fun computeFloat32Legacy(strokes: List<InkStroke>): String {
        val doc = InkDocument(version = 2, pageWidth = 1000, pageHeight = 1400, strokes = strokes)
        val digest = MessageDigest.getInstance("SHA-256").digest(canonicalBytes(doc, float32Legacy = true))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
