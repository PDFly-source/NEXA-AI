package ai.nexa.personal.audio

import kotlin.math.sqrt

/**
 * Bounded 16 kHz mono PCM utterance segmenter for the future shared Whisper session.
 * Audio ownership remains with NexaAudio/NexaWakeService; this class only segments copied frames.
 */
class NexaPcmUtteranceBuffer(
    private val sampleRate: Int = SAMPLE_RATE,
    private val preRollMs: Int = 240,
    private val trailingSilenceMs: Int = 480,
    private val minimumSpeechMs: Int = 160,
    private val maximumUtteranceMs: Int = 12_000,
    private val speechRmsThreshold: Float = 0.012f
) {
    private data class Frame(val samples: ShortArray, val voiced: Boolean)

    private val preRoll = ArrayDeque<Frame>()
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
        require(preRollMs >= 0 && preRollMs < maximumUtteranceMs)
        require(trailingSilenceMs > 0 && minimumSpeechMs > 0)
        require(maximumUtteranceMs > minimumSpeechMs)
        require(speechRmsThreshold in 0f..1f)
    }

    /** Returns a complete utterance after trailing silence or the hard duration cap. */
    @Synchronized
    fun accept(frame: ShortArray, read: Int): ShortArray? {
        require(read in 1..frame.size) { "read must describe a non-empty portion of the frame" }
        val copy = frame.copyOfRange(0, read)
        val voiced = rms(copy) >= speechRmsThreshold

        if (!active) {
            if (!voiced) {
                if (preRollLimitSamples > 0) addPreRoll(Frame(copy, voiced = false))
                return null
            }

            active = true
            // Pre-roll contains only frames before speech onset. Preserve the complete
            // onset frame even when a single AudioRecord read is larger than the pre-roll.
            preRoll.forEach { buffered ->
                append(buffered.samples, countSpeech = buffered.voiced)
            }
            preRoll.clear()
            preRollSamples = 0
            append(copy, countSpeech = true)
            silenceSamples = 0
            return if (utteranceSamples >= maximumUtteranceSamples) finishIfValid() else null
        }

        append(copy, countSpeech = voiced)
        if (voiced) silenceSamples = 0 else silenceSamples += read

        if (utteranceSamples >= maximumUtteranceSamples) return finishIfValid()
        if (silenceSamples >= silenceLimitSamples) return finishIfValid()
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

    private fun addPreRoll(frame: Frame) {
        if (preRollLimitSamples == 0) return
        val bounded = if (frame.samples.size > preRollLimitSamples) {
            Frame(frame.samples.copyOfRange(frame.samples.size - preRollLimitSamples, frame.samples.size), frame.voiced)
        } else frame
        preRoll.addLast(bounded)
        preRollSamples += bounded.samples.size
        while (preRoll.isNotEmpty() && preRollSamples > preRollLimitSamples) {
            val excess = preRollSamples - preRollLimitSamples
            val first = preRoll.removeFirst()
            if (first.samples.size > excess) {
                val retained = first.samples.copyOfRange(excess, first.samples.size)
                preRoll.addFirst(Frame(retained, first.voiced))
                preRollSamples -= excess
            } else {
                preRollSamples -= first.samples.size
            }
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

    private fun finishIfValid(): ShortArray? {
        if (speechSamples < minimumSpeechSamples) {
            reset()
            return null
        }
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
