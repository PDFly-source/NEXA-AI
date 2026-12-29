package ai.nexa.personal.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaV117ArchitectureTest {

    @Test
    fun multimodalSessionManagerEnforcesFreshnessCleanupAndSingleAnnouncement() {
        MultimodalSessionManager.resetForTest()

        // First camera start triggers announcement; repeat start in same session does not.
        assertTrue(MultimodalSessionManager.onCameraStarted(useFrontCamera = false, nowMs = 1_000L))
        assertFalse(MultimodalSessionManager.onCameraStarted(useFrontCamera = false, nowMs = 2_000L))

        val frame = byteArrayOf(1, 2, 3, 4)
        MultimodalSessionManager.onFrameUpdated(frame, nowMs = 10_000L)
        assertNotNull(MultimodalSessionManager.getFreshFrameOrNull(nowMs = 15_000L))
        // Stale frame (> 15s) rejected
        assertNull(MultimodalSessionManager.getFreshFrameOrNull(nowMs = 30_000L))

        // Camera stop wipes frame buffer and resets announcement flag
        MultimodalSessionManager.onCameraStopped()
        assertNull(MultimodalSessionManager.getFreshFrameOrNull(nowMs = 11_000L))
        assertTrue(MultimodalSessionManager.onCameraStarted(useFrontCamera = true, nowMs = 31_000L))
    }

    @Test
    fun multimodalSessionManagerHandlesBargeInCancellation() {
        MultimodalSessionManager.resetForTest()
        assertFalse(MultimodalSessionManager.onUserSpeechStarted())

        MultimodalSessionManager.onSpeakingChanged(true)
        assertTrue(MultimodalSessionManager.onUserSpeechStarted())
        assertFalse(MultimodalSessionManager.state.value.isSpeaking)
        assertEquals(1, MultimodalSessionManager.state.value.bargeInCount)
    }

    @Test
    fun geminiVisionClientRespectsLocalOnlyPolicyAndMissingKey() {
        val blocked = GeminiVisionClient.analyzeFrame(
            jpegBytes = byteArrayOf(1, 2, 3),
            question = "What is this?",
            apiKey = "dummy-not-used",
            localOnlyMode = true
        )
        assertTrue(blocked is GeminiVisionResult.FallbackOffline)

        val unkeyed = GeminiVisionClient.analyzeFrame(
            jpegBytes = byteArrayOf(1, 2, 3),
            question = "What is this?",
            apiKey = "",
            localOnlyMode = false
        )
        assertTrue(unkeyed is GeminiVisionResult.FallbackOffline)

        val emptyFrame = GeminiVisionClient.analyzeFrame(
            jpegBytes = ByteArray(0),
            question = "What is this?",
            apiKey = "dummy",
            localOnlyMode = false
        )
        assertTrue(emptyFrame is GeminiVisionResult.FallbackOffline)
    }

    @Test
    fun toolRegistryContainsAllRequiredToolsAndValidatesArgs() {
        val required = setOf(
            "open_camera", "close_camera", "switch_camera", "check_camera_vision",
            "read_screen_text", "detect_objects", "create_alarm", "cancel_alarm",
            "list_alarms", "create_reminder", "update_reminder", "delete_reminder",
            "list_reminders", "create_timer", "cancel_timer", "open_app",
            "search_memory", "save_memory"
        )
        val registered = NexaToolRegistry.tools.map { it.name }.toSet()
        assertTrue("Missing tools: ${required - registered}", registered.containsAll(required))

        assertNotNull(NexaToolRegistry.validateArgs("unknown_tool", emptyMap()))
        assertNotNull(NexaToolRegistry.validateArgs("create_alarm", emptyMap()))
        assertNull(NexaToolRegistry.validateArgs("create_alarm", mapOf("command" to "alarm set karo 2 min ke bad")))
    }
}
