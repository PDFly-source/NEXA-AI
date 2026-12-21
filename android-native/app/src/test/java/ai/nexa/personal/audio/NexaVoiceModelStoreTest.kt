package ai.nexa.personal.audio

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun modelIsNotReadyUntilPinnedManifestIsPersisted() {
        val payload = "verified model bytes".toByteArray()
        val manifest = manifest(payload)
        val store = store { url -> FakeConnection(url, payload) }

        val installed = store.install(manifest)
        assertTrue(installed.isFile)
        assertTrue(store.isReady(manifest))
        assertEquals(installed, store.verifiedInstalledModel())

        // Simulate a copied model file without its authenticated sidecar manifest.
        File(File(tempRoot, "nexa-one"), "${NexaVoiceModelManifest.FILE_NAME}.manifest").delete()
        assertFalse("A bare model file must never be trusted", store.isReady(manifest))
        assertEquals(null, store.verifiedInstalledModel())
    }

    @Test
    fun modelStoreRestartLoadsPersistedManifestAndVerifiesBytes() {
        val payload = "persistent model".toByteArray()
        val manifest = manifest(payload)
        val firstStore = store { url -> FakeConnection(url, payload) }
        val installed = firstStore.install(manifest)

        // New store instance simulates process/service recreation.
        val restartedStore = NexaVoiceModelStore(tempRoot) { url -> FakeConnection(url, payload) }
        assertEquals(installed, restartedStore.verifiedInstalledModel())
        assertTrue(restartedStore.isReady(manifest))
    }

    @Test
    fun differentPinnedManifestCannotReuseExistingModel() {
        val payload = "model data".toByteArray()
        val first = manifest(payload)
        val second = first.copy(revision = "b".repeat(40))
        val store = store { url -> FakeConnection(url, payload) }

        store.install(first)
        assertTrue(store.isReady(first))
        assertFalse("A different source revision is not the installed artifact", store.isReady(second))
    }

    @Test
    fun wrongHashNeverReplacesAnExistingVerifiedModel() {
        val original = "known good model".toByteArray()
        val replacement = "untrusted replacement".toByteArray()
        val originalManifest = manifest(original)
        var response = original
        val store = store { url -> FakeConnection(url, response) }
        val active = store.install(originalManifest)

        response = replacement
        val badManifest = manifest(replacement).copy(sha256 = "0".repeat(64))

        try {
            store.install(badManifest)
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
    fun httpsRedirectsAreFollowedExplicitlyWithoutAutomaticRedirects() {
        val payload = "redirected model".toByteArray()
        val manifest = manifest(payload)
        val opened = mutableListOf<FakeConnection>()
        val store = store { url ->
            FakeConnection(
                url,
                payload,
                responseCode = if (url.host == "models.example.test") HttpURLConnection.HTTP_MOVED_TEMP else HttpURLConnection.HTTP_OK,
                redirectLocation = if (url.host == "models.example.test") "https://cdn.example.test/nexa-one.ggml" else null
            ).also { opened += it }
        }

        val installed = store.install(manifest)

        assertArrayEquals(payload, installed.readBytes())
        assertEquals(2, opened.size)
        assertTrue(opened.all { !it.instanceFollowRedirects })
        assertTrue(store.isReady(manifest))
    }

    @Test
    fun httpsRedirectToHttpIsRejected() {
        val payload = "redirected model".toByteArray()
        val manifest = manifest(payload)
        val opened = mutableListOf<FakeConnection>()
        val store = store { url ->
            FakeConnection(
                url,
                payload,
                responseCode = HttpURLConnection.HTTP_MOVED_TEMP,
                redirectLocation = "http://insecure.example.test/model.ggml"
            ).also { opened += it }
        }

        try {
            store.install(manifest)
            throw AssertionError("Expected HTTP downgrade redirect to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("HTTPS"))
        }

        assertEquals(1, opened.size)
        assertFalse(store.isReady(manifest))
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
        NexaVoiceModelStore(tempRoot, factory)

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

    private class FakeConnection(
        url: URL,
        private val payload: ByteArray,
        private val declaredLength: Long = payload.size.toLong(),
        private val responseCode: Int = HTTP_OK,
        private val redirectLocation: String? = null
    ) : HttpURLConnection(url) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
        override fun getResponseCode(): Int = responseCode
        override fun getHeaderField(name: String?): String? =
            if (name.equals("Location", ignoreCase = true)) redirectLocation else null
        override fun getContentLengthLong(): Long = declaredLength
        override fun getInputStream(): InputStream = ByteArrayInputStream(payload)
    }
}
