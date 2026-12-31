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

data class NexaKwsFileSpec(
    val fileName: String,
    val expectedBytes: Long,
    val sha256: String
)

data class NexaKwsKeywordValidationResult(
    val valid: Boolean,
    val reason: String = "",
    val invalidTokens: List<String> = emptyList(),
    val keywordCount: Int = 0
)

data class NexaKwsVerificationResult(
    val ok: Boolean,
    val directory: File? = null,
    val errorCategory: String = "",
    val reason: String = "",
    val repairedKeywords: Boolean = false
)

data class NexaKwsManifest(
    val modelId: String = "sherpa-kws-zipformer-gigaspeech-3.3m",
    val version: String = "2024-01-01",
    val license: String = "Apache-2.0",
    val runtimeCompatibility: String = "sherpa-onnx-2.0.4/onnxruntime-1.28.2",
    val expectedSizeMb: Float = 16.8f,
    val url: String = "https://github.com/k2-fsa/sherpa-onnx/releases/download/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2",
    val archiveSha256: String = "f170013b4716e41b62b9bfd809687c207cef798ef9bc6534d524e17af9b6561a",
    val encoderFile: String = "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
    val decoderFile: String = "decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
    val joinerFile: String = "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
    val tokensFile: String = "tokens.txt",
    val requiredFiles: List<NexaKwsFileSpec> = listOf(
        NexaKwsFileSpec(
            fileName = "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
            expectedBytes = 4_807_159L,
            sha256 = "1e721676515bcd42a186979733981213c66c80db680e1cc582dfedf3be76e678"
        ),
        NexaKwsFileSpec(
            fileName = "decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
            expectedBytes = 1_063_189L,
            sha256 = "f61ebd3eed3773a44d088d53dfae92dbb6aec4839f4dcaee2d402414741663a3"
        ),
        NexaKwsFileSpec(
            fileName = "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
            expectedBytes = 163_380L,
            sha256 = "eae9da0c7e1e6c6a3f4cc42d167899c388f6c6701b94cb96320e4f55df79624c"
        ),
        NexaKwsFileSpec(
            fileName = "tokens.txt",
            expectedBytes = 5_006L,
            sha256 = "fd2ded4050a55d2b1578870ba8697d02371980217806b7558bd0a5cc60f3ba53"
        )
    )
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
 * Validates per-file size + SHA-256 + keywords/tokens compatibility before native initialization.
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

    /** Fast check for UI status (checks manifest, exact byte sizes, and keyword tokens). */
    fun verifiedModelDir(): File? {
        val res = verifyPackDetailed(verifyChecksums = false, repairLegacyKeywords = true)
        NexaPrefs.wakeModelReady = res.ok
        return if (res.ok) res.directory else null
    }

    /** Strict activation-time verification: checks every file size, SHA-256, and keyword tokens. */
    fun verifyModelDirStrict(): NexaKwsVerificationResult {
        val res = verifyPackDetailed(verifyChecksums = true, repairLegacyKeywords = true)
        NexaPrefs.wakeModelReady = res.ok
        return res
    }

    fun verifyPackDetailed(
        verifyChecksums: Boolean = true,
        repairLegacyKeywords: Boolean = true
    ): NexaKwsVerificationResult {
        if (!activeDir.isDirectory) {
            return NexaKwsVerificationResult(false, null, "MISSING_PACK", "Hey NEXA model pack is not downloaded.")
        }
        val manifestJson = File(activeDir, "nexa_manifest.json")
        if (!manifestJson.isFile) {
            return NexaKwsVerificationResult(false, null, "MISSING_MANIFEST", "Wake model manifest is missing. Please re-download.")
        }
        val rawManifest = runCatching { manifestJson.readText() }.getOrNull()
            ?: return NexaKwsVerificationResult(false, null, "CORRUPT_MANIFEST", "Wake model manifest is unreadable. Please re-download.")
        val actualArchiveSha = Regex("\"archiveSha256\"\\s*:\\s*\"([^\"]*)\"").find(rawManifest)?.groupValues?.getOrNull(1).orEmpty()
        val actualVersion = Regex("\"version\"\\s*:\\s*\"([^\"]*)\"").find(rawManifest)?.groupValues?.getOrNull(1).orEmpty()
        if (actualArchiveSha != manifest.archiveSha256 ||
            actualVersion != manifest.version
        ) {
            return NexaKwsVerificationResult(false, null, "MANIFEST_MISMATCH", "Wake model version mismatch. Please re-download.")
        }

        for (spec in manifest.requiredFiles) {
            val f = File(activeDir, spec.fileName)
            if (!f.isFile || f.length() <= 0L) {
                return NexaKwsVerificationResult(false, null, "MISSING_FILE", "Missing or empty model file: ${spec.fileName}")
            }
            if (spec.expectedBytes > 0L && f.length() != spec.expectedBytes) {
                return NexaKwsVerificationResult(
                    false, null, "SIZE_MISMATCH",
                    "Corrupted model file ${spec.fileName} (expected ${spec.expectedBytes} bytes, got ${f.length()})."
                )
            }
            if (verifyChecksums && spec.sha256.isNotBlank()) {
                val actual = sha256(f)
                if (!actual.equals(spec.sha256, ignoreCase = true)) {
                    return NexaKwsVerificationResult(
                        false, null, "SHA256_MISMATCH",
                        "SHA-256 mismatch for ${spec.fileName} (expected ${spec.sha256.take(10)}, got ${actual.take(10)})."
                    )
                }
            }
        }

        val tokensFile = File(activeDir, manifest.tokensFile)
        val validTokens = parseTokensFile(tokensFile)
        if (validTokens.isEmpty()) {
            return NexaKwsVerificationResult(false, null, "INVALID_TOKENS", "tokens.txt contains no valid tokens.")
        }

        val keywordsFile = File(activeDir, KEYWORDS_FILE)
        var repaired = false
        if (!keywordsFile.isFile || keywordsFile.length() <= 0L) {
            if (repairLegacyKeywords) {
                keywordsFile.writeText(buildKeywordsContent(), Charsets.UTF_8)
                repaired = true
            } else {
                return NexaKwsVerificationResult(false, null, "MISSING_KEYWORDS", "keywords.txt is missing.")
            }
        }

        var kwText = keywordsFile.readText(Charsets.UTF_8)
        if (repairLegacyKeywords && kwText != buildKeywordsContent()) {
            keywordsFile.writeText(buildKeywordsContent(), Charsets.UTF_8)
            kwText = keywordsFile.readText(Charsets.UTF_8)
            repaired = true
        }
        var kwCheck = validateKeywordsContent(kwText, validTokens)
        if (!kwCheck.valid && repairLegacyKeywords) {
            keywordsFile.writeText(buildKeywordsContent(), Charsets.UTF_8)
            repaired = true
            kwCheck = validateKeywordsContent(keywordsFile.readText(Charsets.UTF_8), validTokens)
        }
        if (!kwCheck.valid) {
            return NexaKwsVerificationResult(
                false, null, "INVALID_KEYWORDS",
                "Invalid keywords.txt: ${kwCheck.reason}"
            )
        }
        return NexaKwsVerificationResult(true, activeDir, repairedKeywords = repaired)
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

        manifest.requiredFiles.forEach { spec ->
            val f = File(stagingDir, spec.fileName)
            check(f.isFile && f.length() > 0L) { "Missing extracted wake model file: ${spec.fileName}" }
            if (spec.expectedBytes > 0L) {
                check(f.length() == spec.expectedBytes) {
                    "Extracted file ${spec.fileName} size mismatch (expected ${spec.expectedBytes}, got ${f.length()})"
                }
            }
            if (spec.sha256.isNotBlank()) {
                val fileSha = sha256(f)
                check(fileSha.equals(spec.sha256, ignoreCase = true)) {
                    "Extracted file ${spec.fileName} SHA-256 mismatch"
                }
            }
        }

        val validTokens = parseTokensFile(File(stagingDir, manifest.tokensFile))
        check(validTokens.isNotEmpty()) { "Extracted tokens.txt is empty or invalid" }
        val keywordsContent = buildKeywordsContent()
        val kwCheck = validateKeywordsContent(keywordsContent, validTokens)
        check(kwCheck.valid) { "Keyword configuration invalid: ${kwCheck.reason}" }

        File(stagingDir, KEYWORDS_FILE).writeText(keywordsContent, Charsets.UTF_8)
        File(stagingDir, "nexa_manifest.json").writeText(
            JSONObject().apply {
                put("modelId", manifest.modelId)
                put("version", manifest.version)
                put("license", manifest.license)
                put("runtimeCompatibility", manifest.runtimeCompatibility)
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
            // Keep archivePart only on transient network failure; corrupted archive was already deleted above.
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

        /**
         * Every token here is verified against sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01/tokens.txt:
         * ▁HE (49), Y (17), ▁NE (304), X (193), A (25), CK (122), K (54), S (3), ▁NA (268), ▁HI (397).
         * Legacy tokens ▁N, EX, and ▁HEY do NOT exist in tokens.txt and caused Sherpa C++ abort() (SIGABRT).
         */
        fun buildKeywordsContent(): String = listOf(
            "▁HE Y ▁NE X A @HEY_NEXA",
            "▁HE Y ▁NE CK S A @HEY_NEXA",
            "▁HE Y ▁NE K S A @HEY_NEXA",
            "▁HE Y ▁NE S A @HEY_NEXA",
            "▁HE Y ▁NA X A @HEY_NEXA",
            "▁HE Y ▁NA K S A @HEY_NEXA",
            "▁HI ▁NE X A @HEY_NEXA",
            "▁HI ▁NE CK S A @HEY_NEXA"
        ).joinToString("\n") + "\n"

        fun parseTokensFile(tokensFile: File): Set<String> {
            if (!tokensFile.isFile || tokensFile.length() <= 0L) return emptySet()
            return runCatching {
                tokensFile.readLines(Charsets.UTF_8)
                    .mapNotNull { line ->
                        val trimmed = line.trim()
                        if (trimmed.isEmpty()) null else trimmed.split(Regex("\\s+")).firstOrNull()
                    }
                    .filter { it.isNotEmpty() }
                    .toSet()
            }.getOrDefault(emptySet())
        }

        fun validateKeywordsContent(content: String, validTokens: Set<String>): NexaKwsKeywordValidationResult {
            if (validTokens.isEmpty()) {
                return NexaKwsKeywordValidationResult(false, "Token vocabulary is empty")
            }
            val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) {
                return NexaKwsKeywordValidationResult(false, "keywords.txt has no keyword entries")
            }
            val invalid = mutableListOf<String>()
            for (line in lines) {
                val parts = line.split(Regex("\\s+")).filter { it.isNotEmpty() }
                val tokenParts = parts.filter { token ->
                    !token.startsWith("@") && !token.startsWith(":") && !token.startsWith("#")
                }
                if (tokenParts.isEmpty()) {
                    return NexaKwsKeywordValidationResult(false, "Keyword line '$line' has no BPE tokens")
                }
                for (tok in tokenParts) {
                    if (tok !in validTokens) {
                        invalid += tok
                    }
                }
            }
            if (invalid.isNotEmpty()) {
                return NexaKwsKeywordValidationResult(
                    valid = false,
                    reason = "Unknown token(s) not in tokens.txt: ${invalid.distinct().joinToString(", ")}",
                    invalidTokens = invalid.distinct()
                )
            }
            return NexaKwsKeywordValidationResult(valid = true, keywordCount = lines.size)
        }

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
