package app.almanac.journal.ink

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Spatial line segmenter for canonical 1000x1400 Ink v2 pages.
 *
 * ML Kit Digital Ink Recognition is trained on single-line / short-snippet ink with a tight
 * WritingArea rather than an entire 25-line journal page. Segmenting a dense page into
 * top-to-bottom logical lines, attaching out-of-order diacritics (i-dots, t-crossbars,
 * punctuation) to their host line, and preserving paragraph breaks dramatically improves
 * accuracy and keeps recognition fast as page data grows.
 */
data class SegmentedInkLine(
    val strokes: List<InkStroke>,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
    val writingWidth: Float,
    val writingHeight: Float,
    val startsNewParagraph: Boolean,
)

object InkLineSegmenter {
    private const val RULED_LINE_SPACING = 46f
    private const val AREA_PADDING = 16f
    private const val MIN_WRITING_WIDTH = 80f
    private const val MIN_WRITING_HEIGHT = 36f

    private data class MeasuredStroke(
        val originalIndex: Int,
        val stroke: InkStroke,
        val minX: Float,
        val minY: Float,
        val maxX: Float,
        val maxY: Float,
    ) {
        val width: Float get() = (maxX - minX).coerceAtLeast(0f)
        val height: Float get() = (maxY - minY).coerceAtLeast(0f)
        val centerX: Float get() = (minX + maxX) * 0.5f
        val centerY: Float get() = (minY + maxY) * 0.5f
    }

    private class MutableLineCluster(first: MeasuredStroke) {
        val members = mutableListOf(first)
        var minY = first.minY
        var maxY = first.maxY
        var sumCenterY = first.centerY

        val avgCenterY: Float get() = sumCenterY / members.size

        fun add(m: MeasuredStroke) {
            members += m
            minY = min(minY, m.minY)
            maxY = max(maxY, m.maxY)
            sumCenterY += m.centerY
        }

        fun verticalOverlapRatio(m: MeasuredStroke): Float {
            val overlap = min(maxY, m.maxY) - max(minY, m.minY)
            if (overlap <= 0f) return 0f
            val denom = min(maxY - minY, m.height).coerceAtLeast(1f)
            return overlap / denom
        }
    }

    fun segment(strokes: List<InkStroke>): List<SegmentedInkLine> {
        val measured = strokes.mapIndexedNotNull { idx, s ->
            if (s.points.isEmpty()) return@mapIndexedNotNull null
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            for (p in s.points) {
                if (p.x < minX) minX = p.x
                if (p.y < minY) minY = p.y
                if (p.x > maxX) maxX = p.x
                if (p.y > maxY) maxY = p.y
            }
            MeasuredStroke(idx, s, minX, minY, maxX, maxY)
        }
        if (measured.isEmpty()) return emptyList()

        // Estimate typical character/line height from the non-trivial strokes.
        val heights = measured.map { it.height }.filter { it >= 4f }.sorted()
        val medianHeight = if (heights.isNotEmpty()) {
            heights[heights.size / 2].coerceIn(14f, 90f)
        } else {
            28f
        }
        val estimatedLineHeight = max(medianHeight * 1.35f, RULED_LINE_SPACING * 0.72f).coerceIn(26f, 110f)
        val diacriticThreshold = (medianHeight * 0.42f).coerceIn(6f, 22f)

        val primaries = mutableListOf<MeasuredStroke>()
        val diacritics = mutableListOf<MeasuredStroke>()
        for (m in measured) {
            if (m.height <= diacriticThreshold && m.width <= diacriticThreshold * 2.2f) {
                diacritics += m
            } else {
                primaries += m
            }
        }
        val seedList = if (primaries.isNotEmpty()) primaries else measured
        val deferredDiacritics = if (primaries.isNotEmpty()) diacritics else emptyList()

        // Sort primary strokes top-to-bottom by vertical center, tie-breaking left-to-right.
        val sortedPrimaries = seedList.sortedWith(compareBy<MeasuredStroke>({ it.centerY }, { it.minX }))
        val clusters = mutableListOf<MutableLineCluster>()
        val maxCenterGap = estimatedLineHeight * 0.62f

        for (m in sortedPrimaries) {
            var bestCluster: MutableLineCluster? = null
            var bestScore = Float.POSITIVE_INFINITY
            for (c in clusters) {
                val centerDist = abs(c.avgCenterY - m.centerY)
                val overlap = c.verticalOverlapRatio(m)
                val matchesBand = centerDist <= maxCenterGap ||
                    (overlap >= 0.35f && centerDist <= estimatedLineHeight * 0.85f)
                if (matchesBand && centerDist < bestScore) {
                    bestScore = centerDist
                    bestCluster = c
                }
            }
            if (bestCluster != null) {
                bestCluster.add(m)
            } else {
                clusters += MutableLineCluster(m)
            }
        }

        // Attach small diacritics/punctuation (e.g. i-dots, t-crossbars, periods) to their host line.
        val diacriticMaxVertDist = estimatedLineHeight * 0.95f
        for (d in deferredDiacritics) {
            var bestCluster: MutableLineCluster? = null
            var bestCost = Float.POSITIVE_INFINITY
            for (c in clusters) {
                val vDist = when {
                    d.centerY < c.minY -> c.minY - d.centerY
                    d.centerY > c.maxY -> d.centerY - c.maxY
                    else -> 0f
                }
                if (vDist > diacriticMaxVertDist) continue
                val horizBonus = if (c.members.any { d.centerX in (it.minX - 24f)..(it.maxX + 24f) }) 0f else 18f
                val cost = vDist + horizBonus + abs(c.avgCenterY - d.centerY) * 0.15f
                if (cost < bestCost) {
                    bestCost = cost
                    bestCluster = c
                }
            }
            if (bestCluster != null) {
                bestCluster.add(d)
            } else {
                clusters += MutableLineCluster(d)
            }
        }

        clusters.sortBy { it.avgCenterY }

        val result = mutableListOf<SegmentedInkLine>()
        var prevBottomY: Float? = null
        for (c in clusters) {
            val orderedStrokes = orderLineStrokes(c.members, medianHeight)
            val lineMinX = c.members.minOf { it.minX }
            val lineMinY = c.members.minOf { it.minY }
            val lineMaxX = c.members.maxOf { it.maxX }
            val lineMaxY = c.members.maxOf { it.maxY }

            // Normalize stroke coordinates to line-local space with small padding for ML Kit WritingArea.
            val normalizedStrokes = orderedStrokes.map { m ->
                m.stroke.copy(
                    points = m.stroke.points.map { p ->
                        p.copy(
                            x = (p.x - lineMinX + AREA_PADDING).coerceAtLeast(0f),
                            y = (p.y - lineMinY + AREA_PADDING).coerceAtLeast(0f),
                        )
                    },
                )
            }

            val writingW = ((lineMaxX - lineMinX) + AREA_PADDING * 2f).coerceAtLeast(MIN_WRITING_WIDTH)
            val writingH = ((lineMaxY - lineMinY) + AREA_PADDING * 2f).coerceAtLeast(MIN_WRITING_HEIGHT)
            val gapFromPrev = prevBottomY?.let { lineMinY - it } ?: 0f
            val startsNewParagraph = prevBottomY != null && gapFromPrev > estimatedLineHeight * 1.45f
            prevBottomY = lineMaxY

            result += SegmentedInkLine(
                strokes = normalizedStrokes,
                minX = lineMinX,
                minY = lineMinY,
                maxX = lineMaxX,
                maxY = lineMaxY,
                writingWidth = writingW,
                writingHeight = writingH,
                startsNewParagraph = startsNewParagraph,
            )
        }
        return result
    }

    /**
     * Groups strokes within a single line into left-to-right word buckets while preserving
     * original temporal stroke order within each word (so cursive connections and retro-dotted
     * letters stay natural for ML Kit).
     */
    private fun orderLineStrokes(members: List<MeasuredStroke>, medianHeight: Float): List<MeasuredStroke> {
        if (members.size <= 1) return members
        val byLeft = members.sortedWith(compareBy<MeasuredStroke>({ it.minX }, { it.originalIndex }))
        val wordGap = (medianHeight * 0.7f).coerceIn(14f, 44f)
        val wordBuckets = mutableListOf<MutableList<MeasuredStroke>>()
        var currentBucket = mutableListOf(byLeft.first())
        var currentRight = byLeft.first().maxX
        wordBuckets += currentBucket

        for (i in 1 until byLeft.size) {
            val m = byLeft[i]
            if (m.minX - currentRight > wordGap) {
                currentBucket = mutableListOf(m)
                wordBuckets += currentBucket
                currentRight = m.maxX
            } else {
                currentBucket += m
                currentRight = max(currentRight, m.maxX)
            }
        }
        return wordBuckets.flatMap { bucket -> bucket.sortedBy { it.originalIndex } }
    }
}
