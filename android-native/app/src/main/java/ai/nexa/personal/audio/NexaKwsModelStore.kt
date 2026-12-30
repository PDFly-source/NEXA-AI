package ai.nexa.personal.audio

import android.content.Context
import android.os.StatFs
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.service.NexaWakeService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class NexaKwsManifest(
    val modelId: String = "sherpa-kws-zipformer-gigaspeech-3.3m-mobile",
    val version: String = "2024-01-01",
    val license: String = "Apache-2.0",
    val expectedSizeMb: Float = 3.6f,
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

enum class NexaKwsUiState {
    NOT_DOWNLOADED,
    DOWNLOADING,
    VERIFYING,
    INSTALLING,
    READY,
    ACTIVE,
    PAUSED,
    FAILED,
    RETRY
}

data class NexaKwsDownloadSnapshot(
    val uiState: NexaKwsUiState = NexaKwsUiState.NOT_DOWNLOADED,
    val progress: Int = 0,
    val message: String = "Not downloaded",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L
)

/**
 * Verified offline KWS model store for "Hey NEXA" using Sherpa-ONNX Zipformer KWS (Apache-2.0).
 * Lock-free status() / verifiedModelDir() prevents Main-thread ANR during background downloads.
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

    /** Lock-free check safe to call on Main thread. */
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

    /** Lock-free check safe to call on Main thread. */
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

    fun uninstall() {
        activeDir.deleteRecursively()
        stagingDir.deleteRecursively()
        archivePart.delete()
        NexaPrefs.wakeModelReady = false
    }

    fun downloadAndInstall(
        isPaused: () -> Boolean = { false },
        onStage: (NexaKwsUiState, Int, String) -> Unit = { _, _, _ -> }
    ): Result<File> = runCatching {
        root.mkdirs()
        runCatching {
            val stat = StatFs(root.absolutePath)
            check(stat.availableBytes >= 32L * 1024L * 1024L) {
                "Insufficient storage: at least 32 MB free space required."
            }
        }
        stagingDir.deleteRecursively()
        stagingDir.mkdirs()

        val existingBytes = if (archivePart.isFile) archivePart.length() else 0L
        onStage(NexaKwsUiState.DOWNLOADING, 5, "Connecting to model host…")
        val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.MINUTES)
            .callTimeout(4, TimeUnit.MINUTES)
            .build()
        val reqBuilder = Request.Builder().url(manifest.url).get()
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            val append = resp.code == 206 && existingBytes > 0L
            if (!append && resp.code == 416 && existingBytes > 0L) {
                // Already fully downloaded
            } else {
                check(resp.isSuccessful) { "Wake model download failed: HTTP ${resp.code}" }
                val body = resp.body ?: error("Wake model response was empty")
                val baseOffset = if (append) existingBytes else 0L
                val total = (body.contentLength().coerceAtLeast(1L)) + baseOffset
                var downloaded = baseOffset
                var lastEmitTime = 0L
                var lastEmitPct = -1
                body.byteStream().use { input ->
                    FileOutputStream(archivePart, append).use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (isPaused()) {
                                output.fd.sync()
                                throw CancellationException("Paused by user")
                            }
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            downloaded += n
                            val pct = ((downloaded * 65L) / total).toInt().coerceIn(5, 68)
                            val now = System.currentTimeMillis()
                            if (pct != lastEmitPct && (now - lastEmitTime >= 150L || pct == 68)) {
                                lastEmitTime = now
                                lastEmitPct = pct
                                val dlMb = downloaded / (1024.0 * 1024.0)
                                val totMb = total / (1024.0 * 1024.0)
                                val realPct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                onStage(
                                    NexaKwsUiState.DOWNLOADING,
                                    pct,
                                    String.format(java.util.Locale.US, "Downloading %.2f / %.2f MB (%d%%)…", dlMb, totMb, realPct)
                                )
                            }
                        }
                        output.fd.sync()
                    }
                }
            }
        }

        onStage(NexaKwsUiState.VERIFYING, 72, "Verifying SHA-256 integrity…")
        val actualSha = sha256(archivePart)
        check(actualSha.equals(manifest.archiveSha256, ignoreCase = true)) {
            archivePart.delete()
            "Wake model SHA-256 mismatch (expected ${manifest.archiveSha256.take(12)}, got ${actualSha.take(12)})"
        }

        onStage(NexaKwsUiState.INSTALLING, 84, "Extracting verified wake model…")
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

        onStage(NexaKwsUiState.INSTALLING, 95, "Activating Hey NEXA wake model…")
        activeDir.deleteRecursively()
        check(stagingDir.renameTo(activeDir)) { "Could not atomically install wake model" }
        NexaPrefs.wakeModelReady = true
        onStage(NexaKwsUiState.READY, 100, "Wake model installed (v${manifest.version})")
        activeDir
    }.onFailure { err ->
        stagingDir.deleteRecursively()
        if (err !is CancellationException) {
            // Keep archivePart only on transient network failure? Clean if corrupted, keep if partial
        }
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
                    val outFile = File(destDir, baseName)
                    check(outFile.canonicalPath.startsWith(destDir.canonicalPath)) { "Unsafe archive path" }
                    FileOutputStream(outFile).use { out -> tarIn.copyTo(out) }
                }
            }
        }
    }

    companion object {
        const val KEYWORDS_FILE = "keywords.txt"

        fun buildKeywordsContent(): String = listOf(
            "▁HE Y ▁NE X A @HEY_NEXA",
            "▁HE Y ▁N EX A @HEY_NEXA",
            "▁HEY ▁NE X A @HEY_NEXA"
        ).joinToString("\n") + "\n"

        fun isSafeRelativeName(name: String): Boolean {
            if (name.isBlank() || name.startsWith("/") || name.startsWith("\\")) return false
            val parts = name.replace('\\', '/').split('/')
            return parts.none { it == ".." || it.contains('\u0000') }
        }

        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/**
 * Application-scoped download manager for Hey NEXA wake-word pack.
 * Prevents duplicate downloads, eliminates Main-thread ANRs, supports Pause/Resume/Retry,
 * and survives UI modal dismissal.
 */
object NexaKwsDownloadManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(NexaKwsDownloadSnapshot())
    val state: StateFlow<NexaKwsDownloadSnapshot> = _state.asStateFlow()

    @Volatile
    private var activeJob: Job? = null
    private val pausedFlag = AtomicBoolean(false)

    fun syncStatus(context: Context) {
        if (activeJob?.isActive == true) return
        val store = NexaKwsModelStore(context.applicationContext)
        val installed = store.verifiedModelDir() != null
        val wakeRunning = NexaBus.wakeRunning.value
        val nextUi = when {
            installed && wakeRunning -> NexaKwsUiState.ACTIVE
            installed -> NexaKwsUiState.READY
            _state.value.uiState == NexaKwsUiState.PAUSED -> NexaKwsUiState.PAUSED
            _state.value.uiState == NexaKwsUiState.FAILED || _state.value.uiState == NexaKwsUiState.RETRY -> NexaKwsUiState.RETRY
            else -> NexaKwsUiState.NOT_DOWNLOADED
        }
        _state.value = _state.value.copy(
            uiState = nextUi,
            progress = if (installed) 100 else _state.value.progress,
            message = when (nextUi) {
                NexaKwsUiState.ACTIVE -> "Active: Hey NEXA listening offline"
                NexaKwsUiState.READY -> "Ready & SHA-256 verified"
                NexaKwsUiState.NOT_DOWNLOADED -> "Not downloaded"
                else -> _state.value.message
            }
        )
    }

    fun startOrResume(context: Context) {
        if (activeJob?.isActive == true) return
        val appCtx = context.applicationContext
        pausedFlag.set(false)
        _state.value = NexaKwsDownloadSnapshot(NexaKwsUiState.DOWNLOADING, 5, "Starting wake-word pack download…")
        activeJob = scope.launch {
            val store = NexaKwsModelStore(appCtx)
            val res = store.downloadAndInstall(
                isPaused = { pausedFlag.get() },
                onStage = { st, pct, msg ->
                    _state.value = NexaKwsDownloadSnapshot(st, pct, msg)
                }
            )
            res.fold(
                onSuccess = {
                    val active = NexaBus.wakeRunning.value
                    _state.value = NexaKwsDownloadSnapshot(
                        uiState = if (active) NexaKwsUiState.ACTIVE else NexaKwsUiState.READY,
                        progress = 100,
                        message = "Verified wake model installed (v${store.status().version})."
                    )
                },
                onFailure = { err ->
                    if (pausedFlag.get() || err is CancellationException) {
                        _state.value = _state.value.copy(
                            uiState = NexaKwsUiState.PAUSED,
                            message = "Download paused. Tap Resume to continue."
                        )
                    } else {
                        _state.value = NexaKwsDownloadSnapshot(
                            uiState = NexaKwsUiState.RETRY,
                            progress = 0,
                            message = "Failed: ${err.message ?: "network/checksum error"}. Tap Retry."
                        )
                    }
                }
            )
        }
    }

    fun pause() {
        pausedFlag.set(true)
        activeJob?.cancel()
        _state.value = _state.value.copy(
            uiState = NexaKwsUiState.PAUSED,
            message = "Download paused. Tap Resume to continue."
        )
    }

    fun remove(context: Context) {
        pausedFlag.set(true)
        activeJob?.cancel()
        val appCtx = context.applicationContext
        scope.launch {
            NexaWakeService.stop(appCtx)
            NexaKwsModelStore(appCtx).uninstall()
            _state.value = NexaKwsDownloadSnapshot(NexaKwsUiState.NOT_DOWNLOADED, 0, "Wake model removed.")
        }
    }

    fun activationAllowed(modelReady: Boolean, micGranted: Boolean, notifGranted: Boolean): Boolean =
        modelReady && micGranted && notifGranted
}
