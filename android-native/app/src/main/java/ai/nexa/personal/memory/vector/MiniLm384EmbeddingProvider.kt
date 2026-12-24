package ai.nexa.personal.memory.vector

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.LongBuffer
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

/**
 * Apache-2.0 sentence-transformers/all-MiniLM-L6-v2 INT8 ONNX adapter.
 * Downloads the pinned ARM64 model and WordPiece vocabulary once, verifies SHA-256,
 * then runs fully offline. Model: 384D, max sequence 128, mean-pool + L2 normalize.
 */
class MiniLm384EmbeddingProvider(context: Context) : MemoryEmbeddingProvider {
    override val modelId: String = MODEL_ID
    override val dimensions: Int = MemoryVectorStore.EMBEDDING_DIMENSIONS

    private val app = context.applicationContext
    private val modelFile get() = File(app.filesDir, "nexa-embeddings/$MODEL_FILE")
    private val vocabFile get() = File(app.filesDir, "nexa-embeddings/$VOCAB_FILE")
    @Volatile private var ortSession: OrtSession? = null
    @Volatile private var tokenizer: WordPieceTokenizer? = null

    suspend fun install(): Boolean = withContext(Dispatchers.IO) {
        try {
            val dir = File(app.filesDir, "nexa-embeddings").apply { mkdirs() }
            downloadVerified(MODEL_URL, modelFile, MODEL_SHA256)
            downloadVerified(VOCAB_URL, vocabFile, VOCAB_SHA256)
            tokenizer = WordPieceTokenizer(vocabFile)
            ensureSession()
            dir.isDirectory && modelFile.isFile && vocabFile.isFile
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun embed(text: String): FloatArray = withContext(Dispatchers.IO) {
        require(text.isNotBlank()) { "Cannot embed blank text" }
        val vocab = tokenizer ?: WordPieceTokenizer(vocabFile).also { tokenizer = it }
        val session = ensureSession()
        val ids = vocab.encode(text)
        val mask = LongArray(MAX_TOKENS) { if (it < ids.size && ids[it] != 0L) 1L else 0L }
        val typeIds = LongArray(MAX_TOKENS)
        val env = OrtEnvironment.getEnvironment()
        val tensors = linkedMapOf<String, OnnxTensor>()
        try {
            for (name in session.inputNames) {
                val values = when {
                    name.contains("input_ids") -> ids
                    name.contains("attention_mask") -> mask
                    name.contains("token_type_ids") -> typeIds
                    else -> continue
                }
                tensors[name] = OnnxTensor.createTensor(env, LongBuffer.wrap(values), longArrayOf(1, MAX_TOKENS.toLong()))
            }
            require(tensors.keys.any { it.contains("input_ids") }) { "ONNX model has no input_ids input" }
            require(tensors.keys.any { it.contains("attention_mask") }) { "ONNX model has no attention_mask input" }
            session.run(tensors).use { result ->
                val output = result.get(0).value
                val batch = output as? Array<*> ?: error("Unexpected ONNX output rank")
                val sequence = batch.firstOrNull() as? Array<*> ?: error("Unexpected ONNX sequence output")
                val sum = FloatArray(dimensions)
                var count = 0
                sequence.forEachIndexed { index, row ->
                    if (index < MAX_TOKENS && mask[index] == 1L) {
                        val vector = row as? FloatArray ?: error("Unexpected ONNX embedding row")
                        require(vector.size == dimensions) { "ONNX output dimension mismatch" }
                        for (d in sum.indices) sum[d] += vector[d]
                        count++
                    }
                }
                require(count > 0) { "Tokenizer produced no content tokens" }
                val norm = kotlin.math.sqrt(sum.sumOf { it.toDouble() * it.toDouble() }).toFloat()
                require(norm > 0f && norm.isFinite()) { "Invalid embedding norm" }
                FloatArray(dimensions) { sum[it] / norm / count }
                    .also { vector ->
                        val correctedNorm = kotlin.math.sqrt(vector.sumOf { it.toDouble() * it.toDouble() }).toFloat()
                        if (correctedNorm > 0f) for (i in vector.indices) vector[i] /= correctedNorm
                    }
            }
        } finally {
            tensors.values.forEach { it.close() }
        }
    }

    @Synchronized
    private fun ensureSession(): OrtSession {
        ortSession?.let { return it }
        check(modelFile.isFile && sha256(modelFile) == MODEL_SHA256) { "Verified MiniLM model is not installed" }
        val options = OrtSession.SessionOptions()
        options.setIntraOpNumThreads(2)
        return OrtEnvironment.getEnvironment().createSession(modelFile.absolutePath, options)
            .also { ortSession = it }
    }

    private fun downloadVerified(url: String, target: File, expectedSha: String) {
        if (target.isFile && sha256(target) == expectedSha) return
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, target.name + ".part")
        temp.delete()
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 90_000
            instanceFollowRedirects = true
        }
        try {
            connection.inputStream.use { input ->
                temp.outputStream().buffered().use { output -> input.copyTo(output) }
            }
            check(sha256(temp) == expectedSha) { "Downloaded model asset SHA-256 mismatch" }
            check(temp.renameTo(target)) { "Could not atomically install model asset" }
        } finally {
            connection.disconnect()
            temp.delete()
        }
    }

    private fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    private class WordPieceTokenizer(file: File) {
        private val vocab = file.readLines(Charsets.UTF_8).withIndex().associate { it.value to it.index }
        private val basic = Regex("\\p{L}+|\\p{N}+|[^\\s\\p{L}\\p{N}]")

        fun encode(text: String): LongArray {
            val tokens = mutableListOf<Long>()
            tokens += CLS_ID
            val normalized = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
                .filter { Character.getType(it) != Character.NON_SPACING_MARK }
            for (match in basic.findAll(normalized)) {
                val token = match.value
                val pieces = wordPieces(token)
                pieces.forEach { tokens += (vocab[it] ?: UNK_ID).toLong() }
                if (tokens.size >= MAX_TOKENS - 1) break
            }
            tokens += SEP_ID
            val padded = LongArray(MAX_TOKENS)
            tokens.take(MAX_TOKENS).forEachIndexed { i, id -> padded[i] = id }
            return padded
        }

        private fun wordPieces(token: String): List<String> {
            if (token.length > 100) return listOf("[UNK]")
            val pieces = mutableListOf<String>()
            var start = 0
            while (start < token.length) {
                var end = token.length
                var found: String? = null
                while (start < end) {
                    val raw = token.substring(start, end)
                    val candidate = if (start == 0) raw else "##$raw"
                    if (vocab.containsKey(candidate)) { found = candidate; break }
                    end--
                }
                if (found == null) return listOf("[UNK]")
                pieces += found
                start = end
            }
            return pieces
        }
    }

    companion object {
        const val MODEL_ID = "sentence-transformers/all-MiniLM-L6-v2:int8-arm64:6e61aff"
        private const val MAX_TOKENS = 128
        private const val CLS_ID = 101L
        private const val SEP_ID = 102L
        private const val UNK_ID = 100L
        private const val MODEL_FILE = "model_qint8_arm64.onnx"
        private const val VOCAB_FILE = "vocab.txt"
        private const val MODEL_SHA256 = "4278337fd0ff3c68bfb6291042cad8ab363e1d9fbc43dcb499fe91c871902474"
        private const val VOCAB_SHA256 = "07eced375cec144d27c900241f3e339478dec958f92fddbc551f295c992038a3"
        private const val MODEL_URL = "https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2/resolve/1110a243fdf4706b3f48f1d95db1a4f5529b4d41/onnx/model_qint8_arm64.onnx"
        private const val VOCAB_URL = "https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2/resolve/1110a243fdf4706b3f48f1d95db1a4f5529b4d41/vocab.txt"
    }
}
