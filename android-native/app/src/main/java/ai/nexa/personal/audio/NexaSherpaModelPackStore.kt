package ai.nexa.personal.audio

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Transactional installer for the five-file Assamese/Hindi/English Sherpa ONNX pack.
 *
 * This is intentionally separate from NexaVoiceModelStore: ONNX files must never be
 * installed as a Whisper GGML model. No production URL or digest is bundled here.
 */
data class NexaSherpaPackFile(
    val path: String,
    val expectedBytes: Long,
    val sha256: String,
    val license: String
) {
    init {
        require(path in REQUIRED_PATHS) { "Unexpected Sherpa pack path: $path" }
        require(expectedBytes in 1..MAX_FILE_BYTES) { "Invalid size for $path" }
        require(sha256.matches(Regex("[a-fA-F0-9]{64}"))) { "Missing SHA-256 for $path" }
        require(license.matches(Regex("[A-Za-z0-9.+-]{2,64}")) && license != "review-required") {
            "A concrete license identifier is required for $path"
        }
    }

    companion object {
        const val MAX_FILE_BYTES = 512L * 1024L * 1024L
        val REQUIRED_PATHS = setOf(
            "as/model.int8.onnx",
            "hi/model.int8.onnx",
            "tokens.txt",
            "en/model.int8.onnx",
            "en/tokens.txt"
        )
    }
}

data class NexaSherpaPackManifest(
    val revision: String,
    val sourceUrl: String,
    val archiveBytes: Long,
    val archiveSha256: String,
    val files: List<NexaSherpaPackFile>
) {
    init {
        require(revision.matches(Regex("[a-fA-F0-9]{40,64}"))) { "Revision must be an immutable commit hash" }
        val uri = try { URI(sourceUrl) } catch (_: Exception) {
            throw IllegalArgumentException("Pack URL must be HTTPS")
        }
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
            uri.userInfo == null && uri.fragment == null) { "Pack URL must be HTTPS without credentials or fragment" }
        require(archiveBytes in 1..MAX_ARCHIVE_BYTES) { "Invalid archive size" }
        require(archiveSha256.matches(Regex("[a-fA-F0-9]{64}"))) { "Missing archive SHA-256" }
        require(files.map { it.path }.toSet().size == files.size) { "Duplicate manifest path" }
        require(files.map { it.path }.toSet() == NexaSherpaPackFile.REQUIRED_PATHS) {
            "Manifest must contain exactly the five required language/token files"
        }
        require(files.sumOf { it.expectedBytes } <= MAX_EXPANDED_BYTES) { "Expanded pack exceeds size limit" }
    }

    companion object {
        const val MAX_ARCHIVE_BYTES = 1024L * 1024L * 1024L
        const val MAX_EXPANDED_BYTES = 1536L * 1024L * 1024L
    }
}

/**
 * Downloads, verifies, extracts, and atomically promotes a complete pack in app-private storage.
 * ZIP entry names are treated as an allowlist, never as filesystem paths supplied by the archive.
 */
class NexaSherpaModelPackStore internal constructor(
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
    private val root = File(filesRoot, "nexa-sherpa-pack").canonicalFile
    // Keep child paths lexical. Canonicalizing these here would resolve a malicious
    // staging/archive symlink before deleteTree() can unlink the link itself.
    private val active = File(root, "active")
    private val staging = File(root, "staging")
    private val backup = File(root, "previous")
    private val archive = File(root, "pack.zip.part")

    init {
        require(root.parentFile == filesRoot) { "Unsafe model-pack directory" }
        recoverInterruptedPromotion()
    }

    /**
     * A process can die between active -> previous and staging -> active.
     * Restore the last known pack before any later install can clean temporary paths.
     */
    private fun recoverInterruptedPromotion() {
        if (!active.exists() && backup.isDirectory) {
            require(backup.renameTo(active)) { "Cannot restore previous verified model pack" }
        } else if (active.exists() && backup.exists()) {
            deleteTree(backup)
        }
        // Staging and partial archive are never authoritative. Remove them on every
        // startup after resolving active/previous so interrupted downloads cannot linger.
        deleteTree(staging)
        deleteTree(archive)
    }

    @Synchronized
    fun isReady(manifest: NexaSherpaPackManifest): Boolean {
        if (!active.isDirectory || active.canonicalFile != active) return false
        return manifest.files.all { entry ->
            val file = safeChild(active, entry.path)
            file.isFile && file.length() == entry.expectedBytes &&
                sha256(file).equals(entry.sha256, ignoreCase = true)
        }
    }

    @Synchronized
    fun install(
        manifest: NexaSherpaPackManifest,
        onProgress: (downloadedBytes: Long, expectedBytes: Long) -> Unit = { _, _ -> }
    ): File {
        if (isReady(manifest)) return active
        recoverInterruptedPromotion()
        root.mkdirs()
        require(root.isDirectory && root.canonicalFile == root && root.parentFile == filesRoot) {
            "Unsafe model-pack directory"
        }
        deleteTree(staging)
        if (archive.exists() && !archive.delete()) error("Cannot clear partial pack archive")

        var connection: HttpURLConnection? = null
        try {
            connection = openVerifiedDownloadConnection(URL(manifest.sourceUrl))
            require(connection.contentLengthLong == manifest.archiveBytes) { "Pack archive size differs from manifest" }

            var downloaded = 0L
            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(archive).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        downloaded += count
                        require(downloaded <= manifest.archiveBytes) { "Pack archive exceeds expected size" }
                        output.write(buffer, 0, count)
                        onProgress(downloaded, manifest.archiveBytes)
                    }
                    output.flush()
                    output.fd.sync()
                }
            }
            require(downloaded == manifest.archiveBytes) { "Pack archive was truncated" }
            require(sha256(archive).equals(manifest.archiveSha256, true)) { "Pack archive SHA-256 mismatch" }

            require(staging.mkdir()) { "Cannot create pack staging directory" }
            val expected = manifest.files.associateBy { it.path }
            val extracted = HashSet<String>()
            var expanded = 0L
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    if (entry.isDirectory) {
                        val directory = name.removeSuffix("/")
                        require(isSafeArchiveName(directory) &&
                            expected.keys.any { it.startsWith("$directory/") }) {
                            "Unexpected or unsafe ZIP directory: $name"
                        }
                        zip.closeEntry()
                        continue
                    }
                    require(isSafeArchiveName(name) && name in expected) { "Unexpected or unsafe ZIP entry: $name" }
                    require(extracted.add(name)) { "Duplicate ZIP entry: $name" }
                    val spec = expected.getValue(name)
                    val target = safeChild(staging, name)
                    target.parentFile?.let { parent ->
                        if (!parent.exists()) require(parent.mkdirs()) { "Cannot create model directory" }
                        require(
                            parent.canonicalPath == staging.canonicalPath ||
                                parent.canonicalPath.startsWith(staging.canonicalPath + File.separator)
                        ) { "ZIP path escaped staging" }
                    }
                    var written = 0L
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            written += count
                            expanded += count
                            require(written <= spec.expectedBytes) { "Model file exceeds expected size: $name" }
                            require(expanded <= NexaSherpaPackManifest.MAX_EXPANDED_BYTES) { "Expanded pack exceeds size limit" }
                            output.write(buffer, 0, count)
                        }
                        output.flush()
                        output.fd.sync()
                    }
                    require(written == spec.expectedBytes) { "Model file size mismatch: $name" }
                    require(sha256(target).equals(spec.sha256, true)) { "Model file SHA-256 mismatch: $name" }
                    zip.closeEntry()
                }
            }
            require(extracted == expected.keys) { "Pack is incomplete; required model/token files are missing" }

            if (backup.exists()) deleteTree(backup)
            val hadActive = active.exists()
            if (hadActive && !active.renameTo(backup)) error("Cannot preserve previous model pack")
            if (!staging.renameTo(active)) {
                if (hadActive && !backup.renameTo(active)) {
                    error("Pack activation failed and previous pack restoration failed")
                }
                error("Could not activate verified model pack")
            }
            if (backup.exists()) deleteTree(backup)
            return active
        } catch (error: Exception) {
            deleteTree(staging)
            if (archive.exists()) archive.delete()
            throw error
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Follow only a bounded HTTPS redirect chain. Immutable model hosts may redirect to
     * CDN object storage; automatic redirects are disabled to prevent HTTP downgrade.
     */
    private fun openVerifiedDownloadConnection(initialUrl: URL): HttpURLConnection {
        var current = initialUrl
        for (redirectCount in 0..MAX_REDIRECTS) {
            require(current.protocol.equals("https", ignoreCase = true) && !current.host.isNullOrBlank()) {
                "Pack download redirects must remain HTTPS"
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
                require(!location.isNullOrBlank()) { "Pack download redirect omitted Location" }
                require(redirectCount < MAX_REDIRECTS) { "Too many pack download redirects" }
                val redirected = URL(current, location)
                require(
                    redirected.protocol.equals("https", ignoreCase = true) &&
                        !redirected.host.isNullOrBlank() &&
                        redirected.userInfo == null
                ) { "Pack download redirects must remain HTTPS without embedded credentials" }
                current = redirected
                continue
            }
            candidate.disconnect()
            throw IllegalArgumentException("Pack download failed: HTTP $status")
        }
        error("Too many pack download redirects")
    }

    /** Return the active directory only after rechecking every pinned file size and digest. */
    @Synchronized
    fun verifiedPackDirectory(manifest: NexaSherpaPackManifest): File? =
        if (isReady(manifest)) active else null

    @Synchronized
    fun remove() {
        listOf(active, staging, backup, archive).forEach(::deleteTree)
    }

    private fun safeChild(base: File, relative: String): File {
        require(isSafeArchiveName(relative)) { "Unsafe model path" }
        val child = File(base, relative).canonicalFile
        require(child.canonicalPath.startsWith(base.canonicalPath + File.separator)) { "Model path escaped root" }
        return child
    }

    private fun isSafeArchiveName(name: String): Boolean =
        name.isNotBlank() && !name.startsWith("/") && !name.startsWith("\\") &&
            !name.contains('\\') && name.split('/').none { it.isBlank() || it == "." || it == ".." } &&
            !Regex("^[A-Za-z]:").containsMatchIn(name)

    private fun deleteTree(file: File) {
        // Never follow a symlink while cleaning app-private staging paths. A replaced
        // staging/archive directory must not let recovery recursively delete outside files.
        val absolute = file.absoluteFile
        val canonical = file.canonicalFile
        if (canonical != absolute) {
            if (!file.delete()) error("Could not remove model-pack link: ${file.name}")
            return
        }
        if (!file.exists()) return
        if (file.isDirectory) file.listFiles()?.forEach(::deleteTree)
        if (file.exists() && !file.delete()) error("Could not remove model-pack path: ${file.name}")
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
        private const val READ_TIMEOUT_MS = 120_000
        private const val MAX_REDIRECTS = 5
    }
}
