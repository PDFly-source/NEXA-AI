package ai.nexa.personal.service

import org.junit.Assert.*
import org.junit.Test

class NexaKwsControllerTest {
    private class FakeEngine : NexaKwsEngine {
        var wake: (() -> Unit)? = null
        var failure: ((Throwable) -> Unit)? = null
        var stops = 0
        var closes = 0
        var throwOnStart = false
        override fun start(onWake: () -> Unit, onFailure: (Throwable) -> Unit) {
            if (throwOnStart) error("start failed")
            wake = onWake
            failure = onFailure
        }
        override fun stop() { stops++ }
        override fun close() { closes++ }
        fun emitWake() { wake?.invoke() }
    }

    @Test fun startsOnlyOneEngineAndDeliversWakeWhileActive() {
        val engine = FakeEngine()
        var wakes = 0
        val controller = NexaKwsController(NexaKwsEngineFactory { engine }, { wakes++ })
        assertTrue(controller.start())
        assertTrue(controller.start())
        assertTrue(controller.isActive())
        engine.emitWake()
        assertEquals(1, wakes)
        controller.close()
        assertEquals(1, engine.stops)
        assertEquals(1, engine.closes)
    }

    @Test fun ignoresLateWakeAfterStop() {
        val engine = FakeEngine()
        var wakes = 0
        val controller = NexaKwsController(NexaKwsEngineFactory { engine }, { wakes++ })
        assertTrue(controller.start())
        val staleCallback = engine.wake
        controller.stop()
        staleCallback?.invoke()
        assertEquals(0, wakes)
        assertFalse(controller.isActive())
    }

    @Test fun factoryFailureFailsClosed() {
        var failures = 0
        val controller = NexaKwsController(
            NexaKwsEngineFactory { error("no verified model") },
            {},
            { failures++ }
        )
        assertFalse(controller.start())
        assertFalse(controller.isActive())
        assertEquals(1, failures)
    }

    @Test fun startFailureClosesEngineAndFailsClosed() {
        val engine = FakeEngine().apply { throwOnStart = true }
        var failures = 0
        val controller = NexaKwsController(NexaKwsEngineFactory { engine }, {}, { failures++ })
        assertFalse(controller.start())
        assertFalse(controller.isActive())
        assertEquals(1, engine.stops)
        assertEquals(1, engine.closes)
        assertEquals(1, failures)
    }

    @Test fun runtimeFailureStopsEngineAndInvalidatesCallbacks() {
        val engine = FakeEngine()
        var failures = 0
        var wakes = 0
        val controller = NexaKwsController(NexaKwsEngineFactory { engine }, { wakes++ }, { failures++ })
        assertTrue(controller.start())
        engine.failure?.invoke(IllegalStateException("runtime failure"))
        engine.emitWake()
        assertFalse(controller.isActive())
        assertEquals(1, failures)
        assertEquals(0, wakes)
        assertEquals(1, engine.closes)
    }
}
