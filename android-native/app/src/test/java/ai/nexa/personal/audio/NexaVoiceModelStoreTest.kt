package ai.nexa.personal.audio

import android.content.Context
import android.content.ContextWrapper
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest

class NexaVoiceModelStoreTest {
    private val tempRoot = Files.createTempDirectory("nexa-model-store-test").toFile()

    @After
    fun tearDown() {
        tempRoot.deleteRecursively()
    }

    @Test
    fun verifiedDownloadIsActivatedAndReusedWithoutSecondRequest() {
        val payload = "one multilingual model".toByteArray()
        var requests = 0
        val manifest = manifest(payload)
        val store = store { url ->
            requests++
            FakeConnection(url, payload)
        }

        val installed = store.install(manifest)

        assertTrue(installed.isFile)
        assertArrayEquals(payload, installed.readBytes())
        assertTrue(store.isReady(manifest))
        assertEquals(1, requests)
        assertEquals(installed, store.install(manifest))
        assertEquals("A verified active model must not be downloaded again", 1, requests)
    }

    @Test
    fun wrongHashNeverReplacesAnExistingVerifiedModel() {
        val original = "known good model".toByteArray()
        val replacement = "untrusted replacement".toByteArray()
        val originalManifest = manifest(original)
        val store = store { url -> FakeConnection(url, original) }
        val active = store.install(originalManifest)

        val badManifest = manifest(replacement).copy(sha256 = "0".repeat(64))
        // A data-class copy re-runs manifest validation but retains a syntactically valid hash.
        val failingStore = store { url -> FakeConnection(url, replacement) }

        try {
            failingStore.install(badManifest)
            throw AssertionError("Expected hash verification to reject the replacement")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("SHA-256"))
        }

        assertArrayEquals(original, active.readBytes())
        assertTrue(store.isReady(originalManifest))
        assertFalse(File(File(tempRoot, "nexa-one"), "${NexaVoiceModelManifest.FILE_NAME}.part").exists())
    }

    @Test
    fun truncatedDownloadIsRejectedAndPartialFileIsRemoved() {
        val expectedBytes = "complete model".toByteArray()
        val truncated = "short".toByteArray()
        val manifest = manifest(expectedBytes)
        val store = store { url -> FakeConnection(url, truncated, declaredLength = expectedBytes.size.toLong()) }

        try {
            store.install(manifest)
            throw AssertionError("Expected truncated download to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("truncated"))
        }

        assertFalse(store.isReady(manifest))
        assertFalse(File(File(tempRoot, "nexa-one"), "${NexaVoiceModelManifest.FILE_NAME}.part").exists())
    }

    @Test
    fun oversizedDownloadIsRejectedBeforeActivation() {
        val expected = "model".toByteArray()
        val oversized = "model plus unexpected bytes".toByteArray()
        val manifest = manifest(expected)
        val store = store { url -> FakeConnection(url, oversized, declaredLength = expected.size.toLong()) }

        try {
            store.install(manifest)
            throw AssertionError("Expected oversized download to be rejected")
        } catch (expectedError: IllegalArgumentException) {
            assertTrue(expectedError.message.orEmpty().contains("exceeds expected size"))
        }

        assertFalse(store.isReady(manifest))
    }

    private fun store(factory: (URL) -> HttpURLConnection): NexaVoiceModelStore =
        NexaVoiceModelStore(TestContext(tempRoot), factory)

    private fun manifest(bytes: ByteArray): NexaVoiceModelManifest =
        NexaVoiceModelManifest(
            modelId = NexaVoiceModelManifest.MODEL_ID,
            revision = "a".repeat(40),
            sourceUrl = "https://models.example.test/nexa-one.ggml",
            license = "MIT",
            expectedBytes = bytes.size.toLong(),
            sha256 = sha256(bytes)
        )

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class TestContext(private val root: File) : ContextWrapper(null as Context?) {
        override fun getFilesDir(): File = root
    }

    private class FakeConnection(
        url: URL,
        private val payload: ByteArray,
        private val declaredLength: Long = payload.size.toLong()
    ) : HttpURLConnection(url) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
        override fun getResponseCode(): Int = HTTP_OK
        override fun getContentLengthLong(): Long = declaredLength
        override fun getInputStream(): InputStream = ByteArrayInputStream(payload)
    }
}
