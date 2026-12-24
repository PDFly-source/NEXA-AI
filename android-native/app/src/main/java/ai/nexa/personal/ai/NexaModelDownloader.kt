package ai.nexa.personal.ai

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/**
 * Resumable, verified model download.
 *
 * Nothing here is silent: the owner taps Install, this writes a partial file next to the final
 * one, resumes from the bytes already on disk, then verifies exact size, GGUF header and SHA-256
 * before the file becomes usable. A corrupt or truncated download is deleted, never activated.
 */
object NexaModelDownloader {
    private const val TAG = "NexaModelDownloader"
    private const val MAX_BYTES = 8L * 1024L * 1024L * 1024L

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    data class Progress(val bytes: Long, val total: Long) {
        val percent: Int get() = if (total <= 0L) 0 else ((bytes * 100) / total).toInt().coerceIn(0, 100)
    }

    /**
     * Downloads [descriptor] into NEXA storage and returns the verified model, or throws with a
     * reason the UI can show. Cancellation leaves the partial file in place so a retry resumes.
     */
    suspend fun download(
        context: Context,
        descriptor: NexaLocalModelDescriptor,
        onProgress: (Progress) -> Unit = {}
    ): NexaLocalModelStore.Model = withContext(Dispatchers.IO) {
        descriptor.validateMetadata()?.let { throw IllegalStateException(it) }
        if (descriptor.expectedSizeBytes > MAX_BYTES) throw IllegalStateException("This model is larger than the 8 GB NEXA limit.")

        val dir = NexaLocalModelStore.directory(context)
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("NEXA could not create model storage.")
        val target = File(dir, descriptor.fileName)
        if (target.exists()) {
            val existing = NexaGgufModelVerifier.verify(target, descriptor)
            if (existing is NexaLocalModelVerification.Valid) {
                return@withContext NexaLocalModelStore.Model(target, existing.sizeBytes, existing.sha256)
            }
            target.delete()
        }

        val partial = File(dir, descriptor.fileName + ".part")
        var have = if (partial.exists()) partial.length() else 0L
        if (have > descriptor.expectedSizeBytes) {
            partial.delete()
            have = 0L
        }
        onProgress(Progress(have, descriptor.expectedSizeBytes))

        if (have < descriptor.expectedSizeBytes) {
            val request = Request.Builder()
                .url(descriptor.sourceUrl)
                .header("Accept", "application/octet-stream")
                .apply { if (have > 0L) header("Range", "bytes=$have-") }
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IllegalStateException("Download failed with HTTP ${response.code}.")
                val body = response.body ?: throw IllegalStateException("Download returned no data.")
                val appending = have > 0L && response.code == 206
                if (!appending) have = 0L
                val out = RandomAccessFile(partial, "rw")
                try {
                    out.seek(have)
                    val sink = body.byteStream()
                    val buffer = ByteArray(256 * 1024)
                    var lastTick = 0L
                    while (true) {
                        ensureActive()
                        val read = sink.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        have += read
                        if (have - lastTick > 512 * 1024) {
                            lastTick = have
                            onProgress(Progress(have, descriptor.expectedSizeBytes))
                        }
                        if (have > MAX_BYTES) throw IllegalStateException("Download exceeded the NEXA size limit.")
                    }
                } finally {
                    out.close()
                }
            }
            onProgress(Progress(have, descriptor.expectedSizeBytes))
        }

        val verification = NexaGgufModelVerifier.verify(partial, descriptor)
        if (verification is NexaLocalModelVerification.Invalid) {
            partial.delete()
            throw IllegalStateException(verification.reason)
        }
        val valid = verification as NexaLocalModelVerification.Valid
        if (!partial.renameTo(target)) {
            Log.w(TAG, "rename failed, falling back to copy")
            partial.copyTo(target, overwrite = true)
            partial.delete()
        }
        NexaLocalModelStore.Model(target, valid.sizeBytes, valid.sha256)
    }

    /** True when a partial download is waiting to be resumed. */
    fun partialFile(context: Context, descriptor: NexaLocalModelDescriptor): File =
        File(NexaLocalModelStore.directory(context), descriptor.fileName + ".part")
}
