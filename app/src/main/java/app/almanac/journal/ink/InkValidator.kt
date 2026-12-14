package app.almanac.journal.ink

object InkValidator {
    const val PAGE_WIDTH = 1000
    const val PAGE_HEIGHT = 1400
    const val MAX_STROKES = 5_000
    const val MAX_POINTS = 250_000
    const val MAX_JSON_BYTES = 5_242_880
    const val MAX_DT_MS = 86_400_000

    fun validate(doc: InkDocument, jsonByteSize: Int? = null) {
        if (jsonByteSize != null) {
            require(jsonByteSize <= MAX_JSON_BYTES) {
                "Ink document JSON exceeds max size of $MAX_JSON_BYTES bytes (got $jsonByteSize)"
            }
        }
        require(doc.version == 2) { "Unsupported ink version: ${doc.version}" }
        require(doc.pageWidth == PAGE_WIDTH) { "Unsupported pageWidth: ${doc.pageWidth}" }
        require(doc.pageHeight == PAGE_HEIGHT) { "Unsupported pageHeight: ${doc.pageHeight}" }
        require(doc.strokes.isNotEmpty()) { "Ink document must contain at least 1 stroke" }
        require(doc.strokes.size <= MAX_STROKES) {
            "Ink document exceeds max strokes $MAX_STROKES (got ${doc.strokes.size})"
        }

        var totalPoints = 0
        for (stroke in doc.strokes) {
            require(stroke.id.isNotBlank()) { "Stroke id must be non-blank" }
            require(stroke.width.isFinite() && stroke.width in 0.5f..200.0f) {
                "Stroke width out of bounds [0.5, 200.0]: ${stroke.width}"
            }
            require(stroke.points.isNotEmpty()) { "Stroke ${stroke.id} must have at least 1 point" }
            totalPoints += stroke.points.size
            require(totalPoints <= MAX_POINTS) {
                "Ink document exceeds max total points $MAX_POINTS"
            }
            for (p in stroke.points) {
                require(p.x.isFinite() && p.x in 0f..1000f) { "Point x out of bounds: ${p.x}" }
                require(p.y.isFinite() && p.y in 0f..1400f) { "Point y out of bounds: ${p.y}" }
                require(p.pressure.isFinite() && p.pressure in 0f..1f) { "Point pressure out of bounds: ${p.pressure}" }
                require(p.dtMs in 0..MAX_DT_MS) { "Point dtMs out of bounds: ${p.dtMs}" }
            }
        }
    }
}
