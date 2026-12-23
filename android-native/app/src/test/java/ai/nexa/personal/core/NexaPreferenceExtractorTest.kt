package ai.nexa.personal.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NexaPreferenceExtractorTest {
    @Test fun explicitEnglishPreferenceIsLearned() {
        val result = NexaPreferenceExtractor.extract("I prefer short answers in English")
        assertEquals("short_answers_in_english", result?.first)
        assertEquals("short answers in English", result?.second)
    }

    @Test fun explicitAssameseRememberPhraseIsLearned() {
        val result = NexaPreferenceExtractor.extract("মনত ৰাখিবা: মই অসমীয়াত উত্তৰ বিচাৰোঁ")
        assertEquals("মই_অসমীয়াত_উত্তৰ_বিচাৰোঁ", result?.first)
    }

    @Test fun explicitHindiRememberPhraseIsLearned() {
        val result = NexaPreferenceExtractor.extract("याद रखना: मुझे छोटे जवाब पसंद हैं")
        assertEquals("मुझे_छोटे_जवाब_पसंद_हैं", result?.first)
    }

    @Test fun ordinaryConversationIsNotAutomaticallyLearned() {
        assertNull(NexaPreferenceExtractor.extract("What is the weather today?"))
    }

    @Test fun sensitiveContentIsNotLearned() {
        assertNull(NexaPreferenceExtractor.extract("Remember that my OTP is 123456"))
        assertNull(NexaPreferenceExtractor.extract("Please remember my bank account number 123"))
        assertNull(NexaPreferenceExtractor.extract("Remember my email is owner@example.com"))
        assertNull(NexaPreferenceExtractor.extract("Remember my phone number is 9876543210"))
        assertNull(NexaPreferenceExtractor.extract("Please remember I have diabetes"))
        assertNull(NexaPreferenceExtractor.extract("Remember my PAN is ABCDE1234F"))
        assertNull(NexaPreferenceExtractor.extract("Remember my home address is 12 Main Street"))
        assertNull(NexaPreferenceExtractor.extract("I prefer contact at owner@example.com"))
        assertNull(NexaPreferenceExtractor.extract("I prefer calling 9876543210"))
        assertNull(NexaPreferenceExtractor.extract("I prefer using PAN ABCDE1234F"))
    }
}
