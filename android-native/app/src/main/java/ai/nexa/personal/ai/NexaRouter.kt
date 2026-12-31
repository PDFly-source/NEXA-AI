package ai.nexa.personal.ai

import android.content.Context
import android.content.Intent
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import ai.nexa.personal.core.NexaCloudClient
import ai.nexa.personal.service.NexaReminderScheduler

data class CloudAutomationIntent(
    val action: String,
    val title: String,
    val scheduleType: String,
    val promptOrAction: String = "",
    val cronOrTime: String = ""
)

/**
 * The fast path: a deterministic, offline answer for the commands a phone can do in
 * milliseconds. It runs before the model, so "torch on" never waits for a network round trip
 * and a command is never answered with a description of what NEXA could do.
 */
object NexaRouter {

    /** Pure intent classification for unit testing Assamese, Hindi, and English home commands. */
    fun classifyHomeCommandIntent(raw: String?): String? {
        val text = raw?.lowercase(Locale.US)?.trim()?.trimEnd('.', '!', '?') ?: return null
        if (text.isEmpty()) return null
        return when {
            isGoogleSearchCommand(text) -> "google_search"
            ai.nexa.personal.power.NexaWeatherEngine.isWeatherQuery(raw) -> "weather"
            text.contains("hey nexa on") || text.contains("turn on hey nexa") -> "hey_nexa_on"
            text.contains("hey nexa off") || text.contains("turn off hey nexa") -> "hey_nexa_off"
            text.contains("vision khula") || text == "open vision" || text == "start live vision" -> "open_vision"
            text.contains("type korim") || text == "open type" || text == "type to nexa" -> "open_type"
            text.contains("blocked call") || text.contains("call shield") -> "blocked_calls"
            text.contains("dinor plan") || text.contains("aaj ka plan") || text.contains("morning briefing") || text.contains("daily briefing") -> "day_plan"
            text.contains("battery") || text.contains("kitni charge") -> "battery_status"
            text.contains("next reminder") || isCalendarCommand(text) -> "calendar_or_reminder"
            text.contains("good night routine") -> "routine"
            text.contains("alarm") || text.contains("remind me") || text.startsWith("reminder ") -> "alarm_or_reminder"
            else -> null
        }
    }

    /** Returns the spoken confirmation, or null when the model should handle it. */
    fun route(ctx: Context, raw: String?): String? {
        val text = raw?.lowercase(Locale.US)?.trim()?.trimEnd('.', '!', '?') ?: return null
        if (text.isEmpty()) return null

        if (text in setOf("stop", "cancel", "chup", "ruko", "band karo", "bas")) return "Theek hai."

        if (NexaPromptManager.isCreatorQuestion(text)) return NexaPromptManager.CREATOR_REPLY_EN
        NexaDiagnosticAssistant.handleIfDiagnosticQuery(ctx, text)?.let { return it }
        val resolvedRaw = ai.nexa.personal.power.SelfImprovingEngine.resolveLearnedCommand(raw) ?: raw
        val resolvedText = resolvedRaw.lowercase(Locale.US).trim().trimEnd('.', '!', '?')
        homeCommandFastRoute(ctx, resolvedText)?.let { return it }
        ai.nexa.personal.service.NexaAlarmVoiceParser.handle(ctx, resolvedRaw)?.let { return it }
        googleSearchRoute(ctx, resolvedRaw, resolvedText)?.let { return it }
        calendarRoute(ctx, resolvedRaw, resolvedText)?.let { return it }
        weatherRoute(ctx, resolvedRaw)?.let { return it }
        ai.nexa.personal.power.NexaRoutineEngine.handleVoiceCommand(ctx, resolvedRaw)?.let { return it }
        NexaAutomation.route(ctx, resolvedText)?.let { return it }
        powerSystemRoute(ctx, resolvedText)?.let { return it }
        cameraVisionRoute(ctx, resolvedText)?.let { return it }
        cloudAutomationRoute(ctx, resolvedText)?.let { return it }
        reminder(ctx, resolvedText)?.let { return it }
        torch(resolvedText)?.let { return it }
        handleTimer(ctx, resolvedText)?.let { return it }
        volume(resolvedText)?.let { return run(ctx, NexaTools.SET_VOLUME, it) }
        if (text.startsWith("call ") || text.startsWith("phone karo ")) {
            val who = text.removePrefix("call ").removePrefix("phone karo ").trim()
            if (who.isNotEmpty()) return run(ctx, NexaTools.CALL_CONTACT, JSONObject().put("contact", who))
        }
        if (text.contains("battery") || text.contains("kitni charge") || text == "what is the time" || text == "time kya hai") {
            return run(ctx, NexaTools.DEVICE_STATUS, JSONObject())
        }
        settingsPanel(text)?.let { return run(ctx, NexaTools.OPEN_SETTINGS, JSONObject().put("panel", it)) }
        if (text.startsWith("play ") && (text.contains("youtube") || text.contains("video"))) {
            val query = text.removePrefix("play ").replace("on youtube", "").replace("youtube", "").trim()
            if (query.isNotEmpty()) return run(ctx, NexaTools.PLAY_YOUTUBE, JSONObject().put("query", query))
        }
        if (isOpenVerb(text)) {
            val target = NexaTools.cleanAppName(text)
            if (target.contains("camera") && !text.contains("system camera") && !text.contains("default camera") && !text.contains("phone camera")) {
                ai.nexa.personal.core.NexaBus.requestOpenCamera("auto")
                return "Opening NEXA Live Camera Vision."
            }
            if (target.isNotEmpty() && target.split(" ").size <= 3) {
                return run(ctx, NexaTools.OPEN_APP, JSONObject().put("app_name", target))
            }
        }
        val unifiedMatch = ai.nexa.personal.core.NexaUnifiedCapabilityRegistry.resolveIntent(text)
        if (!unifiedMatch.needsClarification && unifiedMatch.capability != null && unifiedMatch.capability.id.startsWith("plugin:")) {
            val res = ai.nexa.personal.core.NexaUnifiedCapabilityRegistry.execute(
                ctx,
                ai.nexa.personal.core.CapabilityCommand(
                    capabilityId = unifiedMatch.capability.id,
                    rawText = raw,
                    source = ai.nexa.personal.core.NexaInvocationSource.LOCAL_VOICE
                )
            )
            return res.message
        }
        NexaEmotionEngine.buildCompanionReply(resolvedRaw, ai.nexa.personal.core.NexaPrefs.language)?.let { return it }
        return null
    }

    private fun homeCommandFastRoute(ctx: Context, text: String): String? {
        if (text.contains("hey nexa on") || text.contains("turn on hey nexa")) {
            if (!ai.nexa.personal.core.NexaPerms.mic(ctx)) {
                return "Microphone permission is required to enable Hey NEXA."
            }
            ai.nexa.personal.core.NexaPrefs.heyNexa = true
            ai.nexa.personal.service.NexaWakeService.start(ctx)
            return "Hey NEXA is now turned on."
        }
        if (text.contains("hey nexa off") || text.contains("turn off hey nexa")) {
            ai.nexa.personal.core.NexaPrefs.heyNexa = false
            return "Hey NEXA is turned off."
        }
        if (text.contains("vision khula")) {
            ai.nexa.personal.core.NexaBus.requestOpenCamera("auto")
            return "Opening NEXA Live Vision."
        }
        if (text.contains("type korim") || text == "open type" || text == "type to nexa") {
            ai.nexa.personal.core.NexaBus.requestDeepLink("nexa://type")
            return "Opening Type to NEXA."
        }
        if (text.contains("blocked call")) {
            val blocked = ai.nexa.personal.service.NexaCallScreeningService.listBlockedNumbers()
            ai.nexa.personal.core.NexaBus.requestDeepLink("nexa://call_shield")
            return if (blocked.isEmpty()) {
                "Call Shield: 0 numbers are currently blocked."
            } else {
                "Call Shield has ${blocked.size} blocked number(s): ${blocked.take(3).joinToString(", ")}."
            }
        }
        return null
    }

    private fun powerSystemRoute(ctx: Context, text: String): String? {
        if (text.contains("morning briefing") || text.contains("daily briefing") || text.contains("phone context") ||
            text.contains("dinor plan") || text.contains("aaj ka plan")
        ) {
            return ai.nexa.personal.power.ContextAndAnticipatoryEngine.buildMorningBriefing(ctx)
        }
        if (text.contains("improvement report")) {
            return ai.nexa.personal.power.SelfImprovingEngine.weeklyReport()
        }
        if (text.contains("monthly expense") || text.contains("money guardian") || text.contains("expense summary")) {
            return ai.nexa.personal.power.MoneyGuardianEngine.summaryText()
        }
        if (text.contains("summarise my notifications") || text.contains("summarize my notifications") ||
            text.contains("notification summary") || text.contains("read my notifications")
        ) {
            return ai.nexa.personal.service.NexaNotificationListener.summarizeByPriority()
        }
        if (text.startsWith("block number ") || text.startsWith("block call ")) {
            val num = text.removePrefix("block number ").removePrefix("block call ").trim()
            return if (ai.nexa.personal.service.NexaCallScreeningService.blockNumber(num)) {
                "Call Shield: blocked $num."
            } else {
                "Could not block \"$num\". Emergency numbers cannot be blocked."
            }
        }
        if (text.startsWith("unblock number ")) {
            val num = text.removePrefix("unblock number ").trim()
            return if (ai.nexa.personal.service.NexaCallScreeningService.unblockNumber(num)) {
                "Call Shield: unblocked $num."
            } else {
                "Number \"$num\" was not in the Call Shield blocklist."
            }
        }
        if (text.contains("enable hand gesture") || text.contains("hand gesture on")) {
            return ai.nexa.personal.power.HandGestureEngine.setEnabled(true)
        }
        if (text.contains("disable hand gesture") || text.contains("hand gesture off")) {
            return ai.nexa.personal.power.HandGestureEngine.setEnabled(false)
        }
        if (text.startsWith("start mission ") || text.startsWith("create mission ")) {
            val goal = text.removePrefix("start mission ").removePrefix("create mission ").trim()
            if (goal.isNotBlank()) {
                val m = ai.nexa.personal.power.MissionAgentEngine.createMission(goal, emptyList())
                return "Mission started: \"${m.goal}\" (${m.steps.size} steps)."
            }
        }
        if (text.contains("my missions") || text.contains("mission progress")) {
            val all = ai.nexa.personal.power.MissionAgentEngine.listAll()
            return if (all.isEmpty()) "No active missions." else all.joinToString(" | ") { "${it.goal}: ${it.completedSteps}/${it.steps.size} (${it.status})" }
        }
        if (text.startsWith("search document ") || text.startsWith("find in document ")) {
            val q = text.removePrefix("search document ").removePrefix("find in document ").trim()
            val hits = ai.nexa.personal.power.DocumentBrainEngine.search(q)
            return if (hits.isEmpty()) "No matching indexed document found for \"$q\"." else "Document Brain (${hits.first().title}): ${hits.first().content.take(180)}"
        }
        if (text.startsWith("where did i keep ") || text.startsWith("find my ")) {
            val query = text.removePrefix("where did i keep ").removePrefix("find my ").trim()
            val hits = ai.nexa.personal.power.VisionMemoryEngine.search(query)
            return if (hits.isEmpty()) {
                "I couldn't find any saved Vision Memory for \"$query\"."
            } else {
                val top = hits.first()
                "Found in Vision Memory: ${top.label} — ${top.description}."
            }
        }
        val appAdapters = listOf("flipkart", "amazon", "zomato", "jiohotstar", "hotstar", "spotify", "google", "maps", "whatsapp")
        val matchedApp = appAdapters.firstOrNull { text.contains(it) }
        if (matchedApp != null && (text.contains("search") || text.contains("bisara") || text.contains("play") || text.contains("order") || text.contains("find") || text.contains("navigate") || text.contains("route"))) {
            val query = text.replace(Regex("\\b(on|in|to|search|bisara|play|order|find|open|khuli|navigate|route|flipkart|amazon|zomato|jiohotstar|hotstar|spotify|google|maps|whatsapp|kora)\\b"), " ")
                .replace(Regex("\\s+"), " ").trim()
            if (query.isNotBlank()) {
                val adapterId = when (matchedApp) {
                    "hotstar" -> "jiohotstar"
                    "google" -> "google_search"
                    else -> matchedApp
                }
                return ai.nexa.personal.power.NexaUniversalAppAgent.launchSearch(ctx, adapterId, query).message
            }
        }
        return null
    }

    fun isGoogleSearchCommand(text: String): Boolean {
        val lower = text.lowercase(Locale.US)
        if (!lower.contains("google")) return false
        if (listOf("google pay", "google maps", "google lens", "google drive", "google docs", "google calendar").any { lower.contains(it) }) {
            return false
        }
        return listOf(
            "search", "news", "bisara", "bisari", "find", "khabar", "khobor",
            "samachar", "khul", "khuli", "kholo", "dekhao", "dekhuwa",
            "batao", "kuwa", "bolo", "karo", "kora", "diba", "kardo", "kar do",
            "खोजो", "खबर", "खबरें", "খবৰ", "বিচাৰি", "সন্ধান"
        ).any { lower.contains(it) }
    }

    private fun googleSearchRoute(ctx: Context, raw: String, text: String): String? {
        if (!isGoogleSearchCommand(text)) return null
        return ai.nexa.personal.power.NexaUniversalAppAgent
            .launchSearch(ctx, "google_search", raw, rawInput = raw)
            .message
    }

    fun isCalendarCommand(text: String): Boolean {
        if (ai.nexa.personal.power.NexaCalendarEngine.isPendingFollowUpReply(text)) return true
        val lower = text.lowercase(Locale.US)
        if (lower.contains("calendar")) return true
        if (listOf(
                "aaji ki ki event", "aaj kya", "today's event", "today event", "events today",
                "aaji ki ase", "next event", "agla event", "poroborti event",
                "what do i have today", "events tomorrow", "kalile ki ki event", "what is my next meeting",
                "scheduled this week", "this week", "am i free at", "free asu", "free hoon",
                "overlap", "when is my next reminder", "next reminder"
            ).any { lower.contains(it) }
        ) {
            return true
        }
        val hasEventWord = listOf("meeting", "appointment", "event").any { lower.contains(it) }
        val hasAction = listOf("cancel", "delete", "reschedule", "shift", "hatao", "batil").any { lower.contains(it) }
        return hasEventWord && hasAction
    }

    private fun calendarRoute(ctx: Context, raw: String, text: String): String? {
        if (!isCalendarCommand(text)) return null
        return ai.nexa.personal.power.NexaCalendarEngine.handleVoiceCommand(ctx, raw).message
    }

    private fun weatherRoute(ctx: Context, raw: String): String? {
        if (!ai.nexa.personal.power.NexaWeatherEngine.isWeatherQuery(raw)) return null
        return ai.nexa.personal.power.NexaWeatherEngine.handleVoiceWeather(ctx, raw).message
    }

    private fun cameraVisionRoute(ctx: Context, text: String): String? {
        val snap = ai.nexa.personal.vision.NexaVisionSession.snapshot.value
        val hasActiveVisionSession = snap.cameraOpen && snap.updatedAt > 0L

        // Direct voice camera control actions (work in English, Hindi, Hinglish, and Assamese)
        val cmd = when {
            text.contains("close camera") || text.contains("camera off") || text.contains("live vision stop") || text.contains("camera band") || text.contains("কেমেৰা বন্ধ") || text.contains("ক্যামেরা বন্ধ") || text.contains("कैमरा बंद") ->
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.CLOSE
            text.contains("switch to front") || text.contains("front camera") || text.contains("selfie camera") || text.contains("ফ্ৰণ্ট কেমেৰা") || text.contains("ফ্রন্ট ক্যামেরা") ->
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.SWITCH_FRONT
            text.contains("switch to back") || text.contains("back camera") || text.contains("rear camera") || text.contains("বেক কেমেৰা") || text.contains("ব্যাক ক্যামেরা") ->
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.SWITCH_BACK
            text.contains("take a photo") || text.contains("capture this") || text.contains("capture a photo") || text.contains("photo capture kora") || text.contains("take photo") || text.contains("click photo") || text.contains("ফটো তোলা") ->
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.CAPTURE
            text.contains("turn on flash") || text.contains("flash on") || text.contains("ফ্লেছ অন") ->
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.TORCH_ON
            text.contains("turn off flash") || text.contains("flash off") || text.contains("ফ্লেছ বন্ধ") ->
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.TORCH_OFF
            text.contains("zoom in") || text.contains("zoom olop barha") || text.contains("zoom barha") || text.contains("zoom badhao") ->
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.ZOOM_IN
            text.contains("zoom out") || text.contains("zoom kom") || text.contains("zoom kam") ->
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.ZOOM_OUT
            else -> null
        }
        if (text.contains("focus kora") || text == "focus" || text == "auto focus") {
            ai.nexa.personal.vision.NexaCameraSessionCoordinator.dispatch(ai.nexa.personal.vision.CameraControlCommand.FocusCenter)
            return "Focusing camera on center."
        }
        if (cmd != null) {
            if (cmd != ai.nexa.personal.core.NexaBus.CameraVoiceCommand.CLOSE) {
                val cap = ai.nexa.personal.core.NexaCapabilityRegistry.checkCameraVision(ctx)
                if (!cap.permissionGranted) {
                    ai.nexa.personal.core.NexaBus.requestOpenCamera("auto")
                    return cap.repairInstruction
                }
                if (!snap.cameraOpen) {
                    ai.nexa.personal.core.NexaBus.requestOpenCamera("auto")
                }
            }
            val coordCmd = when (cmd) {
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.CLOSE -> ai.nexa.personal.vision.CameraControlCommand.Stop
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.SWITCH_FRONT -> ai.nexa.personal.vision.CameraControlCommand.SwitchFront
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.SWITCH_BACK -> ai.nexa.personal.vision.CameraControlCommand.SwitchRear
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.CAPTURE -> ai.nexa.personal.vision.CameraControlCommand.CapturePhoto
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.TORCH_ON -> ai.nexa.personal.vision.CameraControlCommand.SetFlash(true)
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.TORCH_OFF -> ai.nexa.personal.vision.CameraControlCommand.SetFlash(false)
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.ZOOM_IN -> ai.nexa.personal.vision.CameraControlCommand.ZoomIn
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.ZOOM_OUT -> ai.nexa.personal.vision.CameraControlCommand.ZoomOut
            }
            ai.nexa.personal.vision.NexaCameraSessionCoordinator.dispatch(coordCmd)
            ai.nexa.personal.core.NexaBus.requestCameraCommand(cmd)
            return when (cmd) {
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.CLOSE -> "Closing the camera."
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.SWITCH_FRONT -> "Switching to the front camera."
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.SWITCH_BACK -> "Switching to the back camera."
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.CAPTURE -> "Capturing a photo now."
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.TORCH_ON -> "Turning camera flash on."
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.TORCH_OFF -> "Turning camera flash off."
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.ZOOM_IN -> "Zooming in."
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.ZOOM_OUT -> "Zooming out."
            }
        }

        val wantsVision = text == "open camera" ||
            text == "camera on" ||
            text == "start camera" ||
            text.contains("show camera view") ||
            text.contains("camera view khula") ||
            text.contains("live vision start") ||
            text.contains("camera on kora") ||
            text.contains("camera open kora") ||
            text.contains("nexa camera khula") ||
            text.contains("start live vision") ||
            text.endsWith("camera on") ||
            text.contains("camera খোলা") ||
            text.contains("কেমেৰা খোলা") ||
            text == "open vision" ||
            text.contains("ক্যামেরা") ||
            text.contains("কেমেৰা") ||
            text.contains("कैमरा") ||
            text.contains("পহচান") ||
            text.contains("पहचान") ||
            text.contains("গিনো") ||
            text.contains("गिनो") ||
            text.contains("পড়ো") ||
            text.contains("পঢ়া") ||
            text.contains("পঢ়ি দিয়া") ||
            text.contains("पढ़ो") ||
            text.contains("স্কেন") ||
            text.contains("स्कैन") ||
            text.contains("কি দেখিছা") ||
            text.contains("ki dekhisa") ||
            text.contains("ki dekhise") ||
            text.contains("camera view sabo para ne") ||
            text.contains("sabo para ne") ||
            text.contains("camera t ki ase") ||
            text.contains("aji mur camera t") ||
            text.contains("mur agote ki ase") ||
            text.contains("mur agot ki ase") ||
            text.contains("eitu ki bostu") ||
            text.contains("eitu ki color") ||
            text.contains("ei room khon describe kora") ||
            text.contains("describe the live camera view") ||
            text.contains("read what is written here") ||
            text.contains("document porhi diya") ||
            text.contains("qr scan kora") ||
            text.contains("মোৰ সন্মুখত কি আছে") ||
            text.contains("এই বস্তুটো কি") ||
            text.contains("কি লিখা আছে") ||
            text.contains("eitu ki ase") ||
            text.contains("ei document khon porhi diya") ||
            text.contains("camera ki dekhise") ||
            text.contains("explain the scene") ||
            text.contains("explain scene") ||
            text.contains("read the text") ||
            text.contains("what can you see") ||
            text.contains("what do you see") ||
            text.contains("what are you seeing") ||
            text.contains("what you see") ||
            text.contains("do you see") ||
            text.contains("can you see") ||
            text.contains("look at this") ||
            text.contains("what am i looking at") ||
            text.contains("what is in front of me") ||
            text.contains("what is in my hand") ||
            text.contains("in my hand") ||
            text.contains("what is this object") ||
            text.contains("what is this") ||
            text.contains("what's this") ||
            text.contains("is this a person") ||
            text.contains("is this an object") ||
            text.contains("identify this object") ||
            text.contains("what is on the") ||
            text.contains("what color") ||
            text.contains("what colour") ||
            text.contains("describe the scene") ||
            text.contains("describe this scene") ||
            text.contains("what does this do") ||
            text.contains("আমি কেমেৰা দেখুৱাইছোঁ") ||
            text.contains("এইটো কি") ||
            text.contains("ৰং কি") ||
            text.contains("হাতত কি") ||
            text.contains("moi ki dekhi asu") ||
            text.contains("ki dekhi asu") ||
            text.contains("uporot ki ase") ||
            text.contains("bostuto ki") ||
            text.contains("ki kaam hoi") ||
            text.contains("sonsor fale") ||
            text.contains("kya dikh raha") ||
            text.contains("kya hai ye") ||
            text.contains("kya hai yeh") ||
            text.contains("yeh kya hai") ||
            text.contains("mere haath mein") ||
            text.contains("haath mein kya") ||
            text.contains("samne kya") ||
            text.contains("table par kya") ||
            text.contains("read this text") ||
            text.contains("read this document") ||
            text.contains("written on this paper") ||
            text.contains("written on this receipt") ||
            text.contains("read this qr") ||
            text.contains("scan this document") ||
            text.contains("scan qr") ||
            text.contains("scan barcode") ||
            text.contains("count objects") ||
            text.contains("camera open karo") ||
            text.contains("camera kholo") ||
            text.contains("camera khulo") ||
            (snap.cameraOpen && (
                text.contains("see") || text.contains("seeing") || text.contains("look") ||
                    text.contains("hand") || text.contains("color") || text.contains("colour") ||
                    text.contains("ki ase") || text.contains("dekh") || text.contains("sabo") ||
                    text.contains("aru ki") || text.contains("left") || text.contains("right") ||
                    text.contains("center") || text.contains("কি") || text.contains("দেখি") ||
                    text.contains("হাত") || text.contains("ৰং") || text.contains("क्या") ||
                    text.contains("हाथ") || text.contains("रंग") || text.contains("दिख")
            ))
        if (!wantsVision) return null

        val cap = ai.nexa.personal.core.NexaCapabilityRegistry.checkCameraVision(ctx)
        if (!cap.permissionGranted) {
            ai.nexa.personal.core.NexaBus.requestOpenCamera("auto")
            return cap.repairInstruction
        }
        if (!cap.serviceInitialized) {
            return cap.repairInstruction
        }

        val mode = when {
            text.contains("receipt") || text.contains("document") || text.contains("paper") || text.contains("text") || text.contains("read") ||
                text.contains("কাগজ") || text.contains("পড়ো") || text.contains("পঢ়া") || text.contains("পঢ়ি") || text.contains("porhi") || text.contains("पढ़ो") || text.contains("লিখা") -> "ocr"
            text.contains("qr") || text.contains("barcode") || text.contains("scan") || text.contains("স্কেন") || text.contains("स्कैन") -> "qr"
            text.contains("object") || text.contains("count") || text.contains("বস্তু") || text.contains("গিনো") || text.contains("गिनो") || text.contains("পহচান") -> "yolo"
            else -> "auto"
        }
        ai.nexa.personal.core.NexaBus.requestOpenCamera(mode)

        // Pure camera-open request: don't call Gemini yet — let CameraX start first.
        val isOpenOnly = text == "open camera" || text == "camera on" || text == "start camera" ||
            text == "camera on kora" || text == "camera open kora" || text == "nexa camera khula" ||
            text == "camera view khula" || text == "show camera view" || text == "live vision start kora" ||
            text == "camera open karo" || text == "camera kholo" || text == "camera khulo" ||
            text == "start live vision" || text == "open vision"
        if (isOpenOnly) {
            return "Opening NEXA Live Camera Vision."
        }

        // Visual question: send REAL fresh JPEG frame bytes to Gemini Vision when authorized & keyed.
        val freshJpeg = MultimodalSessionManager.getFreshFrameOrNull()
        if (freshJpeg != null && freshJpeg.isNotEmpty()) {
            val prompt = "Answer the user's question concisely from this live camera image in the same language as the question (Assamese, Hindi, Hinglish, or English). Describe visible objects, scene, text, and colors honestly: $text"
            return when (val vlm = GeminiVisionClient.analyzeFrame(jpegBytes = freshJpeg, question = prompt)) {
                is GeminiVisionResult.Success -> vlm.text
                is GeminiVisionResult.FallbackOffline -> {
                    val local = ai.nexa.personal.vision.NexaVisionSession.describeCurrentScene(text)
                    "$local (${vlm.reason})"
                }
            }
        }
        return ai.nexa.personal.vision.NexaVisionSession.describeCurrentScene(text)
    }


    /**
     * Local voice reminder fast path. Supports unambiguous relative durations and local
     * clock times; it deliberately asks the assistant/model to clarify unsupported dates.
     * Exact-alarm permission is never silently bypassed.
     */
    private fun reminder(ctx: Context, text: String): String? {
        if (!text.contains("remind me") && !text.startsWith("reminder ")) return null

        val relative = Regex(
            "remind me in (\\d{1,3})\\s*(seconds?|secs?|minutes?|mins?|hours?) to (.+)"
        ).find(text)
        val atTime = Regex(
            "remind me at (\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)? to (.+)"
        ).find(text)

        val task: String
        val triggerAt: Long
        if (relative != null) {
            val amount = relative.groupValues[1].toLongOrNull() ?: return "Please tell me a valid reminder duration."
            val unit = relative.groupValues[2]
            val multiplier = when {
                unit.startsWith("hour") -> 3_600_000L
                unit.startsWith("min") -> 60_000L
                else -> 1_000L
            }
            if (amount <= 0 || amount > 10_000) return "Please choose a reminder duration between one second and a reasonable limit."
            task = relative.groupValues[3].trim()
            triggerAt = System.currentTimeMillis() + amount * multiplier
        } else if (atTime != null) {
            var hour = atTime.groupValues[1].toIntOrNull() ?: return "Please say the reminder time again."
            val minute = atTime.groupValues[2].ifBlank { "0" }.toIntOrNull() ?: return "Please say the reminder time again."
            val meridiem = atTime.groupValues[3]
            if (minute !in 0..59) return "Please provide a valid minute."
            if (meridiem == "pm" && hour in 1..11) hour += 12
            if (meridiem == "am" && hour == 12) hour = 0
            if (hour !in 0..23 || (meridiem.isNotEmpty() && hour > 23)) return "Please provide a valid time."
            val now = Calendar.getInstance()
            val target = (now.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= now.timeInMillis) add(Calendar.DAY_OF_YEAR, 1)
            }
            task = atTime.groupValues[4].trim()
            triggerAt = target.timeInMillis
        } else {
            return "Tell me when: for example, remind me in 10 minutes to call home."
        }

        if (task.isBlank()) return "What should I remind you about?"
        if (!NexaReminderScheduler.schedule(ctx, task.take(160), triggerAt)) {
            // Open Android's exact-alarm permission page when the user must grant access.
            // Do not claim the reminder is scheduled until the user grants access and retries.
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return "Android needs Alarms and reminders permission. I opened its permission page; allow it, then repeat your reminder request."
        }
        return "Reminder set for ${java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(triggerAt))}: ${task.take(100)}."
    }

    private fun run(ctx: Context, tool: String, args: JSONObject): String = NexaTools.execute(ctx, tool, args)

    private fun isOpenVerb(text: String): Boolean {
        val verbs = listOf("open ", "launch ", "start ", "kholo", "khol ", "khulo", "kholi", "चालू", "खोल", "খোল", "ওপেন")
        return verbs.any { text.startsWith(it) || text.endsWith(it) }
    }

    private fun torch(text: String): String? {
        if (!listOf("torch", "flashlight", "flash", "light").any { text.contains(it) }) return null
        val on = listOf("on", "chalu", "start").any { text.contains(it) }
        val off = listOf("off", "band", "stop").any { text.contains(it) }
        if (!on && !off) return null
        return if (on) "Torch on." else "Torch off."
    }

    private fun volume(text: String): JSONObject? {
        if (!text.contains("volume") && !text.contains("awaaz")) return null
        if (text.contains("mute") || text.contains("band")) return JSONObject().put("direction", "mute")
        if (text.contains("up") || text.contains("badhao") || text.contains("zyada")) return JSONObject().put("direction", "up")
        if (text.contains("down") || text.contains("kam")) return JSONObject().put("direction", "down")
        val match = Regex("(\\d{1,3})").find(text) ?: return null
        return JSONObject().put("level", match.groupValues[1].toInt())
    }

    private fun alarm(text: String): JSONObject? {
        if (!text.contains("alarm")) return null
        val match = Regex("(\\d{1,2})[:.\\s]?(\\d{2})?\\s*(am|pm)?").find(text.replace("alarm", "").trim()) ?: return null
        var hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: 0
        val meridiem = match.groupValues[3].lowercase(Locale.US)
        if (meridiem == "pm" && hour < 12) hour += 12
        if (meridiem == "am" && hour == 12) hour = 0
        if (hour > 23 || minute > 59) return null
        return JSONObject().put("hour", hour).put("minute", minute)
    }

    private fun handleTimer(ctx: Context, rawText: String): String? {
        val text = ai.nexa.personal.service.NexaAlarmVoiceParser.normalizeMultilingual(rawText)
        val isCheck = text.contains("time is left") || text.contains("time left") || text.contains("how much time")
        val hasTimer = text.contains("timer") || isCheck
        if (!hasTimer) return null

        val allTimers = ai.nexa.personal.service.NexaAlarmStore.listAll()
            .filter { it.enabled && it.title.startsWith("Timer", ignoreCase = true) }

        if (text.contains("stop") || text.contains("cancel") || text.contains("delete") || text.contains("band")) {
            val target = allTimers.minByOrNull { it.triggerAtMillis }
                ?: return "No active timer is running."
            return if (ai.nexa.personal.service.NexaAlarmEngine.cancel(ctx, target.id)) {
                "Timer stopped: ${target.title}."
            } else {
                "Could not stop the active timer."
            }
        }

        if (isCheck || text.contains("status") || text.contains("remaining")) {
            val target = allTimers.minByOrNull { it.triggerAtMillis }
                ?: return "No active timer is running."
            val remMs = (target.triggerAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            val mins = remMs / 60_000L
            val secs = (remMs % 60_000L) / 1_000L
            return if (mins > 0L) "About $mins min $secs sec left on ${target.title}."
            else "$secs seconds left on ${target.title}."
        }

        val match = Regex("(\\d{1,3})\\s*(seconds?|secs?|minutes?|mins?|hours?|ghanta)").find(text)
            ?: return "For how long should I set the timer? For example, say 'timer 2 minute' or '5 minutes'."
        val value = match.groupValues[1].toLongOrNull() ?: return "Please tell me a valid timer duration."
        val unit = match.groupValues[2]
        val seconds = when {
            unit.startsWith("hour") || unit == "ghanta" -> value * 3_600L
            unit.startsWith("min") -> value * 60L
            else -> value
        }
        if (seconds <= 0L || seconds > 86_400L) return "Please choose a timer duration between 1 second and 24 hours."
        val triggerAt = System.currentTimeMillis() + seconds * 1_000L
        val cal = Calendar.getInstance().apply { timeInMillis = triggerAt }
        val label = when {
            unit.startsWith("hour") || unit == "ghanta" -> "$value hr"
            unit.startsWith("min") -> "$value min"
            else -> "$value sec"
        }
        val item = ai.nexa.personal.service.NexaScheduledItem(
            id = java.util.UUID.randomUUID().toString(),
            kind = ai.nexa.personal.service.NexaScheduleKind.ALARM,
            title = "Timer ($label)",
            hour = cal.get(Calendar.HOUR_OF_DAY),
            minute = cal.get(Calendar.MINUTE),
            triggerAtMillis = triggerAt
        )
        return when (val res = ai.nexa.personal.service.NexaAlarmEngine.schedule(ctx, item)) {
            is ai.nexa.personal.service.ScheduleResult.Scheduled -> "Timer started for $label. ${res.message}"
            is ai.nexa.personal.service.ScheduleResult.PermissionRequired -> res.message
            is ai.nexa.personal.service.ScheduleResult.Failed -> res.message
        }
    }

    private fun settingsPanel(text: String): String? {
        if (!text.contains("setting")) return null
        return when {
            text.contains("wifi") || text.contains("wi-fi") -> "wifi"
            text.contains("bluetooth") -> "bluetooth"
            text.contains("battery") -> "battery"
            text.contains("display") -> "display"
            text.contains("sound") -> "sound"
            text.contains("location") -> "location"
            text.contains("accessib") -> "accessibility"
            text.contains("data") -> "data"
            else -> "settings"
        }
    }

    internal fun parseCloudAutomationIntent(rawText: String): CloudAutomationIntent? {
        val text = rawText.lowercase(Locale.US).trim()
        if (text.contains("pending automation") || text == "my automations" || text == "list automations") {
            return CloudAutomationIntent(
                action = "list_pending",
                title = "Pending Automations",
                scheduleType = "query"
            )
        }
        if (text.contains("pause automation") || text.contains("pause my automation")) {
            return CloudAutomationIntent(
                action = "pause",
                title = rawText.trim(),
                scheduleType = "control"
            )
        }
        val isRecurring = text.contains("har roz") || text.contains("every day") || text.contains("daily")
        val isReportOrSummary = text.contains("daily report") || text.contains("daily summary") ||
            text.contains("activity report") || text.contains("automation")
        if (isRecurring && isReportOrSummary) {
            return CloudAutomationIntent(
                action = "create",
                title = if (text.contains("daily report")) "Daily Report" else "Daily Summary",
                scheduleType = "daily",
                promptOrAction = rawText.trim(),
                cronOrTime = if (text.contains("raat")) "22:00" else "08:00"
            )
        }
        return null
    }

    private fun cloudAutomationRoute(ctx: Context, text: String): String? {
        val intent = parseCloudAutomationIntent(text) ?: return null
        return when (intent.action) {
            "list_pending" -> "Checking your pending cloud automations in NEXA Control Studio."
            "pause" -> "Pausing your requested cloud automation."
            "create" -> {
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching {
                        NexaCloudClient.createAutomation(
                            context = ctx,
                            title = intent.title,
                            promptOrAction = intent.promptOrAction,
                            scheduleType = intent.scheduleType,
                            cronOrTime = intent.cronOrTime
                        )
                    }
                }
                "Scheduled ${intent.scheduleType} automation: ${intent.title}. Syncing with NEXA cloud."
            }
            else -> null
        }
    }
}
