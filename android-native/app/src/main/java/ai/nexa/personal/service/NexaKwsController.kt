package ai.nexa.personal.service

import java.io.Closeable
import java.util.concurrent.atomic.AtomicLong

/**
 * Model-independent boundary for a verified keyword-spotting engine.
 *
 * Implementations must own only their inference resources; microphone ownership remains with
 * NexaWakeService/NexaAudio. This controller is deliberately not wired to passive wake until
 * a signed-off model manifest and a concrete, parity-tested ARM64 engine are available.
 */
interface NexaKwsEngine : Closeable {
    fun start(onWake: () -> Unit, onFailure: (Throwable) -> Unit)
    fun stop()
}

fun interface NexaKwsEngineFactory {
    fun create(): NexaKwsEngine
}

/** Lifecycle-safe fail-closed adapter tested without a model or microphone. */
class NexaKwsController(
    private val factory: NexaKwsEngineFactory,
    private val onWake: () -> Unit,
    private val onFailure: (Throwable) -> Unit = {}
) : Closeable {
    private val generation = AtomicLong(0)
    private var engine: NexaKwsEngine? = null
    private var active = false

    @Synchronized
    fun start(): Boolean {
        if (active) return true
        val token = generation.incrementAndGet()
        val candidate = try {
            factory.create()
        } catch (error: Throwable) {
            onFailure(error)
            return false
        }
        engine = candidate
        return try {
            candidate.start(
                onWake = {
                    val shouldDeliver = synchronized(this) { active && generation.get() == token }
                    if (shouldDeliver) onWake()
                },
                onFailure = { error ->
                    synchronized(this) {
                        if (generation.get() == token) stopLocked()
                    }
                    onFailure(error)
                }
            )
            active = true
            true
        } catch (error: Throwable) {
            stopLocked()
            onFailure(error)
            false
        }
    }

    @Synchronized
    fun stop() = stopLocked()

    @Synchronized
    private fun stopLocked() {
        generation.incrementAndGet()
        active = false
        val old = engine
        engine = null
        try { old?.stop() } finally { old?.close() }
    }

    @Synchronized
    fun isActive(): Boolean = active

    override fun close() = stop()
}
