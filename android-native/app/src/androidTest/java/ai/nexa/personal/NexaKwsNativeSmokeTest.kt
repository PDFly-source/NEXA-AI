package ai.nexa.personal

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.nexa.personal.audio.NexaKwsModelStore
import ai.nexa.personal.audio.NexaSherpaKwsEngine
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class NexaKwsNativeSmokeTest {

    @Test
    fun sherpaKwsInitializesAndDecodesPcmFramesWithoutNativeCrash() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val store = NexaKwsModelStore(ctx)
        val dir = store.verifyModelDirStrict().directory
            ?: store.downloadAndInstall().getOrThrow()

        val verif = store.verifyModelDirStrict()
        assertTrue("Strict pack verification failed: ${verif.reason}", verif.ok)

        val failure = AtomicReference<Throwable?>(null)
        val stages = mutableListOf<String>()
        val engine = NexaSherpaKwsEngine(
            modelDir = dir,
            sensitivity = "normal",
            onTrace = { stage -> stages += stage }
        )
        engine.start(
            onWake = {},
            onFailure = { err -> failure.set(err) }
        )

        val silentFrame = ShortArray(1600)
        repeat(40) { idx ->
            // Feed 4 seconds (40 * 100ms) of 16 kHz PCM so decode() runs multiple times.
            if (idx % 2 == 0) {
                silentFrame[0] = 500
                silentFrame[1] = -500
            }
            engine.acceptPcmFrame(silentFrame, silentFrame.size)
        }
        engine.stop()

        val err = failure.get()
        assertTrue("Native KWS failure: ${err?.message} (stages=$stages)", err == null)
        assertTrue("Expected FIRST_DECODE to execute (stages=$stages)", stages.contains("FIRST_DECODE"))
    }
}
