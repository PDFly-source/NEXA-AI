package ai.nexa.personal.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.sqrt

/**
 * The 24 kHz output side of the live session.
 *
 * Gemini Live sends raw PCM, not a TTS stream, so it is written straight into a
 * voice-communication AudioTrack. Frames are queued and written on one worker thread, because
 * AudioTrack.write blocks and the socket callbacks arrive on the main thread.
 *
 * flushNow() is the barge-in: the queue is dropped and the track is reset in one call, so NEXA
 * stops mid-sentence instead of draining what it already had.
 */
class NexaPlayback(private val onRms: (Float) -> Unit) {

    private var track: AudioTrack? = null
    private var writer: Thread? = null
    private val queue = ConcurrentLinkedQueue<ByteArray>()

    @Volatile
    private var ready = false

    @Volatile
    private var writing = false

    val isPlaying: Boolean get() = ready

    fun start(): Boolean {
        if (ready) return true
        val min = AudioTrack.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        if (min <= 0) {
            Log.w(TAG, "no usable output buffer")
            return false
        }
        val bufferSize = maxOf(min * 2, SAMPLE_RATE)
        val built = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(ENCODING)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(CHANNEL)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack refused", e)
            return false
        }
        if (built.state != AudioTrack.STATE_INITIALIZED) {
            built.release()
            return false
        }
        track = built
        ready = true
        val started = try {
            built.play()
            true
        } catch (e: Exception) {
            Log.w(TAG, "play failed", e)
            false
        }
        if (!started) {
            stop()
            return false
        }
        writing = true
        writer = Thread({ drain(built) }, "nexa-playback").also { it.start() }
        return true
    }

    private fun drain(out: AudioTrack) {
        while (writing) {
            val frame = queue.poll()
            if (frame == null) {
                try {
                    Thread.sleep(4)
                } catch (_: InterruptedException) {
                }
                continue
            }
            try {
                out.write(frame, 0, frame.size)
            } catch (e: Exception) {
                Log.w(TAG, "write failed", e)
            }
        }
    }

    /** Queues one server frame; never blocks the caller. */
    fun write(pcm: ByteArray) {
        if (!ready || pcm.isEmpty()) return
        queue.add(pcm)
        onRms(levelOf(pcm))
    }

    /** Barge-in: drop everything queued and reset the track immediately. */
    fun flushNow() {
        queue.clear()
        val out = track ?: return
        try {
            out.pause()
            out.flush()
            out.play()
        } catch (e: Exception) {
            Log.w(TAG, "flush failed", e)
        }
        onRms(0f)
    }

    fun stop() {
        writing = false
        ready = false
        queue.clear()
        writer = null
        val out = track ?: return
        track = null
        try {
            out.pause()
            out.flush()
            out.stop()
        } catch (_: Exception) {
        }
        try {
            out.release()
        } catch (_: Exception) {
        }
        onRms(0f)
    }

    private fun levelOf(pcm: ByteArray): Float {
        var sum = 0.0
        var count = 0
        var i = 0
        while (i + 1 < pcm.size) {
            val sample = ((pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)).toShort() / 32768.0
            sum += sample * sample
            count++
            i += 2
        }
        val rms = sqrt(sum / maxOf(1, count)).toFloat()
        return (rms * 4.5f).coerceIn(0f, 1f)
    }

    companion object {
        private const val TAG = "NexaPlayback"
        const val SAMPLE_RATE = 24000
        private const val CHANNEL = AudioFormat.CHANNEL_OUT_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
    }
}
