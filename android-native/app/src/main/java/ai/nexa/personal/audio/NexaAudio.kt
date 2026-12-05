package ai.nexa.personal.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import kotlin.math.sqrt

/**
 * The only class that opens the microphone.
 *
 * 16 kHz mono PCM from VOICE_RECOGNITION, with the phone's own echo canceller and noise
 * suppressor attached to the session. RMS is reported per frame so the orb and the bubble
 * bars are driven by real audio, and the same frames feed the wake word engine.
 */
class NexaAudio(
    private val onRms: (Float) -> Unit,
    private val onPcm: ((ShortArray, Int) -> Unit)? = null
) {
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    private var echoCanceller: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    @Volatile private var running = false

    val isRunning: Boolean get() = running

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running) return true
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        if (min <= 0) {
            Log.w(TAG, "no usable input buffer")
            return false
        }
        val bufferSize = maxOf(min * 2, 8192)
        val rec = try {
            @Suppress("DEPRECATION")
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, CHANNEL, ENCODING, bufferSize)
        } catch (e: Exception) {
            Log.w(TAG, "AudioRecord refused", e)
            return false
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return false
        }
        attachEffects(rec.audioSessionId)
        record = rec
        running = true
        try {
            rec.startRecording()
        } catch (e: Exception) {
            Log.w(TAG, "startRecording failed", e)
            stop()
            return false
        }
        thread = Thread({ loop(rec, bufferSize) }, "nexa-audio").also { it.start() }
        return true
    }

    private fun attachEffects(sessionId: Int) {
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceller = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }
        } catch (e: Exception) {
            Log.w(TAG, "AEC unavailable", e)
        }
        try {
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }
        } catch (e: Exception) {
            Log.w(TAG, "NS unavailable", e)
        }
    }

    private fun loop(rec: AudioRecord, bufferSize: Int) {
        val buffer = ShortArray(bufferSize / 2)
        while (running) {
            val read = try {
                rec.read(buffer, 0, buffer.size)
            } catch (e: Exception) {
                Log.w(TAG, "read failed", e)
                -1
            }
            if (read <= 0) continue
            onPcm?.invoke(buffer, read)
            onRms(levelOf(buffer, read))
        }
    }

    private fun levelOf(buffer: ShortArray, read: Int): Float {
        var sum = 0.0
        for (i in 0 until read) {
            val value = buffer[i] / 32768.0
            sum += value * value
        }
        val rms = sqrt(sum / maxOf(1, read)).toFloat()
        // Speech sits around 0.02-0.25 RMS; the visual gain makes that the full bar range.
        return (rms * 4.5f).coerceIn(0f, 1f)
    }

    fun stop() {
        running = false
        try {
            record?.stop()
        } catch (_: Exception) {
        }
        try {
            record?.release()
        } catch (_: Exception) {
        }
        record = null
        try {
            echoCanceller?.release()
        } catch (_: Exception) {
        }
        try {
            noiseSuppressor?.release()
        } catch (_: Exception) {
        }
        echoCanceller = null
        noiseSuppressor = null
        thread = null
    }

    companion object {
        private const val TAG = "NexaAudio"
        const val SAMPLE_RATE = 16000
        private const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
    }
}
