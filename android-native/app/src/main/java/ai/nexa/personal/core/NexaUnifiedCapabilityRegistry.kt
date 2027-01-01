package ai.nexa.personal.core

import android.content.Context
import ai.nexa.personal.ai.NexaRouter
import ai.nexa.personal.ai.NexaTools
import ai.nexa.personal.plugins.NexaPluginRegistry
import ai.nexa.personal.plugins.NexaPluginRunner
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaAlarmVoiceParser
import org.json.JSONObject
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class NexaRiskLevel {
    LOW,
    MEDIUM_CONFIRM,
    HIGH_NEVER_AUTO
}

enum class NexaInvocationSource {
    LOCAL_VOICE,
    LIVE_VOICE,
    TEXT,
    RADIAL_MENU,
    PLUGIN_CENTER,
    AUTOMATION
}

data class CapabilityDefinition(
    val id: String,
    val displayName: String,
    val powerNumber: Int? = null,
    val category: String,
    val aliases: List<String> = emptyList(),
    val voiceExamples: List<String> = emptyList(),
    val requiredArgs: List<String> = emptyList(),
    val requiredPermissions: List<NexaCapabilityId> = emptyList(),
    val riskLevel: NexaRiskLevel = NexaRiskLevel.LOW,
    val offlineSupported: Boolean = true,
    val offlineFallback: String = "Runs on-device",
    val supportsCancellation: Boolean = false
)

data class CapabilityCommand(
    val commandId: String = UUID.randomUUID().toString(),
    val capabilityId: String,
    val args: Map<String, String> = emptyMap(),
    val rawText: String = "",
    val source: NexaInvocationSource = NexaInvocationSource.TEXT,
    val confirmed: Boolean = false
)

data class CapabilityExecutionResult(
    val commandId: String,
    val capabilityId: String,
    val ok: Boolean,
    val verified: Boolean,
    val message: String,
    val requiresConfirmation: Boolean = false,
    val missingPermission: NexaCapabilityId? = null,
    val deduplicated: Boolean = false
)

data class CapabilityRouteMatch(
    val capability: CapabilityDefinition?,
    val confidence: Float,
    val needsClarification: Boolean = false,
    val clarificationPrompt: String? = null
)

/**
 * Single Unified Capability Registry for NEXA ONE v1.1.10 (30 Power System).
 * Connects Local Voice, Gemini Live Voice, Text Commands, Orb Radial Menu,
 * Plugin Center, and Automation Engine to one canonical capability & verification layer.
 */
object NexaUnifiedCapabilityRegistry {

    private val recentCommands = ConcurrentHashMap<String, Long>()
    private const val DEDUP_WINDOW_MS = 5_000L

    val capabilities: List<CapabilityDefinition> = listOf(
        // Power 1–20
        CapabilityDefinition("hand_gesture", "Hand Gesture Control", 1, "Vision & Control",
            aliases = listOf("gesture mode", "hand gesture", "camera gesture"),
            voiceExamples = listOf("Turn on hand gesture mode", "Gesture mode on kora"),
            requiredPermissions = listOf(NexaCapabilityId.CAMERA), offlineSupported = true, supportsCancellation = true),
        CapabilityDefinition("zomato_agent", "Zomato Food Agent", 2, "Universal App Agent",
            aliases = listOf("zomato", "order food", "chicken roll"),
            voiceExamples = listOf("Zomato-t 2ta chicken roll bisara", "Compare chicken roll on Zomato"),
            requiredPermissions = listOf(NexaCapabilityId.ACCESSIBILITY), riskLevel = NexaRiskLevel.HIGH_NEVER_AUTO, offlineSupported = false,
            offlineFallback = "Stops before payment; user completes payment", supportsCancellation = true),
        CapabilityDefinition("google_search", "Google Web Search", 3, "Search & Knowledge",
            aliases = listOf("google search", "search", "web search"),
            voiceExamples = listOf("Google-t weather search kora", "Search best phone under 15000"),
            offlineSupported = false, offlineFallback = "Saves query for retry when offline"),
        CapabilityDefinition("jiohotstar_play", "JioHotstar Media Play", 4, "Universal App Agent",
            aliases = listOf("hotstar", "jiohotstar", "play movie"),
            voiceExamples = listOf("JioHotstar-t movie play kora", "Hotstar khuli bisara"),
            requiredPermissions = listOf(NexaCapabilityId.ACCESSIBILITY), riskLevel = NexaRiskLevel.MEDIUM_CONFIRM, offlineSupported = false, supportsCancellation = true),
        CapabilityDefinition("reminder_alarm_voice", "Reminder & Alarm Engine", 5, "Daily Life",
            aliases = listOf("set_alarm", "create_reminder", "list_reminders", "cancel_alarm", "snooze_alarm", "alarm", "reminder", "timer"),
            voiceExamples = listOf("Set alarm for 7 AM", "Kal subah 7 baje alarm lagao", "Kali puwa 7 tat alarm logua"),
            requiredPermissions = listOf(NexaCapabilityId.EXACT_ALARM, NexaCapabilityId.NOTIFICATIONS), offlineSupported = true, supportsCancellation = true),
        CapabilityDefinition("calendar_sync", "Calendar & Event Sync", 5, "Daily Life",
            aliases = listOf("calendar_create", "calendar_list", "calendar_next", "calendar_update", "calendar_delete", "calendar", "event", "meeting", "schedule"),
            voiceExamples = listOf("Kalile 10 tat meeting calendar-t add kora", "Aaji ki ki event ase", "Next event ketia", "Meeting cancel kora"),
            requiredPermissions = listOf(NexaCapabilityId.CALENDAR_READ, NexaCapabilityId.CALENDAR_WRITE), offlineSupported = true,
            offlineFallback = "Uses Android Calendar Provider (reads/writes synced Google Calendar & device events)", supportsCancellation = true),
        CapabilityDefinition("call_message_secretary", "Call & Message Secretary", 6, "Communication",
            aliases = listOf("call_contact", "send_whatsapp", "draft_sms", "call", "whatsapp", "sms"),
            voiceExamples = listOf("Call Mom", "Draft WhatsApp message"),
            riskLevel = NexaRiskLevel.MEDIUM_CONFIRM, offlineSupported = true,
            offlineFallback = "Opens dialer/composer draft; never auto-sends without confirmation"),
        CapabilityDefinition("vision_eye", "Vision Eye (CameraX + OCR)", 7, "Vision & Control",
            aliases = listOf("open camera", "open_nexa_camera", "ask_live_camera_vision", "camera_control", "camera", "ocr", "qr"),
            voiceExamples = listOf("Open Camera", "What do you see?", "Ki dekhisa?"),
            requiredPermissions = listOf(NexaCapabilityId.CAMERA), offlineSupported = true,
            offlineFallback = "ML Kit OCR, barcode & object detection run offline", supportsCancellation = true),
        CapabilityDefinition("notification_brain", "Notification Brain", 8, "Communication",
            aliases = listOf("summarize notifications", "notifications", "missed alerts"),
            voiceExamples = listOf("Summarise my notifications", "Important notifications ki ase"),
            requiredPermissions = listOf(NexaCapabilityId.NOTIFICATION_LISTENER), offlineSupported = true),
        CapabilityDefinition("document_brain", "Document Brain", 9, "Knowledge & Files",
            aliases = listOf("read document", "pdf", "document search"),
            voiceExamples = listOf("Read this PDF", "Search my documents"),
            offlineSupported = true),
        CapabilityDefinition("routine_automation", "Routine Automation", 10, "Automation",
            aliases = listOf("routine", "run routine", "make a routine"),
            voiceExamples = listOf("Start my morning routine", "Make a routine called Night"),
            offlineSupported = true, supportsCancellation = true),
        CapabilityDefinition("live_translator", "Live Translator & Caption", 11, "Language & Voice",
            aliases = listOf("translate", "translator", "caption"),
            voiceExamples = listOf("Translate this into Assamese", "Hindi to Assamese translate kora"),
            offlineSupported = true, offlineFallback = "Phrase bridge & dictionary offline; cloud optional"),
        CapabilityDefinition("privacy_device_control", "Privacy Guardian & Device Control", 12, "System & Privacy",
            aliases = listOf("torch", "set_volume", "set_brightness", "set_dnd", "open_settings", "privacy", "permissions"),
            voiceExamples = listOf("Flashlight on", "Volume 50%", "Open privacy dashboard"),
            offlineSupported = true),
        CapabilityDefinition("proactive_guardian", "Proactive Guardian", 13, "Context & Intelligence",
            aliases = listOf("proactive", "morning briefing", "briefing"),
            voiceExamples = listOf("Give me my morning briefing", "Any proactive insights?"),
            offlineSupported = true),
        CapabilityDefinition("personal_memory_brain", "Personal Memory Brain", 14, "Memory & Profile",
            aliases = listOf("remember", "recall", "memory", "search_memory"),
            voiceExamples = listOf("Remember where I kept my keys", "What did I tell you last time?"),
            offlineSupported = true),
        CapabilityDefinition("multi_step_agent", "Multi-Step Planner Agent", 15, "Automation",
            aliases = listOf("multi step", "plan and run", "agent"),
            voiceExamples = listOf("Set alarm for 7 AM then check battery"),
            riskLevel = NexaRiskLevel.MEDIUM_CONFIRM, offlineSupported = true, supportsCancellation = true),
        CapabilityDefinition("teachable_automation", "Teachable Macro Automation", 16, "Automation",
            aliases = listOf("teach macro", "record macro", "repeat macro"),
            voiceExamples = listOf("Learn this task", "Run my saved macro"),
            requiredPermissions = listOf(NexaCapabilityId.ACCESSIBILITY), riskLevel = NexaRiskLevel.MEDIUM_CONFIRM, offlineSupported = true, supportsCancellation = true),
        CapabilityDefinition("smart_call_shield", "Smart Call Shield", 17, "Communication",
            aliases = listOf("call shield", "spam shield", "caller announce"),
            voiceExamples = listOf("Check Call Shield status", "Read recent call log"),
            offlineSupported = true),
        CapabilityDefinition("life_os", "Life OS", 18, "Daily Life",
            aliases = listOf("daily summary", "life os", "water reminder"),
            voiceExamples = listOf("Show my daily summary", "Remind me to drink water"),
            offlineSupported = true),
        CapabilityDefinition("study_creator_copilot", "Study & Creator Copilot", 19, "Productivity",
            aliases = listOf("study", "quiz", "explain in assamese"),
            voiceExamples = listOf("Explain this topic in Assamese", "Quiz me on this"),
            offlineSupported = true),
        CapabilityDefinition("offline_brain", "Offline Brain (llama.cpp)", 20, "Context & Intelligence",
            aliases = listOf("offline chat", "local brain", "local llm"),
            voiceExamples = listOf("Switch to offline brain", "Answer locally"),
            offlineSupported = true),
        // Power 21–30
        CapabilityDefinition("context_brain", "Context Brain", 21, "Context & Intelligence",
            aliases = listOf("context", "device_status", "battery"),
            voiceExamples = listOf("What is my phone context?", "Battery status"),
            offlineSupported = true),
        CapabilityDefinition("anticipatory_agent", "Anticipatory Agent", 22, "Context & Intelligence",
            aliases = listOf("anticipatory", "suggest next", "prepare"),
            voiceExamples = listOf("Prepare my evening checklist"),
            riskLevel = NexaRiskLevel.MEDIUM_CONFIRM, offlineSupported = true),
        CapabilityDefinition("mission_agent", "Mission Agent", 23, "Automation",
            aliases = listOf("mission", "start mission", "mission status"),
            voiceExamples = listOf("Create a study mission", "Show active missions"),
            offlineSupported = true, supportsCancellation = true),
        CapabilityDefinition("self_improving_nexa", "Self-Improving NEXA", 24, "Context & Intelligence",
            aliases = listOf("correction", "learn phrase", "improvement report"),
            voiceExamples = listOf("When I say X do Y", "Show weekly improvement report"),
            offlineSupported = true),
        CapabilityDefinition("developer_copilot", "Developer Copilot", 25, "Productivity",
            aliases = listOf("dev copilot", "debug", "build checklist"),
            voiceExamples = listOf("Explain this error in Assamese", "Check release checklist"),
            offlineSupported = true),
        CapabilityDefinition("creator_studio", "Creator Studio", 26, "Productivity",
            aliases = listOf("creator studio", "video script", "caption idea"),
            voiceExamples = listOf("Write a short reel script", "Generate caption ideas"),
            offlineSupported = true),
        CapabilityDefinition("vision_memory", "Vision Memory", 27, "Memory & Profile",
            aliases = listOf("vision memory", "where did i keep", "save object memory"),
            voiceExamples = listOf("Remember this photo as my keys", "Where did I keep my keys?"),
            requiredPermissions = listOf(NexaCapabilityId.CAMERA), offlineSupported = true),
        CapabilityDefinition("money_guardian", "Money Guardian", 28, "Daily Life",
            aliases = listOf("expense", "budget", "bill reminder", "money guardian"),
            voiceExamples = listOf("Log 250 rupees for groceries", "Show monthly expenses"),
            offlineSupported = true, offlineFallback = "Local encrypted expense diary; never auto-pays"),
        CapabilityDefinition("family_health_guardian", "Family & Health Guardian", 29, "Daily Life",
            aliases = listOf("medicine", "sos", "emergency contact", "family guardian"),
            voiceExamples = listOf("Remind me to take medicine at 8 PM", "Open SOS contacts"),
            offlineSupported = true, offlineFallback = "Non-diagnostic reminders & SOS shortcuts"),
        CapabilityDefinition("assamese_language_bridge", "Assamese Language Bridge", 30, "Language & Voice",
            aliases = listOf("assamese", "axomiya", "asomiya"),
            voiceExamples = listOf("Kali puwa 7 tat alarm logua", "এঘণ্টাৰ পিছত ঔষধ খাবলৈ মনত পেলাবা"),
            offlineSupported = true)
    )

    private val pluginCapabilities: List<CapabilityDefinition> by lazy {
        NexaPluginRegistry.allPlugins.map { plugin ->
            val risk = when {
                plugin.id in setOf("shopping", "zomato", "flipkart", "amazon") -> NexaRiskLevel.HIGH_NEVER_AUTO
                plugin.requiresConfirmation -> NexaRiskLevel.MEDIUM_CONFIRM
                else -> NexaRiskLevel.LOW
            }
            CapabilityDefinition(
                id = "plugin:${plugin.id}",
                displayName = plugin.name,
                powerNumber = 0,
                category = plugin.category,
                aliases = listOf(
                    plugin.id.replace("_", " "),
                    plugin.name.lowercase(Locale.US),
                    plugin.functionName.replace("_", " ")
                ).distinct(),
                voiceExamples = listOf(
                    "Run ${plugin.name}",
                    "${plugin.name} ${plugin.defaultTestInput}".trim()
                ),
                requiredPermissions = plugin.requiredCapabilities,
                riskLevel = risk,
                offlineSupported = !plugin.requiresNetwork,
                offlineFallback = if (plugin.requiresNetwork) "Requires internet for live lookup" else "Available offline"
            )
        }
    }

    fun allCapabilities(): List<CapabilityDefinition> = capabilities + pluginCapabilities

    private val byId by lazy { capabilities.associateBy { it.id } }
    private val allById by lazy { allCapabilities().associateBy { it.id } }

    fun findByIdOrAlias(idOrAlias: String): CapabilityDefinition? {
        val norm = idOrAlias.trim().lowercase(Locale.US)
        return allById[norm]
            ?: allById["plugin:$norm"]
            ?: allCapabilities().firstOrNull { cap ->
                cap.aliases.any { it.equals(norm, ignoreCase = true) }
            }
    }

    fun resolveIntent(rawText: String): CapabilityRouteMatch {
        val text = rawText.trim().lowercase(Locale.US)
        if (text.isBlank()) {
            return CapabilityRouteMatch(null, 0f, needsClarification = true, clarificationPrompt = "What would you like NEXA to do?")
        }
        var bestCap: CapabilityDefinition? = null
        var bestScore = 0f
        for (cap in allCapabilities()) {
            var score = 0f
            for (alias in cap.aliases) {
                val a = alias.lowercase(Locale.US)
                if (a.length < 3) continue
                if (text == a) {
                    score = maxOf(score, 0.98f)
                } else if (text.contains(a)) {
                    score = maxOf(score, 0.78f + (a.length.coerceAtMost(20) / 100f))
                }
            }
            if (score > 0f && (cap.powerNumber ?: 0) > 0) {
                score = (score + 0.05f).coerceAtMost(1f)
            }
            if (score > bestScore) {
                bestScore = score
                bestCap = cap
            }
        }
        if (bestCap == null || bestScore < 0.45f) {
            return CapabilityRouteMatch(
                capability = bestCap,
                confidence = bestScore,
                needsClarification = true,
                clarificationPrompt = "I'm not sure which action you meant. Could you clarify?"
            )
        }
        return CapabilityRouteMatch(bestCap, bestScore.coerceAtMost(1f))
    }

    fun isDuplicateCommand(signature: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        recentCommands.entries.removeIf { nowMs - it.value > DEDUP_WINDOW_MS }
        val prev = recentCommands.putIfAbsent(signature, nowMs)
        if (prev != null && nowMs - prev <= DEDUP_WINDOW_MS) {
            return true
        }
        recentCommands[signature] = nowMs
        return false
    }

    fun clearDedupCacheForTest() {
        recentCommands.clear()
    }

    fun execute(context: Context, command: CapabilityCommand): CapabilityExecutionResult {
        val cap = findByIdOrAlias(command.capabilityId)
        val sig = "${command.commandId}:${command.capabilityId}:${command.rawText.trim().lowercase(Locale.US)}"
        if (isDuplicateCommand(sig)) {
            return CapabilityExecutionResult(
                commandId = command.commandId,
                capabilityId = command.capabilityId,
                ok = true,
                verified = true,
                message = "Already processed.",
                deduplicated = true
            )
        }
        if (cap != null) {
            if (cap.riskLevel == NexaRiskLevel.HIGH_NEVER_AUTO && !command.confirmed) {
                return CapabilityExecutionResult(
                    commandId = command.commandId,
                    capabilityId = cap.id,
                    ok = false,
                    verified = false,
                    message = "${cap.displayName} stops before payment/irreversible steps. Please confirm to continue.",
                    requiresConfirmation = true
                )
            }
            if (cap.riskLevel == NexaRiskLevel.MEDIUM_CONFIRM && !command.confirmed &&
                command.source != NexaInvocationSource.LOCAL_VOICE && command.source != NexaInvocationSource.TEXT
            ) {
                return CapabilityExecutionResult(
                    commandId = command.commandId,
                    capabilityId = cap.id,
                    ok = false,
                    verified = false,
                    message = "Confirm ${cap.displayName} before proceeding.",
                    requiresConfirmation = true
                )
            }
            for (perm in cap.requiredPermissions) {
                if (!NexaCapabilityRegistry.isGranted(context, perm)) {
                    return CapabilityExecutionResult(
                        commandId = command.commandId,
                        capabilityId = cap.id,
                        ok = false,
                        verified = false,
                        message = "${cap.displayName} requires ${perm.name} permission.",
                        missingPermission = perm
                    )
                }
            }
        }

        val text = command.rawText.ifBlank { command.args["command"].orEmpty() }
        NexaBus.setExecuting(true)
        return try {
            val result = if (cap?.id?.startsWith("plugin:") == true || command.capabilityId.startsWith("plugin:")) {
                val pluginId = (cap?.id ?: command.capabilityId).removePrefix("plugin:")
                val pluginRes = NexaPluginRunner.execute(context, pluginId, text, command.confirmed)
                CapabilityExecutionResult(
                    commandId = command.commandId,
                    capabilityId = command.capabilityId,
                    ok = pluginRes.success,
                    verified = pluginRes.success,
                    message = pluginRes.message,
                    requiresConfirmation = pluginRes.errorCode == "CONFIRMATION_REQUIRED"
                )
            } else if (cap?.id == "reminder_alarm_voice" || command.capabilityId in setOf("set_alarm", "create_reminder", "list_reminders", "cancel_alarm", "snooze_alarm")) {
                val reply = NexaAlarmVoiceParser.handle(context, text)
                    ?: NexaTools.execute(context, command.capabilityId, JSONObject(command.args))
                val verified = verifyAlarmCommandOutcome(reply)
                CapabilityExecutionResult(
                    commandId = command.commandId,
                    capabilityId = command.capabilityId,
                    ok = verified,
                    verified = verified,
                    message = reply
                )
            } else if (cap?.id == "calendar_sync" || command.capabilityId in setOf("calendar_create", "calendar_list", "calendar_next", "calendar_update", "calendar_delete")) {
                val calRes = ai.nexa.personal.power.NexaCalendarEngine.handleVoiceCommand(context, text, command.confirmed)
                CapabilityExecutionResult(
                    commandId = command.commandId,
                    capabilityId = command.capabilityId,
                    ok = calRes.ok,
                    verified = calRes.verified,
                    message = calRes.message,
                    requiresConfirmation = calRes.requiresConflictConfirmation || calRes.requiresAttendeeConfirmation
                )
            } else {
                val routed = if (text.isNotBlank()) NexaRouter.route(context, text) else null
                if (routed != null) {
                    CapabilityExecutionResult(
                        commandId = command.commandId,
                        capabilityId = command.capabilityId,
                        ok = true,
                        verified = true,
                        message = routed
                    )
                } else {
                    val toolMsg = NexaTools.execute(context, command.capabilityId, JSONObject(command.args))
                    val ok = !toolMsg.startsWith("Woh kaam", true) && !toolMsg.startsWith("Could not", true)
                    CapabilityExecutionResult(
                        commandId = command.commandId,
                        capabilityId = command.capabilityId,
                        ok = ok,
                        verified = ok,
                        message = toolMsg
                    )
                }
            }
            NexaBus.reportTaskOutcome(result.ok)
            result
        } finally {
            NexaBus.setExecuting(false)
        }
    }

    private fun verifyAlarmCommandOutcome(reply: String): Boolean {
        val lower = reply.lowercase(Locale.US)
        if (lower.startsWith("done.") || lower.contains("alarm set") || lower.contains("reminder set") ||
            lower.contains("cancelled") || lower.contains("snoozed") || lower.contains("paused") ||
            lower.contains("scheduled") || lower.contains("no scheduled")
        ) {
            return !lower.contains("requires") && !lower.contains("could not") && !lower.contains("did you mean")
        }
        return false
    }
}
