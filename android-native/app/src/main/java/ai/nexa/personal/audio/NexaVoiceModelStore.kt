package ai.nexa.personal.audio

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Properties
import java.net.HttpURLConnection
import java.net.URL
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/**
 * Secure single-artifact store for NEXA ONE's future multilingual Whisper model.
 *
 * Deliberately contains no model URL or checksum: those values must come from a reviewed,
 * pinned release manifest after the exact model and its redistribution terms are approved.
 * Until then, callers cannot construct a valid manifest and no download can be started.
 */
data class NexaVoiceModelManifest(
    val modelId: String,
    val revision: String,
    val sourceUrl: String,
    val license: String,
    val expectedBytes: Long,
    val sha256: String
) {
    init {
        require(modelId == MODEL_ID) { "Only the single NEXA ONE model is supported" }
        require(revision.matches(Regex("[a-fA-F0-9]{40,64}"))) { "Revision must be a pinned 40-64 character commit hash" }
        val parsedUrl = try {
            URI(sourceUrl)
        } catch (_: Exception) {
            throw IllegalArgumentException("Model URL must be a valid HTTPS URI")
        }
        require(
            parsedUrl.scheme.equals("https", ignoreCase = true) &&
                !parsedUrl.host.isNullOrBlank() &&
                parsedUrl.userInfo == null &&
                parsedUrl.fragment == null
        ) { "Model URL must be HTTPS with a host and no embedded credentials or fragment" }
        require(license.matches(Regex("[A-Za-z0-9.+-]{2,64}")) && license != "review-required") { "A concrete license identifier is required" }
        require(expectedBytes in 1..MAX_MODEL_BYTES) { "Invalid model size" }
        require(sha256.matches(Regex("[a-fA-F0-9]{64}"))) { "A pinned SHA-256 is required" }
    }

    companion object {
        const val MODEL_ID = "nexa-one-multilingual"
        const val FILE_NAME = "nexa-one-multilingual.ggml"
        const val MAX_MODEL_BYTES = 2L * 1024L * 1024L * 1024L
    }
}

/**
 * Installs exactly one app-private model. A partial or unverified file is never made active.
 * The store does not silently fall back to Android SpeechRecognizer or a cloud endpoint.
 *
 * The connection factory is injectable for deterministic lifecycle tests. Production callers
 * use the default HTTPS URLConnection implementation.
 */
class NexaVoiceModelStore internal constructor(
    filesDirectory: File,
    private val openConnection: (URL) -> HttpURLConnection = { url ->
        url.openConnection() as? HttpURLConnection ?: error("Unsupported model connection")
    }
) {
    internal constructor(
        context: Context,
        openConnection: (URL) -> HttpURLConnection = { url ->
            url.openConnection() as? HttpURLConnection ?: error("Unsupported model connection")
        }
    ) : this(context.filesDir, openConnection)

    private val filesRoot = filesDirectory.canonicalFile
    private val root = File(filesRoot, "nexa-one").canonicalFile
    private val active = File(root, NexaVoiceModelManifest.FILE_NAME)
    private val staging = File(root, "${NexaVoiceModelManifest.FILE_NAME}.part")
    private val backup = File(root, "${NexaVoiceModelManifest.FILE_NAME}.previous")
    private val manifestFile = File(root, "${NexaVoiceModelManifest.FILE_NAME}.manifest")
    private val manifestStaging = File(root, "${NexaVoiceModelManifest.FILE_NAME}.manifest.part")
    private val manifestBackup = File(root, "${NexaVoiceModelManifest.FILE_NAME}.manifest.previous")

    init {
        // Resolve symlinks before accepting the directory; the model store must remain
        // a direct child of the app-private files directory.
        require(root.parentFile == filesRoot) { "Unsafe model directory" }
    }

    @Synchronized
    fun isReady(manifest: NexaVoiceModelManifest): Boolean {
        if (!active.isFile || active.length() != manifest.expectedBytes ||
            !sha256(active).equals(manifest.sha256, ignoreCase = true)
        ) return false
        val stored = readManifest() ?: return false
        return stored == manifest
    }

    /**
     * Returns the installed model only when its persisted pinned manifest and content hash
     * still match. A loose file copied into filesDir is not considered a verified model.
     */
    @Synchronized
    fun verifiedInstalledModel(): File? {
        val manifest = readManifest() ?: return null
        return active.takeIf { isReady(manifest) }
    }

    private fun readManifest(): NexaVoiceModelManifest? {
        if (!manifestFile.isFile) return null
        return try {
            val values = Properties().apply {
                manifestFile.inputStream().buffered().use { load(it) }
            }
            NexaVoiceModelManifest(
                modelId = values.getProperty("modelId") ?: return null,
                revision = values.getProperty("revision") ?: return null,
                sourceUrl = values.getProperty("sourceUrl") ?: return null,
                license = values.getProperty("license") ?: return null,
                expectedBytes = values.getProperty("expectedBytes")?.toLongOrNull() ?: return null,
                sha256 = values.getProperty("sha256") ?: return null
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun persistManifest(manifest: NexaVoiceModelManifest) {
        val values = Properties().apply {
            setProperty("modelId", manifest.modelId)
            setProperty("revision", manifest.revision)
            setProperty("sourceUrl", manifest.sourceUrl)
            setProperty("license", manifest.license)
            setProperty("expectedBytes", manifest.expectedBytes.toString())
            setProperty("sha256", manifest.sha256.lowercase(Locale.ROOT))
        }
        if (manifestStaging.exists() && !manifestStaging.delete()) {
            error("Cannot clear stale model manifest")
        }
        FileOutputStream(manifestStaging).use { output ->
            values.store(output, "NEXA ONE verified model manifest")
            output.flush()
            output.fd.sync()
        }
        if (manifestBackup.exists() && !manifestBackup.delete()) {
            manifestStaging.delete()
            error("Cannot clear stale model manifest backup")
        }
        val hadManifest = manifestFile.exists()
        if (hadManifest && !manifestFile.renameTo(manifestBackup)) {
            manifestStaging.delete()
            error("Cannot preserve previous verified model manifest")
        }
        if (!manifestStaging.renameTo(manifestFile)) {
            manifestStaging.delete()
            if (hadManifest && !manifestBackup.renameTo(manifestFile)) {
                error("Manifest activation failed and previous manifest restoration also failed")
            }
            error("Cannot activate verified model manifest")
        }
        if (manifestBackup.exists() && !manifestBackup.delete()) {
            // New manifest is active and verified; stale backup cleanup can be retried.
        }
    }

    @Synchronized
    fun install(
        manifest: NexaVoiceModelManifest,
        onProgress: (downloadedBytes: Long, expectedBytes: Long) -> Unit = { _, _ -> }
    ): File {
        if (isReady(manifest)) return active
        root.mkdirs()
        require(root.isDirectory && root.canonicalFile == root && root.parentFile == filesRoot) {
            "Unsafe model directory"
        }

        if (staging.exists() && !staging.delete()) error("Cannot clear stale partial model")

        var connection: HttpURLConnection? = null
        try {
            connection = openVerifiedDownloadConnection(URL(manifest.sourceUrl))
            val contentLength = connection.contentLengthLong
            require(contentLength == manifest.expectedBytes) { "Model size does not match the pinned manifest" }

            var copied = 0L
            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(staging).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        copied += count
                        require(copied <= manifest.expectedBytes) { "Model exceeds expected size" }
                        output.write(buffer, 0, count)
                        onProgress(copied, manifest.expectedBytes)
                    }
                    output.flush()
                    output.fd.sync()
                }
            }
            require(copied == manifest.expectedBytes) { "Model download was truncated" }
            require(sha256(staging).equals(manifest.sha256, ignoreCase = true)) { "Model SHA-256 mismatch" }

            // Preserve the last known-good model if promotion fails. API 24 support
            // requires same-directory rename plus rollback instead of Files.move (API 26+).
            if (backup.exists() && !backup.delete()) error("Cannot clear stale model backup")
            val hadActive = active.exists()
            if (hadActive && !active.renameTo(backup)) error("Cannot preserve previous model")
            if (!staging.renameTo(active)) {
                if (hadActive && !backup.renameTo(active)) {
                    error("Model promotion failed and previous model restoration also failed")
                }
                error("Could not activate verified model")
            }
            try {
                // Publish the manifest only after the exact bytes have passed size and SHA-256.
                persistManifest(manifest)
            } catch (error: Exception) {
                active.delete()
                if (hadActive && !backup.renameTo(active)) {
                    error("Manifest activation failed and previous model restoration also failed")
                }
                throw error
            }
            if (backup.exists() && !backup.delete()) {
                // Keep the verified active model; stale backup cleanup can be retried later.
            }
            return active
        } catch (error: Exception) {
            staging.delete()
            // Propagate the original validation/I/O error without relying on Android Log
            // so the storage lifecycle remains testable in the local JVM environment.
            throw error
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Follow a small, bounded HTTPS redirect chain. Model hosts such as Hugging Face
     * commonly redirect immutable resolve URLs to CDN object storage. Automatic redirects
     * are disabled so a redirect can never silently downgrade to HTTP or loop indefinitely.
     */
    private fun openVerifiedDownloadConnection(initialUrl: URL): HttpURLConnection {
        var current = initialUrl
        for (redirectCount in 0..MAX_REDIRECTS) {
            require(current.protocol.equals("https", ignoreCase = true) && !current.host.isNullOrBlank()) {
                "Model download redirects must remain HTTPS"
            }
            val candidate = openConnection(current)
            candidate.instanceFollowRedirects = false
            candidate.connectTimeout = CONNECT_TIMEOUT_MS
            candidate.readTimeout = READ_TIMEOUT_MS
            candidate.requestMethod = "GET"
            candidate.connect()
            val status = candidate.responseCode
            if (status in 200..299) return candidate
            if (status in 300..399) {
                val location = candidate.getHeaderField("Location")
                candidate.disconnect()
                require(!location.isNullOrBlank()) { "Model download redirect omitted Location" }
                require(redirectCount < MAX_REDIRECTS) { "Too many model download redirects" }
                val redirected = URL(current, location)
                require(
                    redirected.protocol.equals("https", ignoreCase = true) &&
                        !redirected.host.isNullOrBlank() &&
                        redirected.userInfo == null
                ) { "Model download redirects must remain HTTPS without embedded credentials" }
                current = redirected
                continue
            }
            candidate.disconnect()
            throw IllegalArgumentException("Model download failed: HTTP $status")
        }
        error("Too many model download redirects")
    }

    /** Explicit owner-requested removal clears active, partial, and rollback copies. */
    @Synchronized
    fun remove() {
        listOf(active, staging, backup, manifestFile, manifestStaging, manifestBackup).forEach { file ->
            if (file.exists() && !file.delete()) {
                error("Could not remove NEXA ONE model file: ${file.name}")
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 60_000
        private const val MAX_REDIRECTS = 5
    }
}
