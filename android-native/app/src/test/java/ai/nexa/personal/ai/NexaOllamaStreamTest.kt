package ai.nexa.personal.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class NexaOllamaStreamTest {
    @Test fun extractsStreamingContentDelta() {
        val line = """{"model":"qwen2.5:3b","message":{"role":"assistant","content":"Hello"},"done":false}"""
        assertEquals("Hello", NexaOllamaClient.parseStreamLine(line))
    }

    @Test fun preservesWhitespaceOnlyDeltasAndWordBoundaries() {
        val space = """{"model":"qwen2.5:3b","message":{"role":"assistant","content":" "},"done":false}"""
        val newline = """{"model":"qwen2.5:3b","message":{"role":"assistant","content":"\\n"},"done":false}"""
        assertEquals(" ", NexaOllamaClient.parseStreamLine(space))
        assertEquals("\n", NexaOllamaClient.parseStreamLine(newline))

        val deltas = listOf("Hello", NexaOllamaClient.parseStreamLine(space), "world")
        assertEquals("Hello world", deltas.filterNotNull().joinToString(""))
    }

    @Test fun decodesEscapedJsonTextWithoutTrimming() {
        val line = """{"message":{"content":"Say \\"hello\\"\\tthere"}}"""
        assertEquals("Say \"hello\"\tthere", NexaOllamaClient.parseStreamLine(line))
    }

    @Test fun ignoresKeepAliveEmptyAndMalformedLines() {
        assertEquals(null, NexaOllamaClient.parseStreamLine(""))
        assertEquals(null, NexaOllamaClient.parseStreamLine("not-json"))
        assertEquals(null, NexaOllamaClient.parseStreamLine("""{"done":true,"message":{"content":""}}"""))
    }
}
