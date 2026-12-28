package ai.nexa.personal.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaCameraRoutingRegressionTest {

    @Test
    fun openAppInterceptsAllOrdinaryCameraRequests() {
        assertTrue(NexaTools.shouldInterceptCameraApp("camera"))
        assertTrue(NexaTools.shouldInterceptCameraApp("Camera"))
        assertTrue(NexaTools.shouldInterceptCameraApp("my camera"))
        assertTrue(NexaTools.shouldInterceptCameraApp("nexa camera"))
        assertTrue(NexaTools.shouldInterceptCameraApp("camera app"))
        assertTrue(NexaTools.shouldInterceptCameraApp("cam"))
    }

    @Test
    fun openAppAllowsExplicitSystemCameraAndOtherApps() {
        assertFalse(NexaTools.shouldInterceptCameraApp("system camera"))
        assertFalse(NexaTools.shouldInterceptCameraApp("default camera"))
        assertFalse(NexaTools.shouldInterceptCameraApp("stock camera"))
        assertFalse(NexaTools.shouldInterceptCameraApp("phone camera app"))
        assertFalse(NexaTools.shouldInterceptCameraApp("whatsapp"))
        assertFalse(NexaTools.shouldInterceptCameraApp("youtube"))
    }

    @Test
    fun geminiLiveToolsListIncludesInternalCameraAndVisionTools() {
        val names = NexaTools.names()
        assertTrue("Missing open_nexa_camera", names.contains(NexaTools.OPEN_NEXA_CAMERA))
        assertTrue("Missing ask_live_camera_vision", names.contains(NexaTools.ASK_LIVE_CAMERA_VISION))
        assertTrue("Missing camera_control", names.contains(NexaTools.CAMERA_CONTROL))
    }
}
