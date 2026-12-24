package ai.nexa.personal.audio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaSpeechFilterTest {
    private val defaultAllowlist = setOf("en-IN", "hi-IN", "as-IN")

    @Test
    fun acceptsEnabledEnglishHindiAndAssamese() {
        assertTrue(NexaSpeechFilter.evaluate("Open camera", 0.85f, defaultAllowlist).accepted)
        assertTrue(NexaSpeechFilter.evaluate("नमस्ते नेक्सा", 0.80f, defaultAllowlist).accepted)
        assertTrue(NexaSpeechFilter.evaluate("নমস্কাৰ নেক্সা", 0.80f, defaultAllowlist).accepted)
    }

    @Test
    fun rejectsChineseJapaneseKoreanSpanishAndRussian() {
        assertFalse(NexaSpeechFilter.evaluate("你好世界", 0.95f, defaultAllowlist).accepted)
        assertFalse(NexaSpeechFilter.evaluate("こんにちは", 0.95f, defaultAllowlist).accepted)
        assertFalse(NexaSpeechFilter.evaluate("안녕하세요", 0.95f, defaultAllowlist).accepted)
        assertFalse(NexaSpeechFilter.evaluate("¿Cómo estás?", 0.95f, defaultAllowlist).accepted)
        assertFalse(NexaSpeechFilter.evaluate("Привет", 0.95f, defaultAllowlist).accepted)
    }

    @Test
    fun rejectsUncheckedLanguageEvenIfSupported() {
        val englishOnly = setOf("en-IN")
        assertFalse(NexaSpeechFilter.evaluate("नमस्ते", 0.90f, englishOnly).accepted)
        assertFalse(NexaSpeechFilter.evaluate("নমস্কাৰ", 0.90f, englishOnly).accepted)
        assertTrue(NexaSpeechFilter.evaluate("Turn on flashlight", 0.90f, englishOnly).accepted)
    }

    @Test
    fun rejectsLowConfidenceAndSingleCharNoise() {
        assertFalse(NexaSpeechFilter.evaluate("hello", 0.20f, defaultAllowlist).accepted)
        assertFalse(NexaSpeechFilter.evaluate("a", 0.90f, defaultAllowlist).accepted)
        assertFalse(NexaSpeechFilter.evaluate("   ", 0.90f, defaultAllowlist).accepted)
    }
}
