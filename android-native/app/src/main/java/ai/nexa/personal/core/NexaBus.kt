package ai.nexa.personal.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The one state machine every surface reads.
 *
 * PASSIVE_WAKE -> WAKE_DETECTED -> HANDOFF_150MS -> ACTIVE_LISTENING ->
 * THINKING_OR_EXECUTING -> SPEAKING_WITH_BARGE_IN -> FOLLOWUP_4S -> TEARDOWN_TO_WAKE
 */
enum class NexaState {
    PASSIVE_WAKE,
    WAKE_DETECTED,
    HANDOFF_150MS,
    ACTIVE_LISTENING,
    THINKING_OR_EXECUTING,
    SPEAKING_WITH_BARGE_IN,
    FOLLOWUP_4S,
    TEARDOWN_TO_WAKE;

    val label: String
        get() = when (this) {
            PASSIVE_WAKE -> "Listening for \"Hey NEXA\""
            WAKE_DETECTED -> "Hey NEXA"
            HANDOFF_150MS -> "One moment"
            ACTIVE_LISTENING -> "Listening"
            THINKING_OR_EXECUTING -> "Working on it"
            SPEAKING_WITH_BARGE_IN -> "Speaking"
            FOLLOWUP_4S -> "Listening"
            TEARDOWN_TO_WAKE -> "Closing"
        }
}

data class NexaMessage(
    val from: String,
    val text: String,
    val at: Long = System.currentTimeMillis()
)

/**
 * A single in-process bus: the wake service writes, the Compose UI and the floating bubble
 * read. No binder, no polling, no WebView.
 */
object NexaBus {
    private val _state = MutableStateFlow(NexaState.PASSIVE_WAKE)
    val state: StateFlow<NexaState> = _state.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _status = MutableStateFlow("Tap the mic to start")
    val status: StateFlow<String> = _status.asStateFlow()

    // Ephemeral transcript preview for the optional "Show what NEXA heard" setting.
    private val _recognizedSpeech = MutableStateFlow("")
    val recognizedSpeech: StateFlow<String> = _recognizedSpeech.asStateFlow()

    private val _messages = MutableStateFlow<List<NexaMessage>>(emptyList())
    val messages: StateFlow<List<NexaMessage>> = _messages.asStateFlow()

    private val _muted = MutableStateFlow(false)
    val muted: StateFlow<Boolean> = _muted.asStateFlow()

    private val _executing = MutableStateFlow(false)
    val executing: StateFlow<Boolean> = _executing.asStateFlow()

    private val _wakeRunning = MutableStateFlow(false)
    val wakeRunning: StateFlow<Boolean> = _wakeRunning.asStateFlow()

    private val _kwsDiagnostics = MutableStateFlow(ai.nexa.personal.service.NexaKwsRuntimeDiagnostics())
    val kwsDiagnostics: StateFlow<ai.nexa.personal.service.NexaKwsRuntimeDiagnostics> = _kwsDiagnostics.asStateFlow()

    private val _kwsTestActive = MutableStateFlow(false)
    val kwsTestActive: StateFlow<Boolean> = _kwsTestActive.asStateFlow()

    private val _kwsTestDetectedAt = MutableStateFlow(0L)
    val kwsTestDetectedAt: StateFlow<Long> = _kwsTestDetectedAt.asStateFlow()

    data class NexaKwsTelemetry(
        val micFrames: Long = 0L,
        val remoteFrames: Long = 0L,
        val decodeCount: Long = 0L,
        val lastRms: Float = 0f,
        val peakRms: Float = 0f,
        val lastKeyword: String = "",
        val audioSourceLabel: String = "MIC",
        val lastDetectionAtMs: Long = 0L
    )

    private val _kwsTelemetry = MutableStateFlow(NexaKwsTelemetry())
    val kwsTelemetry: StateFlow<NexaKwsTelemetry> = _kwsTelemetry.asStateFlow()

    // A model/tool can ask the orb to react without ending the live voice session.
    private val _orbReaction = MutableStateFlow("")
    val orbReaction: StateFlow<String> = _orbReaction.asStateFlow()

    // In-app live CameraX vision open trigger ("yolo" | "ocr" | "qr" | "auto").
    private val _cameraOpenRequest = MutableStateFlow<String?>(null)
    val cameraOpenRequest: StateFlow<String?> = _cameraOpenRequest.asStateFlow()

    // Voice-driven live CameraX actions while camera is open.
    enum class CameraVoiceCommand {
        SWITCH_FRONT, SWITCH_BACK, CAPTURE, TORCH_ON, TORCH_OFF, ZOOM_IN, ZOOM_OUT, CLOSE
    }
    private val _cameraCommand = MutableStateFlow<CameraVoiceCommand?>(null)
    val cameraCommand: StateFlow<CameraVoiceCommand?> = _cameraCommand.asStateFlow()

    // Notification tap deep-link trigger (e.g. "nexa://ota", "nexa://settings", "nexa://reminders").
    private val _deepLinkRequest = MutableStateFlow<String?>(null)
    val deepLinkRequest: StateFlow<String?> = _deepLinkRequest.asStateFlow()

    // In-app native SAF document picker & Photo Picker triggers ("document" | "photo").
    private val _pickerRequest = MutableStateFlow<String?>(null)
    val pickerRequest: StateFlow<String?> = _pickerRequest.asStateFlow()

    val sessionActive: Boolean
        get() = _state.value != NexaState.PASSIVE_WAKE

    fun setState(state: NexaState) {
        _state.value = state
        if (state != NexaState.SPEAKING_WITH_BARGE_IN) _amplitude.value = 0f
    }

    fun setAmplitude(value: Float) {
        _amplitude.value = value.coerceIn(0f, 1f)
    }

    fun setStatus(text: String) {
        _status.value = text
    }

    fun setRecognizedSpeech(text: String) {
        _recognizedSpeech.value = text.take(240)
    }

    fun clearRecognizedSpeech() {
        _recognizedSpeech.value = ""
    }

    fun setMuted(value: Boolean) {
        _muted.value = value
    }

    fun setExecuting(value: Boolean) {
        _executing.value = value
    }

    fun setWakeRunning(value: Boolean) {
        _wakeRunning.value = value
    }

    enum class NexaTaskOutcome { NONE, SUCCESS, FAILED }

    private val _taskOutcome = MutableStateFlow(NexaTaskOutcome.NONE)
    val taskOutcome: StateFlow<NexaTaskOutcome> = _taskOutcome.asStateFlow()

    fun reportTaskOutcome(success: Boolean) {
        _taskOutcome.value = if (success) NexaTaskOutcome.SUCCESS else NexaTaskOutcome.FAILED
    }

    fun clearTaskOutcome() {
        _taskOutcome.value = NexaTaskOutcome.NONE
    }

    fun showOrbReaction(payload: String) {
        _orbReaction.value = payload.take(240)
    }

    fun clearOrbReaction() {
        _orbReaction.value = ""
    }

    fun requestOpenCamera(mode: String = "auto") {
        _cameraOpenRequest.value = mode
    }

    fun consumeCameraOpenRequest() {
        _cameraOpenRequest.value = null
    }

    fun requestCameraCommand(command: CameraVoiceCommand) {
        _cameraCommand.value = command
    }

    fun consumeCameraCommand() {
        _cameraCommand.value = null
    }

    fun requestDeepLink(link: String?) {
        if (!link.isNullOrBlank()) {
            _deepLinkRequest.value = link.trim().take(200)
        }
    }

    fun consumeDeepLinkRequest() {
        _deepLinkRequest.value = null
    }

    fun requestPicker(kind: String) {
        _pickerRequest.value = kind
    }

    fun consumePickerRequest() {
        _pickerRequest.value = null
    }

    fun add(message: NexaMessage) {
        _messages.value = (_messages.value + message).takeLast(200)
    }

    fun add(owner: String, nexa: String) {
        add(NexaMessage("owner", owner))
        add(NexaMessage("nexa", nexa))
    }

    fun clear() {
        _messages.value = emptyList()
    }

    data class PendingGoogleSearchCard(
        val query: String,
        val searchUrl: String,
        val reason: String
    )

    private val _pendingGoogleSearch = MutableStateFlow<PendingGoogleSearchCard?>(null)
    val pendingGoogleSearch: StateFlow<PendingGoogleSearchCard?> = _pendingGoogleSearch.asStateFlow()

    fun setPendingGoogleSearch(card: PendingGoogleSearchCard) {
        _pendingGoogleSearch.value = card
    }

    fun clearPendingGoogleSearch() {
        _pendingGoogleSearch.value = null
    }

    fun setKwsDiagnostics(diagnostics: ai.nexa.personal.service.NexaKwsRuntimeDiagnostics) {
        _kwsDiagnostics.value = diagnostics
    }

    fun setKwsTestActive(active: Boolean) {
        _kwsTestActive.value = active
    }

    fun recordKwsTestDetected() {
        _kwsTestActive.value = false
        _kwsTestDetectedAt.value = System.currentTimeMillis()
    }

    fun updateKwsTelemetry(transform: (NexaKwsTelemetry) -> NexaKwsTelemetry) {
        _kwsTelemetry.value = transform(_kwsTelemetry.value)
    }
}
