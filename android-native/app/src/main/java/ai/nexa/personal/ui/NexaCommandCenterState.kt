package ai.nexa.personal.ui

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import ai.nexa.personal.core.NexaBatteryTelemetry
import ai.nexa.personal.core.NexaPerms
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.memory.room.RoomBackedNexaMemory
import ai.nexa.personal.power.HandGestureEngine
import ai.nexa.personal.power.MissionAgentEngine
import ai.nexa.personal.power.MissionStatus
import ai.nexa.personal.power.MoneyGuardianEngine
import ai.nexa.personal.power.NexaCalendarEngine
import ai.nexa.personal.power.NexaCalendarEvent
import ai.nexa.personal.power.NexaMission
import ai.nexa.personal.power.NexaRoutineEngine
import ai.nexa.personal.power.NexaWeatherEngine
import ai.nexa.personal.power.NexaWeatherSnapshot
import ai.nexa.personal.power.SelfImprovingEngine
import ai.nexa.personal.power.VisionMemoryEngine
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaCallControls
import ai.nexa.personal.service.NexaCallScreeningService
import ai.nexa.personal.service.NexaNotificationListener
import ai.nexa.personal.service.NexaScheduledItem
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class LivingGreeting(
    val headline: String,
    val dateLine: String,
    val contextLine: String
)

enum class BriefingPageKind(val label: String) {
    BRIEFING("Briefing"),
    NEXT_EVENT("Next Event"),
    MISSION("Mission"),
    MEMORY("Memory"),
    SUGGESTION("Suggestion")
}

data class BriefingCardItem(
    val kind: BriefingPageKind,
    val title: String,
    val headline: String,
    val detail: String,
    val badge: String,
    val isRealData: Boolean,
    val actionLabel: String = "",
    val actionCommand: String = ""
)

data class ContextSuggestionChip(
    val id: String,
    val label: String,
    val command: String
)

enum class QuickActionPillId(val defaultLabel: String) {
    VISION_EYE("Vision Eye"),
    TYPE_TO_NEXA("Type to NEXA"),
    ROUTINES("Routines"),
    TOOLS("Tools"),
    TRANSLATE("Translate")
}

data class QuickActionPill(
    val id: QuickActionPillId,
    val label: String
)

data class HeyNexaStatusUi(
    val label: String,
    val detail: String,
    val isListening: Boolean,
    val isWarning: Boolean
)

data class GuardianStripState(
    val callShieldActive: Boolean,
    val blockedCount: Int,
    val recentNotificationsCount: Int,
    val latestMaskedNotification: String,
    val micGranted: Boolean,
    val calendarGranted: Boolean,
    val batteryPct: Int,
    val isCharging: Boolean,
    val thermalWarning: String?
)

data class DayTimelineEntry(
    val timeMillis: Long,
    val timeLabel: String,
    val title: String,
    val sourceKind: String,
    val isNowMarker: Boolean = false
)

enum class CommandCenterMode(
    val title: String,
    val subtitle: String,
    val available: Boolean
) {
    TALK("Talk", "Live voice assistant", true),
    VISION("Vision", "CameraX live vision & OCR", true),
    TYPE("Type", "Local-only command & chat", true),
    MISSION("Mission", "Multi-step agent workspace", true),
    STUDY("Study", "Local notes & Q&A in Type", true),
    CREATOR("Creator", "Draft & brainstorm in Type", true)
}

data class Stage3StatusSnapshot(
    val callShieldReady: Boolean,
    val blockedCount: Int,
    val mediaPlaying: Boolean,
    val handGestureEnabled: Boolean,
    val handGestureReady: Boolean,
    val visionHistoryCount: Int,
    val expenseCount: Int,
    val moneySummary: String,
    val teachableCount: Int
)

object NexaCommandCenterLogic {

    const val PREF_QUICK_ACTION_ORDER = "nexa_quick_action_order_v1"
    const val MAX_BRIEFING_CARDS = 1 // 1 swipeable primary card visible at a time
    const val MAX_SUGGESTION_CHIPS = 3
    const val MAX_QUICK_ACTION_PILLS = 5

    fun buildLivingGreeting(
        languageCode: String,
        hour24: Int,
        nowMillis: Long = System.currentTimeMillis(),
        batteryPct: Int = -1,
        isCharging: Boolean = false,
        nextReminderTitle: String? = null,
        activeRemindersCount: Int = 0,
        weatherSummary: String? = null
    ): LivingGreeting {
        val lang = languageCode.lowercase(Locale.US)
        val headline = when {
            lang.startsWith("as") -> when (hour24) {
                in 5..11 -> "সুপ্ৰভাত"
                in 12..16 -> "শুভ দুপৰীয়া"
                in 17..20 -> "শুভ সন্ধ্যা"
                else -> "শুভ ৰাত্ৰি"
            }
            lang.startsWith("hi") -> when (hour24) {
                in 5..11 -> "सुप्रभात"
                in 12..16 -> "नमस्कार"
                in 17..20 -> "शुभ संध्या"
                else -> "शुभ रात्रि"
            }
            else -> when (hour24) {
                in 5..11 -> "Good morning"
                in 12..16 -> "Good afternoon"
                in 17..20 -> "Good evening"
                else -> "Good night"
            }
        }
        val dateLine = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date(nowMillis))
        val contextLine = when {
            batteryPct in 1..15 && !isCharging -> "Battery at $batteryPct% · Consider Battery Saver"
            !nextReminderTitle.isNullOrBlank() -> "Next: $nextReminderTitle"
            activeRemindersCount > 0 && batteryPct >= 0 ->
                "$activeRemindersCount ${if (activeRemindersCount == 1) "reminder" else "reminders"} today · Battery $batteryPct%"
            activeRemindersCount > 0 ->
                "$activeRemindersCount ${if (activeRemindersCount == 1) "reminder" else "reminders"} active"
            batteryPct >= 0 -> "Battery $batteryPct%${if (isCharging) " charging" else ""} · Local-first AI"
            !weatherSummary.isNullOrBlank() -> weatherSummary
            else -> "Local-first AI core ready"
        }
        return LivingGreeting(headline = headline, dateLine = dateLine, contextLine = contextLine)
    }

    fun buildBriefingPagesFromData(
        weather: NexaWeatherSnapshot?,
        nextReminder: NexaScheduledItem?,
        nextCalendarEvent: NexaCalendarEvent?,
        calendarGranted: Boolean,
        activeMission: NexaMission?,
        memoryCount: Int,
        latestMemoryPreview: String?,
        routinesCount: Int,
        batteryPct: Int,
        isCharging: Boolean
    ): List<BriefingCardItem> {
        val briefingHeadline = buildString {
            if (weather != null) {
                append("${weather.city} ${weather.temperatureC.toInt()}°C · ${weather.condition}")
            } else {
                append("Command Center Ready")
            }
        }
        val briefingDetail = buildString {
            if (batteryPct >= 0) {
                append("Battery $batteryPct%${if (isCharging) " (Charging)" else ""}")
            }
            if (nextReminder != null) {
                if (isNotEmpty()) append(" · ")
                append("Next: ${nextReminder.title}")
            } else if (routinesCount > 0) {
                if (isNotEmpty()) append(" · ")
                append("$routinesCount routines ready")
            }
            if (isEmpty()) append("Tap Talk or choose a quick action below.")
        }

        val eventCard = when {
            nextCalendarEvent != null -> {
                val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(nextCalendarEvent.startMillis))
                BriefingCardItem(
                    kind = BriefingPageKind.NEXT_EVENT,
                    title = "Next Calendar Event",
                    headline = nextCalendarEvent.title,
                    detail = "$timeStr · ${nextCalendarEvent.calendarName}",
                    badge = "Calendar",
                    isRealData = true,
                    actionLabel = "Open Calendar",
                    actionCommand = "open_calendar"
                )
            }
            nextReminder != null -> {
                val timeStr = String.format(Locale.US, "%02d:%02d", nextReminder.hour, nextReminder.minute)
                BriefingCardItem(
                    kind = BriefingPageKind.NEXT_EVENT,
                    title = "Next Reminder",
                    headline = nextReminder.title,
                    detail = "Scheduled at $timeStr",
                    badge = "Reminder",
                    isRealData = true,
                    actionLabel = "View Reminders",
                    actionCommand = "open_reminders"
                )
            }
            !calendarGranted -> BriefingCardItem(
                kind = BriefingPageKind.NEXT_EVENT,
                title = "Next Event",
                headline = "Calendar permission not granted",
                detail = "Grant Calendar access in Permissions to show real upcoming events.",
                badge = "Permission",
                isRealData = false,
                actionLabel = "Open Calendar",
                actionCommand = "open_calendar"
            )
            else -> BriefingCardItem(
                kind = BriefingPageKind.NEXT_EVENT,
                title = "Next Event",
                headline = "Your schedule is clear",
                detail = "No upcoming calendar events or reminders. Say \"Kali 7 tat alarm laga\" to add one.",
                badge = "Clear",
                isRealData = false,
                actionLabel = "Add Reminder",
                actionCommand = "open_reminders"
            )
        }

        val missionCard = if (activeMission != null) {
            val total = activeMission.steps.size.coerceAtLeast(1)
            val currentStep = activeMission.steps.getOrNull(activeMission.completedSteps) ?: "In progress"
            BriefingCardItem(
                kind = BriefingPageKind.MISSION,
                title = "Active Mission",
                headline = activeMission.goal,
                detail = "Step ${activeMission.completedSteps}/$total · $currentStep",
                badge = "Live",
                isRealData = true,
                actionLabel = "Mission Studio",
                actionCommand = "open_missions"
            )
        } else {
            BriefingCardItem(
                kind = BriefingPageKind.MISSION,
                title = "Mission & Routines",
                headline = "$routinesCount automation routines available",
                detail = "No active multi-step mission right now. Open Mission Studio to launch one.",
                badge = "Ready",
                isRealData = false,
                actionLabel = "Mission Studio",
                actionCommand = "open_missions"
            )
        }

        val memoryCard = if (memoryCount > 0) {
            BriefingCardItem(
                kind = BriefingPageKind.MEMORY,
                title = "Memory Recall",
                headline = "$memoryCount saved local ${if (memoryCount == 1) "memory" else "memories"}",
                detail = latestMemoryPreview?.take(88) ?: "Encrypted locally on your device.",
                badge = "Encrypted",
                isRealData = true,
                actionLabel = "Open Memory",
                actionCommand = "open_memory"
            )
        } else {
            BriefingCardItem(
                kind = BriefingPageKind.MEMORY,
                title = "Memory Recall",
                headline = "No saved memories yet",
                detail = "Save preferences or notes locally in Type to NEXA or Memory.",
                badge = "Local",
                isRealData = false,
                actionLabel = "Open Memory",
                actionCommand = "open_memory"
            )
        }

        val suggestionCard = BriefingCardItem(
            kind = BriefingPageKind.SUGGESTION,
            title = "Smart Suggestion",
            headline = if (batteryPct in 1..20 && !isCharging) "Battery is at $batteryPct%" else "Try Live Vision",
            detail = if (batteryPct in 1..20 && !isCharging) {
                "Open Command Hub to check battery health or enable Battery Saver."
            } else {
                "Long-press the Orb or tap Open Vision to scan text and scenes locally."
            },
            badge = "",
            isRealData = false,
            actionLabel = if (batteryPct in 1..20 && !isCharging) "Open Hub" else "Open Vision",
            actionCommand = if (batteryPct in 1..20 && !isCharging) "open_hub" else "open_vision"
        )

        return listOf(
            BriefingCardItem(
                kind = BriefingPageKind.BRIEFING,
                title = "Daily Briefing",
                headline = briefingHeadline,
                detail = briefingDetail,
                badge = if (weather?.isCached == true) "Offline cache" else "Live",
                isRealData = weather != null || nextReminder != null || batteryPct >= 0,
                actionLabel = "Details",
                actionCommand = "open_weather"
            ),
            eventCard,
            missionCard,
            memoryCard,
            suggestionCard
        )
    }

    /** Clean, non-intrusive 5-page auto-swiping carousel for the Home screen bottom (Screenshot 2 style). */
    fun buildHomeCarouselPages(
        weather: NexaWeatherSnapshot?,
        nextReminder: NexaScheduledItem?,
        nextCalendarEvent: NexaCalendarEvent?,
        activeMission: NexaMission?,
        routinesCount: Int,
        batteryPct: Int,
        isCharging: Boolean
    ): List<BriefingCardItem> {
        val reminderPage = if (nextReminder != null) {
            val timeStr = String.format(Locale.US, "%02d:%02d", nextReminder.hour, nextReminder.minute)
            BriefingCardItem(
                kind = BriefingPageKind.NEXT_EVENT,
                title = "Upcoming Reminder",
                headline = nextReminder.title,
                detail = "Scheduled at $timeStr",
                badge = "",
                isRealData = true,
                actionLabel = "View",
                actionCommand = "open_reminders"
            )
        } else {
            BriefingCardItem(
                kind = BriefingPageKind.NEXT_EVENT,
                title = "Reminders",
                headline = "No upcoming reminders",
                detail = "Tap to schedule a reminder or alarm",
                badge = "",
                isRealData = false,
                actionLabel = "Add",
                actionCommand = "open_reminders"
            )
        }

        val eventPage = if (nextCalendarEvent != null) {
            val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(nextCalendarEvent.startMillis))
            BriefingCardItem(
                kind = BriefingPageKind.NEXT_EVENT,
                title = "Next Event",
                headline = nextCalendarEvent.title,
                detail = "$timeStr · ${nextCalendarEvent.calendarName}",
                badge = "",
                isRealData = true,
                actionLabel = "Calendar",
                actionCommand = "open_calendar"
            )
        } else {
            BriefingCardItem(
                kind = BriefingPageKind.NEXT_EVENT,
                title = "Calendar",
                headline = "Schedule is clear",
                detail = "Tap to view or add events",
                badge = "",
                isRealData = false,
                actionLabel = "Open",
                actionCommand = "open_calendar"
            )
        }

        val briefingPage = BriefingCardItem(
            kind = BriefingPageKind.BRIEFING,
            title = "Briefing",
            headline = if (activeMission != null) activeMission.goal else "NEXA Core Ready",
            detail = buildString {
                if (batteryPct >= 0) append("Battery $batteryPct%${if (isCharging) " charging" else ""}")
                if (isNotEmpty()) append(" · ")
                append("$routinesCount routines ready")
            },
            badge = "",
            isRealData = batteryPct >= 0 || activeMission != null,
            actionLabel = "Hub",
            actionCommand = "open_hub"
        )

        val weatherPage = if (weather != null) {
            BriefingCardItem(
                kind = BriefingPageKind.SUGGESTION,
                title = "Weather",
                headline = "${weather.city} · ${weather.temperatureC.toInt()}°C · ${weather.condition}",
                detail = "Rain ${weather.todayRainProbPct}% · Feels like ${weather.feelsLikeC.toInt()}°C",
                badge = "",
                isRealData = true,
                actionLabel = "Forecast",
                actionCommand = "open_weather"
            )
        } else {
            BriefingCardItem(
                kind = BriefingPageKind.SUGGESTION,
                title = "Weather",
                headline = "Local forecast",
                detail = "Tap to refresh live weather",
                badge = "",
                isRealData = false,
                actionLabel = "Check",
                actionCommand = "open_weather"
            )
        }

        val routinePage = BriefingCardItem(
            kind = BriefingPageKind.MISSION,
            title = "Routines",
            headline = "$routinesCount smart routines ready",
            detail = "Tap to run or customize automations",
            badge = "",
            isRealData = true,
            actionLabel = "Studio",
            actionCommand = "open_missions"
        )

        return listOf(reminderPage, eventPage, briefingPage, weatherPage, routinePage)
    }

    fun buildContextSuggestionChips(
        hour24: Int,
        batteryPct: Int,
        isCharging: Boolean
    ): List<ContextSuggestionChip> {
        val chips = when {
            batteryPct in 1..20 && !isCharging -> listOf(
                ContextSuggestionChip("bat_saver", "Battery saver on kora", "Battery saver on kora"),
                ContextSuggestionChip("bat_usage", "Battery usage check kora", "Battery usage check kora"),
                ContextSuggestionChip("bat_status", "Battery kitni hai?", "Battery kitni hai?")
            )
            hour24 in 5..11 -> listOf(
                ContextSuggestionChip("morn_news", "Ajir news kowa", "Aaj ka news kya hai, Google pe search kar do"),
                ContextSuggestionChip("morn_weather", "Weather kowa", "NEXA, ajir weather kowa"),
                ContextSuggestionChip("morn_plan", "Dinor plan bonowa", "Mor dinor plan kowa")
            )
            hour24 >= 20 || hour24 < 5 -> listOf(
                ContextSuggestionChip("night_alarm", "Kali 7 tat alarm laga", "Kali 7 tat alarm laga"),
                ContextSuggestionChip("night_routine", "Good night routine", "Start good night routine"),
                ContextSuggestionChip("night_weather", "Kalir weather", "Kalir weather kenekuwa?")
            )
            else -> listOf(
                ContextSuggestionChip("day_weather", "Weather kowa", "NEXA, ajir weather kowa"),
                ContextSuggestionChip("day_plan", "Mor dinor plan kowa", "Mor dinor plan kowa"),
                ContextSuggestionChip("day_rem", "Next reminder", "What's my next reminder?")
            )
        }
        return chips.take(MAX_SUGGESTION_CHIPS)
    }

    fun defaultQuickActionOrder(): List<QuickActionPillId> = QuickActionPillId.entries.take(MAX_QUICK_ACTION_PILLS)

    fun parseQuickActionOrder(raw: String?): List<QuickActionPillId> {
        if (raw.isNullOrBlank()) return defaultQuickActionOrder()
        val parsed = raw.split(",")
            .mapNotNull { token -> QuickActionPillId.entries.firstOrNull { it.name == token.trim() } }
            .distinct()
        val missing = QuickActionPillId.entries.filter { it !in parsed }
        return (parsed + missing).take(MAX_QUICK_ACTION_PILLS)
    }

    fun serializeQuickActionOrder(order: List<QuickActionPillId>): String =
        order.distinct().take(MAX_QUICK_ACTION_PILLS).joinToString(",") { it.name }

    fun moveQuickActionPill(
        order: List<QuickActionPillId>,
        fromIndex: Int,
        toIndex: Int
    ): List<QuickActionPillId> {
        if (fromIndex !in order.indices || toIndex !in order.indices || fromIndex == toIndex) return order
        val mutable = order.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        return mutable
    }

    fun loadQuickActionOrder(context: Context): List<QuickActionPillId> {
        val prefs = context.getSharedPreferences("nexa_ui_prefs", Context.MODE_PRIVATE)
        return parseQuickActionOrder(prefs.getString(PREF_QUICK_ACTION_ORDER, null))
    }

    fun saveQuickActionOrder(context: Context, order: List<QuickActionPillId>) {
        val prefs = context.getSharedPreferences("nexa_ui_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString(PREF_QUICK_ACTION_ORDER, serializeQuickActionOrder(order)).apply()
    }

    fun evaluateHeyNexaStatus(
        micGranted: Boolean,
        wakeRunning: Boolean,
        heyNexaEnabled: Boolean,
        wakeModelReady: Boolean,
        batteryRestricted: Boolean
    ): HeyNexaStatusUi {
        return when {
            !micGranted -> HeyNexaStatusUi(
                label = "Mic permission missing · Tap to grant",
                detail = "Microphone access is required for Hey NEXA wake detection.",
                isListening = false,
                isWarning = true
            )
            wakeRunning -> HeyNexaStatusUi(
                label = "Hey NEXA listening",
                detail = "Wake listener active · Tap to run wake test",
                isListening = true,
                isWarning = false
            )
            heyNexaEnabled && !wakeModelReady -> HeyNexaStatusUi(
                label = "Wake model unavailable · Tap to setup",
                detail = "Install or download the wake-word pack to enable hands-free listening.",
                isListening = false,
                isWarning = true
            )
            heyNexaEnabled && batteryRestricted -> HeyNexaStatusUi(
                label = "Background restricted · Tap to fix",
                detail = "Battery optimization may pause Hey NEXA in the background.",
                isListening = false,
                isWarning = true
            )
            heyNexaEnabled -> HeyNexaStatusUi(
                label = "Hey NEXA starting · Tap to test",
                detail = "Wake service is initializing.",
                isListening = false,
                isWarning = false
            )
            else -> HeyNexaStatusUi(
                label = "Hey NEXA off · Tap to turn on",
                detail = "Enable hands-free wake detection.",
                isListening = false,
                isWarning = false
            )
        }
    }

    fun buildDayTimelineFromData(
        reminders: List<NexaScheduledItem>,
        calendarEvents: List<NexaCalendarEvent>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<DayTimelineEntry> {
        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        val items = mutableListOf<DayTimelineEntry>()
        reminders.filter { it.enabled }.take(6).forEach { rem ->
            items.add(
                DayTimelineEntry(
                    timeMillis = rem.triggerAtMillis,
                    timeLabel = fmt.format(Date(rem.triggerAtMillis)),
                    title = rem.title,
                    sourceKind = if (rem.kind.name == "ALARM") "Alarm" else "Reminder"
                )
            )
        }
        calendarEvents.take(6).forEach { ev ->
            items.add(
                DayTimelineEntry(
                    timeMillis = ev.startMillis,
                    timeLabel = fmt.format(Date(ev.startMillis)),
                    title = ev.title,
                    sourceKind = "Calendar"
                )
            )
        }
        items.add(
            DayTimelineEntry(
                timeMillis = nowMillis,
                timeLabel = fmt.format(Date(nowMillis)),
                title = "Now",
                sourceKind = "Current time",
                isNowMarker = true
            )
        )
        return items.sortedBy { it.timeMillis }
    }

    suspend fun loadBriefingPages(context: Context): List<BriefingCardItem> {
        val weather = NexaWeatherEngine.getCachedSnapshot(context)
        val nextReminder = NexaAlarmStore.nextUpcoming()
        val calGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        val calEvents = if (calGranted) {
            val now = System.currentTimeMillis()
            runCatching { NexaCalendarEngine.listEvents(context, now, now + 86_400_000L) }.getOrDefault(emptyList())
        } else emptyList()
        val activeMission = runCatching {
            MissionAgentEngine.listAll().firstOrNull { it.status == MissionStatus.ACTIVE }
        }.getOrNull()
        val facts = runCatching { RoomBackedNexaMemory(context).factsList() }.getOrDefault(emptyList())
        val routinesCount = runCatching { NexaRoutineEngine.listRoutines(context).size }.getOrDefault(18)
        val battery = runCatching { NexaBatteryTelemetry.read(context) }.getOrNull()
        return buildBriefingPagesFromData(
            weather = weather,
            nextReminder = nextReminder,
            nextCalendarEvent = calEvents.firstOrNull(),
            calendarGranted = calGranted,
            activeMission = activeMission,
            memoryCount = facts.size,
            latestMemoryPreview = facts.firstOrNull()?.let { "${it.first}: ${it.second}" },
            routinesCount = routinesCount,
            batteryPct = battery?.percent ?: -1,
            isCharging = battery?.charging ?: false
        )
    }

    suspend fun loadHomeCarouselPages(context: Context): List<BriefingCardItem> {
        val weather = NexaWeatherEngine.getCachedSnapshot(context)
        val nextReminder = NexaAlarmStore.nextUpcoming()
        val calGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        val calEvents = if (calGranted) {
            val now = System.currentTimeMillis()
            runCatching { NexaCalendarEngine.listEvents(context, now, now + 86_400_000L) }.getOrDefault(emptyList())
        } else emptyList()
        val activeMission = runCatching {
            MissionAgentEngine.listAll().firstOrNull { it.status == MissionStatus.ACTIVE }
        }.getOrNull()
        val routinesCount = runCatching { NexaRoutineEngine.listRoutines(context).size }.getOrDefault(18)
        val battery = runCatching { NexaBatteryTelemetry.read(context) }.getOrNull()
        return buildHomeCarouselPages(
            weather = weather,
            nextReminder = nextReminder,
            nextCalendarEvent = calEvents.firstOrNull(),
            activeMission = activeMission,
            routinesCount = routinesCount,
            batteryPct = battery?.percent ?: -1,
            isCharging = battery?.charging ?: false
        )
    }

    fun loadGuardianState(context: Context): GuardianStripState {
        val blocked = runCatching { NexaCallScreeningService.listBlockedNumbers().size }.getOrDefault(0)
        val notifs = runCatching { NexaNotificationListener.latest(3) }.getOrDefault(emptyList())
        val latestSafe = notifs.firstOrNull()?.let {
            val safeTitle = NexaNotificationListener.maskSensitiveOtp(it.title)
            val safeText = NexaNotificationListener.maskSensitiveOtp(it.text)
            "$safeTitle: $safeText".take(72)
        } ?: "No recent notifications · OTP masking active"
        val micGranted = NexaPerms.mic(context)
        val calGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        val battery = runCatching { NexaBatteryTelemetry.read(context) }.getOrNull()
        val tempTenths = runCatching {
            context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        }.getOrDefault(0)
        val thermal = if (tempTenths >= 420) {
            "Device warm (${tempTenths / 10}°C)"
        } else null
        return GuardianStripState(
            callShieldActive = NexaPerms.callScreeningRole(context),
            blockedCount = blocked,
            recentNotificationsCount = notifs.size,
            latestMaskedNotification = latestSafe,
            micGranted = micGranted,
            calendarGranted = calGranted,
            batteryPct = battery?.percent ?: -1,
            isCharging = battery?.charging ?: false,
            thermalWarning = thermal
        )
    }

    fun isBatteryRestricted(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            !pm.isIgnoringBatteryOptimizations(context.packageName)
        } else false
    }

    fun loadStage3Snapshot(context: Context): Stage3StatusSnapshot {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val playing = runCatching { audio?.isMusicActive == true }.getOrDefault(false)
        return Stage3StatusSnapshot(
            callShieldReady = NexaCallControls.canAnswerOrEnd(context),
            blockedCount = runCatching { NexaCallScreeningService.listBlockedNumbers().size }.getOrDefault(0),
            mediaPlaying = playing,
            handGestureEnabled = runCatching { HandGestureEngine.isEnabled() }.getOrDefault(false),
            handGestureReady = runCatching { HandGestureEngine.isModelReady(context) }.getOrDefault(false),
            visionHistoryCount = runCatching { VisionMemoryEngine.listAll().size }.getOrDefault(0),
            expenseCount = runCatching { MoneyGuardianEngine.listExpenses().size }.getOrDefault(0),
            moneySummary = runCatching { MoneyGuardianEngine.summaryText() }.getOrDefault("No expenses logged"),
            teachableCount = runCatching { SelfImprovingEngine.listCorrections().size }.getOrDefault(0)
        )
    }

    enum class NexaWaveformMode {
        MUTED,
        ERROR,
        SUCCESS,
        WAKE_PULSE,
        LISTENING,
        THINKING,
        SPEAKING,
        CHARGING_IDLE,
        IDLE_BREATHING
    }

    fun resolveWaveformMode(
        state: ai.nexa.personal.core.NexaState,
        muted: Boolean,
        isError: Boolean,
        isSuccess: Boolean,
        isCharging: Boolean
    ): NexaWaveformMode = when {
        muted -> NexaWaveformMode.MUTED
        isError -> NexaWaveformMode.ERROR
        isSuccess -> NexaWaveformMode.SUCCESS
        state == ai.nexa.personal.core.NexaState.WAKE_DETECTED -> NexaWaveformMode.WAKE_PULSE
        state == ai.nexa.personal.core.NexaState.ACTIVE_LISTENING ||
            state == ai.nexa.personal.core.NexaState.FOLLOWUP_4S -> NexaWaveformMode.LISTENING
        state == ai.nexa.personal.core.NexaState.THINKING_OR_EXECUTING ||
            state == ai.nexa.personal.core.NexaState.HANDOFF_150MS -> NexaWaveformMode.THINKING
        state == ai.nexa.personal.core.NexaState.SPEAKING_WITH_BARGE_IN -> NexaWaveformMode.SPEAKING
        isCharging -> NexaWaveformMode.CHARGING_IDLE
        else -> NexaWaveformMode.IDLE_BREATHING
    }

    fun computeWaveformBarFactor(
        mode: NexaWaveformMode,
        barIndex: Int,
        barCount: Int,
        phase: Float,
        amplitude: Float,
        reducedMotion: Boolean
    ): Float {
        val mid = (barCount - 1).coerceAtLeast(1) / 2f
        val distFromCenter = kotlin.math.abs(barIndex - mid) / mid
        val envelope = (1f - distFromCenter * 0.78f).coerceIn(0.16f, 1f)
        val amp = amplitude.coerceIn(0f, 1f)
        val effPhase = if (reducedMotion) 0f else phase
        return when (mode) {
            NexaWaveformMode.MUTED -> 0.14f
            NexaWaveformMode.ERROR -> (0.28f + 0.36f * kotlin.math.abs(kotlin.math.sin(effPhase * 2f + barIndex * 0.5f))) * envelope
            NexaWaveformMode.SUCCESS -> (0.35f + 0.45f * kotlin.math.abs(kotlin.math.cos(effPhase - distFromCenter * 2.5f))) * envelope
            NexaWaveformMode.WAKE_PULSE -> {
                val ripple = kotlin.math.abs(kotlin.math.sin(effPhase * 1.4f - distFromCenter * 3.6f))
                (0.28f + 0.65f * ripple) * envelope
            }
            NexaWaveformMode.LISTENING -> {
                val reactive = 0.22f + amp * 0.78f * kotlin.math.abs(kotlin.math.sin(effPhase * 1.5f + barIndex * 0.45f))
                reactive * envelope
            }
            NexaWaveformMode.THINKING -> {
                val flow = kotlin.math.abs(kotlin.math.sin(effPhase * 1.2f - barIndex * 0.26f))
                (0.24f + 0.54f * flow) * envelope
            }
            NexaWaveformMode.SPEAKING -> {
                val smoothWave = 0.28f + (0.30f + amp * 0.68f) * kotlin.math.abs(kotlin.math.sin(effPhase + barIndex * 0.32f))
                smoothWave * envelope
            }
            NexaWaveformMode.CHARGING_IDLE -> {
                val breath = 0.42f + 0.34f * (0.5f + 0.5f * kotlin.math.sin(effPhase * 0.8f - distFromCenter * 2.4f))
                breath * envelope
            }
            NexaWaveformMode.IDLE_BREATHING -> {
                val breath = 0.38f + 0.36f * (0.5f + 0.5f * kotlin.math.sin(effPhase * 0.7f + barIndex * 0.24f))
                breath * envelope
            }
        }.coerceIn(0.14f, 1f)
    }
}
