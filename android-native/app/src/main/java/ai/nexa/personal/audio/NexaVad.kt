package ai.nexa.personal.audio

/**
 * Speech activity for the follow-up window.
 *
 * A fixed energy threshold is what kept the session open in a noisy room: a fan or a road sits
 * above it forever, so NEXA never closes. This tracks the room's own noise floor and only calls
 * speech when the level rises clearly above it, with a short hangover so gaps between words do
 * not read as silence.
 */
class NexaVad(
    private val minThreshold: Float = 0.06f,
    private val ratio: Float = 3.0f,
    private val hangoverFrames: Int = 6
) {
    private var floor = 0.02f
    private var speechFrames = 0

    fun reset() {
        speechFrames = 0
    }

    /** Feed one RMS frame; true while it counts as speech (including the hangover). */
    fun speech(level: Float): Boolean {
        val threshold = maxOf(minThreshold, floor * ratio)
        if (level > threshold) {
            speechFrames = hangoverFrames
            return true
        }
        // Only adapt while the room is genuinely quiet, so a voice never becomes the floor.
        floor = (floor * 0.97f) + (level * 0.03f)
        if (floor < 0.004f) floor = 0.004f
        if (speechFrames > 0) {
            speechFrames--
            return true
        }
        return false
    }

    fun noiseFloor(): Float = floor
}
