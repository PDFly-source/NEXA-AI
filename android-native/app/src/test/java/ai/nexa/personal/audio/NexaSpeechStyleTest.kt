package ai.nexa.personal.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaSpeechStyleTest {
    @Test
    fun callStyleIsSlowerThanFriendlyPreset() {
        val call = NexaSpeechStyle.resolve("Hello, how can I help?", NexaSpeechDelivery.CALL_STYLE, "en-IN")
        val friendly = NexaSpeechStyle.resolve("Hello, how can I help?", NexaSpeechDelivery.FRIENDLY, "en-IN")
        assertTrue(call.rate < friendly.rate)
    }

    @Test
    fun callStyleKeepsNaturalGentleDeliveryAcrossAllThreeLanguages() {
        listOf(
            "I am here with you",
            "মই তোমাৰ লগত আছোঁ",
            "मैं तुम्हारे साथ हूँ"
        ).forEachIndexed { index, phrase ->
            val locale = listOf("en-IN", "as-IN", "hi-IN")[index]
            val result = NexaSpeechStyle.resolve(phrase, NexaSpeechDelivery.CALL_STYLE, locale)
            assertEquals(NexaSpeechMood.EMPATHETIC, result.mood)
            assertTrue("Call-style rate must remain calm and intelligible for $locale", result.rate in 0.86f..1.0f)
            assertTrue("Call-style pitch must stay in the natural range for $locale", result.pitch in 0.90f..1.10f)
        }
    }

    @Test
    fun explicitEmpathyCueUsesGentlerProsody() {
        val result = NexaSpeechStyle.resolve("I understand. মই আছোঁ।", NexaSpeechDelivery.AUTO, "as-IN")
        assertEquals(NexaSpeechMood.EMPATHETIC, result.mood)
        assertTrue(result.rate < 1.0f)
    }

    @Test
    fun AssameseAndHindiSupportGentleCompanionPhrases() {
        val assamese = NexaSpeechStyle.resolve("মই তোমাৰ লগত আছোঁ।", NexaSpeechDelivery.AUTO, "as-IN")
        val hindi = NexaSpeechStyle.resolve("मैं तुम्हारे साथ हूँ।", NexaSpeechDelivery.AUTO, "hi-IN")
        assertEquals(NexaSpeechMood.EMPATHETIC, assamese.mood)
        assertEquals(NexaSpeechMood.EMPATHETIC, hindi.mood)
    }

    @Test
    fun greetingAndJoyCuesAreDetected() {
        assertEquals(
            NexaSpeechMood.GREETING,
            NexaSpeechStyle.resolve("নমস্কাৰ!", NexaSpeechDelivery.AUTO, "as-IN").mood
        )
        assertEquals(
            NexaSpeechMood.JOYFUL,
            NexaSpeechStyle.resolve("That's wonderful news!", NexaSpeechDelivery.AUTO, "en-IN").mood
        )
    }

    @Test
    fun supportivePhrasesInThreeLanguagesUseEmpatheticMood() {
        listOf(
            "I am here with you",
            "মই তোমাৰ লগত আছোঁ",
            "मैं तुम्हारे साथ हूँ"
        ).forEachIndexed { index, phrase ->
            val locale = listOf("en-IN", "as-IN", "hi-IN")[index]
            assertEquals(NexaSpeechMood.EMPATHETIC, NexaSpeechStyle.resolve(phrase, NexaSpeechDelivery.AUTO, locale).mood)
        }
    }

    @Test
    fun urgentCueDoesNotUseEmpatheticSlowdown() {
        val result = NexaSpeechStyle.resolve("জৰুৰী, এতিয়াই আহক", NexaSpeechDelivery.AUTO, "as-IN")
        assertEquals(NexaSpeechMood.URGENT, result.mood)
        assertTrue(result.rate >= 1.0f)
    }

    @Test
    fun apologeticCueHasItsOwnMood() {
        val result = NexaSpeechStyle.resolve("মই দুঃখিত", NexaSpeechDelivery.AUTO, "as-IN")
        assertEquals(NexaSpeechMood.APOLOGETIC, result.mood)
    }
    @Test
    fun urgentContextOverridesEmpathyAndApologyCues() {
        listOf(
            "I am here with you, but this is an emergency right now",
            "মই আছোঁ, কিন্তু এইটো জৰুৰী—এতিয়াই আহক",
            "मुझे खेद है, लेकिन यह आपातकाल है—तुरंत आइए"
        ).forEachIndexed { index, phrase ->
            val locale = listOf("en-IN", "as-IN", "hi-IN")[index]
            val result = NexaSpeechStyle.resolve(phrase, NexaSpeechDelivery.AUTO, locale)
            assertEquals(NexaSpeechMood.URGENT, result.mood)
            assertTrue("Urgent delivery should not slow down: $locale", result.rate >= 1.0f)
        }
    }

}
