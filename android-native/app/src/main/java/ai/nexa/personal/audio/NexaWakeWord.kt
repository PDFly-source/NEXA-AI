package ai.nexa.personal.audio

import android.content.Context
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Offline "Hey NEXA" detection.
 *
 * A small Vosk model runs on 16 kHz PCM with a tight grammar, so the only words that can
 * trigger are the ones that matter and the false-wake rate stays low. The model is downloaded
 * once into the app's files dir; nothing else is fetched at runtime.
 */
object NexaWakeModel {
    private const val TAG = "NexaWakeModel"
    private const val MODEL_NAME = "vosk-model-small-en-us-0.15"
    private const val URL = "https://alphacephei.com/vosk/models/$MODEL_NAME.zip"

    fun root(ctx: Context): File = File(ctx.filesDir, "vosk")
    fun modelDir(ctx: Context): File = File(root(ctx), MODEL_NAME)
    fun ready(ctx: Context): Boolean = File(modelDir(ctx), "am/final.mdl").exists()

    /**
     * Same download as ensure(), but reports 0..100 so the UI can show a real progress bar
     * instead of a spinner that never explains itself.
     */
    fun download(ctx: Context, onProgress: (Int) -> Unit, onDone: (Boolean) -> Unit) {
        Thread {
            try {
                if (ready(ctx)) { onProgress(100); onDone(true); return@Thread }
                val target = File(ctx.cacheDir, "$MODEL_NAME.zip")
                val request = Request.Builder().url(URL).build()
                OkHttpClient().newCall(request).execute().use { response ->
                    if (!response.isSuccessful) { onDone(false); return@Thread }
                    val total = response.body?.contentLength() ?: -1L
                    response.body?.byteStream()?.use { input ->
                        target.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var copied = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                copied += read
                                if (total > 0) onProgress(((copied * 100) / total).toInt().coerceIn(0, 100))
                            }
                        }
                    }
                }
                unzip(target, root(ctx))
                val ok = ready(ctx)
                onProgress(if (ok) 100 else 0)
                onDone(ok)
            } catch (e: Exception) {
                Log.w(TAG, "wake model download failed", e)
                onDone(false)
            }
        }.start()
    }

    fun ensure(ctx: Context, onStatus: (String) -> Unit, onDone: (Boolean) -> Unit) {
        if (ready(ctx)) {
            onStatus("Wake model ready")
            onDone(true)
            return
        }
        Thread({
            try {
                onStatus("Downloading wake model")
                val target = File(ctx.cacheDir, "$MODEL_NAME.zip")
                val client = OkHttpClient()
                client.newCall(Request.Builder().url(URL).build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        onStatus("Wake model download failed")
                        onDone(false)
                        return@Thread
                    }
                    response.body?.byteStream()?.use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                onStatus("Unpacking wake model")
                unzip(target, root(ctx))
                target.delete()
                val ok = ready(ctx)
                onStatus(if (ok) "Wake model ready" else "Wake model incomplete")
                onDone(ok)
            } catch (e: Exception) {
                Log.w(TAG, "model download failed", e)
                onStatus("Wake model download failed")
                onDone(false)
            }
        }, "nexa-model").start()
    }

    private fun unzip(zip: File, into: File) {
        into.mkdirs()
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            var entry = input.nextEntry
            while (entry != null) {
                val name = entry.name
                if (name.contains("..")) {
                    entry = input.nextEntry
                    continue
                }
                val file = File(into, name)
                if (entry.isDirectory) {
                    file.mkdirs()
                } else {
                    file.parentFile?.mkdirs()
                    file.outputStream().use { output -> input.copyTo(output) }
                }
                entry = input.nextEntry
            }
        }
    }
}

/** Grammar-limited recogniser. accept() returns true the moment "nexa" is heard. */
class NexaWakeWord(private val ctx: Context) {
    private var model: Model? = null
    private var recognizer: Recognizer? = null

    fun load(): Boolean {
        if (recognizer != null) return true
        if (!NexaWakeModel.ready(ctx)) return false
        return try {
            val loaded = Model(NexaWakeModel.modelDir(ctx).absolutePath)
            model = loaded
            recognizer = Recognizer(loaded, 16000.0f, GRAMMAR).also { engine ->
                // vosk-android 0.3.75 (NDK r28c) exposes the native endpointer that the old
                // 0.3.47 wrapper did not. Eager mode plus short delays is what makes a wake
                // commit in milliseconds instead of waiting out the default silence window.
                try {
                    engine.setEndpointerMode(ENDPOINTER_MODE_EAGER)
                } catch (e: Throwable) {
                    Log.w(TAG, "endpointer mode not exposed by this library", e)
                }
                try {
                    engine.setEndpointerDelays(ENDPOINT_START_MAX, ENDPOINT_SILENCE, ENDPOINT_MAX)
                } catch (e: Throwable) {
                    Log.w(TAG, "endpointer delays not exposed by this library", e)
                }
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "model load failed", e)
            close()
            false
        }
    }

    fun accept(buffer: ShortArray, read: Int): Boolean {
        val engine = recognizer ?: return false
        return try {
            engine.acceptWaveForm(buffer, read)
            val partial = engine.partialResult
            val text = JSONObject(partial).optString("partial", "").lowercase()
            val finalText = JSONObject(engine.finalResult).optString("text", "").lowercase()
            text.contains("nexa") || finalText.contains("nexa")
        } catch (e: Exception) {
            Log.w(TAG, "accept failed", e)
            false
        }
    }

    fun reset() {
        try {
            recognizer?.reset()
        } catch (_: Exception) {
        }
    }

    fun close() {
        try {
            recognizer?.close()
        } catch (_: Exception) {
        }
        try {
            model?.close()
        } catch (_: Exception) {
        }
        recognizer = null
        model = null
    }

    companion object {
        private const val TAG = "NexaWakeWord"
        private const val GRAMMAR = """["hey nexa", "hey nexa ai", "nexa", "[unk]"]"""
        /** vosk_api.h: 0 = default, 1 = eager (shortest wait for a commit). */
        private const val ENDPOINTER_MODE_EAGER = 1
        /** Max wait for speech to start, silence that ends an utterance, hard cap. Seconds. */
        private const val ENDPOINT_START_MAX = 0.8f
        private const val ENDPOINT_SILENCE = 0.35f
        private const val ENDPOINT_MAX = 8.0f
    }
}
