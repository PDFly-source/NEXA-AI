package ai.nexa.personal.audio

import android.content.Context
import ai.nexa.personal.core.NexaPrefs
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class NexaKwsManifest(
    val modelId: String = "sherpa-kws-zipformer-gigaspeech-3.3m-mobile",
    val version: String = "2024-01-01",
    val license: String = "Apache-2.0",
    val url: String = "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01-mobile.tar.bz2",
    val archiveSha256: String = "2e6ac2577310bfa2f4b6b5fab0478b868c9d0b2cb2c51b3e13b50581b588864d",
    val encoderFile: String = "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
    val decoderFile: String = "decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
    val joinerFile: String = "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
    val tokensFile: String = "tokens.txt"
)

data class NexaKwsInstallStatus(
    val installed: Boolean,
    val modelId: String,
    val version: String,
    val license: String,
    val sha256Prefix: String,
    val directory: File?
)

/**
 * Verified offline KWS model store for "Hey NEXA" using Sherpa-ONNX Zipformer KWS (Apache-2.0).
 * Downloads the pinned tar.bz2 archive, checks SHA-256, extracts safely, writes BPE keywords,
 * and atomically promotes to active/. Never reports installed unless all files pass verification.
 */
class NexaKwsModelStore(
    private val root: File,
    private val manifest: NexaKwsManifest = NexaKwsManifest()
) {
    constructor(context: Context, manifest: NexaKwsManifest = NexaKwsManifest()) : this(
        File(context.applicationContext.filesDir, "models/kws-hey-nexa"),
        manifest
    )

    private val activeDir = File(root, "active")
    private val stagingDir = File(root, "staging")
    private val archivePart = File(root, "kws.tar.bz2.part")

    fun status(): NexaKwsInstallStatus {
        val dir = verifiedModelDir()
        return NexaKwsInstallStatus(
            installed = dir != null,
            modelId = manifest.modelId,
            version = manifest.version,
            license = manifest.license,
            sha256Prefix = manifest.archiveSha256.take(12),
            directory = dir
        )
    }

    @Synchronized
    fun verifiedModelDir(): File? {
        if (!activeDir.isDirectory) {
            NexaPrefs.wakeModelReady = false
            return null
        }
        val manifestJson = File(activeDir, "nexa_manifest.json")
        if (!manifestJson.isFile) {
            NexaPrefs.wakeModelReady = false
            return null
        }
        val parsed = runCatching { JSONObject(manifestJson.readText()) }.getOrNull() ?: return null
        if (parsed.optString("archiveSha256") != manifest.archiveSha256 ||
            parsed.optString("version") != manifest.version
        ) {
            NexaPrefs.wakeModelReady = false
            return null
        }
        val required = listOf(
            manifest.encoderFile,
            manifest.decoderFile,
            manifest.joinerFile,
            manifest.tokensFile,
            KEYWORDS_FILE
        )
        val ok = required.all { name ->
            val f = File(activeDir, name)
            f.isFile && f.length() > 0L
        }
        NexaPrefs.wakeModelReady = ok
        return if (ok) activeDir else null
    }

    @Synchronized
    fun uninstall() {
        activeDir.deleteRecursively()
        stagingDir.deleteRecursively()
        archivePart.delete()
        NexaPrefs.wakeModelReady = false
    }

    @Synchronized
    fun downloadAndInstall(onProgress: (percent: Int, message: String) -> Unit = { _, _ -> }): Result<File> =
        runCatching {
            root.mkdirs()
            stagingDir.deleteRecursively()
            stagingDir.mkdirs()
            archivePart.delete()

            onProgress(5, "Connecting to model host…")
            val client = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(3, TimeUnit.MINUTES)
                .callTimeout(4, TimeUnit.MINUTES)
                .build()
            val req = Request.Builder().url(manifest.url).get().build()
            client.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "Wake model download failed: HTTP ${resp.code}" }
                val body = resp.body ?: error("Wake model response was empty")
                val total = body.contentLength().coerceAtLeast(1L)
                var downloaded = 0L
                body.byteStream().use { input ->
                    FileOutputStream(archivePart).use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            downloaded += n
                            val pct = ((downloaded * 60L) / total).toInt().coerceIn(5, 65)
                            onProgress(pct, "Downloading wake model (${downloaded / 1024} KB)…")
                        }
                        output.fd.sync()
                    }
                }
            }

            onProgress(70, "Verifying SHA-256 integrity…")
            val actualSha = sha256(archivePart)
            check(actualSha.equals(manifest.archiveSha256, ignoreCase = true)) {
                "Wake model SHA-256 mismatch (expected ${manifest.archiveSha256.take(12)}, got ${actualSha.take(12)})"
            }

            onProgress(80, "Extracting verified wake model…")
            extractTarBz2(archivePart, stagingDir)
            archivePart.delete()

            val needed = listOf(
                manifest.encoderFile,
                manifest.decoderFile,
                manifest.joinerFile,
                manifest.tokensFile
            )
            needed.forEach { fileName ->
                val f = File(stagingDir, fileName)
                check(f.isFile && f.length() > 0L) { "Missing extracted wake model file: $fileName" }
            }

            File(stagingDir, KEYWORDS_FILE).writeText(buildKeywordsContent(), Charsets.UTF_8)
            File(stagingDir, "nexa_manifest.json").writeText(
                JSONObject().apply {
                    put("modelId", manifest.modelId)
                    put("version", manifest.version)
                    put("license", manifest.license)
                    put("archiveSha256", manifest.archiveSha256)
                    put("installedAt", System.currentTimeMillis())
                }.toString(),
                Charsets.UTF_8
            )

            onProgress(95, "Activating Hey NEXA wake model…")
            activeDir.deleteRecursively()
            check(stagingDir.renameTo(activeDir)) { "Could not atomically install wake model" }
            NexaPrefs.wakeModelReady = true
            onProgress(100, "Wake model installed (${manifest.version})")
            activeDir
        }.onFailure {
            stagingDir.deleteRecursively()
            archivePart.delete()
        }

    internal fun extractTarBz2(archive: File, destDir: File) {
        val wanted = setOf(
            manifest.encoderFile,
            manifest.decoderFile,
            manifest.joinerFile,
            manifest.tokensFile
        )
        BZip2CompressorInputStream(archive.inputStream().buffered()).use { bzIn ->
            TarArchiveInputStream(bzIn).use { tarIn ->
                while (true) {
                    val entry = tarIn.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val baseName = File(entry.name).name
                    if (baseName !in wanted) continue
                    require(isSafeRelativeName(entry.name)) { "Unsafe archive path: ${entry.name}" }
                    val out = File(destDir, baseName)
                    require(out.canonicalPath.startsWith(destDir.canonicalPath + File.separator)) {
                        "Archive entry escaped target directory"
                    }
                    FileOutputStream(out).use { output ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = tarIn.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                        }
                        output.fd.sync()
                    }
                }
            }
        }
    }

    companion object {
        const val KEYWORDS_FILE = "nexa_keywords.txt"

        /**
         * BPE-tokenized wake phrases verified against Gigaspeech tokens.txt:
         * ▁HE (49), Y (17), ▁NE (304), X (193), A (25).
         */
        fun buildKeywordsContent(): String =
            "▁HE Y ▁NE X A @HEY_NEXA\n" +
                "▁HE Y ▁N E X A @HEY_NEXA\n"

        internal fun isSafeRelativeName(name: String): Boolean =
            name.isNotBlank() && !name.startsWith("/") && !name.startsWith("\\") &&
                !name.split('/', '\\').any { it == ".." }

        internal fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
