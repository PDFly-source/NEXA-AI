package ai.nexa.personal.core

/**
 * Conservative preferred-name capture. Explicit self-identification wins; a greeting
 * vocative is accepted only in a narrow "name + your" construction to avoid learning
 * arbitrary nouns from ordinary chat.
 */
internal object NexaNameExtractor {
    private val blocked = setOf("hi", "hello", "hey", "thanks", "thank", "please", "okay", "ok", "yes", "no", "bro", "friend", "nexa")

    fun extract(raw: String): String? {
        val text = raw.trim().replace(Regex("\\s+"), " ").take(500)
        if (text.isBlank()) return null
        val explicit = listOf(
            Regex("(?i)^(?:please\\s+)?(?:call me|my name is|i am|i'm)\\s+([\\p{L}][\\p{L}0-9_'’-]{1,29})(?:[.!?, ]|$)"),
            Regex("(?i)^(?:moi|মোৰ নাম)\\s+([\\p{L}][\\p{L}0-9_'’-]{1,29})(?:[.!?, ]|$)"),
            Regex("(?i)^মোক\\s+([\\p{L}][\\p{L}0-9_'’-]{1,29})\\s+(?:বুলি মাতিবা|বুলি মাতিবি)")
        )
        val explicitName = explicit.firstNotNullOfOrNull { it.find(text)?.groupValues?.getOrNull(1) }
        if (!explicitName.isNullOrBlank()) return clean(explicitName)

        val vocative = Regex("(?i)\\b([a-z][a-z0-9_'’-]{1,24})\\s+(?:tmr|tomar|your|তোমাৰ|তোৰ)\\b")
            .find(text)?.groupValues?.getOrNull(1)
        if (!vocative.isNullOrBlank() && text.startsWithAnyGreeting()) return clean(vocative)
        return null
    }

    private fun String.startsWithAnyGreeting(): Boolean =
        lowercase().startsWith("hi ") || lowercase().startsWith("hello ") ||
            lowercase().startsWith("hey ") || startsWith("নমস্কাৰ") || startsWith("হেই ")

    private fun clean(value: String): String? {
        val name = value.trim().trim('.', ',', '!', '?', ':', ';')
        if (name.length !in 2..30 || name.lowercase() in blocked) return null
        if (!name.any { it.isLetter() }) return null
        return name
    }
}
