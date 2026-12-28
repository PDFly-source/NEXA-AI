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
    private val onPcm: ((ShortArray, Int) -> Unit)? = null,
    /** VOICE_COMMUNICATION for the live duplex session, VOICE_RECOGNITION for wake. */
    private val source: Int = MediaRecorder.AudioSource.VOICE_RECOGNITION,
    /** 0 keeps the engine's own buffer size; a value streams fixed-size frames. */
    private val frameSamples: Int = 0
) {
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    private var echoCanceller: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    @Volatile private var running = false

    val isRunning: Boolean get() = running

    @SuppressLint("MissingPermission")
    @Synchronized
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
            AudioRecord(source, SAMPLE_RATE, CHANNEL, ENCODING, bufferSize)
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
        val frame = if (frameSamples > 0) minOf(frameSamples, bufferSize / 2) else bufferSize / 2
        val buffer = ShortArray(frame)
        while (running) {
            val read = try {
                rec.read(buffer, 0, buffer.size)
            } catch (e: Exception) {
                Log.w(TAG, "read failed", e)
                -1
            }
            if (read < 0) {
                Log.w(TAG, "AudioRecord stopped delivering frames: $read")
                running = false
                break
            }
            if (read == 0) continue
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

    @Synchronized
    fun stop() {
        // Stop capture first so a blocking AudioRecord.read() can return, then wait for
        // the capture thread to leave its callback before releasing the recorder/effects.
        // Releasing AudioRecord while read() is still active can race a subsequent
        // session's microphone acquisition and violate the single-owner invariant.
        running = false
        val activeRecord = record
        val captureThread = thread
        try {
            activeRecord?.stop()
        } catch (_: Exception) {
        }

        var interrupted = false
        if (captureThread != null && captureThread !== Thread.currentThread()) {
            // AudioRecord.stop() should unblock read(). Wait until the callback/read loop
            // has actually exited; a timed join could release the mic while it is still owned.
            while (captureThread.isAlive) {
                try {
                    captureThread.join()
                } catch (_: InterruptedException) {
                    interrupted = true
                }
            }
        }

        try {
            activeRecord?.release()
        } catch (_: Exception) {
        }
        if (record === activeRecord) record = null
        if (thread === captureThread) thread = null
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
        if (interrupted) Thread.currentThread().interrupt()
    }

    companion object {
        private const val TAG = "NexaAudio"
        const val SAMPLE_RATE = 16000
        private const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
    }
}
