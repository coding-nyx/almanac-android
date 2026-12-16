package app.almanac.journal.data

import app.almanac.journal.data.db.EntryWithTags

object MarkdownExporter {
    fun export(entries: List<EntryWithTags>): String {
        val sb = StringBuilder()
        sb.appendLine("# Almanac Journal Export")
        sb.appendLine()
        for (item in entries.sortedWith(compareByDescending<EntryWithTags> { it.entry.date }.thenByDescending { it.entry.createdAt })) {
            val e = item.entry
            val headingTitle = e.title.ifBlank { "Untitled" }
            sb.appendLine("## ${e.date} — $headingTitle")
            val metaParts = mutableListOf<String>()
            if (e.isAiEntry) {
                metaParts += "Author: AI${e.authorName?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""}"
            }
            if (e.mood != null) metaParts += "Mood: ${e.mood}"
            if (e.energy != null) metaParts += "Energy: ${e.energy}/5"
            if (e.starred) metaParts += "Starred"
            if (!e.aiVisible) metaParts += "Private"
            if (item.tags.isNotEmpty()) metaParts += "Tags: ${item.tags.joinToString(", ") { "#$it" }}"
            if (metaParts.isNotEmpty()) {
                sb.appendLine("_${metaParts.joinToString(" · ")}_")
                sb.appendLine()
            }
            if (e.bodyMd.isNotBlank()) {
                sb.appendLine(e.bodyMd.trimEnd())
                sb.appendLine()
            }
            if (e.inkFingerprint != null) {
                sb.appendLine("### Handwritten Ink (${e.inkStrokeCount} strokes)")
                when (e.transcriptStatus) {
                    "fresh" -> sb.appendLine(e.transcriptText.orEmpty().trimEnd())
                    "stale" -> {
                        sb.appendLine("> **Note:** STALE transcript — ink changed after this transcription was generated.")
                        sb.appendLine()
                        sb.appendLine(e.transcriptText.orEmpty().trimEnd())
                    }
                    else -> sb.appendLine("_No transcript recorded for this ink page._")
                }
                sb.appendLine()
            }
            sb.appendLine("---")
            sb.appendLine()
        }
        return sb.toString()
    }
}
