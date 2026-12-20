package ai.nexa.personal.ai

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** App-private GGUF storage. Downloads are owner-triggered and SHA-256 verified. */
class NexaModelStore(context: Context) {
    private val app = context.applicationContext
    private val root = File(app.filesDir, "local-models").apply { mkdirs() }
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    fun installedModels(): List<File> =
        root.listFiles()?.filter { it.isFile && it.extension.equals("gguf", true) }?.sortedBy { it.name }.orEmpty()

    fun modelFile(descriptor: NexaLocalModelDescriptor): File = File(root, descriptor.fileName)

    suspend fun importModel(uri: Uri, fileName: String, expectedSha256: String): File =
        withContext(Dispatchers.IO) {
            require(fileName.endsWith(".gguf", true) && !fileName.contains("/") && !fileName.contains("\\"))
            require(expectedSha256.matches(Regex("^[a-fA-F0-9]{64}$")))
            val target = File(root, fileName)
            val part = File(root, "$fileName.importing")
            try {
                val input = app.contentResolver.openInputStream(uri) ?: error("Cannot open selected model file")
                input.use { source -> FileOutputStream(part).use { sink -> source.copyTo(sink) } }
                verifyGguf(part, expectedSha256)
                if (target.exists() && !target.delete()) error("Cannot replace existing model")
                check(part.renameTo(target)) { "Could not activate imported model" }
                target
            } catch (t: Throwable) {
                part.delete()
                throw t
            }
        }

    suspend fun download(
        descriptor: NexaLocalModelDescriptor,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        descriptor.validateMetadata()?.let { error(it) }
        val target = modelFile(descriptor)
        if (target.exists()) {
            if (NexaGgufModelVerifier.verify(target, descriptor) is NexaLocalModelVerification.Valid) return@withContext target
            target.delete()
        }
        val part = File(root, descriptor.fileName + ".part")
        val offset = if (part.exists()) part.length() else 0L
        require(offset <= descriptor.expectedSizeBytes) { "Partial model exceeds expected size" }
        val request = Request.Builder().url(descriptor.sourceUrl).apply {
            if (offset > 0L) header("Range", "bytes=$offset-")
        }.build()
        client.newCall(request).execute().use { response ->
            if (offset > 0L && response.code != 206) {
                part.delete()
                error("Model host did not support safe resume (HTTP " + response.code + ")")
            }
            if (offset == 0L && !response.isSuccessful) error("Model download failed (HTTP " + response.code + ")")
            val body = response.body ?: error("Model download returned an empty body")
            val remaining = descriptor.expectedSizeBytes - offset
            val responseLength = body.contentLength()
            if (responseLength >= 0L && responseLength != remaining) error("Model response length does not match catalogue")
            body.byteStream().use { input ->
                FileOutputStream(part, offset > 0L).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var total = offset
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= descriptor.expectedSizeBytes) { "Model exceeded expected size" }
                        output.write(buffer, 0, count)
                        onProgress(total, descriptor.expectedSizeBytes)
                    }
                    output.fd.sync()
                }
            }
        }
        require(part.length() == descriptor.expectedSizeBytes) { "Downloaded model size is incomplete" }
        verifyGguf(part, descriptor.sha256)
        if (target.exists()) target.delete()
        check(part.renameTo(target)) { "Could not atomically activate downloaded model" }
        target
    }

    suspend fun delete(file: File) = withContext(Dispatchers.IO) {
        val canonicalRoot = root.canonicalFile
        val canonicalFile = file.canonicalFile
        require(canonicalFile.parentFile == canonicalRoot) { "Refusing to delete outside model storage" }
        if (canonicalFile.exists()) check(canonicalFile.delete()) { "Could not delete model" }
    }

    private fun verifyGguf(file: File, expectedSha256: String) {
        require(file.isFile && file.length() >= 8L) { "Model file is missing or too small" }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val magic = ByteArray(4)
            require(input.read(magic) == 4 && magic.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) { "Selected file is not GGUF" }
            digest.update(magic)
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        require(actual.equals(expectedSha256, true)) { "Model SHA-256 verification failed" }
    }
}
