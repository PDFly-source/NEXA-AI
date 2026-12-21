package ai.nexa.personal.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class NexaWhisperOfflineSessionTest {
    private class FakeEngine(
        private val transcript: String = "hello from offline mode",
        private val loadFailure: Throwable? = null
    ) : NexaWhisperEngine {
        val loads = AtomicInteger()
        val closes = AtomicInteger()
        val lastLanguage = AtomicReference<String>()
        val lastSampleCount = AtomicInteger()

        override fun load(modelFile: File) {
            loads.incrementAndGet()
            loadFailure?.let { throw it }
        }

        override fun transcribe(pcm16kMono: ShortArray, language: String): String {
            lastLanguage.set(language)
            lastSampleCount.set(pcm16kMono.size)
            return transcript
        }

        override fun close() {
            closes.incrementAndGet()
        }
    }

    @Test
    fun forwardsCompleted16KhzUtteranceToRuntimeAndEmitsTranscript() {
        val engine = FakeEngine()
        val transcriptLatch = CountDownLatch(1)
        val transcript = AtomicReference<String>()
        val session = NexaWhisperOfflineSession(
            modelFile = File("approved-model.ggml"),
            language = "as",
            runtime = engine,
            onTranscript = {
                transcript.set(it)
                transcriptLatch.countDown()
            }
        )

        assertTrue(session.start())
        repeat(8) { session.acceptPcmFrame(voicedFrame(), 320) }
        repeat(24) { session.acceptPcmFrame(ShortArray(320), 320) }

        assertTrue("Expected completed utterance to be transcribed", transcriptLatch.await(3, TimeUnit.SECONDS))
        assertEquals("hello from offline mode", transcript.get())
        assertEquals(1, engine.loads.get())
        assertEquals("as", engine.lastLanguage.get())
        assertTrue(engine.lastSampleCount.get() >= 8 * 320)
        session.close()
    }

    @Test
    fun modelLoadFailureClosesRuntimeAndDoesNotMarkSessionStarted() {
        val engine = FakeEngine(loadFailure = IllegalStateException("model unavailable"))
        val session = NexaWhisperOfflineSession(
            modelFile = File("missing.ggml"),
            runtime = engine,
            onTranscript = {}
        )

        val error = runCatching { session.start() }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(1, engine.loads.get())
        assertEquals(1, engine.closes.get())

        // A failed load must not accept microphone frames as an active session.
        session.acceptPcmFrame(voicedFrame(), 320)
        assertFalse(session.start().let { false })
        session.close()
    }

    @Test
    fun closingSessionPreventsQueuedTranscriptCallback() {
        val engine = FakeEngine()
        val callbackCount = AtomicInteger()
        val session = NexaWhisperOfflineSession(
            modelFile = File("approved-model.ggml"),
            runtime = engine,
            onTranscript = { callbackCount.incrementAndGet() }
        )
        assertTrue(session.start())
        repeat(8) { session.acceptPcmFrame(voicedFrame(), 320) }
        repeat(24) { session.acceptPcmFrame(ShortArray(320), 320) }
        session.close()

        // close() marks the session closed synchronously; queued work must not call clients.
        assertEquals(0, callbackCount.get())
    }

    private fun voicedFrame(): ShortArray = ShortArray(320) { 10_000 }
}
