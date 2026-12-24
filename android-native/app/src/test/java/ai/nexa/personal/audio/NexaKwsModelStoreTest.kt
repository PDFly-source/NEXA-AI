package ai.nexa.personal.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class NexaKwsModelStoreTest {
    @Test
    fun manifestUsesPinnedApache20ModelAndValidBpeKeywords() {
        val manifest = NexaKwsManifest()
        assertEquals("Apache-2.0", manifest.license)
        assertEquals(64, manifest.archiveSha256.length)
        val keywords = NexaKwsModelStore.buildKeywordsContent()
        assertTrue(keywords.contains("@HEY_NEXA"))
        assertTrue(keywords.contains("▁HE Y ▁NE X A"))
    }

    @Test
    fun pathSafetyRejectsTraversalAndAbsolutePaths() {
        assertTrue(NexaKwsModelStore.isSafeRelativeName("dir/tokens.txt"))
        assertFalse(NexaKwsModelStore.isSafeRelativeName("../tokens.txt"))
        assertFalse(NexaKwsModelStore.isSafeRelativeName("/etc/passwd"))
        assertFalse(NexaKwsModelStore.isSafeRelativeName(""))
    }

    @Test
    fun falseTriggerGateRejectsLowEnergyAndEnforcesCooldown() {
        val now = 10_000L
        assertFalse(NexaSherpaKwsEngine.shouldTrigger(0.002f, now, 0L))
        assertFalse(NexaSherpaKwsEngine.shouldTrigger(0.05f, now, now - 500L))
        assertTrue(NexaSherpaKwsEngine.shouldTrigger(0.05f, now, now - 2_000L))

        val normal = NexaSherpaKwsEngine.sensitivityParams("normal")
        val high = NexaSherpaKwsEngine.sensitivityParams("high")
        assertTrue(high.second < normal.second)
    }

    @Test
    fun sha256ComputesExpectedDigest() {
        val tmp = Files.createTempFile("kws-sha", ".bin").toFile()
        try {
            tmp.writeBytes("nexa-kws".toByteArray())
            val digest = NexaKwsModelStore.sha256(tmp)
            assertEquals(64, digest.length)
            assertEquals(digest, NexaKwsModelStore.sha256(tmp))
        } finally {
            tmp.delete()
        }
    }
}
