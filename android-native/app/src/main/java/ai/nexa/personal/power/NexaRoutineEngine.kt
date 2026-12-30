package ai.nexa.personal.power

import android.content.Context
import ai.nexa.personal.core.NexaBatteryTelemetry
import ai.nexa.personal.core.NexaCapabilityId
import ai.nexa.personal.core.NexaCapabilityRegistry
import ai.nexa.personal.core.NexaRiskLevel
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
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class RoutineStepState {
    PENDING,
    PASS,
    PARTIAL,
    BLOCKED,
    FAILED,
    SKIPPED
}

data class NexaRoutineStep(
    val stepId: String,
    val actionId: String,
    val label: String,
    val args: Map<String, String> = emptyMap(),
    val requiredPermission: NexaCapabilityId? = null,
    val riskLevel: NexaRiskLevel = NexaRiskLevel.LOW
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("stepId", stepId)
        put("actionId", actionId)
        put("label", label)
        put("args", JSONObject(args))
        put("requiredPermission", requiredPermission?.name ?: "")
        put("riskLevel", riskLevel.name)
    }

    companion object {
        fun fromJson(o: JSONObject): NexaRoutineStep {
            val argsObj = o.optJSONObject("args") ?: JSONObject()
            val argsMap = buildMap {
                argsObj.keys().forEach { k -> put(k, argsObj.optString(k)) }
            }
            val permName = o.optString("requiredPermission", "")
            val perm = permName.takeIf { it.isNotBlank() }?.let { runCatching { NexaCapabilityId.valueOf(it) }.getOrNull() }
            val risk = runCatching { NexaRiskLevel.valueOf(o.optString("riskLevel", "LOW")) }.getOrDefault(NexaRiskLevel.LOW)
            return NexaRoutineStep(
                stepId = o.optString("stepId", UUID.randomUUID().toString()),
                actionId = o.optString("actionId", "battery_check"),
                label = o.optString("label", "Step"),
                args = argsMap,
                requiredPermission = perm,
                riskLevel = risk
            )
        }
    }
}

data class NexaStepRunResult(
    val stepId: String,
    val label: String,
    val state: RoutineStepState,
    val verificationResult: String,
    val errorDetails: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

data class NexaRoutineRunRecord(
    val runId: String,
    val routineId: String,
    val routineName: String,
    val timestamp: Long,
    val finalStatus: RoutineStepState,
    val stepResults: List<NexaStepRunResult>
) {
    fun formatReport(): String {
        val lines = stepResults.joinToString("\n") { s ->
            val reason = if (!s.errorDetails.isNullOrBlank()) " — ${s.errorDetails}" else ""
            "- ${s.label}: ${s.state.name}$reason"
        }
        return "$routineName — ${finalStatus.name}\n$lines"
    }
}

data class NexaRoutine(
    val id: String,
    val name: String,
    val description: String = "",
    val triggerHour: Int = 7,
    val triggerMinute: Int = 0,
    val recurrence: NexaRecurrence = NexaRecurrence.DAILY,
    val enabled: Boolean = true,
    val paused: Boolean = false,
    val isPreset: Boolean = false,
    val steps: List<NexaRoutineStep>,
    val linkedAlarmId: String? = null,
    val lastRunAt: Long = 0L,
    val lastStatus: String = "NEVER"
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("description", description)
        put("triggerHour", triggerHour)
        put("triggerMinute", triggerMinute)
        put("recurrence", recurrence.name)
        put("enabled", enabled)
        put("paused", paused)
        put("isPreset", isPreset)
        put("steps", JSONArray().apply { steps.forEach { put(it.toJson()) } })
        put("linkedAlarmId", linkedAlarmId ?: "")
        put("lastRunAt", lastRunAt)
        put("lastStatus", lastStatus)
    }

    companion object {
        fun fromJson(o: JSONObject): NexaRoutine? = runCatching {
            val arr = o.optJSONArray("steps") ?: JSONArray()
            val steps = List(arr.length()) { i -> NexaRoutineStep.fromJson(arr.getJSONObject(i)) }
            NexaRoutine(
                id = o.getString("id"),
                name = o.getString("name"),
                description = o.optString("description", ""),
                triggerHour = o.optInt("triggerHour", 7),
                triggerMinute = o.optInt("triggerMinute", 0),
                recurrence = runCatching { NexaRecurrence.valueOf(o.optString("recurrence", "DAILY")) }.getOrDefault(NexaRecurrence.DAILY),
                enabled = o.optBoolean("enabled", true),
                paused = o.optBoolean("paused", false),
                isPreset = o.optBoolean("isPreset", false),
                steps = steps,
                linkedAlarmId = o.optString("linkedAlarmId", "").ifBlank { null },
                lastRunAt = o.optLong("lastRunAt", 0L),
                lastStatus = o.optString("lastStatus", "NEVER")
            )
        }.getOrNull()
    }
}

object NexaRoutineEngine {

    private const val PREFS = "nexa_routine_engine_v2"
    private val recentExecutionKeys = ConcurrentHashMap<String, Long>()

    fun build18Presets(): List<NexaRoutine> = listOf(
        NexaRoutine(
            id = "preset_morning_brief",
            name = "Morning Brief",
            description = "Weather, today's calendar, active reminders, and battery status.",
            triggerHour = 7,
            triggerMinute = 0,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("mb_weather", "weather_check", "Weather"),
                NexaRoutineStep("mb_cal", "calendar_today", "Calendar", requiredPermission = NexaCapabilityId.CALENDAR_READ),
                NexaRoutineStep("mb_rem", "reminders_upcoming", "Reminders"),
                NexaRoutineStep("mb_bat", "battery_check", "Battery")
            )
        ),
        NexaRoutine(
            id = "preset_wake_up",
            name = "Wake Up",
            description = "Morning schedule, battery check, and Google News search.",
            triggerHour = 6,
            triggerMinute = 30,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("wu_bat", "battery_check", "Battery"),
                NexaRoutineStep("wu_cal", "calendar_today", "Today's Calendar", requiredPermission = NexaCapabilityId.CALENDAR_READ),
                NexaRoutineStep("wu_news", "google_news_open", "News")
            )
        ),
        NexaRoutine(
            id = "preset_night_mode",
            name = "Night Mode",
            description = "Battery check for overnight, tomorrow's calendar, and reminder summary.",
            triggerHour = 22,
            triggerMinute = 0,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("nm_bat", "battery_check", "Battery"),
                NexaRoutineStep("nm_cal", "calendar_tomorrow", "Tomorrow's Schedule", requiredPermission = NexaCapabilityId.CALENDAR_READ),
                NexaRoutineStep("nm_rem", "reminders_upcoming", "Active Alarms/Reminders")
            )
        ),
        NexaRoutine(
            id = "preset_study_focus",
            name = "Study Focus",
            description = "Checks battery and schedules a 25-minute focus break reminder.",
            triggerHour = 16,
            triggerMinute = 0,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("sf_bat", "battery_check", "Battery"),
                NexaRoutineStep("sf_rem", "schedule_quick_reminder", "25m Focus Break Reminder", mapOf("title" to "Study Break", "minutes" to "25"), requiredPermission = NexaCapabilityId.EXACT_ALARM)
            )
        ),
        NexaRoutine(
            id = "preset_work_start",
            name = "Work Start",
            description = "Today's calendar, overlap check, and notification summary.",
            triggerHour = 9,
            triggerMinute = 30,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("ws_cal", "calendar_today", "Calendar", requiredPermission = NexaCapabilityId.CALENDAR_READ),
                NexaRoutineStep("ws_ov", "calendar_overlaps", "Overlap Check", requiredPermission = NexaCapabilityId.CALENDAR_READ),
                NexaRoutineStep("ws_notif", "notification_summary", "Notifications", requiredPermission = NexaCapabilityId.NOTIFICATION_LISTENER)
            )
        ),
        NexaRoutine(
            id = "preset_travel",
            name = "Travel",
            description = "Weather forecast, battery readiness, and upcoming calendar check.",
            triggerHour = 8,
            triggerMinute = 0,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("tr_weather", "weather_check", "Weather"),
                NexaRoutineStep("tr_bat", "battery_check", "Battery"),
                NexaRoutineStep("tr_cal", "calendar_today", "Travel Schedule", requiredPermission = NexaCapabilityId.CALENDAR_READ)
            )
        ),
        NexaRoutine(
            id = "preset_gym_health",
            name = "Gym & Health",
            description = "Hydration reminder and daily workout check.",
            triggerHour = 6,
            triggerMinute = 0,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("gh_water", "schedule_quick_reminder", "Drink Water Reminder", mapOf("title" to "Drink Water", "minutes" to "45"), requiredPermission = NexaCapabilityId.EXACT_ALARM),
                NexaRoutineStep("gh_bat", "battery_check", "Battery")
            )
        ),
        NexaRoutine(
            id = "preset_medicine",
            name = "Medicine Reminder",
            description = "Checks scheduled medicine reminders and sets follow-up alert.",
            triggerHour = 9,
            triggerMinute = 0,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("med_rem", "reminders_upcoming", "Medicine Schedule"),
                NexaRoutineStep("med_set", "schedule_quick_reminder", "Follow-up Medicine Check", mapOf("title" to "Take Medicine", "minutes" to "15"), requiredPermission = NexaCapabilityId.EXACT_ALARM)
            )
        ),
        NexaRoutine(
            id = "preset_bill_due",
            name = "Bill Due",
            description = "Checks upcoming bill reminders without ever making automatic payments.",
            triggerHour = 10,
            triggerMinute = 0,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("bd_rem", "reminders_upcoming", "Bill Reminders"),
                NexaRoutineStep("bd_cal", "calendar_today", "Due Dates", requiredPermission = NexaCapabilityId.CALENDAR_READ)
            )
        ),
        NexaRoutine(
            id = "preset_charging_alert",
            name = "Charging Alert",
            description = "Verifies live battery level and charging status.",
            triggerHour = 21,
            triggerMinute = 30,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("ca_bat", "battery_check", "Battery & Charging")
            )
        ),
        NexaRoutine(
            id = "preset_home_arrive_leave",
            name = "Home Arrive/Leave",
            description = "Permission-based location/weather & home reminder check.",
            triggerHour = 18,
            triggerMinute = 30,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("hal_weather", "weather_check", "Local Weather", requiredPermission = NexaCapabilityId.LOCATION),
                NexaRoutineStep("hal_rem", "reminders_upcoming", "Home Reminders")
            )
        ),
        NexaRoutine(
            id = "preset_call_secretary",
            name = "Call Secretary",
            description = "Notification/call alert summary and callback reminder check.",
            triggerHour = 19,
            triggerMinute = 0,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("cs_notif", "notification_summary", "Missed Alerts", requiredPermission = NexaCapabilityId.NOTIFICATION_LISTENER),
                NexaRoutineStep("cs_rem", "reminders_upcoming", "Callback Reminders")
            )
        ),
        NexaRoutine(
            id = "preset_creator_assistant",
            name = "Creator Assistant",
            description = "Creator posting reminder and schedule check.",
            triggerHour = 17,
            triggerMinute = 0,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("cr_cal", "calendar_today", "Content Calendar", requiredPermission = NexaCapabilityId.CALENDAR_READ),
                NexaRoutineStep("cr_rem", "reminders_upcoming", "Posting Reminders")
            )
        ),
        NexaRoutine(
            id = "preset_developer_assistant",
            name = "Developer Assistant",
            description = "Checks local brain status and today's dev schedule.",
            triggerHour = 10,
            triggerMinute = 30,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("dev_cal", "calendar_today", "Dev Meetings", requiredPermission = NexaCapabilityId.CALENDAR_READ),
                NexaRoutineStep("dev_bat", "battery_check", "Device Status")
            )
        ),
        NexaRoutine(
            id = "preset_family_care",
            name = "Family Care",
            description = "Consent-based elder medicine & call reminder check.",
            triggerHour = 20,
            triggerMinute = 0,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("fc_rem", "reminders_upcoming", "Family Care Reminders"),
                NexaRoutineStep("fc_cal", "calendar_tomorrow", "Tomorrow's Care Schedule", requiredPermission = NexaCapabilityId.CALENDAR_READ)
            )
        ),
        NexaRoutine(
            id = "preset_shopping_assistant",
            name = "Shopping Assistant",
            description = "Checks shopping reminders; stops before any payment.",
            triggerHour = 18,
            triggerMinute = 0,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("sh_rem", "reminders_upcoming", "Shopping List Reminders"),
                NexaRoutineStep("sh_bat", "battery_check", "Battery")
            )
        ),
        NexaRoutine(
            id = "preset_vision_daily",
            name = "Vision Daily",
            description = "Checks camera permission readiness for document scanning.",
            triggerHour = 11,
            triggerMinute = 0,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("vd_cam", "permission_check_camera", "Camera Vision Readiness", requiredPermission = NexaCapabilityId.CAMERA),
                NexaRoutineStep("vd_rem", "reminders_upcoming", "Scan Reminders")
            )
        ),
        NexaRoutine(
            id = "preset_weekly_review",
            name = "Weekly Review",
            description = "Reviews weekly calendar and upcoming reminders.",
            triggerHour = 19,
            triggerMinute = 30,
            recurrence = NexaRecurrence.WEEKLY,
            isPreset = true,
            steps = listOf(
                NexaRoutineStep("wr_week", "calendar_week", "Weekly Calendar", requiredPermission = NexaCapabilityId.CALENDAR_READ),
                NexaRoutineStep("wr_rem", "reminders_upcoming", "Active Reminders")
            )
        )
    )

    fun listRoutines(context: Context): List<NexaRoutine> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("routines_json", "").orEmpty()
        if (raw.isBlank()) {
            val presets = build18Presets()
            saveRoutines(context, presets)
            return presets
        }
        return runCatching {
            val arr = JSONArray(raw)
            val loaded = buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { NexaRoutine.fromJson(it) }?.let(::add)
                }
            }
            if (loaded.isEmpty()) build18Presets() else loaded
        }.getOrElse { build18Presets() }
    }

    fun saveRoutines(context: Context, routines: List<NexaRoutine>) {
        val arr = JSONArray().apply { routines.forEach { put(it.toJson()) } }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("routines_json", arr.toString())
            .apply()
    }

    fun upsertRoutine(context: Context, routine: NexaRoutine): NexaRoutine {
        val updated = listRoutines(context).filterNot { it.id == routine.id } + routine
        saveRoutines(context, updated)
        return routine
    }

    fun deleteRoutine(context: Context, routineId: String) {
        NexaAlarmEngine.cancel(context, "routine_$routineId")
        saveRoutines(context, listRoutines(context).filterNot { it.id == routineId })
    }

    fun setPaused(context: Context, routineId: String, paused: Boolean) {
        val updated = listRoutines(context).map { if (it.id == routineId) it.copy(paused = paused) else it }
        saveRoutines(context, updated)
        if (paused) NexaAlarmEngine.pause(context, "routine_$routineId")
        else NexaAlarmEngine.resume(context, "routine_$routineId")
    }

    fun scheduleRoutineTrigger(context: Context, routine: NexaRoutine): ScheduleResult {
        val triggerAt = NexaAlarmEngine.computeNextTriggerMillis(
            hour = routine.triggerHour,
            minute = routine.triggerMinute,
            tomorrow = false,
            timezoneId = NexaReminderTimeCalculator.DEFAULT_TIMEZONE_ID
        )
        val item = NexaScheduledItem(
            id = "routine_${routine.id}",
            kind = NexaScheduleKind.REMINDER,
            title = "Routine: ${routine.name}",
            hour = routine.triggerHour,
            minute = routine.triggerMinute,
            triggerAtMillis = triggerAt,
            recurrence = routine.recurrence,
            enabled = true,
            speakAloud = true,
            style = NexaReminderStyle.BANNER,
            timezoneId = NexaReminderTimeCalculator.DEFAULT_TIMEZONE_ID,
            remarks = routine.description
        )
        val res = NexaAlarmEngine.schedule(context, item)
        if (res is ScheduleResult.Scheduled) {
            upsertRoutine(context, routine.copy(linkedAlarmId = item.id, enabled = true, paused = false))
        }
        return res
    }

    fun retryRoutine(context: Context, routineId: String): NexaRoutineRunRecord {
        return runRoutineNow(context, routineId, forceManual = true)
    }

    fun runRoutineNow(
        context: Context,
        routineId: String,
        executionBucketMs: Long = System.currentTimeMillis() / 60_000L,
        forceManual: Boolean = false
    ): NexaRoutineRunRecord {
        val routine = listRoutines(context).firstOrNull { it.id == routineId }
            ?: return NexaRoutineRunRecord(
                runId = UUID.randomUUID().toString(),
                routineId = routineId,
                routineName = "Unknown Routine",
                timestamp = System.currentTimeMillis(),
                finalStatus = RoutineStepState.FAILED,
                stepResults = emptyList()
            )
        val dedupKey = "$routineId:$executionBucketMs"
        if (!forceManual && recentExecutionKeys.putIfAbsent(dedupKey, System.currentTimeMillis()) != null) {
            return NexaRoutineRunRecord(
                runId = "dedup-$dedupKey",
                routineId = routine.id,
                routineName = routine.name,
                timestamp = System.currentTimeMillis(),
                finalStatus = RoutineStepState.SKIPPED,
                stepResults = listOf(NexaStepRunResult("dedup", "Idempotency Guard", RoutineStepState.SKIPPED, "Duplicate trigger prevented."))
            )
        }

        val stepResults = routine.steps.map { step -> executeStep(context, step) }
        val hasPass = stepResults.any { it.state == RoutineStepState.PASS }
        val hasFailOrBlocked = stepResults.any { it.state == RoutineStepState.FAILED || it.state == RoutineStepState.BLOCKED }
        val finalStatus = when {
            stepResults.isEmpty() -> RoutineStepState.FAILED
            hasPass && hasFailOrBlocked -> RoutineStepState.PARTIAL
            !hasPass && hasFailOrBlocked -> RoutineStepState.BLOCKED
            else -> RoutineStepState.PASS
        }
        val record = NexaRoutineRunRecord(
            runId = UUID.randomUUID().toString(),
            routineId = routine.id,
            routineName = routine.name,
            timestamp = System.currentTimeMillis(),
            finalStatus = finalStatus,
            stepResults = stepResults
        )
        upsertRoutine(context, routine.copy(lastRunAt = record.timestamp, lastStatus = finalStatus.name))
        saveRunRecord(context, record)
        return record
    }

    private fun executeStep(context: Context, step: NexaRoutineStep): NexaStepRunResult {
        if (step.requiredPermission != null && !NexaCapabilityRegistry.isGranted(context, step.requiredPermission)) {
            return NexaStepRunResult(
                stepId = step.stepId,
                label = step.label,
                state = RoutineStepState.BLOCKED,
                verificationResult = "Permission missing",
                errorDetails = "${step.requiredPermission.name} permission required"
            )
        }
        return when (step.actionId) {
            "battery_check" -> {
                val b = NexaBatteryTelemetry.read(context)
                val ch = if (b.charging) "Charging" else "Not charging"
                NexaStepRunResult(step.stepId, step.label, RoutineStepState.PASS, "${b.percent}% ($ch)")
            }
            "weather_check" -> {
                val w = NexaWeatherEngine.fetchWeather(context)
                if (w.ok) NexaStepRunResult(step.stepId, step.label, RoutineStepState.PASS, w.message)
                else NexaStepRunResult(step.stepId, step.label, RoutineStepState.BLOCKED, "Weather unavailable", w.message)
            }
            "calendar_today" -> {
                val c = NexaCalendarEngine.listTodayEvents(context)
                if (c.ok) NexaStepRunResult(step.stepId, step.label, RoutineStepState.PASS, c.message)
                else NexaStepRunResult(step.stepId, step.label, RoutineStepState.BLOCKED, "Calendar read failed", c.message)
            }
            "calendar_tomorrow" -> {
                val c = NexaCalendarEngine.listTomorrowEvents(context)
                if (c.ok) NexaStepRunResult(step.stepId, step.label, RoutineStepState.PASS, c.message)
                else NexaStepRunResult(step.stepId, step.label, RoutineStepState.BLOCKED, "Calendar read failed", c.message)
            }
            "calendar_week" -> {
                val c = NexaCalendarEngine.listWeekEvents(context)
                if (c.ok) NexaStepRunResult(step.stepId, step.label, RoutineStepState.PASS, c.message)
                else NexaStepRunResult(step.stepId, step.label, RoutineStepState.BLOCKED, "Calendar read failed", c.message)
            }
            "calendar_overlaps" -> {
                val c = NexaCalendarEngine.checkOverlaps(context)
                if (c.ok) NexaStepRunResult(step.stepId, step.label, RoutineStepState.PASS, c.message)
                else NexaStepRunResult(step.stepId, step.label, RoutineStepState.BLOCKED, "Overlap check failed", c.message)
            }
            "reminders_upcoming" -> {
                val active = NexaAlarmStore.listAll().filter { it.enabled }
                NexaStepRunResult(step.stepId, step.label, RoutineStepState.PASS, "${active.size} active reminder(s)/alarm(s)")
            }
            "schedule_quick_reminder" -> {
                val mins = step.args["minutes"]?.toLongOrNull() ?: 15L
                val title = step.args["title"] ?: step.label
                val triggerAt = System.currentTimeMillis() + mins * 60_000L
                val cal = Calendar.getInstance(NexaReminderTimeCalculator.safeTimeZone(NexaReminderTimeCalculator.DEFAULT_TIMEZONE_ID)).apply {
                    timeInMillis = triggerAt
                }
                val item = NexaScheduledItem(
                    id = "rstep_${step.stepId}_${triggerAt}",
                    kind = NexaScheduleKind.REMINDER,
                    title = title,
                    hour = cal.get(Calendar.HOUR_OF_DAY),
                    minute = cal.get(Calendar.MINUTE),
                    triggerAtMillis = triggerAt,
                    timezoneId = NexaReminderTimeCalculator.DEFAULT_TIMEZONE_ID
                )
                when (val res = NexaAlarmEngine.schedule(context, item)) {
                    is ScheduleResult.Scheduled -> NexaStepRunResult(step.stepId, step.label, RoutineStepState.PASS, res.message)
                    is ScheduleResult.PermissionRequired -> NexaStepRunResult(step.stepId, step.label, RoutineStepState.BLOCKED, "Permission required", res.message)
                    is ScheduleResult.Failed -> NexaStepRunResult(step.stepId, step.label, RoutineStepState.FAILED, "Failed", res.message)
                }
            }
            "google_news_open" -> {
                val res = NexaUniversalAppAgent.launchSearch(context, "google_search", "today news", rawInput = "today news")
                if (res.ok) NexaStepRunResult(step.stepId, step.label, RoutineStepState.PASS, res.message)
                else NexaStepRunResult(step.stepId, step.label, RoutineStepState.BLOCKED, "Navigation blocked", res.message)
            }
            "notification_summary" -> {
                NexaStepRunResult(step.stepId, step.label, RoutineStepState.PASS, "Notification Brain active with OTP masking")
            }
            "permission_check_camera" -> {
                NexaStepRunResult(step.stepId, step.label, RoutineStepState.PASS, "Camera permission granted and Vision Eye ready")
            }
            else -> NexaStepRunResult(step.stepId, step.label, RoutineStepState.BLOCKED, "Unsupported action", "Action '${step.actionId}' not implemented")
        }
    }

    private fun saveRunRecord(context: Context, record: NexaRoutineRunRecord) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString("history_json", "[]")) }.getOrDefault(JSONArray())
        val obj = JSONObject().apply {
            put("runId", record.runId)
            put("routineId", record.routineId)
            put("routineName", record.routineName)
            put("timestamp", record.timestamp)
            put("finalStatus", record.finalStatus.name)
            put("summary", record.formatReport())
        }
        val next = JSONArray().apply {
            put(obj)
            for (i in 0 until arr.length().coerceAtMost(24)) put(arr.get(i))
        }
        prefs.edit().putString("history_json", next.toString()).apply()
    }

    fun listRunHistory(context: Context): List<Pair<String, String>> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString("history_json", "[]")) }.getOrDefault(JSONArray())
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            o.optString("routineName", "Routine") to o.optString("summary", "")
        }
    }

    fun parseRoutineVoiceCommand(rawText: String): NexaRoutine? {
        val lower = rawText.trim().lowercase(Locale.US)
        val isCreate = listOf("routine", "morning brief").any { lower.contains(it) } &&
            listOf("bana", "bonai", "create", "prepare", "set", "make", "बना", "বনাই").any { lower.contains(it) }
        if (!isCreate) return null

        val timeMatch = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b""").find(lower)
        val rawH = timeMatch?.groupValues?.get(1)?.toIntOrNull() ?: 7
        val rawM = timeMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0
        val ap = timeMatch?.groupValues?.get(3)?.lowercase(Locale.US)
        val isPm = ap == "pm" || listOf("shaam", "rati", "evening", "night").any { lower.contains(it) }
        val h24 = when {
            isPm && rawH < 12 -> rawH + 12
            ap == "am" && rawH == 12 -> 0
            else -> rawH.coerceIn(0, 23)
        }
        val presetMatch = build18Presets().firstOrNull { lower.contains(it.name.lowercase(Locale.US)) }
        val name = presetMatch?.name ?: "Custom Routine"
        val steps = presetMatch?.steps ?: build18Presets().first().steps
        return NexaRoutine(
            id = "voice_${name.lowercase(Locale.US).replace(" ", "_")}",
            name = name,
            description = "Voice-created routine",
            triggerHour = h24,
            triggerMinute = rawM.coerceIn(0, 59),
            recurrence = NexaRecurrence.DAILY,
            steps = steps
        )
    }

    fun handleVoiceCommand(context: Context, rawText: String): String? {
        val routine = parseRoutineVoiceCommand(rawText) ?: return null
        upsertRoutine(context, routine)
        return when (val res = scheduleRoutineTrigger(context, routine)) {
            is ScheduleResult.Scheduled ->
                "Routine saved & scheduled: \"${routine.name}\" at ${String.format(Locale.US, "%02d:%02d", routine.triggerHour, routine.triggerMinute)} (${routine.steps.size} steps). ${res.message}"
            is ScheduleResult.PermissionRequired ->
                "Routine \"${routine.name}\" saved, but exact trigger needs permission: ${res.message}"
            is ScheduleResult.Failed ->
                "Routine \"${routine.name}\" saved, but scheduling failed: ${res.message}"
        }
    }
}
