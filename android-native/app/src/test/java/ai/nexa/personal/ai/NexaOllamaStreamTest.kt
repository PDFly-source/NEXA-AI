package ai.nexa.personal.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class NexaOllamaStreamTest {
    @Test fun extractsStreamingContentDelta() {
        val line = """{"model":"qwen2.5:3b","message":{"role":"assistant","content":"Hello"},"done":false}"""
        assertEquals("Hello", NexaOllamaClient.parseStreamLine(line))
    }

    @Test fun preservesWhitespaceOnlyDeltas() {
        val space = """{"message":{"role":"assistant","content":" "},"done":false}"""
        val newline = """{"message":{"role":"assistant","content":"\n"},"done":false}"""
        assertEquals(" ", NexaOllamaClient.parseStreamLine(space))
        assertEquals("\n", NexaOllamaClient.parseStreamLine(newline))
    }

    @Test fun ignoresKeepAliveAndMalformedLines() {
        assertEquals(null, NexaOllamaClient.parseStreamLine(""))
        assertEquals(null, NexaOllamaClient.parseStreamLine("not-json"))
        assertEquals(null, NexaOllamaClient.parseStreamLine("""{"done":true,"message":{"content":""}}"""))
    }

    @Test fun decodesJsonEscapesWithoutLosingContent() {
        val line = """{"message":{"role":"assistant","content":"He said \"hello\"\nNext \u263A"},"done":false}"""
        assertEquals("He said \"hello\"\nNext ☺", NexaOllamaClient.parseStreamLine(line))
    }

    @Test fun joinsIndependentDeltasWithoutDroppingSpaces() {
        val deltas = listOf("Assamese", " ", "English", "\n", "Hindi")
        assertEquals("Assamese English\nHindi", deltas.joinToString("") { it })
    }

}
