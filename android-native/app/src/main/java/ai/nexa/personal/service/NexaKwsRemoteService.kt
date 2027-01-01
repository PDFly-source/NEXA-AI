package ai.nexa.personal.service

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.util.Log
import ai.nexa.personal.audio.NexaSherpaKwsEngine
import java.io.File

/**
 * Dedicated separate-process (:kws) service hosting the native Sherpa-ONNX / ONNX Runtime
 * keyword spotter.
 *
 * Why a separate :kws process instead of android:isolatedProcess="true"?
 * Android isolatedProcess services cannot read Context.filesDir (models/kws-hey-nexa) under
 * SELinux/UID isolation. Hosting native KWS in android:process=":kws" keeps full filesDir access
 * while isolating native SIGABRT/SIGSEGV crashes from the main NEXA app UI and microphone owner.
 */
class NexaKwsRemoteService : Service() {

    private lateinit var workerThread: HandlerThread
    private lateinit var workerHandler: Handler
    private lateinit var messenger: Messenger

    @Volatile private var engine: NexaSherpaKwsEngine? = null
    @Volatile private var activeGeneration: Long = -1L
    @Volatile private var replyTo: Messenger? = null

    override fun onCreate() {
        super.onCreate()
        workerThread = HandlerThread("nexa-kws-remote").apply { start() }
        workerHandler = object : Handler(workerThread.looper) {
            override fun handleMessage(msg: Message) {
                when (msg.what) {
                    MSG_INIT -> handleInit(msg)
                    MSG_PCM -> handlePcm(msg)
                    MSG_STOP -> handleStop(msg.arg1.toLong())
                }
            }
        }
        messenger = Messenger(workerHandler)
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    private fun handleInit(msg: Message) {
        val data = msg.data
        val modelPath = data.getString(KEY_MODEL_DIR).orEmpty()
        val sensitivity = data.getString(KEY_SENSITIVITY, "normal")
        val gen = data.getLong(KEY_GENERATION, 0L)
        replyTo = msg.replyTo

        stopEngineInternal()
        activeGeneration = gen

        try {
            val dir = File(modelPath)
            val traceFile = File(filesDir, "kws_last_trace.txt")
            val candidate = NexaSherpaKwsEngine(
                modelDir = dir,
                sensitivity = sensitivity,
                onTrace = { stage -> runCatching { traceFile.writeText(stage, Charsets.UTF_8) } },
                onStats = { frames, decodes, keyword ->
                    sendReply(
                        MSG_STATS,
                        gen,
                        Bundle().apply {
                            putLong(KEY_FRAMES, frames)
                            putLong(KEY_DECODES, decodes)
                            putString(KEY_KEYWORD, keyword)
                        }
                    )
                }
            )
            candidate.start(
                onWake = {
                    sendReply(MSG_WAKE, gen, null)
                },
                onFailure = { err ->
                    sendReply(
                        MSG_FAILED,
                        gen,
                        Bundle().apply {
                            putString(KEY_STAGE, "Inference")
                            putString(KEY_CATEGORY, "NATIVE_INFERENCE_ERROR")
                            putString(KEY_ERROR, err.message ?: err.javaClass.simpleName)
                        }
                    )
                }
            )
            engine = candidate
            sendReply(MSG_INITIALIZED, gen, null)
        } catch (t: Throwable) {
            Log.e(TAG, "Native KWS init failed in :kws process", t)
            stopEngineInternal()
            sendReply(
                MSG_FAILED,
                gen,
                Bundle().apply {
                    putString(KEY_STAGE, "KeywordSpotter.init")
                    putString(KEY_CATEGORY, "NATIVE_INIT_ERROR")
                    putString(KEY_ERROR, t.message ?: t.javaClass.simpleName)
                }
            )
        }
    }

    private fun handlePcm(msg: Message) {
        runCatching {
            val data = msg.data
            val gen = data.getLong(KEY_GENERATION, -1L)
            if (gen != activeGeneration) return
            val pcm = data.getShortArray(KEY_PCM) ?: return
            val read = data.getInt(KEY_READ, 0)
            if (read > 0) {
                engine?.acceptPcmFrame(pcm, read)
            }
        }
    }

    private fun handleStop(gen: Long) {
        if (gen <= 0L || gen == activeGeneration) {
            stopEngineInternal()
        }
    }

    private fun stopEngineInternal() {
        runCatching { engine?.stop() }
        runCatching { engine?.close() }
        engine = null
    }

    private fun sendReply(what: Int, gen: Long, payload: Bundle?) {
        val target = replyTo ?: return
        val m = Message.obtain(null, what).apply {
            data = (payload ?: Bundle()).apply { putLong(KEY_GENERATION, gen) }
        }
        runCatching { target.send(m) }
    }

    override fun onDestroy() {
        stopEngineInternal()
        runCatching { workerThread.quitSafely() }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "NexaKwsRemoteService"
        const val MSG_INIT = 1
        const val MSG_PCM = 2
        const val MSG_STOP = 3
        const val MSG_INITIALIZED = 10
        const val MSG_WAKE = 11
        const val MSG_FAILED = 12
        const val MSG_STATS = 13

        const val KEY_MODEL_DIR = "model_dir"
        const val KEY_SENSITIVITY = "sensitivity"
        const val KEY_GENERATION = "generation"
        const val KEY_PCM = "pcm"
        const val KEY_READ = "read"
        const val KEY_STAGE = "stage"
        const val KEY_CATEGORY = "category"
        const val KEY_ERROR = "error"
        const val KEY_FRAMES = "frames"
        const val KEY_DECODES = "decodes"
        const val KEY_KEYWORD = "keyword"
    }
}
