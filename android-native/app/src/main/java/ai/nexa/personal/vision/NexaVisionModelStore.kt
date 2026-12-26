package ai.nexa.personal.vision

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class VisionModelSpec(
    val id: String,
    val fileName: String,
    val url: String,
    val sha256: String,
    val license: String,
    val expectedBytes: Long = 0L
)

/**
 * Verified offline-first model store for Google MediaPipe EfficientDet-Lite0 INT8 (.tflite)
 * and Apache-2.0 PaddleOCRv4 (document & receipt OCR).
 *
 * Supports HTTP Range resume, progress reporting, SHA-256 verification, and local caching.
 *
 * Licensing:
 * - Google MediaPipe EfficientDet-Lite0 INT8 (.tflite) is Apache-2.0 (COCO annotations CC BY 4.0).
 * - MediaPipe Tasks Vision runtime and PaddleOCRv4 are Apache-2.0.
 */
class NexaVisionModelStore(private val root: File) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "models/vision"))

    private val cancelRequested = java.util.concurrent.atomic.AtomicBoolean(false)
    private val pauseRequested = java.util.concurrent.atomic.AtomicBoolean(false)

    fun cancelDownload() {
        cancelRequested.set(true)
    }

    fun pauseDownload() {
        pauseRequested.set(true)
    }

    fun isObjectDetectorReady(): Boolean = verifiedFile(EFFICIENTDET_LITE0_INT8) != null

    fun isOcrReady(): Boolean =
        verifiedFile(PPOCR_DET) != null &&
            verifiedFile(PPOCR_REC) != null &&
            verifiedFile(PPOCR_KEYS) != null

    /**
     * Assamese OCR requires a dedicated Assamese/Bengali-script model (e.g. `assamese_rec.onnx` +
     * `assamese_keys.txt` with Unicode range U+0980..U+09FF including ৰ and ৱ).
     * Never mislabel Latin or Chinese PP-OCRv4 output as Assamese OCR.
     */
    fun isAssameseOcrReady(): Boolean {
        val model = File(root, "assamese_rec.onnx")
        val keys = File(root, "assamese_keys.txt")
        if (!model.isFile || model.length() == 0L || !keys.isFile || keys.length() == 0L) return false
        return runCatching { hasAssameseUnicodeSupport(keys.readText(Charsets.UTF_8)) }.getOrDefault(false)
    }

    fun verifiedFile(spec: VisionModelSpec): File? {
        val f = File(root, spec.fileName)
        if (!f.isFile || f.length() == 0L) return null
        return if (sha256(f).equals(spec.sha256, ignoreCase = true)) f else null
    }

    @Synchronized
    fun ensureObjectDetector(onProgress: (percent: Int, message: String) -> Unit = { _, _ -> }): Result<File> =
        ensureSpec(EFFICIENTDET_LITE0_INT8, onProgress)

    @Synchronized
    fun ensureOcr(onProgress: (percent: Int, message: String) -> Unit = { _, _ -> }): Result<Triple<File, File, File>> = runCatching {
        val det = ensureSpec(PPOCR_DET, onProgress).getOrThrow()
        val rec = ensureSpec(PPOCR_REC, onProgress).getOrThrow()
        val keys = ensureSpec(PPOCR_KEYS, onProgress).getOrThrow()
        Triple(det, rec, keys)
    }

    private fun ensureSpec(spec: VisionModelSpec, onProgress: (Int, String) -> Unit): Result<File> = runCatching {
        cancelRequested.set(false)
        pauseRequested.set(false)
        root.mkdirs()
        verifiedFile(spec)?.let {
            onProgress(100, "${spec.id} verified in local cache")
            return@runCatching it
        }
        val tmp = File(root, "${spec.fileName}.part")
        val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.MINUTES)
            .callTimeout(5, TimeUnit.MINUTES)
            .build()

        var lastError: Throwable? = null
        var completed = false
        for (attempt in 1..3) {
            if (cancelRequested.get()) {
                tmp.delete()
                error("Download cancelled for ${spec.fileName}")
            }
            if (pauseRequested.get()) {
                error("Download paused for ${spec.fileName}")
            }
            val existingBytes = if (tmp.isFile) tmp.length() else 0L
            onProgress(5, "Downloading ${spec.id} (${spec.license}, attempt $attempt/3)…")
            val reqBuilder = Request.Builder().url(spec.url).get()
            if (existingBytes > 0L) {
                reqBuilder.addHeader("Range", "bytes=$existingBytes-")
            }
            val attemptRes = runCatching {
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    val isResume = resp.code == 206 && existingBytes > 0L
                    if (resp.code == 416 && existingBytes > 0L) {
                        // Partial file already complete or stale; verify below
                    } else {
                        check(resp.isSuccessful) { "Download failed for ${spec.fileName}: HTTP ${resp.code}" }
                        val body = resp.body ?: error("Empty response for ${spec.fileName}")
                        val contentLen = body.contentLength()
                        val totalBytes = when {
                            isResume && contentLen > 0L -> existingBytes + contentLen
                            contentLen > 0L -> contentLen
                            spec.expectedBytes > 0L -> spec.expectedBytes
                            else -> 1L
                        }
                        var downloaded = if (isResume) existingBytes else 0L
                        body.byteStream().use { input ->
                            FileOutputStream(tmp, isResume).use { output ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    if (cancelRequested.get()) {
                                        error("Download cancelled for ${spec.fileName}")
                                    }
                                    if (pauseRequested.get()) {
                                        output.flush()
                                        output.fd.sync()
                                        error("Download paused for ${spec.fileName}")
                                    }
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    output.write(buf, 0, n)
                                    downloaded += n
                                    val pct = ((downloaded * 90L) / totalBytes).toInt().coerceIn(5, 92)
                                    onProgress(pct, "Downloading ${spec.id}: ${downloaded / 1024} KB…")
                                }
                                output.fd.sync()
                            }
                        }
                    }
                }
            }
            if (attemptRes.isSuccess) {
                completed = true
                break
            }
            lastError = attemptRes.exceptionOrNull()
            if (cancelRequested.get()) {
                tmp.delete()
                throw lastError ?: IllegalStateException("Download cancelled")
            }
            if (pauseRequested.get()) {
                throw lastError ?: IllegalStateException("Download paused")
            }
            if (attempt < 3) Thread.sleep(600L * attempt)
        }
        if (!completed) throw (lastError ?: IllegalStateException("Download failed for ${spec.fileName}"))

        onProgress(95, "Verifying SHA-256 for ${spec.fileName}…")
        val actual = sha256(tmp)
        if (!actual.equals(spec.sha256, ignoreCase = true)) {
            tmp.delete()
            error("SHA-256 mismatch for ${spec.fileName}: expected ${spec.sha256.take(12)}, got ${actual.take(12)}")
        }
        val target = File(root, spec.fileName)
        target.delete()
        check(tmp.renameTo(target)) { "Could not install ${spec.fileName}" }
        onProgress(100, "${spec.id} verified and cached offline")
        target
    }

    companion object {
        val EFFICIENTDET_LITE0_INT8 = VisionModelSpec(
            id = "efficientdet-lite0-int8",
            fileName = "efficientdet_lite0.tflite",
            url = "https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/int8/1/efficientdet_lite0.tflite",
            sha256 = "0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb",
            license = "Apache-2.0",
            expectedBytes = 4_602_795L
        )
        val PPOCR_DET = VisionModelSpec(
            id = "ch_PP-OCRv4_det",
            fileName = "ch_PP-OCRv4_det.onnx",
            url = "https://huggingface.co/OleehyO/paddleocrv4.onnx/resolve/main/ch_PP-OCRv4_det.onnx",
            sha256 = "c255248806ccdf52d6af1e45e362e6b27dcb770c6e2b92707459ee9a20f54587",
            license = "Apache-2.0",
            expectedBytes = 4_744_262L
        )
        val PPOCR_REC = VisionModelSpec(
            id = "ch_PP-OCRv4_rec",
            fileName = "ch_PP-OCRv4_rec.onnx",
            url = "https://huggingface.co/OleehyO/paddleocrv4.onnx/resolve/main/ch_PP-OCRv4_rec.onnx",
            sha256 = "8cd07d8689f3a0ba58741c97eea1bc4964bc60f005ef1802ba54c8cd4abd28c3",
            license = "Apache-2.0",
            expectedBytes = 10_825_534L
        )
        val PPOCR_KEYS = VisionModelSpec(
            id = "ppocr_keys_v1",
            fileName = "ppocr_keys_v1.txt",
            url = "https://raw.githubusercontent.com/PaddlePaddle/PaddleOCR/main/ppocr/utils/ppocr_keys_v1.txt",
            sha256 = "a1c84d9bdb9ab29043c58896224d32941783eb821629618416dcb08f12886492",
            license = "Apache-2.0"
        )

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

        internal fun hasAssameseUnicodeSupport(text: String): Boolean {
            if (text.isBlank()) return false
            val hasRo = text.contains('\u09F0') // Assamese ৰ
            val hasWa = text.contains('\u09F1') // Assamese ৱ
            val hasCoreRange = text.any { it in '\u0985'..'\u09B9' }
            return hasRo && hasWa && hasCoreRange
        }
    }
}
