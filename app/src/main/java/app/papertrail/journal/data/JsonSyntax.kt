package app.papertrail.journal.data

/** Android's JSONTokener accepts non-JSON extensions; reject those and excessive nesting first. */
internal class JsonSyntax(private val source: String) {
    private var position = 0
    fun validate() {
        whitespace()
        value(0)
        whitespace()
        requireValid(position == source.length)
    }
    private fun value(depth: Int) {
        requireValid(depth <= 16)
        whitespace()
        when (peek()) {
            '{' -> {
                position++
                whitespace()
                if (take('}')) return
                val keys = HashSet<String>()
                while (true) {
                    whitespace()
                    requireValid(peek() == '"')
                    requireValid(keys.add(string()))
                    whitespace()
                    requireValid(take(':'))
                    value(depth + 1)
                    whitespace()
                    if (take('}')) return
                    requireValid(take(','))
                }
            }
            '[' -> {
                position++
                whitespace()
                if (take(']')) return
                while (true) {
                    value(depth + 1)
                    whitespace()
                    if (take(']')) return
                    requireValid(take(','))
                }
            }
            '"' -> string()
            't' -> literal("true")
            'f' -> literal("false")
            'n' -> literal("null")
            '-', in '0'..'9' -> number()
            else -> requireValid(false)
        }
    }
    private fun string(): String {
        requireValid(take('"'))
        val result = StringBuilder()
        while (position < source.length) {
            val c = source[position++]
            if (c == '"') return result.toString()
            requireValid(c >= ' ')
            if (c != '\\') { result.append(c); continue }
            requireValid(position < source.length)
            when (val escaped = source[position++]) {
                '"', '\\', '/' -> result.append(escaped)
                'b' -> result.append('\b')
                'f' -> result.append('\u000c')
                'n' -> result.append('\n')
                'r' -> result.append('\r')
                't' -> result.append('\t')
                'u' -> {
                    requireValid(position + 4 <= source.length)
                    val code = source.substring(position, position + 4).toIntOrNull(16)
                    requireValid(code != null && source.substring(position, position + 4).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' })
                    result.append(code!!.toChar())
                    position += 4
                }
                else -> requireValid(false)
            }
        }
        throw InvalidBackupException("Unterminated JSON string.")
    }
    private fun number() {
        take('-')
        if (!take('0')) {
            requireValid(peek() in '1'..'9')
            while (peek() in '0'..'9') position++
        }
        if (take('.')) digits()
        if (take('e') || take('E')) {
            if (!take('+')) take('-')
            digits()
        }
    }
    private fun digits() {
        requireValid(peek() in '0'..'9')
        while (peek() in '0'..'9') position++
    }
    private fun literal(expected: String) {
        requireValid(source.startsWith(expected, position))
        position += expected.length
    }
    private fun whitespace() { while (peek() == ' ' || peek() == '\n' || peek() == '\r' || peek() == '\t') position++ }
    private fun peek(): Char = source.getOrNull(position) ?: '\u0000'
    private fun take(c: Char): Boolean = if (peek() == c) { position++; true } else false
    private fun requireValid(condition: Boolean) {
        if (!condition) throw InvalidBackupException("Invalid JSON syntax or excessive nesting at character $position.")
    }
}
