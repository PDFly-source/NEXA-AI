package ai.nexa.personal.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaTtsChunkTest {
    @Test
    fun splitsEnglishHindiAndAssameseSentenceEndings() {
        assertEquals(
            listOf("Hello.", "नमस्ते।", "নমস্কাৰ।"),
            NexaTts.chunk("Hello. नमस्ते। নমস্কাৰ।")
        )
    }

    @Test
    fun sentenceTransitionsUseNaturalPauseBands() {
        assertTrue(NexaTts.pauseAfter("Are you okay?") > NexaTts.pauseAfter("Hello,"))
        assertTrue(NexaTts.pauseAfter("Hello.") > NexaTts.pauseAfter("Hello,"))
        assertEquals(70L, NexaTts.pauseAfter("Hello"))
    }

    @Test
    fun dandaAndQuestionMarksReceiveConversationPauses() {
        assertTrue(NexaTts.pauseAfter("নমস্কাৰ।") >= 200L)
        assertTrue(NexaTts.pauseAfter("ठीक है।") >= 200L)
        assertTrue(NexaTts.pauseAfter("Are you okay?") >= 200L)
    }

    @Test
    fun commaAndClauseBoundariesBecomeShortSpeechChunks() {
        assertEquals(listOf("Hello,", "how are you?"), NexaTts.chunk("Hello, how are you?"))
        assertTrue(NexaTts.pauseAfter("Hello,") < NexaTts.pauseAfter("Hello."))
    }

    @Test
    fun longSentencesRemainBounded() {
        val chunks = NexaTts.chunk("word ".repeat(100))
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 160 })
    }
}
