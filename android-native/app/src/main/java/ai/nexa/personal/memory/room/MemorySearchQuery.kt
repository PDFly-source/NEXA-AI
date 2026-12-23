package ai.nexa.personal.memory.room

/**
 * Converts free-form multilingual input to a conservative FTS5 expression.
 * Only Unicode letters, combining marks, digits and underscore are retained as tokens.
 * Every token is quoted, so user text cannot inject FTS operators or malformed syntax.
 */
object MemorySearchQuery {
    private val tokenPattern = Regex("[\\p{L}\\p{M}\\p{N}_]+")

    fun toFts5Expression(input: String): String? {
        val tokens = tokenPattern.findAll(input)
            .map { it.value.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(12)
            .toList()
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" AND ") { token -> "\"$token\"" }
    }
}
