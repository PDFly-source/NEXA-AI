package ai.nexa.personal.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiVisionEndpointTest {
    @Test
    fun buildsCanonicalEndpointForCurrentFlashLiteModel() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
            GeminiVisionClient.buildGenerateContentUrl("gemini-3.5-flash-lite")
        )
    }

    @Test
    fun stripsSingleModelsPrefixFromApiResourceName() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
            GeminiVisionClient.buildGenerateContentUrl("models/gemini-3.5-flash-lite")
        )
    }

    @Test
    fun rejectsMalformedModelIdentifiers() {
        val error = runCatching { GeminiVisionClient.buildGenerateContentUrl("../models/other") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun classifiesNotFoundWithModelContext() {
        val message = GeminiVisionClient.formatHttpError(
            404,
            """{"error":{"message":"Model is not available for this API key","status":"NOT_FOUND"}}""",
            "gemini-3.5-flash-lite"
        )
        assertTrue(message.contains("HTTP 404"))
        assertTrue(message.contains("model or endpoint not found"))
        assertTrue(message.contains("gemini-3.5-flash-lite"))
        assertTrue(message.contains("Model is not available"))
    }
}
