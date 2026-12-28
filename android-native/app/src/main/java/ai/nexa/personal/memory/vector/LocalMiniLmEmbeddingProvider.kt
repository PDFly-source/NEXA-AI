package ai.nexa.personal.memory.vector

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * Offline-first all-MiniLM-L6-v2 sentence embedding provider.
 *
 * The pinned Apache-2.0 ONNX and tokenizer assets are downloaded once, SHA-256 checked,
 * atomically installed in app-private storage, then used locally by ONNX Runtime.
 */
class LocalMiniLmEmbeddingProvider private constructor(
    private val session: OrtSession,
    private val tokenizer: MiniLmWordPieceTokenizer
) : MemoryEmbeddingProvider {

    override val modelId: String = MODEL_ID
    override val dimensions: Int = MemoryVectorStore.EMBEDDING_DIMENSIONS

    override suspend fun embed(text: String): FloatArray {
        require(text.isNotBlank()) { "Cannot embed blank text" }
        val encoded = tokenizer.encode(text)
        val env = OrtEnvironment.getEnvironment()
        val inputs = LinkedHashMap<String, OnnxTensor>()
        try {
            for (name in session.inputNames) {
                val values = when (name.lowercase()) {
                    "input_ids" -> encoded.inputIds
                    "attention_mask" -> encoded.attentionMask
                    "token_type_ids" -> LongArray(MAX_TOKENS)
                    else -> error("Unsupported MiniLM input tensor: $name")
                }
                val buffer = ByteBuffer.allocateDirect(values.size * Long.SIZE_BYTES)
                    .order(ByteOrder.nativeOrder()).asLongBuffer()
                buffer.put(values)
                buffer.flip()
                inputs[name] = OnnxTensor.createTensor(env, buffer, longArrayOf(1L, MAX_TOKENS.toLong()))
            }
            check(inputs.keys.containsAll(listOf("input_ids", "attention_mask"))) {
                "MiniLM model must expose input_ids and attention_mask"
            }
            session.run(inputs).use { result ->
                val outputName = session.outputNames.firstOrNull()
                    ?: error("MiniLM model has no output tensor")
                val outputValue = result.get(outputName).orElse(null)
                    ?: error("MiniLM output '$outputName' is missing")
                val output = outputValue as? OnnxTensor
                    ?: error("MiniLM output '$outputName' is not a tensor")
                val shape = output.info.shape
                val values = output.floatBuffer
                    ?: error("MiniLM output '$outputName' is not a float-compatible tensor")
                val vector = when {
                    shape.size == 3 && shape[0] == 1L && shape[2] == dimensions.toLong() -> {
                        val sequence = shape[1].toInt()
                        val pooled = FloatArray(dimensions)
                        var active = 0
                        for (token in 0 until sequence) {
                            if (token >= encoded.attentionMask.size || encoded.attentionMask[token] == 0L) continue
                            active++
                            val base = token * dimensions
                            for (column in 0 until dimensions) {
                                pooled[column] += values.get(base + column)
                            }
                        }
                        check(active > 0) { "MiniLM tokenizer returned an empty attention mask" }
                        for (column in pooled.indices) pooled[column] /= active.toFloat()
                        pooled
                    }
                    shape.size == 2 && shape[0] == 1L && shape[1] == dimensions.toLong() -> {
                        FloatArray(dimensions) { values.get(it) }
                    }
                    else -> error("Unexpected MiniLM output shape: ${shape.contentToString()}")
                }
                return normalize(vector)
            }
        } finally {
            inputs.values.forEach { runCatching { it.close() } }
        }
    }

    private fun normalize(vector: FloatArray): FloatArray {
        require(vector.size == dimensions && vector.all { it.isFinite() }) {
            "MiniLM returned an invalid embedding"
        }
        val norm = sqrt(vector.sumOf { it.toDouble() * it.toDouble() }).toFloat()
        require(norm.isFinite() && norm > 1e-12f) { "MiniLM returned a zero-norm embedding" }
        return FloatArray(vector.size) { vector[it] / norm }
    }

    companion object {
        const val MODEL_ID = "sentence-transformers/all-MiniLM-L6-v2@751bff37182d3f1213fa05d7196b954e230abad9:onnx-quantized"
        private const val MAX_TOKENS = 128
        private const val MODEL_SHA256 = "afdb6f1a0e45b715d0bb9b11772f032c399babd23bfc31fed1c170afc848bdb1"
        private const val TOKENIZER_GIT_BLOB_SHA1 = "c17ed520ed8438736732a54957a69306b8822215"
        private const val MODEL_URL = "https://huggingface.co/Xenova/all-MiniLM-L6-v2/resolve/751bff37182d3f1213fa05d7196b954e230abad9/onnx/model_quantized.onnx"
        private const val TOKENIZER_URL = "https://huggingface.co/Xenova/all-MiniLM-L6-v2/resolve/751bff37182d3f1213fa05d7196b954e230abad9/tokenizer.json"

        @Volatile private var instance: LocalMiniLmEmbeddingProvider? = null

        fun getOrLoad(context: Context): LocalMiniLmEmbeddingProvider {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: create(context.applicationContext).also {
                    instance = it
                    MemoryEmbeddingRegistry.install(it)
                }
            }
        }

        private fun create(context: Context): LocalMiniLmEmbeddingProvider {
            val directory = File(context.filesDir, "models/all-minilm-l6-v2").apply { mkdirs() }
            val model = verifiedDownload(
                File(directory, "model_quantized.onnx"),
                MODEL_URL,
                MODEL_SHA256
            )
            val tokenizerFile = verifiedGitBlobDownload(
                File(directory, "tokenizer.json"),
                TOKENIZER_URL,
                TOKENIZER_GIT_BLOB_SHA1
            )
            val tokenizerJson = JSONObject(tokenizerFile.readText(Charsets.UTF_8))
            val vocabJson = tokenizerJson.getJSONObject("model").getJSONObject("vocab")
            val vocab = HashMap<String, Int>(vocabJson.length())
            val keys = vocabJson.keys()
            while (keys.hasNext()) {
                val token = keys.next()
                vocab[token] = vocabJson.getInt(token)
            }
            val tokenizer = MiniLmWordPieceTokenizer(vocab, MAX_TOKENS)
            // Initialize ORT's native runtime before constructing SessionOptions.
            // Android's Java wrapper loads the native library through OrtEnvironment.
            val environment = OrtEnvironment.getEnvironment()
            val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }
            val session = environment.createSession(model.absolutePath, options)
            check(session.inputNames.contains("input_ids") && session.inputNames.contains("attention_mask")) {
                "Pinned MiniLM model inputs do not match the tokenizer adapter"
            }
            check(session.outputNames.isNotEmpty()) { "Pinned MiniLM model has no outputs" }
            return LocalMiniLmEmbeddingProvider(session, tokenizer)
        }

        private fun verifiedDownload(target: File, url: String, expectedSha256: String): File {
            if (target.isFile && sha256(target) == expectedSha256) return target
            target.delete()
            val temporary = File(target.parentFile, target.name + ".download")
            temporary.delete()
            val client = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.MINUTES)
                .callTimeout(6, TimeUnit.MINUTES)
                .build()
            val request = Request.Builder().url(url).get().build()
            client.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "Model asset download failed: HTTP ${response.code}" }
                val body = response.body ?: error("Model asset response was empty")
                body.byteStream().use { input ->
                    FileOutputStream(temporary).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                        output.fd.sync()
                    }
                }
            }
            check(sha256(temporary) == expectedSha256) {
                "Model asset SHA-256 mismatch; refusing to install untrusted model data"
            }
            check(temporary.renameTo(target)) { "Could not atomically install verified model asset" }
            return target
        }

        /** Hugging Face exposes this tokenizer as an immutable Git blob (not LFS). */
        private fun verifiedGitBlobDownload(target: File, url: String, expectedBlobSha1: String): File {
            if (target.isFile && gitBlobSha1(target) == expectedBlobSha1) return target
            target.delete()
            val temporary = File(target.parentFile, target.name + ".download")
            temporary.delete()
            val client = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.MINUTES).callTimeout(3, TimeUnit.MINUTES).build()
            client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                check(response.isSuccessful) { "Tokenizer download failed: HTTP ${response.code}" }
                val body = response.body ?: error("Tokenizer response was empty")
                body.byteStream().use { input -> FileOutputStream(temporary).use { output ->
                    input.copyTo(output)
                    output.fd.sync()
                } }
            }
            check(gitBlobSha1(temporary) == expectedBlobSha1) { "Pinned tokenizer Git blob checksum mismatch" }
            check(temporary.renameTo(target)) { "Could not atomically install verified tokenizer" }
            return target
        }

        private fun gitBlobSha1(file: File): String {
            val digest = MessageDigest.getInstance("SHA-1")
            digest.update(("blob ${file.length()}\u0000").toByteArray(Charsets.US_ASCII))
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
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
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
