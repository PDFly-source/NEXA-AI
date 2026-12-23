package ai.nexa.personal.memory.room

/**
 * Converts free-form multilingual input to a conservative FTS5 expression.
 * Unicode terms are quoted and FTS5 boolean/proximity operators are discarded as user tokens.
 */
object MemorySearchQuery {
    private val tokenPattern = Regex("[\\p{L}\\p{M}\\p{N}_]+")
    private val reservedOperators = setOf("AND", "OR", "NOT", "NEAR")

    fun toFts5Expression(input: String): String? {
        val tokens = tokenPattern.findAll(input)
            .map { it.value.trim() }
            .filter { it.isNotEmpty() && it.uppercase() !in reservedOperators }
            .distinct()
            .take(12)
            .toList()
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" AND ") { token -> "\"$token\"" }
    }
}
