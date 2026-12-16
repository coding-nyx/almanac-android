package app.almanac.journal.ink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InkLineSegmenterTest {
    private fun stroke(id: String, vararg pts: Pair<Float, Float>): InkStroke = InkStroke(
        id = id,
        colorToken = InkColorToken.INK,
        width = 3.5f,
        points = pts.mapIndexed { idx, (x, y) -> InkPoint(x, y, 0.5f, idx * 10) },
    )

    @Test
    fun segmentsMultipleLinesAttachesOutOfOrderDiacriticsAndPreservesParagraphGaps() {
        val strokes = listOf(
            // Line 1 (y ~ 110..138)
            stroke("l1-w1", 80f to 110f, 80f to 136f, 110f to 136f),
            stroke("l1-w2", 180f to 112f, 200f to 136f),
            // Line 2 (y ~ 160..186)
            stroke("l2-w1", 82f to 160f, 120f to 186f),
            // Paragraph gap -> Line 3 (y ~ 280..308)
            stroke("l3-w1", 80f to 280f, 130f to 308f),
            // Late i-dot added AFTER writing line 3, belonging above line 1 (x=185, y=104)
            stroke("l1-dot", 185f to 104f, 187f to 105f),
        )

        val lines = InkLineSegmenter.segment(strokes)
        assertEquals(3, lines.size)

        // Line 1 has 3 strokes (including the late i-dot!)
        assertEquals(3, lines[0].strokes.size)
        assertFalse(lines[0].startsNewParagraph)
        assertTrue(lines[0].writingWidth >= 80f)
        assertTrue(lines[0].writingHeight >= 36f)
        // Normalized coordinates are shifted near the left/top padding
        assertTrue(lines[0].strokes.flatMap { it.points }.all { it.x >= 0f && it.y >= 0f })

        // Line 2 is tight after Line 1 (same paragraph)
        assertEquals(1, lines[1].strokes.size)
        assertFalse(lines[1].startsNewParagraph)

        // Line 3 is separated by > 1.45 * lineHeight -> new paragraph
        assertEquals(1, lines[2].strokes.size)
        assertTrue(lines[2].startsNewParagraph)
    }

    @Test
    fun ordersOutOfOrderWordsLeftToRightWithinLine() {
        val strokes = listOf(
            stroke("right-word", 320f to 110f, 360f to 135f),
            stroke("left-word", 90f to 112f, 130f to 136f),
        )
        val lines = InkLineSegmenter.segment(strokes)
        assertEquals(1, lines.size)
        assertEquals(listOf("left-word", "right-word"), lines[0].strokes.map { it.id })
    }
}
