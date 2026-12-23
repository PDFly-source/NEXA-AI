package ai.nexa.personal.audio

import android.content.Context
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.util.concurrent.TimeUnit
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
    private const val MAX_ARCHIVE_BYTES = 256L * 1024L * 1024L
    private const val MAX_EXPANDED_BYTES = 512L * 1024L * 1024L

    fun root(ctx: Context): File = File(ctx.filesDir, "vosk")
    fun modelDir(ctx: Context): File = File(root(ctx), MODEL_NAME)
    fun ready(ctx: Context): Boolean = File(modelDir(ctx), "am/final.mdl").let { it.isFile && it.length() > 0L }

    /**
     * Both UI entry points share one serialized installer. A partial download never replaces
     * an existing model, and no caller can report ready until extraction and model validation
     * have completed successfully.
     */
    fun download(ctx: Context, onProgress: (Int) -> Unit, onDone: (Boolean) -> Unit) {
        Thread({
            val ok = installFromNetwork(ctx, { percent -> onProgress(percent) }, {})
            onDone(ok)
        }, "nexa-vosk-download").start()
    }

    fun ensure(ctx: Context, onStatus: (String) -> Unit, onDone: (Boolean) -> Unit) {
        if (ready(ctx)) {
            onStatus("Wake model ready")
            onDone(true)
            return
        }
        Thread({
            val ok = installFromNetwork(
                ctx,
                { onStatus("Downloading wake model: $it%") },
                { onStatus(it) }
            )
            onDone(ok)
        }, "nexa-vosk-ensure").start()
    }

    private fun installFromNetwork(
        ctx: Context,
        onProgress: (Int) -> Unit,
        onStatus: (String) -> Unit
    ): Boolean = synchronized(downloadLock) {
        if (ready(ctx)) {
            onProgress(100)
            onStatus("Wake model ready")
            return@synchronized true
        }

        val root = root(ctx)
        val partial = File(ctx.cacheDir, "$MODEL_NAME.zip.part")
        val complete = File(ctx.cacheDir, "$MODEL_NAME.zip")
        try {
            onStatus("Downloading wake model")
            partial.delete()
            val request = Request.Builder()
                .url(URL)
                .header("Accept-Encoding", "identity")
                .build()
            OkHttpClient.Builder()
                .callTimeout(8, TimeUnit.MINUTES)
                .build()
                .newCall(request)
                .execute()
                .use { response ->
                    require(response.isSuccessful) { "Vosk model server returned HTTP ${response.code}" }
                    val body = response.body ?: error("Vosk model response was empty")
                    val expected = body.contentLength()
                    require(expected in 1..MAX_ARCHIVE_BYTES) { "Vosk archive has missing or unsafe Content-Length" }
                    var copied = 0L
                    body.byteStream().use { input ->
                        java.io.FileOutputStream(partial).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (count == 0) continue
                                copied += count
                                require(copied <= MAX_ARCHIVE_BYTES && copied <= expected) {
                                    "Vosk archive exceeds declared size"
                                }
                                output.write(buffer, 0, count)
                                onProgress(((copied * 100L) / expected).toInt().coerceIn(0, 100))
                            }
                            output.flush()
                            output.fd.sync()
                        }
                    }
                    require(copied == expected && partial.length() == expected) {
                        "Vosk archive download was incomplete"
                    }
                }

            if (complete.exists()) require(complete.delete()) { "Cannot replace previous Vosk archive" }
            require(partial.renameTo(complete)) { "Cannot finalize Vosk archive download" }
            onStatus("Verifying and unpacking wake model")
            unzip(complete, root)
            require(ready(ctx)) { "Vosk model failed its readiness check" }
            onProgress(100)
            onStatus("Wake model ready")
            true
        } catch (error: Exception) {
            Log.w(TAG, "Vosk model install failed", error)
            onStatus("Wake model download or verification failed")
            false
        } finally {
            partial.delete()
            complete.delete()
        }
    }

    private val downloadLock = Any()

    /**
     * Extract into a private staging directory and promote only after the Vosk model's
     * required acoustic model is present. Reject absolute paths, traversal, drive paths,
     * duplicate entries and oversized expansion before writing outside the staging root.
     */
    private fun unzip(zip: File, into: File) {
        require(zip.isFile && zip.length() in 1..MAX_ARCHIVE_BYTES) { "Invalid Vosk archive size" }
        val root = into.canonicalFile
        require(root == into.absoluteFile.canonicalFile) { "Unsafe Vosk model root" }
        if (!root.exists()) require(root.mkdirs()) { "Cannot create Vosk model root" }

        val staging = File(root, ".\${MODEL_NAME}.staging")
        val active = File(root, MODEL_NAME)
        val backup = File(root, ".\${MODEL_NAME}.previous")
        deleteTree(staging)
        deleteTree(backup)
        require(staging.mkdir()) { "Cannot create Vosk staging directory" }

        var expanded = 0L
        val seen = HashSet<String>()
        try {
            ZipInputStream(zip.inputStream().buffered()).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    val name = entry.name.replace('\\', '/')
                    // ZIP directory entries conventionally end with '/'; trim only that
                    // structural suffix before validating path segments.
                    val normalizedName = name.trimEnd('/')
                    val segments = normalizedName.split('/')
                    require(normalizedName.isNotBlank() && !name.startsWith("/") &&
                        !name.matches(Regex("^[A-Za-z]:.*")) &&
                        segments.none { it.isBlank() || it == "." || it == ".." } &&
                        seen.add(normalizedName)) { "Unsafe or duplicate Vosk ZIP entry" }

                    val target = File(staging, normalizedName).canonicalFile
                    require(target.path.startsWith(staging.canonicalPath + File.separator)) {
                        "Vosk ZIP entry escaped staging"
                    }
                    if (entry.isDirectory) {
                        require(target.isDirectory || target.mkdirs()) { "Cannot create Vosk directory" }
                    } else {
                        target.parentFile?.let { parent ->
                            require(parent.isDirectory || parent.mkdirs()) { "Cannot create Vosk parent directory" }
                        }
                        java.io.FileOutputStream(target).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                if (count == 0) continue
                                expanded += count
                                require(expanded <= MAX_EXPANDED_BYTES) { "Vosk archive expands beyond safety limit" }
                                output.write(buffer, 0, count)
                            }
                            output.flush()
                            output.fd.sync()
                        }
                    }
                    input.closeEntry()
                }
            }

            val extractedModel = File(staging, MODEL_NAME)
            require(File(extractedModel, "am/final.mdl").isFile &&
                File(extractedModel, "am/final.mdl").length() > 0L) { "Vosk archive is missing its acoustic model" }

            if (active.exists()) require(active.renameTo(backup)) { "Cannot preserve previous Vosk model" }
            if (!extractedModel.renameTo(active)) {
                if (backup.exists()) backup.renameTo(active)
                error("Cannot activate downloaded Vosk model")
            }
            deleteTree(backup)
        } catch (error: Throwable) {
            deleteTree(staging)
            if (!active.exists() && backup.exists()) backup.renameTo(active)
            throw error
        } finally {
            deleteTree(staging)
        }
    }

    private fun deleteTree(file: File) {
        if (!file.exists()) return
        if (file.isDirectory) file.listFiles()?.forEach(::deleteTree)
        require(!file.exists() || file.delete()) { "Cannot clean Vosk staging file" }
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
            engine.acceptWaveForm(buffer, read)
            val partial = engine.partialResult
            val text = JSONObject(partial).optString("partial", "").lowercase()
            val finalText = JSONObject(engine.finalResult).optString("text", "").lowercase()
            text.contains("hey nexa") || finalText.contains("hey nexa")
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
