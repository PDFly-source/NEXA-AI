package ai.nexa.personal.audio

/**
 * Enforces the owner's configured language allowlist (English, Hindi, Assamese)
 * and rejects low-confidence noise or unselected scripts (e.g. CJK, Cyrillic, Arabic, Spanish).
 */
object NexaSpeechFilter {
    private const val MIN_CONFIDENCE = 0.35f

    data class Decision(
        val accepted: Boolean,
        val reason: String? = null
    )

    fun evaluate(
        transcript: String,
        confidence: Float?,
        enabledLanguages: Set<String>
    ): Decision {
        val trimmed = transcript.trim()
        if (trimmed.isEmpty()) return Decision(false, "empty")
        if (trimmed.length < 2 && !trimmed[0].isDigit()) {
            return Decision(false, "short_noise")
        }
        if (confidence != null && confidence >= 0f && confidence < MIN_CONFIDENCE) {
            return Decision(false, "low_confidence")
        }

        val allowEn = enabledLanguages.any { it.startsWith("en") }
        val allowHi = enabledLanguages.any { it.startsWith("hi") }
        val allowAs = enabledLanguages.any { it.startsWith("as") }

        for (ch in trimmed) {
            val code = ch.code
            // Always reject CJK, Hiragana/Katakana, Hangul, Cyrillic, Arabic, Thai, etc.
            if (isUnsupportedScript(code)) {
                return Decision(false, "unsupported_script")
            }
            if (code in 0x0900..0x097F && !allowHi) {
                return Decision(false, "hindi_disabled")
            }
            if (code in 0x0980..0x09FF && !allowAs) {
                return Decision(false, "assamese_disabled")
            }
            // Reject Spanish/European-only inverted punctuation or Latin diacritics when not expected.
            if (ch == '¿' || ch == '¡' || ch == 'ñ' || ch == 'Ñ') {
                return Decision(false, "unsupported_language")
            }
            if ((code in 0x00C0..0x024F) && !allowEn) {
                return Decision(false, "english_disabled")
            }
        }

        val hasAsciiLetter = trimmed.any { it in 'a'..'z' || it in 'A'..'Z' }
        val hasDevanagari = trimmed.any { it.code in 0x0900..0x097F }
        val hasAssamese = trimmed.any { it.code in 0x0980..0x09FF }
        if (hasAsciiLetter && !allowEn && !hasDevanagari && !hasAssamese) {
            return Decision(false, "english_disabled")
        }

        return Decision(true, null)
    }

    private fun isUnsupportedScript(code: Int): Boolean =
        code in 0x3040..0x30FF || // Hiragana & Katakana
            code in 0x4E00..0x9FFF || // CJK Unified Ideographs
            code in 0x3400..0x4DBF || // CJK Extension A
            code in 0xAC00..0xD7AF || // Hangul
            code in 0x0400..0x04FF || // Cyrillic
            code in 0x0600..0x06FF || // Arabic
            code in 0x0E00..0x0E7F    // Thai
}
