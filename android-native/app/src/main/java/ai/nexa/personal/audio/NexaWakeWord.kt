package ai.nexa.personal.audio

import android.content.Context
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import ai.nexa.personal.core.NexaPrefs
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
    fun ready(ctx: Context): Boolean {
        val model = modelDir(ctx)
        return File(model, "am/final.mdl").isFile &&
            File(model, "conf/model.conf").isFile &&
            File(model, "graph/Gr.fst").isFile
    }

    /**
     * Same download as ensure(), but reports 0..100 so the UI can show a real progress bar
     * instead of a spinner that never explains itself.
     */
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private fun onMain(block: () -> Unit) = mainHandler.post(block)

    /**
     * One shared installer for the UI download and service ensure paths. It streams to a
     * temporary archive, caps both compressed and expanded sizes, extracts into staging,
     * validates required Vosk assets, then atomically activates the model directory.
     */
    fun download(ctx: Context, onProgress: (Int) -> Unit, onDone: (Boolean) -> Unit) {
        Thread({
            val ok = installModel(ctx) { value -> onMain { onProgress(value) } }
            onMain { onDone(ok) }
        }, "nexa-wake-model-download").start()
    }

    fun ensure(ctx: Context, onStatus: (String) -> Unit, onDone: (Boolean) -> Unit) {
        if (ready(ctx)) {
            onMain { onStatus("Wake model ready"); onDone(true) }
            return
        }
        Thread({
            onMain { onStatus("Downloading offline wake model") }
            val ok = installModel(ctx) { value ->
                if (value >= 95) onMain { onStatus("Verifying offline wake model") }
            }
            onMain {
                onStatus(if (ok) "Wake model ready" else "Wake model download or verification failed")
                onDone(ok)
            }
        }, "nexa-wake-model-install").start()
    }

    @Synchronized
    private fun installModel(ctx: Context, onProgress: (Int) -> Unit): Boolean {
        if (ready(ctx)) {
            onProgress(100)
            return true
        }
        val modelRoot = root(ctx)
        if (!modelRoot.exists() && !modelRoot.mkdirs()) {
            Log.w(TAG, "could not create model directory")
            return false
        }
        val archivePart = File(ctx.cacheDir, "$MODEL_NAME.zip.part")
        val archive = File(ctx.cacheDir, "$MODEL_NAME.zip")
        val staging = File(modelRoot, "$MODEL_NAME.installing")
        val backup = File(modelRoot, "$MODEL_NAME.previous")
        try {
            archivePart.delete()
            archive.delete()
            staging.deleteRecursively()
            // Recover a valid previous install left behind by a process death. Never erase
            // the only backup until the active model directory has passed validation.
            if (backup.exists()) {
                if (!ready(ctx)) {
                    modelDir(ctx).deleteRecursively()
                    if (!backup.renameTo(modelDir(ctx))) {
                        throw IllegalStateException("Could not recover previous wake model")
                    }
                } else {
                    backup.deleteRecursively()
                }
            }
            val request = Request.Builder().url(URL).header("Accept", "application/zip").build()
            OkHttpClient.Builder()
                .connectTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
                .callTimeout(5, java.util.concurrent.TimeUnit.MINUTES)
                .build()
                .newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("Model download HTTP ${response.code}")
                    val body = response.body ?: throw IllegalStateException("Empty model download")
                    val total = body.contentLength()
                    val maxArchive = 120L * 1024L * 1024L
                    if (total > maxArchive) throw IllegalStateException("Model archive exceeds size limit")
                    var copied = 0L
                    body.byteStream().use { input ->
                        archivePart.outputStream().buffered().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                copied += count
                                if (copied > maxArchive) throw IllegalStateException("Model archive exceeds size limit")
                                output.write(buffer, 0, count)
                                if (total > 0) onProgress(((copied * 90L) / total).toInt().coerceIn(0, 90))
                            }
                        }
                    }
                    if (copied == 0L || (total > 0 && copied != total)) {
                        throw IllegalStateException("Incomplete model archive")
                    }
                }
            if (!archivePart.renameTo(archive)) throw IllegalStateException("Could not finalize model archive")
            staging.mkdirs()
            unzip(archive, staging)
            val stagedModel = File(staging, MODEL_NAME)
            if (!File(stagedModel, "am/final.mdl").isFile ||
                !File(stagedModel, "conf/model.conf").isFile ||
                !File(stagedModel, "graph/Gr.fst").isFile) {
                throw IllegalStateException("Downloaded wake model is incomplete")
            }
            val destination = modelDir(ctx)
            if (destination.exists() && !destination.renameTo(backup)) {
                throw IllegalStateException("Could not preserve previous wake model")
            }
            if (!stagedModel.renameTo(destination)) {
                if (backup.exists()) backup.renameTo(destination)
                throw IllegalStateException("Could not activate wake model")
            }
            if (!ready(ctx)) {
                destination.deleteRecursively()
                if (backup.exists()) backup.renameTo(destination)
                throw IllegalStateException("Activated wake model failed validation")
            }
            backup.deleteRecursively()
            onProgress(100)
            return true
        } catch (e: Exception) {
            Log.w(TAG, "wake model install failed", e)
            return false
        } finally {
            archivePart.delete()
            archive.delete()
            staging.deleteRecursively()
            if (backup.exists() && !modelDir(ctx).exists()) {
                if (!backup.renameTo(modelDir(ctx))) {
                    Log.e(TAG, "Previous wake model remains in recovery directory: ${backup.absolutePath}")
                }
            }
            // Keep a backup if restore failed or the replacement is not valid.
            if (backup.exists() && ready(ctx)) backup.deleteRecursively()
        }
    }

    private fun unzip(zip: File, into: File) {
        into.mkdirs()
        val root = into.canonicalFile
        var expandedBytes = 0L
        var entries = 0
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                entries++
                if (entries > 20_000) throw IllegalStateException("Too many model archive entries")
                val name = entry.name.replace('\\', '/')
                if (name.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(name) ||
                    name.split('/').any { it == ".." } || name.contains(':') ||
                    name.any { it.code < 0x20 }) {
                    throw IllegalStateException("Unsafe model archive path")
                }
                val file = File(root, name).canonicalFile
                if (file.path != root.path && !file.path.startsWith(root.path + File.separator)) {
                    throw IllegalStateException("Model archive path escaped destination")
                }
                if (entry.isDirectory) {
                    file.mkdirs()
                } else {
                    file.parentFile?.mkdirs()
                    file.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            expandedBytes += count
                            if (expandedBytes > 220L * 1024L * 1024L) {
                                throw IllegalStateException("Expanded model exceeds safety limit")
                            }
                            output.write(buffer, 0, count)
                        }
                    }
                }
                input.closeEntry()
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
        val matched = try {
            // Vosk's finalResult getter consumes/resets the completed utterance. Only read
            // it when acceptWaveForm reports an endpoint; otherwise keep reading partialResult.
            val utteranceComplete = engine.acceptWaveForm(buffer, read)
            if (utteranceComplete) {
                val finalText = JSONObject(engine.finalResult).optString("text", "").lowercase()
                NexaWakeMatchPolicy.matches("", finalText, NexaPrefs.wakeSensitivity)
            } else {
                val partialText = JSONObject(engine.partialResult).optString("partial", "").lowercase()
                NexaWakeMatchPolicy.matches(partialText, "", NexaPrefs.wakeSensitivity)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "accept failed", t)
            false
        }
        if (!matched) return false
        return allowDetection()
    }

    /**
     * Rox-style trigger guard: more than MAX_DETECTIONS in a minute means the room is echoing
     * NEXA back into its own microphone (speaker bleed, TV, another assistant), so the trigger
     * goes quiet for COOLDOWN_MS instead of opening session after session.
     */
    private fun allowDetection(): Boolean {
        val now = System.currentTimeMillis()
        if (now < mutedUntil) {
            Log.i(TAG, "wake trigger suppressed until $mutedUntil")
            return false
        }
        detections.addLast(now)
        while (detections.isNotEmpty() && now - detections.first() > WINDOW_MS) detections.removeFirst()
        if (detections.size > MAX_DETECTIONS) {
            mutedUntil = now + COOLDOWN_MS
            detections.clear()
            Log.w(TAG, "too many wake detections, muting the trigger for ${COOLDOWN_MS / 1000}s")
            return false
        }
        return true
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

    private val detections = java.util.ArrayDeque<Long>()
    @Volatile
    private var mutedUntil = 0L

    companion object {
        private const val WINDOW_MS = 60_000L
        private const val MAX_DETECTIONS = 5
        private const val COOLDOWN_MS = 60_000L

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
