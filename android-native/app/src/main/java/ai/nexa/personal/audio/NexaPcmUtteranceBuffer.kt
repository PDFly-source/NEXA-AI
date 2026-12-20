package ai.nexa.personal.audio

import kotlin.math.sqrt

/**
 * Bounded 16 kHz mono PCM utterance segmenter for the future shared Whisper session.
 *
 * Audio ownership stays in NexaAudio/NexaWakeService. This class only copies incoming frames,
 * retains a short pre-roll, and emits complete utterances after trailing silence. It does not
 * open a microphone, load a model, or perform recognition.
 */
class NexaPcmUtteranceBuffer(
    private val sampleRate: Int = SAMPLE_RATE,
    private val preRollMs: Int = 240,
    private val trailingSilenceMs: Int = 480,
    private val minimumSpeechMs: Int = 160,
    private val maximumUtteranceMs: Int = 12_000,
    private val speechRmsThreshold: Float = 0.012f
) {
    private val preRoll = ArrayDeque<ShortArray>()
    private val utterance = ArrayList<ShortArray>()
    private val preRollLimitSamples = sampleRate * preRollMs / 1000
    private val silenceLimitSamples = sampleRate * trailingSilenceMs / 1000
    private val minimumSpeechSamples = sampleRate * minimumSpeechMs / 1000
    private val maximumUtteranceSamples = sampleRate * maximumUtteranceMs / 1000
    private var preRollSamples = 0
    private var utteranceSamples = 0
    private var speechSamples = 0
    private var silenceSamples = 0
    private var active = false

    init {
        require(sampleRate == SAMPLE_RATE) { "NEXA ONE currently requires 16 kHz PCM" }
        require(preRollMs >= 0 && trailingSilenceMs > 0 && minimumSpeechMs > 0)
        require(maximumUtteranceMs > minimumSpeechMs)
        require(speechRmsThreshold in 0f..1f)
    }

    /** Returns a complete utterance when trailing silence or the hard duration cap is reached. */
    @Synchronized
    fun accept(frame: ShortArray, read: Int): ShortArray? {
        require(read in 1..frame.size) { "read must describe a non-empty portion of the frame" }
        val copy = frame.copyOfRange(0, read)
        val voiced = rms(copy) >= speechRmsThreshold

        if (!active) {
            addPreRoll(copy)
            if (!voiced) return null
            active = true
            preRoll.forEach { append(it, countSpeech = false) }
            preRoll.clear()
            preRollSamples = 0
            // The current voiced frame is already included in the pre-roll snapshot.
            return null
        }

        append(copy, countSpeech = voiced)
        if (voiced) {
            silenceSamples = 0
        } else {
            silenceSamples += read
        }

        if (utteranceSamples >= maximumUtteranceSamples) return finish()
        if (silenceSamples >= silenceLimitSamples) {
            return if (speechSamples >= minimumSpeechSamples) finish() else {
                reset()
                null
            }
        }
        return null
    }

    @Synchronized
    fun reset() {
        preRoll.clear()
        utterance.clear()
        preRollSamples = 0
        utteranceSamples = 0
        speechSamples = 0
        silenceSamples = 0
        active = false
    }

    private fun addPreRoll(frame: ShortArray) {
        if (preRollLimitSamples == 0) return
        preRoll.addLast(frame)
        preRollSamples += frame.size
        while (preRoll.isNotEmpty() && preRollSamples > preRollLimitSamples) {
            preRollSamples -= preRoll.removeFirst().size
        }
    }

    private fun append(frame: ShortArray, countSpeech: Boolean) {
        val remaining = maximumUtteranceSamples - utteranceSamples
        if (remaining <= 0) return
        val accepted = if (frame.size <= remaining) frame else frame.copyOfRange(0, remaining)
        utterance.add(accepted)
        utteranceSamples += accepted.size
        if (countSpeech) speechSamples += accepted.size
    }

    private fun finish(): ShortArray {
        val result = ShortArray(utteranceSamples)
        var offset = 0
        utterance.forEach { part ->
            part.copyInto(result, destinationOffset = offset)
            offset += part.size
        }
        reset()
        return result
    }

    private fun rms(frame: ShortArray): Float {
        var energy = 0.0
        frame.forEach { sample ->
            val normalized = sample / 32768.0
            energy += normalized * normalized
        }
        return sqrt(energy / frame.size).toFloat()
    }

    companion object {
        const val SAMPLE_RATE = 16_000
    }
}
