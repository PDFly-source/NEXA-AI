package ai.nexa.personal

import ai.nexa.personal.audio.NexaKwsDownloadManager
import ai.nexa.personal.audio.NexaKwsFileSpec
import ai.nexa.personal.audio.NexaKwsManifest
import ai.nexa.personal.audio.NexaKwsModelStore
import ai.nexa.personal.service.NexaKwsController
import ai.nexa.personal.service.NexaKwsEngine
import ai.nexa.personal.service.NexaKwsEngineFactory
import ai.nexa.personal.service.NexaKwsLifecycleState
import ai.nexa.personal.service.NexaKwsLifecycleStateMachine
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class NexaPhase8KwsForensicTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun writeTokensFile(dir: File): File {
        val tokens = File(dir, "tokens.txt")
        tokens.writeText(
            """
            <blk> 0
            S 3
            E 10
            N 9
            Y 17
            A 25
            ▁HE 49
            K 54
            NE 102
            H 105
            CK 122
            ▁EX 146
            X 193
            ▁NA 268
            HE 270
            ▁NE 304
            ▁HI 397
            """.trimIndent() + "\n",
            Charsets.UTF_8
        )
        return tokens
    }

    private fun createSyntheticValidPack(root: File): Pair<NexaKwsManifest, File> {
        val active = File(root, "active").apply { mkdirs() }
        val enc = File(active, "encoder.onnx").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val dec = File(active, "decoder.onnx").apply { writeBytes(byteArrayOf(5, 6, 7, 8, 9)) }
        val join = File(active, "joiner.onnx").apply { writeBytes(byteArrayOf(10, 11)) }
        val tok = writeTokensFile(active)

        val manifest = NexaKwsManifest(
            encoderFile = enc.name,
            decoderFile = dec.name,
            joinerFile = join.name,
            tokensFile = tok.name,
            requiredFiles = listOf(
                NexaKwsFileSpec(enc.name, enc.length(), NexaKwsModelStore.sha256(enc)),
                NexaKwsFileSpec(dec.name, dec.length(), NexaKwsModelStore.sha256(dec)),
                NexaKwsFileSpec(join.name, join.length(), NexaKwsModelStore.sha256(join)),
                NexaKwsFileSpec(tok.name, tok.length(), NexaKwsModelStore.sha256(tok))
            )
        )
        File(active, "nexa_manifest.json").writeText(
            """{"archiveSha256":"${manifest.archiveSha256}","version":"${manifest.version}"}""",
            Charsets.UTF_8
        )
        File(active, NexaKwsModelStore.KEYWORDS_FILE).writeText(
            NexaKwsModelStore.buildKeywordsContent(),
            Charsets.UTF_8
        )
        return manifest to active
    }

    @Test
    fun validManifestAndKeywordsPassStrictVerification() {
        val root = tmp.newFolder("kws_valid")
        val (manifest, _) = createSyntheticValidPack(root)
        val store = NexaKwsModelStore(root, manifest)

        val res = store.verifyPackDetailed(verifyChecksums = true, repairLegacyKeywords = false)
        assertTrue(res.ok)
        assertEquals("", res.errorCategory)
    }

    @Test
    fun missingAndEmptyModelFilesAreRejected() {
        val root = tmp.newFolder("kws_missing")
        val (manifest, active) = createSyntheticValidPack(root)
        val store = NexaKwsModelStore(root, manifest)

        File(active, "encoder.onnx").delete()
        val missingRes = store.verifyPackDetailed(verifyChecksums = true, repairLegacyKeywords = false)
        assertFalse(missingRes.ok)
        assertEquals("MISSING_FILE", missingRes.errorCategory)

        File(active, "encoder.onnx").writeBytes(ByteArray(0))
        val emptyRes = store.verifyPackDetailed(verifyChecksums = true, repairLegacyKeywords = false)
        assertFalse(emptyRes.ok)
        assertEquals("MISSING_FILE", emptyRes.errorCategory)
    }

    @Test
    fun corruptedSizeAndIncorrectSha256AreRejected() {
        val root = tmp.newFolder("kws_corrupt")
        val (manifest, active) = createSyntheticValidPack(root)
        val store = NexaKwsModelStore(root, manifest)

        // Same size, altered byte -> SHA-256 mismatch
        File(active, "encoder.onnx").writeBytes(byteArrayOf(9, 2, 3, 4))
        val shaRes = store.verifyPackDetailed(verifyChecksums = true, repairLegacyKeywords = false)
        assertFalse(shaRes.ok)
        assertEquals("SHA256_MISMATCH", shaRes.errorCategory)

        // Truncated/corrupted size -> SIZE_MISMATCH
        File(active, "encoder.onnx").writeBytes(byteArrayOf(1, 2))
        val sizeRes = store.verifyPackDetailed(verifyChecksums = true, repairLegacyKeywords = false)
        assertFalse(sizeRes.ok)
        assertEquals("SIZE_MISMATCH", sizeRes.errorCategory)
    }

    @Test
    fun legacyInvalidKeywordsCauseRejectionAndAutoRepairFixesThem() {
        val root = tmp.newFolder("kws_keywords")
        val (manifest, active) = createSyntheticValidPack(root)
        val store = NexaKwsModelStore(root, manifest)

        // Legacy broken keywords that caused Sherpa C++ abort() (SIGABRT)
        val kwFile = File(active, NexaKwsModelStore.KEYWORDS_FILE)
        kwFile.writeText("▁HE Y ▁N EX A @HEY_NEXA\n▁HEY ▁NE X A @HEY_NEXA\n", Charsets.UTF_8)

        val strictNoRepair = store.verifyPackDetailed(verifyChecksums = true, repairLegacyKeywords = false)
        assertFalse(strictNoRepair.ok)
        assertEquals("INVALID_KEYWORDS", strictNoRepair.errorCategory)

        val repaired = store.verifyPackDetailed(verifyChecksums = true, repairLegacyKeywords = true)
        assertTrue(repaired.ok)
        assertTrue(repaired.repairedKeywords)
        assertEquals(NexaKwsModelStore.buildKeywordsContent(), kwFile.readText(Charsets.UTF_8))

        // Missing keywords file without repair
        kwFile.delete()
        val missingKw = store.verifyPackDetailed(verifyChecksums = true, repairLegacyKeywords = false)
        assertFalse(missingKw.ok)
        assertEquals("MISSING_KEYWORDS", missingKw.errorCategory)
    }

    @Test
    fun trailingSilenceFrameAfterRecentSpeechStillTriggersWake() {
        val now = 10_000L
        // Recent speech 250ms ago -> trailing blank frame (rms=0.0001f) MUST trigger
        assertTrue(
            ai.nexa.personal.audio.NexaSherpaKwsEngine.shouldTrigger(
                rms = 0.0001f,
                nowMs = now,
                lastTriggerMs = 0L,
                lastSpeechAtMs = now - 250L
            )
        )
        // Pure silence with no recent speech -> must NOT trigger
        assertFalse(
            ai.nexa.personal.audio.NexaSherpaKwsEngine.shouldTrigger(
                rms = 0.0001f,
                nowMs = now,
                lastTriggerMs = 0L,
                lastSpeechAtMs = 0L
            )
        )
    }

    @Test
    fun lifecycleStateMachineHandlesStartDuplicateConcurrentStopRetryAndProcessDeath() {
        val sm = NexaKwsLifecycleStateMachine()
        assertEquals(NexaKwsLifecycleState.STOPPED, sm.currentState())

        // Normal start: STOPPED -> VALIDATING -> INITIALIZING -> LISTENING
        val g1 = sm.beginStart()
        assertTrue(g1 > 0L)
        assertEquals(NexaKwsLifecycleState.VALIDATING, sm.currentState())

        // Duplicate start while VALIDATING is idempotent
        assertEquals(-1L, sm.beginStart())

        assertTrue(sm.markModelValidated(g1))
        assertEquals(NexaKwsLifecycleState.INITIALIZING, sm.currentState())
        assertEquals(-1L, sm.beginStart())

        // Stop during initialization invalidates g1
        val stopGen = sm.markStopped()
        assertTrue(stopGen > g1)
        assertFalse(sm.markListening(g1))
        assertEquals(NexaKwsLifecycleState.STOPPED, sm.currentState())

        // Start -> Native Crash -> ERROR -> Circuit Breaker -> Retry -> LISTENING
        val g2 = sm.beginStart()
        assertTrue(sm.markModelValidated(g2))
        assertTrue(sm.markError(g2, "NATIVE_PROCESS_CRASH", "Process :kws died", isNativeCrash = true))
        assertEquals(NexaKwsLifecycleState.ERROR, sm.currentState())
        assertTrue(sm.isAutoRestartBlocked())

        val g3 = sm.beginStart(isRetry = true)
        assertTrue(g3 > g2)
        assertTrue(sm.markModelValidated(g3))
        assertTrue(sm.markListening(g3))
        assertEquals(NexaKwsLifecycleState.LISTENING, sm.currentState())
        assertFalse(sm.isAutoRestartBlocked())
    }

    @Test
    fun concurrentStartRequestsOnlyAllowOneWinner() {
        val sm = NexaKwsLifecycleStateMachine()
        val pool = Executors.newFixedThreadPool(8)
        val latch = CountDownLatch(1)
        val winners = AtomicInteger(0)
        val tasks = (1..8).map {
            pool.submit {
                latch.await()
                if (sm.beginStart() > 0L) winners.incrementAndGet()
            }
        }
        latch.countDown()
        tasks.forEach { it.get() }
        pool.shutdownNow()
        assertEquals(1, winners.get())
    }

    @Test
    fun kwsControllerHandlesNativeInitFailureAndReleasesAudioResources() {
        val closedCount = AtomicInteger(0)
        val failingEngine = object : NexaKwsEngine {
            override fun start(onWake: () -> Unit, onFailure: (Throwable) -> Unit) {
                throw IllegalStateException("Simulated native init failure")
            }
            override fun stop() {}
            override fun close() {
                closedCount.incrementAndGet()
            }
        }
        var capturedError: Throwable? = null
        val controller = NexaKwsController(
            factory = NexaKwsEngineFactory { failingEngine },
            onWake = {},
            onFailure = { capturedError = it }
        )
        assertFalse(controller.start())
        assertFalse(controller.isActive())
        assertEquals("Simulated native init failure", capturedError?.message)
        assertEquals(1, closedCount.get())
    }

    @Test
    fun permissionRevocationBlocksActivation() {
        assertFalse(NexaKwsDownloadManager.activationAllowed(modelReady = true, micGranted = false, notifGranted = true))
        assertFalse(NexaKwsDownloadManager.activationAllowed(modelReady = true, micGranted = true, notifGranted = false))
        assertFalse(NexaKwsDownloadManager.activationAllowed(modelReady = false, micGranted = true, notifGranted = true))
        assertTrue(NexaKwsDownloadManager.activationAllowed(modelReady = true, micGranted = true, notifGranted = true))
    }
}
