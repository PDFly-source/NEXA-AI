package ai.nexa.personal.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class NexaOllamaStreamTest {
    @Test fun extractsStreamingContentDelta() {
        val line = """{"model":"qwen2.5:3b","message":{"role":"assistant","content":"Hello"},"done":false}"""
        assertEquals("Hello", NexaOllamaClient.parseStreamLine(line))
    }

    @Test fun preservesWhitespaceOnlyDeltasBetweenWords() {
        val space = """{"model":"qwen2.5:3b","message":{"role":"assistant","content":" "},"done":false}"""
        val newline = """{"model":"qwen2.5:3b","message":{"role":"assistant","content":"\n"},"done":false}"""
        assertEquals(" ", NexaOllamaClient.parseStreamLine(space))
        assertEquals("\n", NexaOllamaClient.parseStreamLine(newline))
        assertEquals("Hello world", listOf("Hello", " ", "world")
            .joinToString("") { it })
    }

    @Test fun ignoresKeepAliveAndMalformedLines() {
        assertEquals(null, NexaOllamaClient.parseStreamLine(""))
        assertEquals(null, NexaOllamaClient.parseStreamLine("not-json"))
        assertEquals(null, NexaOllamaClient.parseStreamLine("""{"done":true,"message":{"content":""}}"""))
    }
}
