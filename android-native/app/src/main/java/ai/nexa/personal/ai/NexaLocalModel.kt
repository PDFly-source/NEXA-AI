package ai.nexa.personal.ai

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Metadata shown to the owner before a model is downloaded or activated.
 *
 * The descriptor must come from a trusted, version-controlled catalogue or an owner-supplied
 * manifest. Never accept a model URL, digest, or license copied from untrusted model output.
 */
data class NexaLocalModelDescriptor(
    val id: String,
    val displayName: String,
    val publisher: String,
    val license: String,
    val sourceUrl: String,
    val fileName: String,
    val expectedSizeBytes: Long,
    val sha256: String
) {
    fun validateMetadata(): String? {
        if (id.isBlank() || displayName.isBlank() || publisher.isBlank()) return "Model identity is incomplete."
        if (license.isBlank()) return "A model license is required before installation."
        if (!sourceUrl.startsWith("https://")) return "Model source must use HTTPS."
        if (fileName.isBlank() || fileName.contains("/") || fileName.contains("\\")) return "Model filename is invalid."
        if (expectedSizeBytes <= 0L) return "Expected model size must be positive."
        if (!sha256.matches(Regex("^[a-fA-F0-9]{64}$"))) return "A valid SHA-256 digest is required."
        return null
    }
}

sealed interface NexaLocalModelVerification {
    data class Valid(val sha256: String, val sizeBytes: Long) : NexaLocalModelVerification
    data class Invalid(val reason: String) : NexaLocalModelVerification
}

/**
 * Verifies a completed GGUF file before any native runtime is allowed to load it.
 * This is deliberately only a verifier; it does not pretend that inference is implemented.
 */
object NexaGgufModelVerifier {
    private val ggufMagic = byteArrayOf(0x47, 0x47, 0x55, 0x46)

    fun verify(file: File, descriptor: NexaLocalModelDescriptor): NexaLocalModelVerification {
        descriptor.validateMetadata()?.let { return NexaLocalModelVerification.Invalid(it) }
        if (!file.exists() || !file.isFile) {
            return NexaLocalModelVerification.Invalid("Model file is missing.")
        }
        if (file.length() != descriptor.expectedSizeBytes) {
            return NexaLocalModelVerification.Invalid("Model size does not match the catalogue.")
        }
        if (file.length() < ggufMagic.size) {
            return NexaLocalModelVerification.Invalid("Model file is too small to be GGUF.")
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val header = ByteArray(ggufMagic.size)
        try {
            FileInputStream(file).use { input ->
                var headerRead = 0
                while (headerRead < header.size) {
                    val count = input.read(header, headerRead, header.size - headerRead)
                    if (count < 0) break
                    headerRead += count
                }
                if (!header.contentEquals(ggufMagic)) {
                    return NexaLocalModelVerification.Invalid("File does not have the GGUF magic header.")
                }
                digest.update(header)
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
        } catch (_: Exception) {
            return NexaLocalModelVerification.Invalid("Could not read and verify the model file.")
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (!actual.equals(descriptor.sha256, ignoreCase = true)) {
            return NexaLocalModelVerification.Invalid("Model SHA-256 does not match the catalogue.")
        }
        return NexaLocalModelVerification.Valid(actual, file.length())
    }
}

/**
 * Contract for a future JNI/llama.cpp (or equivalent) runtime. Implementations must be
 * cancellable, stream bounded output, and validate tool proposals before returning them.
 */
interface NexaLocalModelRuntime {
    val isAvailable: Boolean
    suspend fun load(modelFile: File): Boolean
    suspend fun generate(
        prompt: String,
        maxTokens: Int,
        onToken: (String) -> Unit
    ): String
    fun cancel()
    fun unload()
}
