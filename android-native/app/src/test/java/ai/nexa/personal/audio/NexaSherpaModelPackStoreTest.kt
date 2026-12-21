package ai.nexa.personal.audio

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NexaSherpaModelPackStoreTest {
    private val temp = Files.createTempDirectory("nexa-sherpa-pack").toFile()

    @After fun clean() { temp.deleteRecursively() }

    @Test fun verifiedFiveFilePackIsPromotedAndReused() {
        val files = payloads()
        val zip = archive(files)
        var requests = 0
        val manifest = manifest(files, zip)
        val store = store { url -> requests++; FakeConnection(url, zip) }

        val active = store.install(manifest)

        files.forEach { (path, bytes) -> assertArrayEquals(bytes, File(active, path).readBytes()) }
        assertTrue(store.isReady(manifest))
        assertTrue(store.install(manifest) == active)
        assertTrue(requests == 1)
    }

    @Test fun archiveDigestMismatchNeverActivatesPack() {
        val files = payloads()
        val zip = archive(files)
        val store = store { url -> FakeConnection(url, zip) }
        val bad = manifest(files, zip).copy(archiveSha256 = "0".repeat(64))

        try {
            store.install(bad)
            throw AssertionError("Expected archive digest rejection")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("archive SHA-256"))
        }
        assertFalse(File(temp, "nexa-sherpa-pack/active").exists())
    }

    @Test fun unexpectedTraversalEntryIsRejected() {
        val files = payloads()
        val entries = files.toMutableMap().apply { put("../escape", byteArrayOf(1)) }
        val zip = archive(entries)
        val store = store { url -> FakeConnection(url, zip) }

        try {
            store.install(manifest(files, zip))
            throw AssertionError("Expected traversal rejection")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("unsafe ZIP entry"))
        }
        assertFalse(File(temp, "escape").exists())
        assertFalse(File(temp, "nexa-sherpa-pack/active").exists())
    }

    @Test fun incompletePackIsRejected() {
        val files = payloads()
        val incomplete = files.toMutableMap().apply { remove("en/tokens.txt") }
        val zip = archive(incomplete)
        val store = store { url -> FakeConnection(url, zip) }

        try {
            store.install(manifest(files, zip))
            throw AssertionError("Expected incomplete pack rejection")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("incomplete"))
        }
        assertFalse(File(temp, "nexa-sherpa-pack/active").exists())
    }

    @Test fun invalidManifestCannotOmitRequiredFiles() {
        val files = payloads()
        val zip = archive(files)
        val full = manifest(files, zip)
        try {
            NexaSherpaPackManifest(full.revision, full.sourceUrl, full.archiveBytes,
                full.archiveSha256, full.files.dropLast(1))
            throw AssertionError("Expected required-file validation")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("exactly the five"))
        }
    }


    @Test fun interruptedPromotionRestoresPreviousPackOnNextStoreOpen() {
        val files = payloads()
        val zip = archive(files)
        val manifest = manifest(files, zip)
        val firstStore = store { url -> FakeConnection(url, zip) }
        val active = firstStore.install(manifest)
        val packRoot = File(temp, "nexa-sherpa-pack")
        val backup = File(packRoot, "previous")
        assertTrue(active.renameTo(backup))
        assertTrue(File(packRoot, "staging").mkdir())

        val recovered = store { url -> FakeConnection(url, zip) }

        assertTrue(recovered.isReady(manifest))
        files.forEach { (path, bytes) -> assertArrayEquals(bytes, File(packRoot, "active/$path").readBytes()) }
        assertFalse(backup.exists())
        assertFalse(File(packRoot, "staging").exists())
    }

    @Test fun staleStagingSymlinkDoesNotDeleteFilesOutsidePackRoot() {
        val packRoot = File(temp, "nexa-sherpa-pack")
        assertTrue(packRoot.mkdirs())
        val outside = File(temp, "outside-model-data")
        assertTrue(outside.mkdir())
        val sentinel = File(outside, "keep.txt").apply { writeText("do not delete") }
        val staging = File(packRoot, "staging")
        Files.createSymbolicLink(staging.toPath(), outside.toPath())

        store { url -> FakeConnection(url, byteArrayOf()) }

        assertTrue(sentinel.isFile)
        assertTrue(sentinel.readText() == "do not delete")
        assertFalse(Files.isSymbolicLink(staging.toPath()))
    }

    @Test fun individualModelDigestMismatchNeverPromotesPack() {
        val files = payloads()
        val zip = archive(files)
        val valid = manifest(files, zip)
        val altered = valid.copy(files = valid.files.map { entry ->
            if (entry.path == "hi/model.int8.onnx") entry.copy(sha256 = "f".repeat(64)) else entry
        })
        val store = store { url -> FakeConnection(url, zip) }

        try {
            store.install(altered)
            throw AssertionError("Expected per-file digest rejection")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("SHA-256 mismatch"))
        }
        assertFalse(File(temp, "nexa-sherpa-pack/active").exists())
    }


    @Test fun redirectWithoutLocationIsRejectedWithoutActivatingPack() {
        val files = payloads()
        val zip = archive(files)
        val store = store { url -> FakeConnection(url, zip, HttpURLConnection.HTTP_MOVED_TEMP) }

        try {
            store.install(manifest(files, zip))
            throw AssertionError("Expected redirect without Location to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("omitted Location"))
        }
        assertFalse(File(temp, "nexa-sherpa-pack/active").exists())
    }

    @Test fun httpsRedirectsAreFollowedAndArchiveStillVerified() {
        val files = payloads()
        val zip = archive(files)
        val manifest = manifest(files, zip)
        val opened = mutableListOf<FakeConnection>()
        val store = store { url ->
            FakeConnection(
                url,
                zip,
                status = if (url.host == "models.example.test") HttpURLConnection.HTTP_MOVED_TEMP else HttpURLConnection.HTTP_OK,
                redirectLocation = if (url.host == "models.example.test") "https://cdn.example.test/nexa-sherpa.zip" else null
            ).also { opened += it }
        }

        val active = store.install(manifest)

        assertTrue(store.isReady(manifest))
        assertTrue(opened.size == 2)
        assertTrue(opened.all { !it.instanceFollowRedirects })
        files.forEach { (path, bytes) -> assertArrayEquals(bytes, File(active, path).readBytes()) }
    }

    @Test fun httpsRedirectToHttpIsRejected() {
        val files = payloads()
        val zip = archive(files)
        val opened = mutableListOf<FakeConnection>()
        val store = store { url ->
            FakeConnection(
                url, zip, HttpURLConnection.HTTP_MOVED_TEMP,
                redirectLocation = "http://insecure.example.test/pack.zip"
            ).also { opened += it }
        }

        try {
            store.install(manifest(files, zip))
            throw AssertionError("Expected HTTPS downgrade rejection")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("HTTPS"))
        }
        assertTrue(opened.size == 1)
        assertFalse(File(temp, "nexa-sherpa-pack/active").exists())
    }

    @Test fun redirectLoopIsBoundedAndNeverActivatesPack() {
        val files = payloads()
        val zip = archive(files)
        val opened = mutableListOf<FakeConnection>()
        val store = store { url ->
            FakeConnection(
                url, zip, HttpURLConnection.HTTP_MOVED_TEMP,
                redirectLocation = "https://${url.host}/again"
            ).also { opened += it }
        }

        try {
            store.install(manifest(files, zip))
            throw AssertionError("Expected bounded redirect rejection")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("Too many"))
        }
        assertTrue(opened.size == 6)
        assertFalse(File(temp, "nexa-sherpa-pack/active").exists())
    }

    @Test fun wrongDeclaredFileSizeIsRejectedBeforePromotion() {
        val files = payloads()
        val zip = archive(files)
        val valid = manifest(files, zip)
        val altered = valid.copy(files = valid.files.map { entry ->
            if (entry.path == "as/model.int8.onnx") entry.copy(expectedBytes = entry.expectedBytes + 1) else entry
        })
        val store = store { url -> FakeConnection(url, zip) }

        try {
            store.install(altered)
            throw AssertionError("Expected file-size rejection")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("size mismatch"))
        }
        assertFalse(File(temp, "nexa-sherpa-pack/active").exists())
    }

    @Test fun rejectedReplacementKeepsPreviouslyVerifiedPackActive() {
        val originalFiles = payloads()
        val originalZip = archive(originalFiles)
        val originalManifest = manifest(originalFiles, originalZip)
        val packRoot = File(temp, "nexa-sherpa-pack")
        var responseArchive = originalZip
        val store = store { url -> FakeConnection(url, responseArchive) }
        val originalActive = store.install(originalManifest)
        val originalSnapshot = originalFiles.mapValues { (_, bytes) -> bytes.copyOf() }

        val replacementFiles = originalFiles.toMutableMap().apply {
            put("hi/model.int8.onnx", "tampered hindi".toByteArray())
        }
        val replacementZip = archive(replacementFiles)
        responseArchive = replacementZip
        val replacementManifest = manifest(replacementFiles, replacementZip).copy(
            files = manifest(replacementFiles, replacementZip).files.map { entry ->
                if (entry.path == "hi/model.int8.onnx") entry.copy(sha256 = "f".repeat(64)) else entry
            }
        )

        try {
            store.install(replacementManifest)
            throw AssertionError("Expected replacement digest rejection")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("SHA-256 mismatch"))
        }

        assertTrue(originalActive.isDirectory)
        assertTrue(store.isReady(originalManifest))
        originalSnapshot.forEach { (path, bytes) ->
            assertArrayEquals(bytes, File(packRoot, "active/$path").readBytes())
        }
        assertFalse(File(packRoot, "staging").exists())
        assertFalse(File(packRoot, "previous").exists())
    }

    private fun store(factory: (URL) -> HttpURLConnection) = NexaSherpaModelPackStore(temp, factory)

    private fun payloads(): Map<String, ByteArray> = linkedMapOf(
        "as/model.int8.onnx" to "assamese".toByteArray(),
        "hi/model.int8.onnx" to "hindi".toByteArray(),
        "tokens.txt" to "indic tokens".toByteArray(),
        "en/model.int8.onnx" to "english".toByteArray(),
        "en/tokens.txt" to "english tokens".toByteArray()
    )

    private fun manifest(files: Map<String, ByteArray>, zip: ByteArray): NexaSherpaPackManifest =
        NexaSherpaPackManifest(
            revision = "a".repeat(40),
            sourceUrl = "https://models.example.test/nexa-sherpa.zip",
            archiveBytes = zip.size.toLong(),
            archiveSha256 = digest(zip),
            files = files.map { (path, bytes) ->
                NexaSherpaPackFile(path, bytes.size.toLong(), digest(bytes),
                    if (path.startsWith("en/")) "CC-BY-4.0" else "MIT")
            }
        )

    private fun archive(files: Map<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            files.forEach { (name, payload) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(payload)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun digest(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class FakeConnection(
        url: URL,
        private val body: ByteArray,
        private val status: Int = HTTP_OK,
        private val redirectLocation: String? = null
    ) : HttpURLConnection(url) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getHeaderField(name: String?): String? =
            if (name.equals("Location", ignoreCase = true)) redirectLocation else null
        override fun getContentLengthLong() = body.size.toLong()
        override fun getInputStream(): InputStream = ByteArrayInputStream(body)
    }
}
