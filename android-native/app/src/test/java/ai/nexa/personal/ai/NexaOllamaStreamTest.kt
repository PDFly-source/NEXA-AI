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
        val newline = """{"message":{"role":"assistant","content":"\\n"},"done":false}"""
        assertEquals(" ", NexaOllamaClient.parseStreamLine(space))
        assertEquals("\n", NexaOllamaClient.parseStreamLine(newline))
    }

    @Test fun ignoresKeepAliveAndMalformedLines() {
        assertEquals(null, NexaOllamaClient.parseStreamLine(""))
        assertEquals(null, NexaOllamaClient.parseStreamLine("not-json"))
        assertEquals(null, NexaOllamaClient.parseStreamLine("""{"done":true,"message":{"content":""}}"""))
    }

    @Test fun decodesJsonEscapesWithoutLosingContent() {
        val line = """{"message":{"role":"assistant","content":"He said \\"hello\\"\\nNext \\u263A"},"done":false}"""
        assertEquals("He said \\"hello\\"\nNext ☺", NexaOllamaClient.parseStreamLine(line))
    }

    @Test fun joinsParsedAssameseEnglishHindiDeltasWithoutDroppingSpaces() {
        val ndjson = listOf(
            """{"message":{"content":"অসমীয়া"},"done":false}""",
            """{"message":{"content":" "},"done":false}""",
            """{"message":{"content":"English"},"done":false}""",
            """{"message":{"content":"\\n"},"done":false}""",
            """{"message":{"content":"हिन्दी"},"done":false}"""
        )
        val reply = ndjson.mapNotNull(NexaOllamaClient::parseStreamLine).joinToString("")
        assertEquals("অসমীয়া English\nहिन्दी", reply)
    }
}
