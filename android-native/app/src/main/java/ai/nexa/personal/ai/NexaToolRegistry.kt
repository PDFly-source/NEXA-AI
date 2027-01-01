package ai.nexa.personal.ai

import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaAlarmVoiceParser
import ai.nexa.personal.vision.CameraControlCommand
import ai.nexa.personal.vision.NexaCameraSessionCoordinator
import ai.nexa.personal.vision.NexaVisionSession
import android.content.Context
import org.json.JSONObject

data class NexaToolDescriptor(
    val name: String,
    val description: String,
    val requiredArgs: List<String> = emptyList(),
    val requiresPermission: String? = null,
    val requiresConfirmation: Boolean = false
)

data class NexaToolExecutionResult(
    val ok: Boolean,
    val tool: String,
    val message: String,
    val verified: Boolean = false
)

/**
 * Shared native Tool Registry connecting Voice, Text, Local Brain, and Gemini tool calls
 * to the single underlying NEXA native engines with validation and verification.
 */
object NexaToolRegistry {

    val tools: List<NexaToolDescriptor> = listOf(
        // Unified CameraX + Live Vision tools (Phase 3)
        NexaToolDescriptor("camera_get_status", "Get authoritative CameraX session status and hardware capabilities."),
        NexaToolDescriptor("camera_start", "Start NEXA Live Camera Vision with permission check.", requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_stop", "Stop CameraX preview/analysis and release frame buffers."),
        NexaToolDescriptor("camera_switch_front", "Switch active CameraX session to the front lens.", requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_switch_rear", "Switch active CameraX session to the rear lens.", requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_toggle_flash", "Toggle rear camera flash/torch if hardware supports it.", requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_set_flash", "Set rear camera flash/torch explicitly (on/off).", listOf("enabled"), requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_zoom_in", "Zoom in within hardware-supported zoom range.", requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_zoom_out", "Zoom out within hardware-supported zoom range.", requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_set_zoom", "Set exact zoom ratio clamped to hardware limits.", listOf("ratio"), requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_focus", "Trigger center autofocus/metering on active CameraX session.", requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_set_exposure", "Set exposure compensation index within supported hardware range.", listOf("index"), requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_capture_photo", "Capture a real photo frame via CameraX ImageCapture.", requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_analyze_current_frame", "Analyze the freshest valid camera frame.", requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_explain_scene", "Explain the current scene using fresh frame detections/OCR or Gemini Vision (when authorized).", requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_read_text", "Read visible text via offline ML Kit OCR from the current frame.", requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_detect_objects", "List objects detected in the active camera frame.", requiresPermission = "CAMERA"),
        NexaToolDescriptor("camera_get_latest_frame_status", "Inspect latest frame timestamp and freshness status."),
        // Legacy / shared assistant tool aliases
        NexaToolDescriptor("open_camera", "Open NEXA Live Camera Vision.", requiresPermission = "CAMERA"),
        NexaToolDescriptor("close_camera", "Close active camera session."),
        NexaToolDescriptor("switch_camera", "Switch between front and back camera.", listOf("lens"), requiresPermission = "CAMERA"),
        NexaToolDescriptor("check_camera_vision", "Answer a question from the live camera frame.", listOf("question"), requiresPermission = "CAMERA"),
        NexaToolDescriptor("read_screen_text", "Read visible text via OCR or accessibility."),
        NexaToolDescriptor("detect_objects", "List objects detected in the active camera frame.", requiresPermission = "CAMERA"),
        NexaToolDescriptor("create_alarm", "Create a native Android alarm.", listOf("command")),
        NexaToolDescriptor("cancel_alarm", "Cancel a scheduled alarm.", listOf("id")),
        NexaToolDescriptor("list_alarms", "List scheduled alarms."),
        NexaToolDescriptor("create_reminder", "Create a persistent reminder.", listOf("command")),
        NexaToolDescriptor("update_reminder", "Update a scheduled reminder.", listOf("command")),
        NexaToolDescriptor("delete_reminder", "Delete a scheduled reminder.", listOf("id")),
        NexaToolDescriptor("list_reminders", "List scheduled reminders."),
        NexaToolDescriptor("calendar_create", "Create a Calendar event with linked reminder/alarm.", listOf("command"), requiresPermission = "WRITE_CALENDAR"),
        NexaToolDescriptor("calendar_list", "List today's or upcoming Calendar events.", requiresPermission = "READ_CALENDAR"),
        NexaToolDescriptor("calendar_next", "Get the next upcoming Calendar event.", requiresPermission = "READ_CALENDAR"),
        NexaToolDescriptor("calendar_delete", "Cancel/delete a Calendar event and its linked reminder.", listOf("command"), requiresPermission = "WRITE_CALENDAR"),
        NexaToolDescriptor("create_timer", "Start a persistent countdown timer.", listOf("command")),
        NexaToolDescriptor("cancel_timer", "Cancel an active timer."),
        NexaToolDescriptor("open_app", "Open an installed app by name.", listOf("app_name")),
        NexaToolDescriptor("search_memory", "Search local encrypted memory.", listOf("query")),
        NexaToolDescriptor("save_memory", "Save a user-approved fact into local memory.", listOf("name", "value"), requiresConfirmation = true)
    )

    private val byName = tools.associateBy { it.name }

    fun validateArgs(toolName: String, args: Map<String, String>): String? {
        val descriptor = byName[toolName] ?: return "Unknown tool: $toolName"
        for (req in descriptor.requiredArgs) {
            if (args[req].isNullOrBlank()) {
                return "Missing required argument '$req' for tool '$toolName'."
            }
        }
        return null
    }

    fun execute(context: Context, toolName: String, args: Map<String, String>): NexaToolExecutionResult {
        validateArgs(toolName, args)?.let { error ->
            return NexaToolExecutionResult(ok = false, tool = toolName, message = error, verified = false)
        }
        return when (toolName) {
            "camera_get_status" -> {
                NexaToolExecutionResult(true, toolName, NexaCameraSessionCoordinator.state.value.summary(), verified = true)
            }
            "camera_start", "open_camera" -> {
                val mode = args["mode"] ?: "auto"
                if (!NexaCameraSessionCoordinator.state.value.cameraActive) {
                    NexaCameraSessionCoordinator.markSessionStarting(mode)
                    NexaBus.requestOpenCamera(mode)
                    NexaToolExecutionResult(true, toolName, "Opening NEXA Live Camera Vision ($mode).", verified = true)
                } else {
                    NexaToolExecutionResult(true, toolName, "Camera is already active. ${NexaCameraSessionCoordinator.state.value.summary()}", verified = true)
                }
            }
            "camera_stop", "close_camera" -> {
                NexaCameraSessionCoordinator.dispatch(CameraControlCommand.Stop)
                NexaBus.requestCameraCommand(NexaBus.CameraVoiceCommand.CLOSE)
                NexaToolExecutionResult(true, toolName, "Closing the camera and releasing resources.", verified = true)
            }
            "camera_switch_front" -> {
                NexaCameraSessionCoordinator.dispatch(CameraControlCommand.SwitchFront)
                NexaBus.requestCameraCommand(NexaBus.CameraVoiceCommand.SWITCH_FRONT)
                NexaToolExecutionResult(true, toolName, "Switching to the front camera.", verified = true)
            }
            "camera_switch_rear" -> {
                NexaCameraSessionCoordinator.dispatch(CameraControlCommand.SwitchRear)
                NexaBus.requestCameraCommand(NexaBus.CameraVoiceCommand.SWITCH_BACK)
                NexaToolExecutionResult(true, toolName, "Switching to the rear camera.", verified = true)
            }
            "switch_camera" -> {
                val lens = args["lens"].orEmpty().lowercase()
                val front = lens.contains("front") || lens.contains("selfie")
                NexaCameraSessionCoordinator.dispatch(if (front) CameraControlCommand.SwitchFront else CameraControlCommand.SwitchRear)
                NexaBus.requestCameraCommand(if (front) NexaBus.CameraVoiceCommand.SWITCH_FRONT else NexaBus.CameraVoiceCommand.SWITCH_BACK)
                NexaToolExecutionResult(true, toolName, "Switching camera to ${if (front) "front" else "rear"}.", verified = true)
            }
            "camera_toggle_flash" -> {
                val next = !NexaCameraSessionCoordinator.state.value.flashEnabled
                val res = NexaCameraSessionCoordinator.validateFlash(next)
                if (res.ok) NexaBus.requestCameraCommand(if (next) NexaBus.CameraVoiceCommand.TORCH_ON else NexaBus.CameraVoiceCommand.TORCH_OFF)
                NexaToolExecutionResult(res.ok, toolName, res.message, verified = res.ok)
            }
            "camera_set_flash" -> {
                val enabled = args["enabled"].equals("true", true) || args["enabled"].equals("on", true)
                val res = NexaCameraSessionCoordinator.validateFlash(enabled)
                if (res.ok) NexaBus.requestCameraCommand(if (enabled) NexaBus.CameraVoiceCommand.TORCH_ON else NexaBus.CameraVoiceCommand.TORCH_OFF)
                NexaToolExecutionResult(res.ok, toolName, res.message, verified = res.ok)
            }
            "camera_zoom_in" -> {
                val cur = NexaCameraSessionCoordinator.state.value.zoomRatio
                val res = NexaCameraSessionCoordinator.validateAndSetZoom(cur * 1.5f)
                if (res.ok) NexaBus.requestCameraCommand(NexaBus.CameraVoiceCommand.ZOOM_IN)
                NexaToolExecutionResult(res.ok, toolName, res.message, verified = res.ok)
            }
            "camera_zoom_out" -> {
                val cur = NexaCameraSessionCoordinator.state.value.zoomRatio
                val res = NexaCameraSessionCoordinator.validateAndSetZoom(cur / 1.5f)
                if (res.ok) NexaBus.requestCameraCommand(NexaBus.CameraVoiceCommand.ZOOM_OUT)
                NexaToolExecutionResult(res.ok, toolName, res.message, verified = res.ok)
            }
            "camera_set_zoom" -> {
                val ratio = args["ratio"]?.toFloatOrNull()
                    ?: return NexaToolExecutionResult(false, toolName, "Invalid zoom ratio '${args["ratio"]}'.", verified = false)
                val res = NexaCameraSessionCoordinator.validateAndSetZoom(ratio)
                NexaToolExecutionResult(res.ok, toolName, res.message, verified = res.ok)
            }
            "camera_focus" -> {
                if (!NexaCameraSessionCoordinator.state.value.cameraActive) {
                    return NexaToolExecutionResult(false, toolName, "Camera is not active.", verified = false)
                }
                NexaCameraSessionCoordinator.updateFocusState("focusing")
                NexaCameraSessionCoordinator.dispatch(CameraControlCommand.FocusCenter)
                NexaToolExecutionResult(true, toolName, "Focusing camera on center.", verified = true)
            }
            "camera_set_exposure" -> {
                val index = args["index"]?.toIntOrNull()
                    ?: return NexaToolExecutionResult(false, toolName, "Invalid exposure index '${args["index"]}'.", verified = false)
                val res = NexaCameraSessionCoordinator.validateAndSetExposure(index)
                NexaToolExecutionResult(res.ok, toolName, res.message, verified = res.ok)
            }
            "camera_capture_photo" -> {
                if (!NexaCameraSessionCoordinator.state.value.cameraActive) {
                    return NexaToolExecutionResult(false, toolName, "Camera is not active. Turn on the camera first.", verified = false)
                }
                NexaCameraSessionCoordinator.dispatch(CameraControlCommand.CapturePhoto)
                NexaBus.requestCameraCommand(NexaBus.CameraVoiceCommand.CAPTURE)
                NexaToolExecutionResult(true, toolName, "Capturing a photo via CameraX ImageCapture.", verified = true)
            }
            "camera_get_latest_frame_status" -> {
                val res = NexaCameraSessionCoordinator.getLatestFrameStatus()
                NexaToolExecutionResult(res.ok, toolName, res.message, verified = true)
            }
            "camera_analyze_current_frame", "camera_explain_scene" -> {
                val fresh = NexaCameraSessionCoordinator.getLatestFrameStatus()
                if (!fresh.ok) {
                    return NexaToolExecutionResult(false, toolName, fresh.message, verified = false)
                }
                NexaCameraSessionCoordinator.dispatch(CameraControlCommand.ExplainScene)
                val msg = NexaVisionSession.describeCurrentScene(args["question"] ?: "explain the scene")
                NexaToolExecutionResult(true, toolName, msg, verified = true)
            }
            "check_camera_vision" -> {
                val msg = NexaVisionSession.describeCurrentScene(args["question"])
                NexaToolExecutionResult(true, toolName, msg, verified = true)
            }
            "camera_detect_objects", "detect_objects" -> {
                val msg = NexaVisionSession.describeCurrentScene("count objects")
                NexaToolExecutionResult(true, toolName, msg, verified = true)
            }
            "camera_read_text", "read_screen_text" -> {
                val msg = NexaVisionSession.describeCurrentScene("read text")
                NexaToolExecutionResult(true, toolName, msg, verified = true)
            }
            "create_alarm", "create_reminder", "update_reminder", "create_timer" -> {
                val cmd = args["command"].orEmpty()
                val reply = NexaRouter.route(context, cmd)
                    ?: NexaAlarmVoiceParser.handle(context, cmd)
                    ?: "Could not parse schedule command: $cmd"
                val ok = !reply.startsWith("Could not", true) && !reply.startsWith("What ", true)
                NexaToolExecutionResult(ok, toolName, reply, verified = ok)
            }
            "cancel_alarm", "delete_reminder" -> {
                val id = args["id"].orEmpty()
                val cancelled = NexaAlarmEngine.cancel(context, id)
                NexaToolExecutionResult(
                    ok = cancelled,
                    tool = toolName,
                    message = if (cancelled) "Cancelled item $id." else "Item $id not found.",
                    verified = cancelled
                )
            }
            "cancel_timer" -> {
                val reply = NexaRouter.route(context, "stop timer") ?: "No active timer is running."
                NexaToolExecutionResult(!reply.startsWith("No active", true), toolName, reply, verified = true)
            }
            "list_alarms", "list_reminders" -> {
                val all = NexaAlarmStore.listAll()
                val msg = if (all.isEmpty()) "No scheduled items." else "${all.size} scheduled item(s) found."
                NexaToolExecutionResult(true, toolName, msg, verified = true)
            }
            "open_app" -> {
                val msg = NexaTools.execute(context, NexaTools.OPEN_APP, JSONObject().put("app_name", args["app_name"]))
                NexaToolExecutionResult(!msg.startsWith("Could not", true), toolName, msg, verified = true)
            }
            "search_memory" -> {
                val msg = NexaTools.execute(context, NexaTools.RECALL, JSONObject().put("name", args["query"]))
                NexaToolExecutionResult(true, toolName, msg, verified = true)
            }
            "save_memory" -> {
                val msg = NexaTools.execute(
                    context,
                    NexaTools.REMEMBER,
                    JSONObject().put("name", args["name"]).put("value", args["value"])
                )
                NexaToolExecutionResult(true, toolName, msg, verified = true)
            }
            "calendar_create" -> {
                val res = ai.nexa.personal.power.NexaCalendarEngine.handleVoiceCommand(
                    context,
                    args["command"].orEmpty(),
                    confirmed = args["confirmed"] == "true"
                )
                NexaToolExecutionResult(res.ok, toolName, res.message, verified = res.verified)
            }
            "calendar_list" -> {
                val res = ai.nexa.personal.power.NexaCalendarEngine.listTodayEvents(context)
                NexaToolExecutionResult(res.ok, toolName, res.message, verified = res.verified)
            }
            "calendar_next" -> {
                val res = ai.nexa.personal.power.NexaCalendarEngine.getNextEvent(context)
                NexaToolExecutionResult(res.ok, toolName, res.message, verified = res.verified)
            }
            "calendar_delete" -> {
                val res = ai.nexa.personal.power.NexaCalendarEngine.cancelEventByQuery(context, args["command"].orEmpty())
                NexaToolExecutionResult(res.ok, toolName, res.message, verified = res.verified)
            }
            else -> NexaToolExecutionResult(false, toolName, "Unsupported tool: $toolName", verified = false)
        }
    }
}
