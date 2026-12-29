package ai.nexa.personal.vision

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CameraLifecycleState(val label: String) {
    IDLE("Camera idle"),
    STARTING("Camera starting"),
    ACTIVE("Camera active"),
    PAUSED("Camera paused"),
    ANALYZING("Vision analyzing"),
    READY("Vision ready"),
    ERROR("Camera error"),
    PERMISSION_DENIED("Permission denied")
}

sealed class CameraControlCommand {
    data class Start(val mode: String = "auto") : CameraControlCommand()
    data object Stop : CameraControlCommand()
    data object SwitchFront : CameraControlCommand()
    data object SwitchRear : CameraControlCommand()
    data class SetFlash(val enabled: Boolean) : CameraControlCommand()
    data object ToggleFlash : CameraControlCommand()
    data object ZoomIn : CameraControlCommand()
    data object ZoomOut : CameraControlCommand()
    data class SetZoom(val ratio: Float) : CameraControlCommand()
    data object FocusCenter : CameraControlCommand()
    data class SetExposure(val index: Int) : CameraControlCommand()
    data object CapturePhoto : CameraControlCommand()
    data object ExplainScene : CameraControlCommand()
}

data class NexaCameraSessionState(
    val permissionGranted: Boolean = false,
    val cameraActive: Boolean = false,
    val useFrontCamera: Boolean = false,
    val flashSupported: Boolean = false,
    val flashEnabled: Boolean = false,
    val zoomRatio: Float = 1.0f,
    val minZoomRatio: Float = 1.0f,
    val maxZoomRatio: Float = 1.0f,
    val focusState: String = "auto",
    val exposureSupported: Boolean = false,
    val exposureIndex: Int = 0,
    val minExposureIndex: Int = 0,
    val maxExposureIndex: Int = 0,
    val previewActive: Boolean = false,
    val imageCaptureActive: Boolean = false,
    val imageAnalysisActive: Boolean = false,
    val latestFrameTimestampMs: Long = 0L,
    val frameFreshnessMs: Long = 0L,
    val frameFresh: Boolean = false,
    val processingState: String = "idle",
    val lifecycleState: CameraLifecycleState = CameraLifecycleState.IDLE,
    val activeVisionEngine: String = "Offline (ML Kit / EfficientDet-Lite0)",
    val activeMode: String = "auto",
    val lastError: String? = null,
    val sessionToken: Long = 0L
) {
    fun summary(): String {
        if (!permissionGranted) return "Camera permission is not granted."
        if (!cameraActive) return "Camera is currently inactive."
        val lens = if (useFrontCamera) "front" else "rear"
        val flash = if (!flashSupported) "no flash" else if (flashEnabled) "flash ON" else "flash OFF"
        val fresh = if (frameFresh) "fresh frame ready" else "waiting for fresh frame"
        return "Camera active ($lens, $flash, zoom ${"%.1f".format(zoomRatio)}x, $fresh, engine: $activeVisionEngine)."
    }
}

data class CameraCapabilityResult(
    val ok: Boolean,
    val message: String,
    val state: NexaCameraSessionState
)

/**
 * Single authoritative coordinator for CameraX + NEXA Live Vision session state,
 * hardware capability checks, duplicate-binding prevention, and command dispatch.
 */
object NexaCameraSessionCoordinator {
    const val FRAME_FRESHNESS_LIMIT_MS = 15_000L

    private val _state = MutableStateFlow(NexaCameraSessionState())
    val state: StateFlow<NexaCameraSessionState> = _state.asStateFlow()

    private val _pendingCommand = MutableStateFlow<CameraControlCommand?>(null)
    val pendingCommand: StateFlow<CameraControlCommand?> = _pendingCommand.asStateFlow()

    fun updatePermission(granted: Boolean) {
        val current = _state.value
        _state.value = if (granted) {
            current.copy(
                permissionGranted = true,
                lifecycleState = if (current.cameraActive) current.lifecycleState else CameraLifecycleState.IDLE,
                lastError = if (current.lifecycleState == CameraLifecycleState.PERMISSION_DENIED) null else current.lastError
            )
        } else {
            current.copy(
                permissionGranted = false,
                cameraActive = false,
                previewActive = false,
                imageCaptureActive = false,
                imageAnalysisActive = false,
                flashEnabled = false,
                frameFresh = false,
                latestFrameTimestampMs = 0L,
                lifecycleState = CameraLifecycleState.PERMISSION_DENIED,
                lastError = "Camera permission denied."
            )
        }
    }

    /** Prevents duplicate CameraX bindings by assigning a monotonic session token. */
    fun markSessionStarting(mode: String = "auto"): Long {
        val current = _state.value
        val nextToken = if (current.cameraActive && current.sessionToken > 0L) {
            current.sessionToken
        } else {
            current.sessionToken + 1L
        }
        _state.value = current.copy(
            activeMode = mode,
            lifecycleState = CameraLifecycleState.STARTING,
            processingState = "starting",
            lastError = null,
            sessionToken = nextToken
        )
        return nextToken
    }

    fun updateHardwareCapabilities(
        useFrontCamera: Boolean,
        flashSupported: Boolean,
        minZoom: Float,
        maxZoom: Float,
        zoomRatio: Float,
        minExposure: Int,
        maxExposure: Int,
        exposureIndex: Int,
        visionEngine: String
    ) {
        val safeMinZoom = minZoom.coerceAtLeast(0.5f)
        val safeMaxZoom = maxZoom.coerceAtLeast(safeMinZoom)
        val safeFlash = flashSupported && !useFrontCamera
        val exposureSupported = maxExposure > minExposure
        _state.value = _state.value.copy(
            cameraActive = true,
            previewActive = true,
            imageCaptureActive = true,
            imageAnalysisActive = true,
            useFrontCamera = useFrontCamera,
            flashSupported = safeFlash,
            flashEnabled = if (safeFlash) _state.value.flashEnabled else false,
            minZoomRatio = safeMinZoom,
            maxZoomRatio = safeMaxZoom,
            zoomRatio = zoomRatio.coerceIn(safeMinZoom, safeMaxZoom),
            exposureSupported = exposureSupported,
            minExposureIndex = minExposure,
            maxExposureIndex = maxExposure,
            exposureIndex = if (exposureSupported) exposureIndex.coerceIn(minExposure, maxExposure) else 0,
            activeVisionEngine = visionEngine,
            lifecycleState = CameraLifecycleState.ACTIVE,
            processingState = "ready",
            lastError = null
        )
    }

    fun markFrameAnalyzed(engineName: String, nowMs: Long = System.currentTimeMillis()) {
        val current = _state.value
        if (!current.cameraActive) return
        _state.value = current.copy(
            latestFrameTimestampMs = nowMs,
            frameFreshnessMs = 0L,
            frameFresh = true,
            activeVisionEngine = engineName,
            lifecycleState = CameraLifecycleState.READY,
            processingState = "ready"
        )
    }

    fun markAnalyzing(engineName: String? = null) {
        val current = _state.value
        if (!current.cameraActive) return
        _state.value = current.copy(
            lifecycleState = CameraLifecycleState.ANALYZING,
            processingState = "analyzing",
            activeVisionEngine = engineName ?: current.activeVisionEngine
        )
    }

    fun markPaused() {
        val current = _state.value
        _state.value = current.copy(
            previewActive = false,
            imageAnalysisActive = false,
            lifecycleState = CameraLifecycleState.PAUSED,
            processingState = "paused"
        )
    }

    fun markError(message: String) {
        _state.value = _state.value.copy(
            lifecycleState = CameraLifecycleState.ERROR,
            processingState = "error",
            lastError = message.take(300)
        )
    }

    fun markSessionStopped() {
        val current = _state.value
        _state.value = current.copy(
            cameraActive = false,
            previewActive = false,
            imageCaptureActive = false,
            imageAnalysisActive = false,
            flashEnabled = false,
            latestFrameTimestampMs = 0L,
            frameFreshnessMs = 0L,
            frameFresh = false,
            focusState = "auto",
            processingState = "idle",
            lifecycleState = if (current.permissionGranted) CameraLifecycleState.IDLE else CameraLifecycleState.PERMISSION_DENIED
        )
    }

    fun getLatestFrameStatus(nowMs: Long = System.currentTimeMillis()): CameraCapabilityResult {
        val current = _state.value
        if (!current.cameraActive || current.latestFrameTimestampMs <= 0L) {
            return CameraCapabilityResult(false, "No fresh camera frame is available.", current.copy(frameFresh = false))
        }
        val age = (nowMs - current.latestFrameTimestampMs).coerceAtLeast(0L)
        val fresh = age <= FRAME_FRESHNESS_LIMIT_MS
        val updated = current.copy(frameFreshnessMs = age, frameFresh = fresh)
        _state.value = updated
        return if (fresh) {
            CameraCapabilityResult(true, "Fresh frame available (${age}ms old, engine: ${updated.activeVisionEngine}).", updated)
        } else {
            CameraCapabilityResult(false, "Camera frame is stale (${age / 1000}s old). Point camera steadily to refresh.", updated)
        }
    }

    fun validateFlash(enabled: Boolean): CameraCapabilityResult {
        val current = _state.value
        if (!current.permissionGranted) {
            return CameraCapabilityResult(false, "Camera permission is required before controlling flash.", current)
        }
        if (!current.cameraActive) {
            return CameraCapabilityResult(false, "Camera is not active. Turn on the camera first.", current)
        }
        if (current.useFrontCamera || !current.flashSupported) {
            return CameraCapabilityResult(false, "Flash is not supported on the current camera lens.", current)
        }
        val updated = current.copy(flashEnabled = enabled)
        _state.value = updated
        dispatch(CameraControlCommand.SetFlash(enabled))
        return CameraCapabilityResult(true, if (enabled) "Flash turned on." else "Flash turned off.", updated)
    }

    fun validateAndSetZoom(targetRatio: Float): CameraCapabilityResult {
        val current = _state.value
        if (!current.cameraActive) {
            return CameraCapabilityResult(false, "Camera is not active. Turn on the camera first.", current)
        }
        if (current.maxZoomRatio <= current.minZoomRatio) {
            return CameraCapabilityResult(false, "Zoom is not supported on this camera lens.", current)
        }
        val clamped = targetRatio.coerceIn(current.minZoomRatio, current.maxZoomRatio)
        val updated = current.copy(zoomRatio = clamped)
        _state.value = updated
        dispatch(CameraControlCommand.SetZoom(clamped))
        return CameraCapabilityResult(true, "Zoom set to ${"%.1f".format(clamped)}x.", updated)
    }

    fun validateAndSetExposure(targetIndex: Int): CameraCapabilityResult {
        val current = _state.value
        if (!current.cameraActive) {
            return CameraCapabilityResult(false, "Camera is not active. Turn on the camera first.", current)
        }
        if (!current.exposureSupported) {
            return CameraCapabilityResult(false, "Exposure control is not supported on this camera lens.", current)
        }
        val clamped = targetIndex.coerceIn(current.minExposureIndex, current.maxExposureIndex)
        val updated = current.copy(exposureIndex = clamped)
        _state.value = updated
        dispatch(CameraControlCommand.SetExposure(clamped))
        return CameraCapabilityResult(true, "Exposure set to $clamped.", updated)
    }

    fun updateFocusState(stateLabel: String) {
        _state.value = _state.value.copy(focusState = stateLabel)
    }

    fun dispatch(command: CameraControlCommand) {
        _pendingCommand.value = command
    }

    fun consumeCommand() {
        _pendingCommand.value = null
    }

    fun resetForTest() {
        _pendingCommand.value = null
        _state.value = NexaCameraSessionState()
    }
}
