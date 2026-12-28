package ai.nexa.personal.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaVisionPipelineTest {

    @Test
    fun geminiRequestPayloadIncludesRealImageBytesAndUserQuestion() {
        val sampleJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
        val payload = GeminiVisionClient.buildRequestPayloadString(sampleJpeg, "Eitu ki ase?")
        val expectedBase64 = GeminiVisionClient.encodeBase64(sampleJpeg)

        assertTrue(payload.contains("\"text\":\"Eitu ki ase?\""))
        assertTrue(payload.contains("\"mimeType\":\"image/jpeg\""))
        assertTrue(payload.contains("\"data\":\"$expectedBase64\""))
    }

    @Test
    fun geminiResponseParsesValidCandidateText() {
        val mockJson = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "text": "I can see a wooden bed with a patterned blanket and a white pillow." }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val text = GeminiVisionClient.parseResponseText(mockJson)
        assertEquals("I can see a wooden bed with a patterned blanket and a white pillow.", text)
        assertEquals("", GeminiVisionClient.parseResponseText("{}"))
    }

    @Test
    fun localOnlyModeAndMissingKeyBlockNetworkVision() {
        val sampleJpeg = byteArrayOf(1, 2, 3, 4)
        val blocked = GeminiVisionClient.analyzeFrame(
            jpegBytes = sampleJpeg,
            question = "Ki dekhisa?",
            apiKey = "test-placeholder-key",
            localOnlyMode = true
        )
        assertTrue(blocked is GeminiVisionResult.FallbackOffline)

        val unkeyed = GeminiVisionClient.analyzeFrame(
            jpegBytes = sampleJpeg,
            question = "Ki dekhisa?",
            apiKey = "",
            localOnlyMode = false
        )
        assertTrue(unkeyed is GeminiVisionResult.FallbackOffline)
    }

    @Test
    fun cameraStopClearsLiveFrameBufferImmediately() {
        MultimodalSessionManager.resetForTest()
        MultimodalSessionManager.onCameraStarted(useFrontCamera = false, nowMs = 1_000L)
        MultimodalSessionManager.onFrameUpdated(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01), nowMs = 2_000L)
        assertNotNull(MultimodalSessionManager.getFreshFrameOrNull(nowMs = 3_000L))

        MultimodalSessionManager.onCameraStopped()
        assertNull(MultimodalSessionManager.getFreshFrameOrNull(nowMs = 3_500L))
    }
}
