package ai.nexa.personal.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaMultilingualVoicePackSpecTest {
    @Test fun onePackDeclaresAllThreeLanguages() {
        assertEquals("nexa-multilingual-base", NexaMultilingualVoicePackSpec.PACK_ID)
        assertEquals(setOf("en", "hi", "as"), NexaMultilingualVoicePackSpec.LANGUAGE_CODES)
    }

    @Test fun languageVariantsDoNotCreateSeparatePackIds() {
        listOf("en", "en-US", "hi", "hi-IN", "as", "as-IN").forEach {
            assertTrue(NexaMultilingualVoicePackSpec.supportsLanguage(it))
        }
        assertFalse(NexaMultilingualVoicePackSpec.supportsLanguage("bn"))
        assertFalse(NexaMultilingualVoicePackSpec.supportsLanguage("fr"))
    }

    @Test fun packHasOneCanonicalModelFileAndPinnedRevision() {
        assertEquals("ggml-base.bin", NexaMultilingualVoicePackSpec.MODEL_FILE_NAME)
        assertTrue(NexaMultilingualVoicePackSpec.DOWNLOAD_URL.contains(NexaMultilingualVoicePackSpec.MODEL_REVISION))
        assertEquals(64, NexaMultilingualVoicePackSpec.SHA256.length)
        assertTrue(NexaMultilingualVoicePackSpec.MAX_DOWNLOAD_BYTES > 0L)
    }
}
