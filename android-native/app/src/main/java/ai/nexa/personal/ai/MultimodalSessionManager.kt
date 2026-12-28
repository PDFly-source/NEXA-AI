package ai.nexa.personal.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class MultimodalSessionState(
    val cameraActive: Boolean = false,
    val useFrontCamera: Boolean = false,
    val audioActive: Boolean = false,
    val isSpeaking: Boolean = false,
    val geminiConnected: Boolean = false,
    val offlineFallback: Boolean = true,
    val lastFrameTimestampMs: Long = 0L,
    val announcedForCurrentSession: Boolean = false,
    val bargeInCount: Int = 0
)

/**
 * Shared coordinator synchronizing camera lifecycle, audio lifecycle, frame freshness,
 * one-time camera activation announcements, and barge-in TTS interruption across
 * Voice, Live Vision, and Gemini multimodal flows.
 *
 * PRIVACY & FRESHNESS INVARIANTS:
 * - Never retains JPEG frame bytes after the camera stops.
 * - Rejects stale frames older than [FRAME_FRESHNESS_MS].
 * - Never repeats the automatic activation announcement during the same active session.
 */
object MultimodalSessionManager {
    const val FRAME_FRESHNESS_MS = 15_000L
    const val CAMERA_ANNOUNCEMENT_HI_EN = "Camera khul gaya. Main abhi dekh sakti hoon. Kya dekhna hai?"

    private val _state = MutableStateFlow(MultimodalSessionState())
    val state: StateFlow<MultimodalSessionState> = _state.asStateFlow()

    @Volatile
    private var latestFrameJpeg: ByteArray? = null

    fun onCameraStarted(useFrontCamera: Boolean = false, nowMs: Long = System.currentTimeMillis()): Boolean {
        val current = _state.value
        val shouldAnnounce = !current.announcedForCurrentSession
        _state.value = current.copy(
            cameraActive = true,
            useFrontCamera = useFrontCamera,
            announcedForCurrentSession = true,
            lastFrameTimestampMs = if (current.cameraActive) current.lastFrameTimestampMs else 0L
        )
        return shouldAnnounce
    }

    fun onCameraSwitched(useFrontCamera: Boolean) {
        _state.value = _state.value.copy(useFrontCamera = useFrontCamera)
    }

    fun onFrameUpdated(jpegBytes: ByteArray, nowMs: Long = System.currentTimeMillis()) {
        if (!_state.value.cameraActive || jpegBytes.isEmpty()) return
        latestFrameJpeg = jpegBytes
        _state.value = _state.value.copy(lastFrameTimestampMs = nowMs)
    }

    fun getFreshFrameOrNull(nowMs: Long = System.currentTimeMillis()): ByteArray? {
        val s = _state.value
        if (!s.cameraActive || s.lastFrameTimestampMs <= 0L) return null
        if (nowMs - s.lastFrameTimestampMs > FRAME_FRESHNESS_MS) return null
        return latestFrameJpeg
    }

    fun onCameraStopped() {
        latestFrameJpeg = null
        _state.value = _state.value.copy(
            cameraActive = false,
            lastFrameTimestampMs = 0L,
            announcedForCurrentSession = false
        )
    }

    fun onAudioStateChanged(active: Boolean) {
        _state.value = _state.value.copy(audioActive = active)
    }

    fun onSpeakingChanged(speaking: Boolean) {
        _state.value = _state.value.copy(isSpeaking = speaking)
    }

    /** Returns true if an active TTS utterance should be cancelled immediately. */
    fun onUserSpeechStarted(): Boolean {
        val wasSpeaking = _state.value.isSpeaking
        if (wasSpeaking) {
            _state.value = _state.value.copy(
                isSpeaking = false,
                bargeInCount = _state.value.bargeInCount + 1
            )
        }
        return wasSpeaking
    }

    fun onGeminiStatusChanged(connected: Boolean) {
        _state.value = _state.value.copy(
            geminiConnected = connected,
            offlineFallback = !connected
        )
    }

    fun resetForTest() {
        latestFrameJpeg = null
        _state.value = MultimodalSessionState()
    }
}
