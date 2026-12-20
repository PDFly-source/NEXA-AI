package ai.nexa.personal.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NexaVoiceModelManifestTest {
    private fun manifest(
        modelId: String = NexaVoiceModelManifest.MODEL_ID,
        revision: String = "0123456789abcdef0123456789abcdef01234567",
        sourceUrl: String = "https://models.example.invalid/nexa-one.ggml",
        license: String = "MIT",
        expectedBytes: Long = 1024L,
        sha256: String = "a".repeat(64)
    ) = NexaVoiceModelManifest(modelId, revision, sourceUrl, license, expectedBytes, sha256)

    @Test
    fun acceptsOnlyCanonicalSinglePackIdentity() {
        assertEquals("nexa-one-multilingual", manifest().modelId)
        assertEquals("nexa-one-multilingual.ggml", NexaVoiceModelManifest.FILE_NAME)
    }

    @Test
    fun rejectsLanguageSpecificOrUnexpectedModelIds() {
        assertThrows(IllegalArgumentException::class.java) {
            manifest(modelId = "nexa-english-only")
        }
    }

    @Test
    fun requiresHttpsSource() {
        assertThrows(IllegalArgumentException::class.java) {
            manifest(sourceUrl = "http://models.example.invalid/model.ggml")
        }
    }

    @Test
    fun rejectsMalformedHttpsUrisAndEmbeddedCredentials() {
        assertThrows(IllegalArgumentException::class.java) {
            manifest(sourceUrl = "https:///missing-host/model.ggml")
        }
        assertThrows(IllegalArgumentException::class.java) {
            manifest(sourceUrl = "https://user:password@models.example.invalid/model.ggml")
        }
        assertThrows(IllegalArgumentException::class.java) {
            manifest(sourceUrl = "https://models.example.invalid/model.ggml#fragment")
        }
    }

    @Test
    fun requiresPinnedRevisionAndLicense() {
        assertThrows(IllegalArgumentException::class.java) { manifest(revision = "not-a-commit") }
        assertThrows(IllegalArgumentException::class.java) { manifest(license = "") }
        assertThrows(IllegalArgumentException::class.java) { manifest(license = "review-required") }
    }

    @Test
    fun requiresExactSha256AndPositiveBoundedSize() {
        assertThrows(IllegalArgumentException::class.java) { manifest(sha256 = "not-a-hash") }
        assertThrows(IllegalArgumentException::class.java) { manifest(expectedBytes = 0L) }
        assertThrows(IllegalArgumentException::class.java) {
            manifest(expectedBytes = NexaVoiceModelManifest.MAX_MODEL_BYTES + 1L)
        }
    }
}
