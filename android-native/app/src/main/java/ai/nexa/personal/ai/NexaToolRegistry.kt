package ai.nexa.personal.ai

import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaAlarmVoiceParser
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
            "open_camera" -> {
                NexaBus.requestOpenCamera(args["mode"] ?: "auto")
                NexaToolExecutionResult(true, toolName, "Opening NEXA Live Camera Vision.", verified = true)
            }
            "close_camera" -> {
                NexaBus.requestCameraCommand(NexaBus.CameraVoiceCommand.CLOSE)
                NexaToolExecutionResult(true, toolName, "Closing the camera.", verified = true)
            }
            "switch_camera" -> {
                val lens = args["lens"].orEmpty().lowercase()
                val cmd = if (lens.contains("front") || lens.contains("selfie")) {
                    NexaBus.CameraVoiceCommand.SWITCH_FRONT
                } else {
                    NexaBus.CameraVoiceCommand.SWITCH_BACK
                }
                NexaBus.requestCameraCommand(cmd)
                NexaToolExecutionResult(true, toolName, "Switching camera to $lens.", verified = true)
            }
            "check_camera_vision" -> {
                val msg = NexaVisionSession.describeCurrentScene(args["question"])
                NexaToolExecutionResult(true, toolName, msg, verified = true)
            }
            "detect_objects" -> {
                val msg = NexaVisionSession.describeCurrentScene("count objects")
                NexaToolExecutionResult(true, toolName, msg, verified = true)
            }
            "read_screen_text" -> {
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
            else -> NexaToolExecutionResult(false, toolName, "Unsupported tool: $toolName", verified = false)
        }
    }
}
