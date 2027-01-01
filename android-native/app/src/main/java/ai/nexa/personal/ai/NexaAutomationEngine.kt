package ai.nexa.personal.ai

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaPerms
import ai.nexa.personal.core.NexaPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class AutomationTriggerType(val label: String, val requiredPermission: String?) {
    MANUAL("Manual / Voice", null),
    BATTERY_LOW("Battery below threshold", null),
    CHARGING("Device charging", null),
    WIFI_CONNECTED("Wi-Fi connected", "ACCESS_NETWORK_STATE"),
    TIME_DAILY("Daily scheduled time", "SCHEDULE_EXACT_ALARM"),
    DEVICE_BOOT("Device boot completed", "RECEIVE_BOOT_COMPLETED"),
    NOTIFICATION_RECEIVED("Notification received", "Notification Access")
}

data class AutomationWorkflow(
    val id: String,
    val name: String,
    val trigger: AutomationTriggerType,
    val threshold: Int = 20,
    val steps: List<String>,
    val enabled: Boolean = true,
    val requiredPermission: String? = trigger.requiredPermission
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("trigger", trigger.name)
        put("threshold", threshold)
        put("steps", JSONArray(steps))
        put("enabled", enabled)
    }

    companion object {
        fun fromJson(o: JSONObject): AutomationWorkflow? = runCatching {
            val arr = o.optJSONArray("steps") ?: JSONArray()
            val steps = List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
            val trigger = AutomationTriggerType.valueOf(o.optString("trigger", "MANUAL"))
            AutomationWorkflow(
                id = o.optString("id", UUID.randomUUID().toString()),
                name = o.optString("name", "Workflow"),
                trigger = trigger,
                threshold = o.optInt("threshold", 20),
                steps = steps,
                enabled = o.optBoolean("enabled", true),
                requiredPermission = trigger.requiredPermission
            )
        }.getOrNull()
    }
}

data class AutomationExecutionLog(
    val timestamp: Long,
    val workflowName: String,
    val status: String,
    val summary: String
)

data class DeviceDiagnosticsSnapshot(
    val batteryPercent: Int,
    val isCharging: Boolean,
    val isPowerSaveMode: Boolean,
    val wifiConnected: Boolean,
    val dndActive: Boolean,
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int
)

/**
 * Reusable native Android Automation Engine:
 * TriggerManager + ConditionEvaluator + ActionManager + WorkflowExecutionEngine + History.
 */
object NexaAutomationEngine {
    fun listWorkflows(): List<AutomationWorkflow> {
        val raw = NexaPrefs.automationWorkflowsJson
        if (raw.isBlank()) return defaultWorkflows()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { AutomationWorkflow.fromJson(it) }?.let(::add)
                }
            }
        }.getOrDefault(defaultWorkflows())
    }

    fun saveWorkflows(workflows: List<AutomationWorkflow>) {
        val arr = JSONArray().apply { workflows.forEach { put(it.toJson()) } }
        NexaPrefs.automationWorkflowsJson = arr.toString()
    }

    fun setWorkflowEnabled(id: String, enabled: Boolean) {
        val updated = listWorkflows().map { if (it.id == id) it.copy(enabled = enabled) else it }
        saveWorkflows(updated)
    }

    fun addWorkflow(workflow: AutomationWorkflow) {
        val updated = listWorkflows().filterNot { it.id == workflow.id } + workflow
        saveWorkflows(updated)
    }

    fun deleteWorkflow(id: String) {
        saveWorkflows(listWorkflows().filterNot { it.id == id })
    }

    fun readDiagnostics(context: Context): DeviceDiagnosticsSnapshot {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

        val batSnap = ai.nexa.personal.core.NexaBatteryTelemetry.read(context)
        val battery = batSnap.percent
        val charging = batSnap.charging
        val powerSave = pm?.isPowerSaveMode ?: false
        val wifi = cm?.activeNetwork?.let { net ->
            cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } ?: false
        val dnd = nm?.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL

        return DeviceDiagnosticsSnapshot(
            batteryPercent = battery,
            isCharging = charging,
            isPowerSaveMode = powerSave,
            wifiConnected = wifi,
            dndActive = dnd,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            androidVersion = Build.VERSION.RELEASE ?: "16",
            sdkInt = Build.VERSION.SDK_INT
        )
    }

    fun evaluateCondition(context: Context, workflow: AutomationWorkflow): Boolean {
        if (!workflow.enabled) return false
        val diag = readDiagnostics(context)
        return when (workflow.trigger) {
            AutomationTriggerType.MANUAL -> true
            AutomationTriggerType.BATTERY_LOW -> diag.batteryPercent in 0 until workflow.threshold
            AutomationTriggerType.CHARGING -> diag.isCharging
            AutomationTriggerType.WIFI_CONNECTED -> diag.wifiConnected
            AutomationTriggerType.NOTIFICATION_RECEIVED -> NexaPerms.notifications(context)
            AutomationTriggerType.TIME_DAILY,
            AutomationTriggerType.DEVICE_BOOT -> true
        }
    }

    fun executeWorkflow(context: Context, workflow: AutomationWorkflow): List<String> {
        if (!workflow.enabled) {
            val msg = "Skipped: ${workflow.name} is disabled."
            recordHistory(workflow.name, "SKIPPED", msg)
            return listOf(msg)
        }
        val results = workflow.steps.map { step ->
            executeStep(context, step)
        }
        recordHistory(workflow.name, "EXECUTED", results.joinToString(" | ").take(240))
        return results
    }

    fun executeStep(context: Context, step: String): String {
        val lower = step.lowercase()
        return when {
            lower.contains("open camera") || lower.contains("live camera") -> {
                NexaBus.requestOpenCamera("auto")
                "Opened NEXA Live Camera."
            }
            lower.contains("scan qr") || lower.contains("barcode") -> {
                NexaBus.requestOpenCamera("qr")
                "Opened NEXA QR/Barcode Scanner."
            }
            lower.contains("ocr") || lower.contains("document capture") -> {
                NexaBus.requestOpenCamera("ocr")
                "Opened NEXA Document OCR."
            }
            lower.contains("wifi settings") -> openSettingsPanel(context, Settings.ACTION_WIFI_SETTINGS, "Wi-Fi settings")
            lower.contains("bluetooth settings") -> openSettingsPanel(context, Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth settings")
            lower.contains("screen timeout") || lower.contains("display settings") -> openSettingsPanel(context, Settings.ACTION_DISPLAY_SETTINGS, "Display settings")
            lower.contains("battery saver") -> {
                val diag = readDiagnostics(context)
                "Battery ${diag.batteryPercent}% · Power Saver: ${if (diag.isPowerSaveMode) "ON" else "OFF"}"
            }
            lower.contains("device info") -> {
                val diag = readDiagnostics(context)
                "${diag.manufacturer} ${diag.model} · Android ${diag.androidVersion} (API ${diag.sdkInt})"
            }
            else -> NexaRouter.route(context, step) ?: "Action completed: $step"
        }
    }

    private fun openSettingsPanel(context: Context, action: String, label: String): String {
        return runCatching {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "Opened $label."
        }.getOrElse { "Could not open $label: ${it.localizedMessage}" }
    }

    fun listHistory(): List<AutomationExecutionLog> {
        val raw = NexaPrefs.automationHistoryJson
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        AutomationExecutionLog(
                            timestamp = o.optLong("timestamp"),
                            workflowName = o.optString("workflowName"),
                            status = o.optString("status"),
                            summary = o.optString("summary")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun recordHistory(workflowName: String, status: String, summary: String) {
        val arr = JSONArray()
        arr.put(
            JSONObject().apply {
                put("timestamp", System.currentTimeMillis())
                put("workflowName", workflowName)
                put("status", status)
                put("summary", summary)
            }
        )
        listHistory().take(24).forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("timestamp", item.timestamp)
                    put("workflowName", item.workflowName)
                    put("status", item.status)
                    put("summary", item.summary)
                }
            )
        }
        NexaPrefs.automationHistoryJson = arr.toString()
    }

    private fun defaultWorkflows(): List<AutomationWorkflow> = listOf(
        AutomationWorkflow(
            id = "wf_low_battery",
            name = "Low Battery Saver",
            trigger = AutomationTriggerType.BATTERY_LOW,
            threshold = 20,
            steps = listOf("Mute media", "Battery saver status"),
            enabled = true
        ),
        AutomationWorkflow(
            id = "wf_quick_scan",
            name = "Receipt & QR Quick Scan",
            trigger = AutomationTriggerType.MANUAL,
            steps = listOf("Open Document capture"),
            enabled = true
        ),
        AutomationWorkflow(
            id = "wf_morning",
            name = "Morning Briefing",
            trigger = AutomationTriggerType.TIME_DAILY,
            steps = listOf("What is the time", "Battery status"),
            enabled = false
        )
    )
}
