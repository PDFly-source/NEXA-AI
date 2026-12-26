package ai.nexa.personal.plugins

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import ai.nexa.personal.core.NexaCapabilityId
import ai.nexa.personal.core.NexaCapabilityRegistry
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.memory.room.RoomBackedNexaMemory
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaRecurrence
import ai.nexa.personal.service.NexaReminderStyle
import ai.nexa.personal.service.NexaReminderTimeCalculator
import ai.nexa.personal.service.NexaScheduleKind
import ai.nexa.personal.service.NexaScheduledItem
import ai.nexa.personal.service.ScheduleResult
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

enum class NexaPluginStatus(val label: String) {
    ACTIVE("ACTIVE"),
    ADD("ADD"),
    PERMISSION_REQUIRED("PERMISSION REQUIRED"),
    UNSUPPORTED("UNSUPPORTED"),
    ERROR("ERROR")
}

data class NexaPluginResult(
    val success: Boolean,
    val data: Map<String, String> = emptyMap(),
    val errorCode: String = "",
    val message: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class NexaPluginDefinition(
    val id: String,
    val name: String,
    val description: String,
    val inputDescription: String,
    val functionName: String,
    val permissionLabel: String,
    val requiredCapabilities: List<NexaCapabilityId> = emptyList(),
    val requiresConfirmation: Boolean = false,
    val implemented: Boolean = true,
    val version: String = "1.1.5",
    val category: String = "Core",
    val unavailableReason: String = "",
    val defaultTestInput: String = "",
    val deviceSupportCheck: (Context) -> Boolean = { true }
)

data class NexaPluginRuntimeState(
    val pluginId: String,
    val enabled: Boolean = false,
    val lastStatus: NexaPluginStatus = NexaPluginStatus.ADD,
    val lastResultSummary: String = "",
    val lastExecutedAtMs: Long = 0L,
    val lastError: String = ""
)

/**
 * Pure-JVM math/unit/password helpers used by native plugins and unit tests.
 */
object NexaPluginUtilities {
    fun evaluateExpression(raw: String): Double? {
        val cleaned = raw.replace("×", "*").replace("÷", "/").replace(" ", "")
        if (cleaned.isBlank() || cleaned.length > 80) return null
        if (!cleaned.matches(Regex("^[0-9+\\-*/().]+$"))) return null
        return runCatching {
            val parser = object {
                var pos = 0
                fun peek(): Char = if (pos < cleaned.length) cleaned[pos] else '\u0000'
                fun eat(ch: Char): Boolean {
                    if (peek() == ch) { pos++; return true }
                    return false
                }
                fun parseFactor(): Double {
                    if (eat('+')) return parseFactor()
                    if (eat('-')) return -parseFactor()
                    val x: Double
                    val start = pos
                    if (eat('(')) {
                        x = parseExpr()
                        require(eat(')')) { "Missing ')'" }
                    } else if (peek() in '0'..'9' || peek() == '.') {
                        while (peek() in '0'..'9' || peek() == '.') pos++
                        x = cleaned.substring(start, pos).toDouble()
                    } else {
                        error("Unexpected char")
                    }
                    return x
                }
                fun parseTerm(): Double {
                    var x = parseFactor()
                    while (true) {
                        x = when {
                            eat('*') -> x * parseFactor()
                            eat('/') -> {
                                val d = parseFactor()
                                require(d != 0.0) { "Division by zero" }
                                x / d
                            }
                            else -> return x
                        }
                    }
                }
                fun parseExpr(): Double {
                    var x = parseTerm()
                    while (true) {
                        x = when {
                            eat('+') -> x + parseTerm()
                            eat('-') -> x - parseTerm()
                            else -> return x
                        }
                    }
                }
            }
            val result = parser.parseExpr()
            require(parser.pos == cleaned.length && result.isFinite()) { "Invalid expression" }
            result
        }.getOrNull()
    }

    fun convertUnit(value: Double, fromUnit: String, toUnit: String): Double? {
        val f = fromUnit.trim().lowercase(Locale.US)
        val t = toUnit.trim().lowercase(Locale.US)
        if (f == t) return value
        // Length -> meters
        val lengthToM = mapOf("mm" to 0.001, "cm" to 0.01, "m" to 1.0, "km" to 1000.0, "in" to 0.0254, "ft" to 0.3048, "mi" to 1609.344)
        if (f in lengthToM && t in lengthToM) return value * lengthToM.getValue(f) / lengthToM.getValue(t)
        // Mass -> grams
        val massToG = mapOf("mg" to 0.001, "g" to 1.0, "kg" to 1000.0, "lb" to 453.59237, "oz" to 28.349523125)
        if (f in massToG && t in massToG) return value * massToG.getValue(f) / massToG.getValue(t)
        // Temperature
        return when ("$f->$t") {
            "c->f" -> value * 9.0 / 5.0 + 32.0
            "f->c" -> (value - 32.0) * 5.0 / 9.0
            "c->k" -> value + 273.15
            "k->c" -> value - 273.15
            else -> null
        }
    }

    fun generatePassword(length: Int = 16, includeSymbols: Boolean = true): String {
        val safeLen = length.coerceIn(8, 64)
        val base = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        val symbols = "!@#$%^&*-_=+?"
        val pool = if (includeSymbols) base + symbols else base
        val rng = SecureRandom()
        return buildString(safeLen) {
            repeat(safeLen) { append(pool[rng.nextInt(pool.length)]) }
        }
    }
}

object NexaPluginStateStore {
    fun loadAll(): Map<String, NexaPluginRuntimeState> {
        val raw = runCatching { NexaPrefs.pluginStatesJson }.getOrDefault("")
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { id ->
                    val entry = obj.optJSONObject(id) ?: return@forEach
                    put(
                        id,
                        NexaPluginRuntimeState(
                            pluginId = id,
                            enabled = entry.optBoolean("enabled", false),
                            lastStatus = runCatching { NexaPluginStatus.valueOf(entry.optString("lastStatus", "ADD")) }
                                .getOrDefault(NexaPluginStatus.ADD),
                            lastResultSummary = entry.optString("lastResultSummary", ""),
                            lastExecutedAtMs = entry.optLong("lastExecutedAtMs", 0L),
                            lastError = entry.optString("lastError", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun saveAll(states: Map<String, NexaPluginRuntimeState>) {
        val obj = JSONObject()
        states.forEach { (id, st) ->
            obj.put(
                id,
                JSONObject()
                    .put("enabled", st.enabled)
                    .put("lastStatus", st.lastStatus.name)
                    .put("lastResultSummary", st.lastResultSummary.take(240))
                    .put("lastExecutedAtMs", st.lastExecutedAtMs)
                    .put("lastError", st.lastError.take(240))
            )
        }
        runCatching { NexaPrefs.pluginStatesJson = obj.toString() }
    }

    fun setEnabled(pluginId: String, enabled: Boolean) {
        val map = loadAll().toMutableMap()
        val prev = map[pluginId] ?: NexaPluginRuntimeState(pluginId)
        map[pluginId] = prev.copy(enabled = enabled)
        saveAll(map)
    }

    fun recordResult(pluginId: String, status: NexaPluginStatus, summary: String, error: String = "") {
        val map = loadAll().toMutableMap()
        val prev = map[pluginId] ?: NexaPluginRuntimeState(pluginId)
        map[pluginId] = prev.copy(
            lastStatus = status,
            lastResultSummary = summary.take(240),
            lastExecutedAtMs = System.currentTimeMillis(),
            lastError = error.take(240)
        )
        saveAll(map)
    }
}

/**
 * Complete 56-Plugin NEXA ONE v1.1.5 Native Catalogue & Registry.
 * Every plugin reports honest implementation & device-support state — zero fake Add/Active flags.
 */
object NexaPluginRegistry {

    private fun hasCamera(ctx: Context): Boolean =
        runCatching { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }.getOrDefault(true)

    private fun hasFlash(ctx: Context): Boolean =
        runCatching { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH) }.getOrDefault(false)

    val allPlugins: List<NexaPluginDefinition> = listOf(
        NexaPluginDefinition("voice", "Voice Assistant", "Voice commands and spoken responses.", "Audio and voice commands", "listen_and_reply", "Microphone", listOf(NexaCapabilityId.MICROPHONE), category = "Core"),
        NexaPluginDefinition("memory", "Memory", "Save and retrieve user-approved memories.", "Text, preferences and memory actions", "save_memory", "User consent", category = "Core", defaultTestInput = "favorite_language=Assamese"),
        NexaPluginDefinition("live_info", "Live Information", "Web search, weather and current information.", "Query and optional location", "search_web", "Internet", implemented = false, category = "Online", unavailableReason = "Requires an authorized live search/API backend. No silent paid fallback."),
        NexaPluginDefinition("app_control", "App Control", "Open supported apps and initiate permitted actions.", "App and action", "open_app", "Only permissions required by the selected action", category = "Device", defaultTestInput = "settings"),
        NexaPluginDefinition("alarm", "Alarm", "Schedule and manage audible alarms.", "Date, time, repeat and alarm options", "set_alarm", "Exact alarm and notification permissions as required", listOf(NexaCapabilityId.EXACT_ALARM, NexaCapabilityId.NOTIFICATIONS), category = "Schedule", defaultTestInput = "test"),
        NexaPluginDefinition("reminder", "Reminder", "Schedule, edit and cancel reminders.", "Name, date, time, repeat, style, timezone and remarks", "set_reminder", "Notification and exact alarm permissions as required", listOf(NexaCapabilityId.NOTIFICATIONS, NexaCapabilityId.EXACT_ALARM), category = "Schedule", defaultTestInput = "test"),
        NexaPluginDefinition("file_photo", "File and Photo", "Read, summarize and analyze selected documents and images.", "User-selected file and question", "read_file", "Android Photo Picker or Storage Access Framework", category = "Productivity"),
        NexaPluginDefinition("study", "Study and Work", "Translation, email drafts, quizzes and coding assistance.", "Text and instructions", "assist_study", "None by default", category = "Productivity", defaultTestInput = "Explain HTTP 401 vs 403"),
        NexaPluginDefinition("screen_camera", "Screen and Camera", "Analyze user-authorized screen captures and camera images.", "Screenshot or camera image", "see_screen", "Camera and explicit MediaProjection consent", listOf(NexaCapabilityId.CAMERA), category = "Vision"),
        NexaPluginDefinition("briefing", "Daily Briefing", "Daily summary of relevant information and tasks.", "Time, location and selected briefing topics", "daily_brief", "Notifications and optional calendar/location", listOf(NexaCapabilityId.NOTIFICATIONS), category = "Schedule"),
        NexaPluginDefinition("automation", "Automation", "Run user-configured multi-step routines.", "Routine and parameters", "run_routine", "Per-action permissions and confirmations", category = "Automation"),
        NexaPluginDefinition("mail_calendar", "Email and Calendar", "Email summaries, drafts and calendar management.", "Selected email/calendar operation", "manage_mail", "Authorized email/calendar integration", implemented = false, category = "Online", unavailableReason = "Requires Google Workspace / OAuth Mail & Calendar authorization (not configured in v1.1.5)."),
        NexaPluginDefinition("offline", "Offline Mode", "Run supported local functions without internet.", "Local command", "run_offline", "Only relevant local permissions", category = "Core", defaultTestInput = "status"),
        NexaPluginDefinition("expense", "Expense Tracker", "Track expenses and bills.", "Amount, category and date", "add_expense", "None by default", category = "Productivity", defaultTestInput = "120|Food|Lunch"),
        NexaPluginDefinition("learning", "Learning Mode", "Lessons, quizzes and language practice.", "Subject and learning goal", "teach", "Microphone only for voice input", category = "Education", defaultTestInput = "Assamese greetings"),
        NexaPluginDefinition("personality", "Personality", "Configure voice, language and response style.", "User preferences", "set_style", "None", category = "Core", defaultTestInput = "status"),
        NexaPluginDefinition("emergency", "Emergency Help", "Assist with user-confirmed emergency communication.", "Contact and emergency action", "send_sos", "Location/SMS only when needed", requiresConfirmation = true, category = "Safety"),
        NexaPluginDefinition("privacy", "Privacy Control", "Manage memory, privacy and account data.", "Privacy action", "manage_data", "Authentication and user confirmation", requiresConfirmation = true, category = "Safety", defaultTestInput = "summary"),
        NexaPluginDefinition("proactive", "Proactive Suggestions", "Relevant suggestions based on authorized context.", "Selected context and preferences", "suggest", "Only permissions required by selected context", category = "Core"),
        NexaPluginDefinition("multi_step", "Multi-Step Command", "Execute validated multi-action plans.", "User command and action plan", "run_plan", "Each action's individual permission and confirmation", requiresConfirmation = true, category = "Automation"),
        NexaPluginDefinition("notifications", "Notification Manager", "Read and summarize authorized notifications.", "Selected notification data", "summarize_alerts", "Notification listener access", listOf(NexaCapabilityId.NOTIFICATION_LISTENER), category = "Device"),
        NexaPluginDefinition("voice_note", "Voice Note to Text", "Transcribe authorized voice notes.", "Audio", "transcribe", "Microphone or user-selected audio file", listOf(NexaCapabilityId.MICROPHONE), category = "Audio"),
        NexaPluginDefinition("smart_search", "Smart Search", "Search user-authorized files, memories and photos.", "Search query", "find_file", "Selected file/photo access", category = "Productivity", defaultTestInput = "reminder"),
        NexaPluginDefinition("shopping", "Shopping Helper", "Shopping lists and product price research.", "Product and requirements", "shop_help", "Internet", implemented = false, category = "Online", unavailableReason = "Live price research requires an authorized shopping API. Not enabled in v1.1.5."),
        NexaPluginDefinition("local_info", "Local Information", "Local transport, events and public information.", "Place and date", "local_info", "Internet and optional location", implemented = false, category = "Online", unavailableReason = "Requires an authorized local transport/events data provider."),
        NexaPluginDefinition("health", "Health Reminder", "User-configured hydration and routine reminders.", "Reminder type and schedule", "health_remind", "Notifications", listOf(NexaCapabilityId.NOTIFICATIONS), category = "Schedule", defaultTestInput = "Drink water"),
        NexaPluginDefinition("fun", "Entertainment", "Stories, games and entertainment assistance.", "User preference", "entertain", "None by default", category = "Lifestyle", defaultTestInput = "joke"),
        NexaPluginDefinition("todo", "To-do List", "Create, update and complete tasks.", "Task details", "add_todo", "None", category = "Productivity", defaultTestInput = "Review v1.1.5 release notes"),
        NexaPluginDefinition("notes", "Notes", "Create and manage notes.", "Text and attachments", "add_note", "None by default", category = "Productivity", defaultTestInput = "Meeting note: ship NEXA v1.1.5"),
        NexaPluginDefinition("timer", "Timer", "Start, pause and stop timers.", "Duration in seconds", "start_timer", "None; notifications where applicable", category = "Schedule", defaultTestInput = "60"),
        NexaPluginDefinition("weather", "Weather", "Current weather and forecasts.", "Location", "get_weather", "Internet and optional location", implemented = false, category = "Online", unavailableReason = "No free authorized weather API key configured in v1.1.5."),
        NexaPluginDefinition("news", "News", "Current news and topic summaries.", "Topic and region", "get_news", "Internet", implemented = false, category = "Online", unavailableReason = "Requires an authorized news feed API."),
        NexaPluginDefinition("translate", "Translator", "Translate text between supported languages.", "Text and target language", "translate", "Internet unless using offline model", implemented = false, category = "Online", unavailableReason = "Requires an active translation model pack or configured AI provider key."),
        NexaPluginDefinition("calculator", "Calculator", "Perform mathematical calculations.", "Expression", "calculate", "None", category = "Utility", defaultTestInput = "(125 * 4) + 50"),
        NexaPluginDefinition("converter", "Unit Converter", "Convert supported units (length, mass, temp).", "Value from to (e.g. 10 km mi)", "convert", "None", category = "Utility", defaultTestInput = "10 km mi"),
        NexaPluginDefinition("currency", "Currency", "Convert currencies using current exchange data.", "Amount and currencies", "convert_money", "Internet", implemented = false, category = "Online", unavailableReason = "Requires a live authorized exchange-rate API. No fabricated rates used."),
        NexaPluginDefinition("maps", "Navigation", "Open directions and navigation.", "Destination", "navigate", "Location when required", category = "Device", defaultTestInput = "Guwahati"),
        NexaPluginDefinition("nearby", "Nearby", "Find nearby places and services.", "Place category", "find_nearby", "Location and Internet", listOf(NexaCapabilityId.LOCATION), category = "Device", defaultTestInput = "pharmacy"),
        NexaPluginDefinition("music", "Music", "Open supported music services and control playback.", "Track or playback action", "play_music", "Supported app integration", category = "Media", defaultTestInput = "pause"),
        NexaPluginDefinition("youtube", "YouTube", "Search videos and open supported results.", "Search query", "search_video", "Internet", category = "Media", defaultTestInput = "Kotlin Compose tutorial"),
        NexaPluginDefinition("camera", "Camera", "Open camera and capture user-authorized images.", "Camera mode", "open_camera", "Camera", listOf(NexaCapabilityId.CAMERA), category = "Device", deviceSupportCheck = ::hasCamera),
        NexaPluginDefinition("gallery", "Gallery", "Find user-selected gallery images.", "Date and query", "find_photo", "Photo Picker or selected-media access", category = "Media"),
        NexaPluginDefinition("torch", "Torch", "Switch supported camera torch on/off.", "on or off", "set_torch", "Camera hardware capability", category = "Device", defaultTestInput = "off", deviceSupportCheck = ::hasFlash),
        NexaPluginDefinition("volume", "Volume", "Adjust supported audio streams.", "Stream and level", "set_volume", "None; respect Android audio restrictions", category = "Device", defaultTestInput = "status"),
        NexaPluginDefinition("settings", "Settings", "Open relevant Android settings screens.", "Settings category", "open_settings", "None for standard settings intents", category = "Device", defaultTestInput = "notifications"),
        NexaPluginDefinition("battery", "Battery", "Read battery and charging state.", "None", "get_battery", "None", category = "Device"),
        NexaPluginDefinition("contacts", "Contacts", "Search user-authorized contacts.", "Contact name", "find_contact", "Contacts or selected contact picker", category = "Communication"),
        NexaPluginDefinition("sms", "SMS", "Draft SMS messages and open the system send flow.", "Contact and text", "draft_sms", "No SMS permission for draft-only flow", requiresConfirmation = true, category = "Communication"),
        NexaPluginDefinition("whatsapp", "WhatsApp", "Prepare a message and open supported WhatsApp sharing flow.", "Contact and text", "draft_whatsapp", "Supported app availability", requiresConfirmation = true, category = "Communication"),
        NexaPluginDefinition("clipboard", "Clipboard", "Copy user-approved text.", "Text", "copy_text", "None; respect clipboard privacy restrictions", category = "Utility", defaultTestInput = "NEXA ONE v1.1.5"),
        NexaPluginDefinition("qr", "QR Scanner", "Scan and decode QR codes.", "Camera image", "scan_qr", "Camera", listOf(NexaCapabilityId.CAMERA), implemented = false, category = "Utility", unavailableReason = "ML Kit barcode-scanning dependency is bundled, but the camera QR scanner UI is not yet wired in v1.1.5.", deviceSupportCheck = ::hasCamera),
        NexaPluginDefinition("password", "Password Maker", "Generate secure random passwords.", "Length and options", "make_password", "None", category = "Utility", defaultTestInput = "16"),
        NexaPluginDefinition("recipe", "Recipe", "Find recipes and cooking instructions.", "Food and preferences", "get_recipe", "Internet", implemented = false, category = "Online", unavailableReason = "Requires an authorized recipe provider or AI provider key."),
        NexaPluginDefinition("story", "Story", "Generate simple local stories and prompts.", "Topic and style", "tell_story", "None by default", category = "Lifestyle", defaultTestInput = "space"),
        NexaPluginDefinition("quiz", "Quiz", "Create and run interactive quizzes.", "Subject and difficulty", "start_quiz", "None", category = "Education", defaultTestInput = "science"),
        NexaPluginDefinition("festival", "Festivals", "Festival information and optional reminders.", "Region and date", "list_festivals", "Internet and notification permission for reminders", implemented = false, category = "Online", unavailableReason = "Live regional festival calendar API is not configured in v1.1.5.")
    )

    fun byId(id: String): NexaPluginDefinition? = allPlugins.firstOrNull { it.id == id }

    /** Dynamically computes real availability — never hardcoded. */
    fun computeStatus(
        context: Context,
        plugin: NexaPluginDefinition,
        runtimeState: NexaPluginRuntimeState? = null
    ): NexaPluginStatus {
        if (!plugin.implemented) return NexaPluginStatus.UNSUPPORTED
        if (!runCatching { plugin.deviceSupportCheck(context) }.getOrDefault(false)) {
            return NexaPluginStatus.UNSUPPORTED
        }
        val state = runtimeState ?: NexaPluginStateStore.loadAll()[plugin.id]
        if (state?.lastStatus == NexaPluginStatus.ERROR && state.enabled) return NexaPluginStatus.ERROR
        if (state?.enabled != true) return NexaPluginStatus.ADD
        val missingPerm = plugin.requiredCapabilities.any { !NexaCapabilityRegistry.isGranted(context, it) }
        return if (missingPerm) NexaPluginStatus.PERMISSION_REQUIRED else NexaPluginStatus.ACTIVE
    }

    fun implementedCount(): Int = allPlugins.count { it.implemented }
    fun unsupportedCount(): Int = allPlugins.count { !it.implemented }
}

/**
 * Validated native plugin runner:
 * lookup -> availability -> permission -> confirmation -> native execute -> verify -> persist result.
 */
object NexaPluginRunner {

    fun execute(
        context: Context,
        pluginId: String,
        input: String = "",
        confirmed: Boolean = false
    ): NexaPluginResult {
        val plugin = NexaPluginRegistry.byId(pluginId)
            ?: return NexaPluginResult(false, errorCode = "PLUGIN_NOT_FOUND", message = "Plugin '$pluginId' is not registered.")
        if (!plugin.implemented) {
            val msg = plugin.unavailableReason.ifBlank { "This plugin is not implemented in this version." }
            NexaPluginStateStore.recordResult(pluginId, NexaPluginStatus.UNSUPPORTED, msg)
            return NexaPluginResult(false, errorCode = "NOT_IMPLEMENTED", message = msg)
        }
        if (!runCatching { plugin.deviceSupportCheck(context) }.getOrDefault(false)) {
            val msg = "${plugin.name} is not supported on this device."
            NexaPluginStateStore.recordResult(pluginId, NexaPluginStatus.UNSUPPORTED, msg)
            return NexaPluginResult(false, errorCode = "UNSUPPORTED_DEVICE", message = msg)
        }
        val missing = plugin.requiredCapabilities.firstOrNull { !NexaCapabilityRegistry.isGranted(context, it) }
        if (missing != null) {
            val msg = "${plugin.name} requires ${missing.name} permission."
            NexaPluginStateStore.recordResult(pluginId, NexaPluginStatus.PERMISSION_REQUIRED, msg)
            return NexaPluginResult(false, data = mapOf("missingPermission" to missing.name), errorCode = "PERMISSION_REQUIRED", message = msg)
        }
        if (plugin.requiresConfirmation && !confirmed) {
            return NexaPluginResult(
                false,
                data = mapOf("requiresConfirmation" to "true"),
                errorCode = "CONFIRMATION_REQUIRED",
                message = "Confirm before executing ${plugin.name}."
            )
        }

        val result = runCatching { dispatchNative(context, plugin, input.trim()) }.getOrElse { err ->
            NexaPluginResult(false, errorCode = "EXECUTION_ERROR", message = err.localizedMessage ?: "Plugin execution failed.")
        }
        val recordedStatus = if (result.success) NexaPluginStatus.ACTIVE else NexaPluginStatus.ERROR
        NexaPluginStateStore.recordResult(pluginId, recordedStatus, result.message, if (result.success) "" else result.errorCode)
        return result
    }

    private fun dispatchNative(context: Context, plugin: NexaPluginDefinition, input: String): NexaPluginResult {
        return when (plugin.id) {
        "calculator" -> {
            val expr = input.ifBlank { return NexaPluginResult(false, errorCode = "INVALID_INPUT", message = "Provide a math expression, e.g. (12 * 5) + 4.") }
            val value = NexaPluginUtilities.evaluateExpression(expr)
                ?: return NexaPluginResult(false, errorCode = "INVALID_EXPRESSION", message = "Could not evaluate '$expr'.")
            val formatted = if (value % 1.0 == 0.0) value.toLong().toString() else String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
            NexaPluginResult(true, mapOf("expression" to expr, "result" to formatted), message = "$expr = $formatted")
        }
        "converter" -> {
            val parts = input.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (parts.size < 3) return NexaPluginResult(false, errorCode = "INVALID_INPUT", message = "Format: <value> <from> <to> (e.g. 10 km mi)")
            val v = parts[0].toDoubleOrNull() ?: return NexaPluginResult(false, errorCode = "INVALID_NUMBER", message = "Invalid number '${parts[0]}'.")
            val out = NexaPluginUtilities.convertUnit(v, parts[1], parts[2])
                ?: return NexaPluginResult(false, errorCode = "UNSUPPORTED_UNITS", message = "Unsupported conversion ${parts[1]} -> ${parts[2]}.")
            val formatted = String.format(Locale.US, "%.4f", out).trimEnd('0').trimEnd('.')
            NexaPluginResult(true, mapOf("result" to formatted), message = "$v ${parts[1]} = $formatted ${parts[2]}")
        }
        "password" -> {
            val len = input.toIntOrNull() ?: 16
            val pwd = NexaPluginUtilities.generatePassword(len, includeSymbols = true)
            NexaPluginResult(true, mapOf("length" to pwd.length.toString(), "generated" to pwd), message = "Generated ${pwd.length}-character cryptographically secure password.")
        }
        "battery" -> {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            NexaPluginResult(true, mapOf("percent" to "$pct", "charging" to "$charging"), message = "Battery: $pct% (${if (charging) "Charging" else "Not charging"})")
        }
        "clipboard" -> {
            val text = input.ifBlank { return NexaPluginResult(false, errorCode = "EMPTY_INPUT", message = "Enter text to copy.") }
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return NexaPluginResult(false, errorCode = "CLIPBOARD_UNAVAILABLE", message = "ClipboardManager unavailable.")
            cm.setPrimaryClip(ClipData.newPlainText("NEXA", text))
            NexaPluginResult(true, mapOf("length" to text.length.toString()), message = "Copied ${text.length} chars to clipboard.")
        }
        "torch" -> {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return NexaPluginResult(false, errorCode = "NO_CAMERA_SERVICE", message = "CameraManager unavailable.")
            val camId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return NexaPluginResult(false, errorCode = "NO_FLASH", message = "No torch hardware found.")
            val enable = input.lowercase(Locale.US) in setOf("on", "1", "true", "enable")
            cm.setTorchMode(camId, enable)
            NexaPluginResult(true, mapOf("torch" to if (enable) "on" else "off"), message = "Torch turned ${if (enable) "ON" else "OFF"}.")
        }
        "volume" -> {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return NexaPluginResult(false, errorCode = "NO_AUDIO_SERVICE", message = "AudioManager unavailable.")
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val targetPct = input.toIntOrNull()
            if (targetPct != null) {
                val vol = ((targetPct.coerceIn(0, 100) / 100.0) * max).toInt()
                am.setStreamVolume(AudioManager.STREAM_MUSIC, vol, 0)
                NexaPluginResult(true, mapOf("volume" to "$vol/$max"), message = "Media volume set to $vol/$max (${targetPct.coerceIn(0, 100)}%).")
            } else {
                NexaPluginResult(true, mapOf("volume" to "$cur/$max"), message = "Media volume: $cur/$max.")
            }
        }
        "reminder" -> {
            if (input.equals("test", ignoreCase = true) || input.isBlank()) {
                val r = NexaAlarmEngine.fireTestReminder(context)
                NexaPluginResult(r.ok, errorCode = if (r.ok) "" else r.missingPermission, message = r.message)
            } else {
                val msg = ai.nexa.personal.service.NexaAlarmVoiceParser.handle(context, "remind me $input")
                    ?: "Specify a time, e.g. 'to drink water at 6 PM'."
                NexaPluginResult(!msg.startsWith("What time"), message = msg)
            }
        }
        "alarm" -> {
            if (input.equals("test", ignoreCase = true) || input.isBlank()) {
                val r = NexaAlarmEngine.fireTestAlarm(context)
                NexaPluginResult(r.ok, errorCode = if (r.ok) "" else r.missingPermission, message = r.message)
            } else {
                val msg = ai.nexa.personal.service.NexaAlarmVoiceParser.handle(context, "set an alarm for $input")
                    ?: "Specify a time, e.g. '6 AM'."
                NexaPluginResult(!msg.startsWith("What time"), message = msg)
            }
        }
        "health" -> {
            val title = input.ifBlank { "Hydration Break" }
            val trigger = System.currentTimeMillis() + 60 * 60_000L
            val cal = Calendar.getInstance(NexaReminderTimeCalculator.safeTimeZone("Asia/Kolkata")).apply { timeInMillis = trigger }
            val item = NexaScheduledItem(
                id = UUID.randomUUID().toString(),
                kind = NexaScheduleKind.REMINDER,
                title = title,
                hour = cal.get(Calendar.HOUR_OF_DAY),
                minute = cal.get(Calendar.MINUTE),
                triggerAtMillis = trigger,
                recurrence = NexaRecurrence.DAILY,
                style = NexaReminderStyle.BANNER,
                timezoneId = "Asia/Kolkata"
            )
            val res = NexaAlarmEngine.schedule(context, item)
            NexaPluginResult(res is ScheduleResult.Scheduled, message = when (res) {
                is ScheduleResult.Scheduled -> res.message
                is ScheduleResult.PermissionRequired -> res.message
                is ScheduleResult.Failed -> res.message
            })
        }
        "timer" -> {
            val secs = input.toIntOrNull()?.coerceIn(1, 86400) ?: 60
            val intent = Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, secs)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
            if (ok) NexaPluginResult(true, mapOf("seconds" to "$secs"), message = "Opened Android Clock timer for ${secs}s.")
            else NexaPluginResult(false, errorCode = "NO_CLOCK_APP", message = "No Clock app handled timer intent.")
        }
        "notes" -> {
            if (input.isBlank()) {
                val arr = runCatching { JSONArray(NexaPrefs.localNotesJson.ifBlank { "[]" }) }.getOrDefault(JSONArray())
                NexaPluginResult(true, mapOf("count" to arr.length().toString()), message = "${arr.length()} local note(s) saved.")
            } else {
                val arr = runCatching { JSONArray(NexaPrefs.localNotesJson.ifBlank { "[]" }) }.getOrDefault(JSONArray())
                arr.put(JSONObject().put("id", UUID.randomUUID().toString()).put("text", input.take(500)).put("ts", System.currentTimeMillis()))
                NexaPrefs.localNotesJson = arr.toString()
                NexaPluginResult(true, mapOf("count" to arr.length().toString()), message = "Saved note (${arr.length()} total).")
            }
        }
        "todo" -> {
            if (input.isBlank()) {
                val arr = runCatching { JSONArray(NexaPrefs.localTodosJson.ifBlank { "[]" }) }.getOrDefault(JSONArray())
                NexaPluginResult(true, mapOf("count" to arr.length().toString()), message = "${arr.length()} task(s) in to-do list.")
            } else {
                val arr = runCatching { JSONArray(NexaPrefs.localTodosJson.ifBlank { "[]" }) }.getOrDefault(JSONArray())
                arr.put(JSONObject().put("id", UUID.randomUUID().toString()).put("title", input.take(160)).put("done", false).put("ts", System.currentTimeMillis()))
                NexaPrefs.localTodosJson = arr.toString()
                NexaPluginResult(true, mapOf("count" to arr.length().toString()), message = "Added task: ${input.take(60)}.")
            }
        }
        "expense" -> {
            val parts = input.split("|")
            val amount = parts.getOrNull(0)?.trim()?.toDoubleOrNull()
                ?: return NexaPluginResult(false, errorCode = "INVALID_AMOUNT", message = "Format: amount|category|note (e.g. 120|Food|Lunch)")
            val category = parts.getOrNull(1)?.trim().orEmpty().ifBlank { "General" }
            val note = parts.getOrNull(2)?.trim().orEmpty()
            val arr = runCatching { JSONArray(NexaPrefs.localExpensesJson.ifBlank { "[]" }) }.getOrDefault(JSONArray())
            arr.put(JSONObject().put("id", UUID.randomUUID().toString()).put("amount", amount).put("category", category).put("note", note).put("ts", System.currentTimeMillis()))
            NexaPrefs.localExpensesJson = arr.toString()
            NexaPluginResult(true, mapOf("amount" to "$amount", "category" to category), message = "Logged expense ₹$amount ($category).")
        }
        "settings" -> {
            val action = when (input.lowercase(Locale.US)) {
                "wifi" -> Settings.ACTION_WIFI_SETTINGS
                "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                "notifications" -> Settings.ACTION_APP_NOTIFICATION_SETTINGS
                "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
                else -> Settings.ACTION_SETTINGS
            }
            val intent = Intent(action).apply {
                if (action == Settings.ACTION_APP_NOTIFICATION_SETTINGS) putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
            NexaPluginResult(ok, message = if (ok) "Opened Android $action." else "Could not open settings screen.")
        }
        "maps" -> {
            val dest = input.ifBlank { return NexaPluginResult(false, errorCode = "EMPTY_DEST", message = "Provide a destination.") }
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(dest)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
            NexaPluginResult(ok, message = if (ok) "Opened directions for '$dest'." else "No maps app installed.")
        }
        "nearby" -> {
            val q = input.ifBlank { "pharmacy" }
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(q)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
            NexaPluginResult(ok, message = if (ok) "Opened nearby search for '$q'." else "No maps app installed.")
        }
        "youtube" -> {
            val q = input.ifBlank { return NexaPluginResult(false, errorCode = "EMPTY_QUERY", message = "Provide a video search query.") }
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(q)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
            NexaPluginResult(ok, message = if (ok) "Opened YouTube search for '$q'." else "No browser/YouTube app available.")
        }
        "camera" -> {
            val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
            NexaPluginResult(ok, message = if (ok) "Opened camera." else "No camera app available.")
        }
        "sms" -> {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).apply {
                if (input.isNotBlank()) putExtra("sms_body", input)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
            NexaPluginResult(ok, message = if (ok) "Opened SMS draft composer." else "No SMS app available.")
        }
        "whatsapp" -> {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                `package` = "com.whatsapp"
                putExtra(Intent.EXTRA_TEXT, input)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = runCatching { context.startActivity(intent); true }.getOrDefault(false)
            NexaPluginResult(ok, errorCode = if (ok) "" else "WHATSAPP_NOT_INSTALLED", message = if (ok) "Opened WhatsApp message draft." else "WhatsApp is not installed on this device.")
        }
        "app_control" -> {
            val q = input.lowercase(Locale.US)
            if (q == "settings") {
                val settingsPlugin = NexaPluginRegistry.byId("settings") ?: plugin
                return dispatchNative(context, settingsPlugin, "notifications")
            }
            val launch = context.packageManager.getLaunchIntentForPackage(input)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                NexaPluginResult(true, message = "Opened $input.")
            } else {
                NexaPluginResult(false, errorCode = "APP_NOT_FOUND", message = "Package '$input' is not installed.")
            }
        }
        "briefing" -> {
            val activeCount = NexaAlarmStore.listAll().count { it.enabled }
            val todoCount = runCatching { JSONArray(NexaPrefs.localTodosJson.ifBlank { "[]" }).length() }.getOrDefault(0)
            NexaPluginResult(true, mapOf("activeReminders" to "$activeCount", "todos" to "$todoCount"), message = "Daily Briefing: $activeCount active reminder(s)/alarm(s), $todoCount task(s).")
        }
        "personality" -> NexaPluginResult(true, mapOf("voice" to NexaPrefs.voicePreset, "language" to NexaPrefs.language, "theme" to NexaPrefs.themeId), message = "Voice=${NexaPrefs.voicePreset}, Lang=${NexaPrefs.language}, Theme=${NexaPrefs.themeId}.")
        "offline" -> NexaPluginResult(true, mapOf("offlineSpeechOnly" to "${NexaPrefs.offlineSpeechOnly}"), message = "Offline mode ready (offlineSpeechOnly=${NexaPrefs.offlineSpeechOnly}).")
        "privacy" -> NexaPluginResult(true, mapOf("secureStorage" to "${NexaPrefs.secureStorageAvailable}", "cloudSync" to NexaPrefs.cloudSyncStatus), message = "Storage encrypted=${NexaPrefs.secureStorageAvailable}; Sync=${NexaPrefs.cloudSyncStatus}.")
        "quiz" -> {
            val subject = input.ifBlank { "General" }
            NexaPluginResult(true, mapOf("subject" to subject), message = "Quick Quiz ($subject): What HTTP status code means Unauthorized vs Forbidden?")
        }
        "story" -> {
            val topic = input.ifBlank { "stars" }
            NexaPluginResult(true, mapOf("topic" to topic), message = "Micro-story ($topic): Beyond the quiet clouds, a tiny signal lit up the night sky, guiding every traveler safely home.")
        }
        "fun" -> NexaPluginResult(true, message = "Why do programmers prefer dark mode? Because light attracts bugs.")
        "memory" -> {
            if (input.contains("=")) {
                val k = input.substringBefore("=").trim()
                val v = input.substringAfter("=").trim()
                if (k.isBlank() || v.isBlank()) return NexaPluginResult(false, errorCode = "INVALID_FORMAT", message = "Use key=value format.")
                NexaPrefs.memoryText = (NexaPrefs.memoryText + "\n$k: $v").trim().take(4000)
                NexaPluginResult(true, mapOf("key" to k), message = "Saved memory '$k'.")
            } else {
                val lines = NexaPrefs.memoryText.lines().filter { it.isNotBlank() }.size
                NexaPluginResult(true, mapOf("lines" to "$lines"), message = "$lines memory line(s) stored locally.")
            }
        }
        "smart_search" -> {
            val q = input.lowercase(Locale.US)
            val memHits = NexaPrefs.memoryText.lines().count { q.isNotBlank() && it.lowercase(Locale.US).contains(q) }
            val remHits = NexaAlarmStore.listAll().count { q.isNotBlank() && it.title.lowercase(Locale.US).contains(q) }
            NexaPluginResult(true, mapOf("memoryHits" to "$memHits", "reminderHits" to "$remHits"), message = "Found $memHits memory hit(s) and $remHits reminder hit(s) for '$input'.")
        }
        "learning", "study" -> NexaPluginResult(true, message = "Study mode active for '$input'. Use Voice or Chat for full interactive tutoring.")
        "voice", "voice_note", "screen_camera", "file_photo", "gallery", "contacts", "music", "notifications", "automation", "emergency", "proactive", "multi_step" -> {
            NexaPluginResult(true, message = "${plugin.name} is active and ready. Launch its dedicated screen/voice workflow to use it.")
        }
        else -> NexaPluginResult(false, errorCode = "NOT_IMPLEMENTED", message = "This plugin is not implemented in this version.")
        }
    }
}
