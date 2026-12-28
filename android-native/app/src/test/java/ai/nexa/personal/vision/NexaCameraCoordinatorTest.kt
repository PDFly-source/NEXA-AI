package ai.nexa.personal.vision

import ai.nexa.personal.ai.NexaToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaCameraCoordinatorTest {

    @Test
    fun permissionDenialClearsActiveCameraState() {
        NexaCameraSessionCoordinator.resetForTest()
        NexaCameraSessionCoordinator.updatePermission(true)
        NexaCameraSessionCoordinator.updateHardwareCapabilities(
            useFrontCamera = false,
            flashSupported = true,
            minZoom = 1f,
            maxZoom = 4f,
            zoomRatio = 1f,
            minExposure = -2,
            maxExposure = 2,
            exposureIndex = 0,
            visionEngine = "EfficientDet-Lite0"
        )
        assertTrue(NexaCameraSessionCoordinator.state.value.cameraActive)

        NexaCameraSessionCoordinator.updatePermission(false)
        val s = NexaCameraSessionCoordinator.state.value
        assertFalse(s.permissionGranted)
        assertFalse(s.cameraActive)
        assertFalse(s.flashEnabled)
        assertEquals(CameraLifecycleState.PERMISSION_DENIED, s.lifecycleState)
    }

    @Test
    fun duplicateStartReusesSessionTokenWhileActive() {
        NexaCameraSessionCoordinator.resetForTest()
        NexaCameraSessionCoordinator.updatePermission(true)
        val t1 = NexaCameraSessionCoordinator.markSessionStarting("auto")
        NexaCameraSessionCoordinator.updateHardwareCapabilities(
            useFrontCamera = false,
            flashSupported = true,
            minZoom = 1f,
            maxZoom = 3f,
            zoomRatio = 1f,
            minExposure = -2,
            maxExposure = 2,
            exposureIndex = 0,
            visionEngine = "ML Kit"
        )
        val t2 = NexaCameraSessionCoordinator.markSessionStarting("ocr")
        assertEquals(t1, t2)
    }

    @Test
    fun flashZoomAndExposureRespectHardwareCapabilities() {
        NexaCameraSessionCoordinator.resetForTest()
        NexaCameraSessionCoordinator.updatePermission(true)
        NexaCameraSessionCoordinator.updateHardwareCapabilities(
            useFrontCamera = true,
            flashSupported = true, // front camera must still disable flash
            minZoom = 1f,
            maxZoom = 4f,
            zoomRatio = 1f,
            minExposure = -2,
            maxExposure = 2,
            exposureIndex = 0,
            visionEngine = "ML Kit"
        )
        // Front camera rejects flash
        assertFalse(NexaCameraSessionCoordinator.validateFlash(true).ok)

        // Zoom clamps safely to [1f, 4f]
        val zHigh = NexaCameraSessionCoordinator.validateAndSetZoom(10f)
        assertTrue(zHigh.ok)
        assertEquals(4f, zHigh.state.zoomRatio, 0.01f)

        // Exposure clamps safely to [-2, 2]
        val expLow = NexaCameraSessionCoordinator.validateAndSetExposure(-99)
        assertTrue(expLow.ok)
        assertEquals(-2, expLow.state.exposureIndex)
    }

    @Test
    fun frameFreshnessAndCleanupAfterStop() {
        NexaCameraSessionCoordinator.resetForTest()
        NexaCameraSessionCoordinator.updatePermission(true)
        NexaCameraSessionCoordinator.updateHardwareCapabilities(
            useFrontCamera = false,
            flashSupported = true,
            minZoom = 1f,
            maxZoom = 4f,
            zoomRatio = 1f,
            minExposure = -2,
            maxExposure = 2,
            exposureIndex = 0,
            visionEngine = "EfficientDet-Lite0"
        )
        NexaCameraSessionCoordinator.markFrameAnalyzed("EfficientDet-Lite0", nowMs = 1_000L)
        assertTrue(NexaCameraSessionCoordinator.getLatestFrameStatus(nowMs = 5_000L).ok)
        assertFalse(NexaCameraSessionCoordinator.getLatestFrameStatus(nowMs = 20_000L).ok)

        NexaCameraSessionCoordinator.markSessionStopped()
        assertFalse(NexaCameraSessionCoordinator.state.value.frameFresh)
        assertFalse(NexaCameraSessionCoordinator.getLatestFrameStatus(nowMs = 2_000L).ok)
    }

    @Test
    fun allEighteenUnifiedCameraToolsAreRegistered() {
        val required = setOf(
            "camera_get_status", "camera_start", "camera_stop",
            "camera_switch_front", "camera_switch_rear",
            "camera_toggle_flash", "camera_set_flash",
            "camera_zoom_in", "camera_zoom_out", "camera_set_zoom",
            "camera_focus", "camera_set_exposure",
            "camera_capture_photo", "camera_analyze_current_frame",
            "camera_explain_scene", "camera_read_text",
            "camera_detect_objects", "camera_get_latest_frame_status"
        )
        val registered = NexaToolRegistry.tools.map { it.name }.toSet()
        assertTrue("Missing camera tools: ${required - registered}", registered.containsAll(required))
        assertNotNull(NexaToolRegistry.validateArgs("camera_set_zoom", emptyMap()))
        assertNull(NexaToolRegistry.validateArgs("camera_set_zoom", mapOf("ratio" to "2.0")))
    }
}
