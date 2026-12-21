package ai.nexa.personal.service

/**
 * Shared conservative gate for both local TTS and live-session playback.
 * Input is one normalized RMS value per 20 ms frame. Short echoes and early
 * playback transients are rejected; only sustained audio after the grace
 * interval can request interruption.
 */
internal class NexaBargeInGate(
    private val graceMs: Long = 900L,
    private val threshold: Float = 0.65f,
    private val requiredFrames: Int = 12
) {
    private var consecutiveFrames = 0

    init {
        require(graceMs >= 0L)
        require(threshold in 0f..1f)
        require(requiredFrames > 0)
    }

    fun reset() {
        consecutiveFrames = 0
    }

    fun accept(level: Float, elapsedMs: Long): Boolean {
        if (elapsedMs < graceMs || !level.isFinite() || level < threshold) {
            consecutiveFrames = 0
            return false
        }
        consecutiveFrames++
        if (consecutiveFrames < requiredFrames) return false
        consecutiveFrames = 0
        return true
    }
}
