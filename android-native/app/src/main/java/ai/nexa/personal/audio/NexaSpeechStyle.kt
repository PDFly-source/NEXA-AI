package ai.nexa.personal.audio

/**
 * Delivery is independent of the recognition model: it only shapes Android TTS prosody.
 * CALL_STYLE keeps conversational pacing while AUTO adds lightweight text-context cues.
 */
enum class NexaSpeechDelivery {
    AUTO,
    CALL_STYLE,
    FRIENDLY
}

internal data class NexaSpeechProsody(
    val rate: Float,
    val pitch: Float,
    val mood: NexaSpeechMood
)

internal enum class NexaSpeechMood {
    NEUTRAL,
    GREETING,
    JOYFUL,
    EMPATHETIC,
    APOLOGETIC,
    URGENT
}

/**
 * Conservative, deterministic prosody selection. This does not claim to understand a person's
 * real emotions; it reacts only to explicit language cues and punctuation in the response text.
 */
internal object NexaSpeechStyle {
    fun resolve(text: String, delivery: NexaSpeechDelivery, lang: String): NexaSpeechProsody {
        val normalized = text.lowercase()
        val mood = when {
            // Safety-critical urgency must override empathy/apology wording in mixed messages.
            // A reassuring phrase must never slow down an instruction that is explicitly urgent.
            containsAny(normalized, listOf(
                "urgent", "emergency", "right now", "সোনকালে", "জৰুৰী",
                "এতিয়াই", "तुरंत", "जल्दी", "आपातकाल"
            )) -> NexaSpeechMood.URGENT
            containsAny(normalized, listOf(
                "i'm sorry", "i am sorry", "sorry about", "ক্ষমা কৰিব", "দুঃখিত",
                "माफ़ कीजिए", "मुझे खेद है", "माफ करना"
            )) -> NexaSpeechMood.APOLOGETIC
            containsAny(normalized, listOf(
                "i'm here", "i am here", "that sounds hard", "i understand", "i'm sorry you're going through this",
                "মই বুজিছোঁ", "মই আছোঁ", "মই তোমাৰ লগত আছোঁ", "চিন্তা নকৰিবা", "মন বেয়া", "দুখ", "কষ্ট",
                "मैं समझता", "मैं समझती", "मैं यहीं हूँ", "मैं तुम्हारे साथ हूँ", "बहुत दुख", "मन उदास", "चिंता मत"
            )) -> NexaSpeechMood.EMPATHETIC
            containsAny(normalized, listOf(
                "hello", "hey", "good morning", "good evening", "নমস্কাৰ",
                "হেল্লো", "নমস্কাৰ", "नमस्ते", "सुप्रभात", "हैलो"
            )) -> NexaSpeechMood.GREETING
            containsAny(normalized, listOf(
                "congratulations", "great news", "that's wonderful", "খুব ভাল",
                "বঢ়িয়া", "দাৰুণ", "শুভেচ্ছা", "बहुत अच्छा", "शानदार", "बधाई"
            )) || text.count { it == '!' } >= 2 -> NexaSpeechMood.JOYFUL
            else -> NexaSpeechMood.NEUTRAL
        }

        val base = when (delivery) {
            NexaSpeechDelivery.CALL_STYLE -> 0.96f to 0.98f
            NexaSpeechDelivery.FRIENDLY -> 1.00f to 1.03f
            NexaSpeechDelivery.AUTO -> 0.98f to 1.00f
        }
        val (rateDelta, pitchDelta) = when (mood) {
            NexaSpeechMood.NEUTRAL -> 0.0f to 0.0f
            NexaSpeechMood.GREETING -> 0.02f to 0.04f
            NexaSpeechMood.JOYFUL -> 0.06f to 0.07f
            NexaSpeechMood.EMPATHETIC -> -0.08f to -0.04f
            NexaSpeechMood.APOLOGETIC -> -0.10f to -0.05f
            NexaSpeechMood.URGENT -> 0.06f to 0.00f
        }
        // Android engines differ; keep values in a narrow, intelligible range.
        val localeFactor = if (lang.startsWith("as") || lang.startsWith("hi")) 0.99f else 1.0f
        return NexaSpeechProsody(
            rate = (base.first + rateDelta).coerceIn(0.86f, 1.08f) * localeFactor,
            pitch = (base.second + pitchDelta).coerceIn(0.90f, 1.10f),
            mood = mood
        )
    }

    private fun containsAny(text: String, phrases: List<String>): Boolean =
        phrases.any(text::contains)
}
