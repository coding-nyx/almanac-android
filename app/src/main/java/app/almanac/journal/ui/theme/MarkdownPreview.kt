package app.almanac.journal.ui.theme

fun stripMarkdownPreview(raw: String): String {
    if (raw.isBlank()) return ""
    return raw
        .lineSequence()
        .map { line ->
            line.trim()
                .replace(Regex("^#{1,6}\\s+"), "")
                .replace(Regex("^>\\s*"), "")
                .replace(Regex("^[-*+]\\s+\\[[ xX]]\\s+"), "")
                .replace(Regex("^[-*+]\\s+"), "")
                .replace(Regex("^\\d+\\.\\s+"), "")
        }
        .filter { it.isNotEmpty() }
        .joinToString(" ")
        .replace(Regex("!\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
        .replace(Regex("`([^`]+)`"), "$1")
        .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
        .replace(Regex("__([^_]+)__"), "$1")
        .replace(Regex("\\*([^*]+)\\*"), "$1")
        .replace(Regex("_([^_]+)_"), "$1")
        .replace(Regex("~~([^~]+)~~"), "$1")
        .replace(Regex("\\s+"), " ")
        .trim()
}
