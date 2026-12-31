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
    PLAYFUL,
    EMPATHETIC,
    CALM_SERIOUS,
    APOLOGETIC,
    URGENT
}

/**
 * Conservative, deterministic prosody selection connected to NexaEmotionEngine.
 * Shapes Android TTS rate and pitch within an intelligible natural range.
 */
internal object NexaSpeechStyle {
    fun resolve(text: String, delivery: NexaSpeechDelivery, lang: String): NexaSpeechProsody {
        val normalized = text.lowercase()
        val detected = ai.nexa.personal.ai.NexaEmotionEngine.detectEmotion(text)
        val mood = when {
            detected == ai.nexa.personal.ai.NexaEmotionPriority.EMERGENCY_SAFETY -> NexaSpeechMood.URGENT
            detected == ai.nexa.personal.ai.NexaEmotionPriority.SERIOUS_SENSITIVE -> NexaSpeechMood.CALM_SERIOUS
            detected == ai.nexa.personal.ai.NexaEmotionPriority.SADNESS_EMPATHY ||
                detected == ai.nexa.personal.ai.NexaEmotionPriority.USER_FRUSTRATION -> NexaSpeechMood.EMPATHETIC
            detected == ai.nexa.personal.ai.NexaEmotionPriority.HAPPINESS_CELEBRATION ||
                detected == ai.nexa.personal.ai.NexaEmotionPriority.HUMOUR_LAUGHTER -> NexaSpeechMood.JOYFUL
            detected == ai.nexa.personal.ai.NexaEmotionPriority.PLAYFUL_FLIRTY -> NexaSpeechMood.PLAYFUL
            containsAny(normalized, listOf(
                "i'm sorry", "i am sorry", "sorry about", "ক্ষমা কৰিব", "দুঃখিত",
                "माफ़ कीजिए", "मुझे खेद है", "माफ करना"
            )) -> NexaSpeechMood.APOLOGETIC
            containsAny(normalized, listOf(
                "i'm here", "i am here", "that sounds hard", "i understand",
                "মই বুজিছোঁ", "মই আছোঁ", "মই তোমাৰ লগত আছোঁ", "চিন্তা নকৰিবা",
                "मैं समझता", "मैं समझती", "मैं यहीं हूँ", "मैं तुम्हारे साथ हूँ"
            )) -> NexaSpeechMood.EMPATHETIC
            containsAny(normalized, listOf(
                "congratulations", "are wah", "great news", "that's wonderful", "খুব ভাল",
                "বঢ়িয়া", "দাৰুণ", "শুভেচ্ছা", "बहुत अच्छा", "शानदार", "बधाई", "haha"
            )) || text.count { it == '!' } >= 2 -> NexaSpeechMood.JOYFUL
            containsAny(normalized, listOf("aww", "sweet", "bhal lage", "monot porilu")) -> NexaSpeechMood.PLAYFUL
            containsAny(normalized, listOf(
                "hello", "hey", "kowa", "নমস্কাৰ", "হেল্লো", "नमस्ते", "हैलो"
            )) -> NexaSpeechMood.GREETING
            else -> NexaSpeechMood.NEUTRAL
        }

        val base = when (delivery) {
            NexaSpeechDelivery.CALL_STYLE -> 0.97f to 1.00f
            NexaSpeechDelivery.FRIENDLY -> 1.00f to 1.03f
            NexaSpeechDelivery.AUTO -> 0.98f to 1.00f
        }
        val (rateDelta, pitchDelta) = when (mood) {
            NexaSpeechMood.NEUTRAL -> 0.0f to 0.0f
            NexaSpeechMood.GREETING -> 0.02f to 0.04f
            NexaSpeechMood.JOYFUL -> 0.06f to 0.07f
            NexaSpeechMood.PLAYFUL -> -0.03f to 0.05f
            NexaSpeechMood.EMPATHETIC -> -0.08f to -0.04f
            NexaSpeechMood.CALM_SERIOUS -> -0.04f to -0.02f
            NexaSpeechMood.APOLOGETIC -> -0.10f to -0.05f
            NexaSpeechMood.URGENT -> 0.05f to 0.00f
        }
        val localeFactor = if (lang.startsWith("as") || lang.startsWith("hi")) 0.99f else 1.0f
        return NexaSpeechProsody(
            rate = (base.first + rateDelta).coerceIn(0.86f, 1.08f) * localeFactor,
            pitch = (base.second + pitchDelta).coerceIn(0.90f, 1.12f),
            mood = mood
        )
    }

    private fun containsAny(text: String, phrases: List<String>): Boolean =
        phrases.any(text::contains)
}
