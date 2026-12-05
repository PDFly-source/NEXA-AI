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
            recognizer = Recognizer(loaded, 16000.0f, GRAMMAR)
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
    }
}
