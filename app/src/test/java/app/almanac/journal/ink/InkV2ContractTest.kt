package app.almanac.journal.ink

import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class InkV2ContractTest {
    @Test
    fun matchesCanonical87ByteGoldenSha256Vector() {
        val doc = InkDocument(
            version = 2,
            pageWidth = 1000,
            pageHeight = 1400,
            strokes = listOf(
                InkStroke(
                    id = "11111111-1111-4111-8111-111111111111",
                    colorToken = InkColorToken.TEAL,
                    width = 3.5f,
                    points = listOf(
                        InkPoint(100.25f, 200.5f, 0.75f, 0),
                        InkPoint(112.75f, 205.0f, 0.825f, 16),
                    ),
                ),
                InkStroke(
                    id = "22222222-2222-4222-8222-222222222222",
                    colorToken = InkColorToken.INK,
                    width = 2.0f,
                    points = listOf(InkPoint(50.0f, 60.0f, 0.5f, 0)),
                ),
            ),
        )
        assertEquals(87, InkFingerprint.canonicalBytes(doc).size)
        assertEquals(
            "f43f1a246cdce244369602de79b8626e8858fcc59af06aea41ef99b1c3f44466",
            InkFingerprint.compute(doc.strokes),
        )
    }

    @Test
    fun fingerprintNormalizesNegativeZeroExcludesStrokeIdAndTracksDtMs() {
        val a = listOf(InkStroke("s1", InkColorToken.TEAL, 3.5f, listOf(InkPoint(-0.0f, 10f, 0.5f, 0), InkPoint(12.5f, 20f, 0.8f, 16))))
        val b = listOf(InkStroke("s2", InkColorToken.TEAL, 3.5f, listOf(InkPoint(0.0f, 10f, 0.5f, 0), InkPoint(12.5f, 20f, 0.8f, 16))))
        val c = listOf(InkStroke("s1", InkColorToken.TEAL, 3.5f, listOf(InkPoint(0.0f, 10f, 0.5f, 0), InkPoint(12.5f, 20f, 0.8f, 32))))
        assertEquals(InkFingerprint.compute(a), InkFingerprint.compute(b))
        assertNotEquals(InkFingerprint.compute(a), InkFingerprint.compute(c))
    }

    @Test
    fun jsonRoundTripUsesCompactPointArrays() {
        val doc = InkDocument(strokes = listOf(InkStroke("st-1", InkColorToken.INK, 4f, listOf(InkPoint(10f, 20f, 0.75f, 0)))))
        val encoded = InkJson.encodeToString(doc)
        assertTrue(encoded.contains("[10.0,20.0,0.75,0]"))
        assertEquals(doc, InkJson.decodeFromString<InkDocument>(encoded))
    }

    @Test
    fun validatorEnforcesUnifiedBoundsAndRejectsInvalidPoints() {
        assertThrows(IllegalArgumentException::class.java) {
            InkValidator.validate(InkDocument(strokes = emptyList()))
        }
        assertThrows(IllegalArgumentException::class.java) {
            InkValidator.validate(InkDocument(strokes = listOf(InkStroke("s", InkColorToken.INK, 3f, emptyList()))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            InkValidator.validate(InkDocument(strokes = listOf(InkStroke("s", InkColorToken.INK, 3f, listOf(InkPoint(Float.NaN, 1f, 0.5f, 0))))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            InkValidator.validate(InkDocument(strokes = listOf(InkStroke("s", InkColorToken.INK, 3f, listOf(InkPoint(10f, 10f, 1.5f, 0))))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            InkValidator.validate(
                InkDocument(strokes = listOf(InkStroke("s", InkColorToken.INK, 3f, listOf(InkPoint(10f, 10f, 0.5f, 0))))),
                jsonByteSize = 5_242_881,
            )
        }
    }
}
