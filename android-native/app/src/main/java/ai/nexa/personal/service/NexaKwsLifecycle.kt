package ai.nexa.personal.service

import java.util.concurrent.atomic.AtomicLong

enum class NexaKwsLifecycleState {
    STOPPED,
    VALIDATING,
    INITIALIZING,
    LISTENING,
    ERROR,
    RECOVERING
}

enum class NexaKwsUiDisplayState(val label: String) {
    MODEL_NOT_DOWNLOADED("Model Not Downloaded"),
    DOWNLOADING("Downloading"),
    VERIFYING("Verifying"),
    MODEL_READY("Model Ready"),
    PERMISSION_REQUIRED("Permission Required"),
    INITIALIZING_NATIVE_ENGINE("Initializing Native Engine"),
    LISTENING("Listening"),
    WAKE_TEST_REQUIRED("Wake Test Required"),
    ERROR("Error"),
    RECOVERING("Recovering")
}

data class NexaKwsRuntimeDiagnostics(
    val lifecycleState: NexaKwsLifecycleState = NexaKwsLifecycleState.STOPPED,
    val lastSuccessfulStage: String = "Idle",
    val errorCategory: String = "",
    val errorDetail: String = "",
    val consecutiveCrashes: Int = 0,
    val processIsolated: Boolean = true
)

/**
 * Deterministic lifecycle state machine for Hey NEXA KWS:
 *   STOPPED -> VALIDATING -> INITIALIZING -> LISTENING
 *   VALIDATING / INITIALIZING / LISTENING -> ERROR
 *   ERROR -> VALIDATING -> INITIALIZING (Retry)
 *   ERROR -> RECOVERING -> VALIDATING -> INITIALIZING
 *
 * Duplicate start requests while VALIDATING, INITIALIZING, or LISTENING are idempotent (ignored).
 */
class NexaKwsLifecycleStateMachine {
    private var state: NexaKwsLifecycleState = NexaKwsLifecycleState.STOPPED
    private var lastStage: String = "Idle"
    private var errorCategory: String = ""
    private var errorDetail: String = ""
    private var consecutiveCrashes: Int = 0
    private val generation = AtomicLong(0L)

    @Synchronized
    fun currentState(): NexaKwsLifecycleState = state

    @Synchronized
    fun currentGeneration(): Long = generation.get()

    @Synchronized
    fun diagnostics(): NexaKwsRuntimeDiagnostics = NexaKwsRuntimeDiagnostics(
        lifecycleState = state,
        lastSuccessfulStage = lastStage,
        errorCategory = errorCategory,
        errorDetail = errorDetail,
        consecutiveCrashes = consecutiveCrashes,
        processIsolated = true
    )

    /**
     * Begins a new start sequence if not already validating, initializing, or listening.
     * Returns the new generation token, or -1L if a start/listen is already in progress (idempotent).
     */
    @Synchronized
    fun beginStart(isRetry: Boolean = false): Long {
        if (state == NexaKwsLifecycleState.VALIDATING ||
            state == NexaKwsLifecycleState.INITIALIZING ||
            state == NexaKwsLifecycleState.LISTENING
        ) {
            return -1L
        }
        if (isRetry && state == NexaKwsLifecycleState.ERROR) {
            state = NexaKwsLifecycleState.RECOVERING
        }
        state = NexaKwsLifecycleState.VALIDATING
        errorCategory = ""
        errorDetail = ""
        lastStage = "Validating model & permissions"
        return generation.incrementAndGet()
    }

    @Synchronized
    fun markModelValidated(token: Long): Boolean {
        if (token != generation.get() || state != NexaKwsLifecycleState.VALIDATING) return false
        state = NexaKwsLifecycleState.INITIALIZING
        lastStage = "Model SHA-256 & tokens verified"
        return true
    }

    @Synchronized
    fun markListening(token: Long): Boolean {
        if (token != generation.get() || state != NexaKwsLifecycleState.INITIALIZING) return false
        state = NexaKwsLifecycleState.LISTENING
        lastStage = "Native KWS engine listening"
        consecutiveCrashes = 0
        errorCategory = ""
        errorDetail = ""
        return true
    }

    @Synchronized
    fun markError(
        token: Long,
        category: String,
        detail: String,
        isNativeCrash: Boolean = false
    ): Boolean {
        if (token != generation.get()) return false
        state = NexaKwsLifecycleState.ERROR
        errorCategory = category
        errorDetail = detail
        if (isNativeCrash) consecutiveCrashes++
        return true
    }

    @Synchronized
    fun markStopped(): Long {
        state = NexaKwsLifecycleState.STOPPED
        lastStage = "Stopped"
        return generation.incrementAndGet()
    }

    @Synchronized
    fun isAutoRestartBlocked(): Boolean = consecutiveCrashes >= 1
}
