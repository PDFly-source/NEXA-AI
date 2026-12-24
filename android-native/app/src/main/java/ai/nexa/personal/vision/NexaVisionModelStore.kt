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
    val license: String
)

/**
 * Verified offline-first model store for Apache-2.0 YOLOX-Nano (object detection)
 * and Apache-2.0 PaddleOCRv4 (document & receipt OCR).
 *
 * Note on Ultralytics licensing: official Ultralytics YOLOv8/YOLO11 weights and runtime
 * are AGPL-3.0; NEXA uses Apache-2.0 YOLOX-Nano ONNX on ONNX Runtime to avoid AGPL obligations.
 */
class NexaVisionModelStore(private val root: File) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "models/vision"))

    fun isYoloReady(): Boolean = verifiedFile(YOLOX_NANO) != null

    fun isOcrReady(): Boolean =
        verifiedFile(PPOCR_DET) != null &&
            verifiedFile(PPOCR_REC) != null &&
            verifiedFile(PPOCR_KEYS) != null

    fun verifiedFile(spec: VisionModelSpec): File? {
        val f = File(root, spec.fileName)
        if (!f.isFile || f.length() == 0L) return null
        return if (sha256(f).equals(spec.sha256, ignoreCase = true)) f else null
    }

    @Synchronized
    fun ensureYolo(onProgress: (String) -> Unit = {}): Result<File> =
        ensureSpec(YOLOX_NANO, onProgress)

    @Synchronized
    fun ensureOcr(onProgress: (String) -> Unit = {}): Result<Triple<File, File, File>> = runCatching {
        val det = ensureSpec(PPOCR_DET, onProgress).getOrThrow()
        val rec = ensureSpec(PPOCR_REC, onProgress).getOrThrow()
        val keys = ensureSpec(PPOCR_KEYS, onProgress).getOrThrow()
        Triple(det, rec, keys)
    }

    private fun ensureSpec(spec: VisionModelSpec, onProgress: (String) -> Unit): Result<File> = runCatching {
        root.mkdirs()
        verifiedFile(spec)?.let { return@runCatching it }
        onProgress("Downloading ${spec.id} (${spec.license})…")
        val tmp = File(root, "${spec.fileName}.part")
        tmp.delete()
        val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.MINUTES)
            .callTimeout(4, TimeUnit.MINUTES)
            .build()
        client.newCall(Request.Builder().url(spec.url).get().build()).execute().use { resp ->
            check(resp.isSuccessful) { "Download failed for ${spec.fileName}: HTTP ${resp.code}" }
            val body = resp.body ?: error("Empty response for ${spec.fileName}")
            body.byteStream().use { input ->
                FileOutputStream(tmp).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                    }
                    output.fd.sync()
                }
            }
        }
        onProgress("Verifying SHA-256 for ${spec.fileName}…")
        val actual = sha256(tmp)
        check(actual.equals(spec.sha256, ignoreCase = true)) {
            "SHA-256 mismatch for ${spec.fileName}: expected ${spec.sha256.take(12)}, got ${actual.take(12)}"
        }
        val target = File(root, spec.fileName)
        target.delete()
        check(tmp.renameTo(target)) { "Could not install ${spec.fileName}" }
        target
    }.onFailure {
        File(root, "${spec.fileName}.part").delete()
    }

    companion object {
        val YOLOX_NANO = VisionModelSpec(
            id = "yolox-nano",
            fileName = "yolox_nano.onnx",
            url = "https://github.com/Megvii-BaseDetection/YOLOX/releases/download/0.1.1rc0/yolox_nano.onnx",
            sha256 = "c789161ed43c8269fcd4e67c67eeeb4e80c622da2eb296a20bc6007bd18a0b7d",
            license = "Apache-2.0"
        )
        val PPOCR_DET = VisionModelSpec(
            id = "ch_PP-OCRv4_det",
            fileName = "ch_PP-OCRv4_det.onnx",
            url = "https://huggingface.co/OleehyO/paddleocrv4.onnx/resolve/main/ch_PP-OCRv4_det.onnx",
            sha256 = "c255248806ccdf52d6af1e45e362e6b27dcb770c6e2b92707459ee9a20f54587",
            license = "Apache-2.0"
        )
        val PPOCR_REC = VisionModelSpec(
            id = "ch_PP-OCRv4_rec",
            fileName = "ch_PP-OCRv4_rec.onnx",
            url = "https://huggingface.co/OleehyO/paddleocrv4.onnx/resolve/main/ch_PP-OCRv4_rec.onnx",
            sha256 = "8cd07d8689f3a0ba58741c97eea1bc4964bc60f005ef1802ba54c8cd4abd28c3",
            license = "Apache-2.0"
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
    }
}
