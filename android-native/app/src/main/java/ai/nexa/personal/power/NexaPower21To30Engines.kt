package ai.nexa.personal.power

import android.content.Context
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaReminderStatus
import ai.nexa.personal.ui.NexaHomeTelemetry
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

// =====================================================================
// Power 21 — Context Brain & Power 22 — Anticipatory Agent
// =====================================================================
object ContextAndAnticipatoryEngine {
    fun buildMorningBriefing(context: Context): String {
        val telemetry = NexaHomeTelemetry.readTelemetry(context)
        val greeting = NexaHomeTelemetry.greetingForHour()
        val now = System.currentTimeMillis()
        val upcoming = NexaAlarmStore.listAll()
            .filter { it.enabled && it.status == NexaReminderStatus.ACTIVE && it.triggerAtMillis > now }
            .sortedBy { it.triggerAtMillis }
        val batteryText = if (telemetry.isCharging) {
            "Battery is charging at ${telemetry.batteryPercent}%."
        } else if (telemetry.batteryPercent <= 20) {
            "Battery is low at ${telemetry.batteryPercent}%. Consider plugging in."
        } else {
            "Battery is at ${telemetry.batteryPercent}%."
        }
        val reminderText = if (upcoming.isEmpty()) {
            "You have no upcoming reminders."
        } else {
            "Next up: ${upcoming.first().title} (${upcoming.size} active item(s) total)."
        }
        return "$greeting. $batteryText $reminderText Core mode: ${telemetry.brainLabel}."
    }
}

// =====================================================================
// Power 23 — Mission Agent (Goal -> Plan -> Steps -> Progress -> Report)
// =====================================================================
enum class MissionStatus { ACTIVE, PAUSED, COMPLETED, CANCELLED }

data class NexaMission(
    val id: String,
    val goal: String,
    val steps: List<String>,
    val completedSteps: Int = 0,
    val status: MissionStatus = MissionStatus.ACTIVE,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("goal", goal)
        put("steps", JSONArray(steps))
        put("completedSteps", completedSteps)
        put("status", status.name)
        put("createdAt", createdAt)
    }

    companion object {
        fun fromJson(o: JSONObject): NexaMission? = runCatching {
            val arr = o.optJSONArray("steps") ?: JSONArray()
            val list = List(arr.length()) { i -> arr.optString(i) }.filter { it.isNotBlank() }
            NexaMission(
                id = o.getString("id"),
                goal = o.getString("goal"),
                steps = list,
                completedSteps = o.optInt("completedSteps", 0),
                status = runCatching { MissionStatus.valueOf(o.optString("status", "ACTIVE")) }.getOrDefault(MissionStatus.ACTIVE),
                createdAt = o.optLong("createdAt", System.currentTimeMillis())
            )
        }.getOrNull()
    }
}

object MissionAgentEngine {
    fun listAll(): List<NexaMission> {
        val raw = NexaPrefs.missionsJson
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i -> arr.optJSONObject(i)?.let { NexaMission.fromJson(it) } }.filterNotNull()
        }.getOrDefault(emptyList())
    }

    private fun saveAll(items: List<NexaMission>) {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        NexaPrefs.missionsJson = arr.toString()
    }

    fun createMission(goal: String, steps: List<String>): NexaMission {
        val cleanSteps = steps.ifEmpty { listOf("Prepare plan for $goal", "Execute main task", "Verify result") }
        val mission = NexaMission(id = UUID.randomUUID().toString(), goal = goal.trim(), steps = cleanSteps)
        saveAll(listAll() + mission)
        return mission
    }

    fun advanceStep(id: String): NexaMission? {
        val all = listAll().toMutableList()
        val idx = all.indexOfFirst { it.id == id }
        if (idx < 0) return null
        val cur = all[idx]
        val nextDone = (cur.completedSteps + 1).coerceAtMost(cur.steps.size)
        val nextStatus = if (nextDone >= cur.steps.size) MissionStatus.COMPLETED else cur.status
        val updated = cur.copy(completedSteps = nextDone, status = nextStatus)
        all[idx] = updated
        saveAll(all)
        return updated
    }

    fun setStatus(id: String, status: MissionStatus): Boolean {
        val all = listAll().toMutableList()
        val idx = all.indexOfFirst { it.id == id }
        if (idx < 0) return false
        all[idx] = all[idx].copy(status = status)
        saveAll(all)
        return true
    }
}

// =====================================================================
// Power 24 — Self-Improving NEXA (User-Approved Local Corrections)
// =====================================================================
data class LearnedCorrection(
    val id: String,
    val triggerPhrase: String,
    val mappedCommand: String,
    val hitCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

object SelfImprovingEngine {
    fun listCorrections(): List<LearnedCorrection> {
        val raw = NexaPrefs.learnedCorrectionsJson
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.optJSONObject(i) ?: return@List null
                LearnedCorrection(
                    id = o.getString("id"),
                    triggerPhrase = o.getString("triggerPhrase"),
                    mappedCommand = o.getString("mappedCommand"),
                    hitCount = o.optInt("hitCount", 0),
                    createdAt = o.optLong("createdAt", 0L)
                )
            }.filterNotNull()
        }.getOrDefault(emptyList())
    }

    private fun saveCorrections(items: List<LearnedCorrection>) {
        val arr = JSONArray()
        items.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("triggerPhrase", c.triggerPhrase)
                    .put("mappedCommand", c.mappedCommand)
                    .put("hitCount", c.hitCount)
                    .put("createdAt", c.createdAt)
            )
        }
        NexaPrefs.learnedCorrectionsJson = arr.toString()
    }

    fun saveApprovedCorrection(triggerPhrase: String, mappedCommand: String): LearnedCorrection {
        val norm = triggerPhrase.trim().lowercase(Locale.US)
        val filtered = listCorrections().filterNot { it.triggerPhrase.equals(norm, true) }
        val item = LearnedCorrection(UUID.randomUUID().toString(), norm, mappedCommand.trim())
        saveCorrections(filtered + item)
        return item
    }

    fun resolveLearnedCommand(rawInput: String): String? {
        val norm = rawInput.trim().lowercase(Locale.US)
        val all = listCorrections().toMutableList()
        val idx = all.indexOfFirst { norm == it.triggerPhrase }
        if (idx < 0) return null
        val match = all[idx]
        all[idx] = match.copy(hitCount = match.hitCount + 1)
        saveCorrections(all)
        return match.mappedCommand
    }

    fun deleteCorrection(id: String) {
        saveCorrections(listCorrections().filterNot { it.id == id })
    }

    fun weeklyReport(): String {
        val all = listCorrections()
        if (all.isEmpty()) return "No user-approved phrase corrections saved yet."
        val totalHits = all.sumOf { it.hitCount }
        return "Self-Improving NEXA: ${all.size} approved phrase correction(s), reused $totalHits time(s)."
    }
}

// =====================================================================
// Power 27 — Vision Memory (Object & Location Memory, No Face Rec)
// =====================================================================
data class VisionMemoryEntry(
    val id: String,
    val label: String,
    val description: String,
    val tags: List<String>,
    val photoPath: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

object VisionMemoryEngine {
    fun listAll(): List<VisionMemoryEntry> {
        val raw = NexaPrefs.visionMemoriesJson
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.optJSONObject(i) ?: return@List null
                val tArr = o.optJSONArray("tags") ?: JSONArray()
                VisionMemoryEntry(
                    id = o.getString("id"),
                    label = o.getString("label"),
                    description = o.getString("description"),
                    tags = List(tArr.length()) { j -> tArr.optString(j) },
                    photoPath = o.optString("photoPath", ""),
                    createdAt = o.optLong("createdAt", 0L)
                )
            }.filterNotNull()
        }.getOrDefault(emptyList())
    }

    private fun saveAll(items: List<VisionMemoryEntry>) {
        val arr = JSONArray()
        items.forEach { m ->
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("label", m.label)
                    .put("description", m.description)
                    .put("tags", JSONArray(m.tags))
                    .put("photoPath", m.photoPath)
                    .put("createdAt", m.createdAt)
            )
        }
        NexaPrefs.visionMemoriesJson = arr.toString()
    }

    fun saveObjectMemory(label: String, description: String, tags: List<String> = emptyList(), photoPath: String = ""): VisionMemoryEntry {
        val entry = VisionMemoryEntry(
            id = UUID.randomUUID().toString(),
            label = label.trim(),
            description = description.trim(),
            tags = tags.map { it.trim().lowercase(Locale.US) }.filter { it.isNotBlank() },
            photoPath = photoPath
        )
        saveAll(listAll() + entry)
        return entry
    }

    fun search(query: String): List<VisionMemoryEntry> {
        val q = query.trim().lowercase(Locale.US)
        if (q.isBlank()) return listAll()
        return listAll().filter {
            it.label.lowercase(Locale.US).contains(q) ||
                it.description.lowercase(Locale.US).contains(q) ||
                it.tags.any { t -> t.contains(q) || q.contains(t) }
        }
    }

    fun delete(id: String) {
        saveAll(listAll().filterNot { it.id == id })
    }
}

// =====================================================================
// Power 28 — Money Guardian (Manual Expense Diary, No Bank Auto-Read)
// =====================================================================
data class ExpenseEntry(
    val id: String,
    val amount: Double,
    val category: String,
    val note: String,
    val createdAt: Long = System.currentTimeMillis()
)

object MoneyGuardianEngine {
    fun listExpenses(): List<ExpenseEntry> {
        val raw = NexaPrefs.expensesJson
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.optJSONObject(i) ?: return@List null
                ExpenseEntry(
                    id = o.getString("id"),
                    amount = o.getDouble("amount"),
                    category = o.optString("category", "General"),
                    note = o.optString("note", ""),
                    createdAt = o.optLong("createdAt", 0L)
                )
            }.filterNotNull()
        }.getOrDefault(emptyList())
    }

    private fun saveExpenses(items: List<ExpenseEntry>) {
        val arr = JSONArray()
        items.forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("amount", e.amount)
                    .put("category", e.category)
                    .put("note", e.note)
                    .put("createdAt", e.createdAt)
            )
        }
        NexaPrefs.expensesJson = arr.toString()
    }

    fun addExpense(amount: Double, category: String, note: String): ExpenseEntry {
        val entry = ExpenseEntry(UUID.randomUUID().toString(), amount, category.ifBlank { "General" }, note)
        saveExpenses(listExpenses() + entry)
        return entry
    }

    fun summaryText(): String {
        val all = listExpenses()
        if (all.isEmpty()) return "No manual expenses logged yet."
        val total = all.sumOf { it.amount }
        return "Money Guardian: ${all.size} expense(s) logged, total ₹${"%.2f".format(Locale.US, total)}."
    }

    fun isSuspiciousLinkOrScam(text: String): Boolean {
        val lower = text.lowercase(Locale.US)
        return listOf("kyc update", "upi pin", "share otp", "lottery winner", "bit.ly/", "tinyurl.com/").any { lower.contains(it) }
    }
}

// =====================================================================
// Power 30 — Assamese Language Bridge
// =====================================================================
enum class NexaDetectedLanguage {
    ASSAMESE_SCRIPT,
    ROMAN_ASSAMESE,
    HINDI_SCRIPT,
    HINGLISH,
    ENGLISH
}

object AssameseLanguageBridge {
    private val assameseChars = setOf('ৰ', 'ৱ', 'অ', 'আ', 'ই', 'ঈ', 'উ', 'ঊ', 'এ', 'ঐ', 'ও', 'ঔ', 'ক', 'খ', 'গ', 'ঘ', 'ঙ', 'চ', 'ছ', 'জ', 'ঝ', 'ঞ', 'ট', 'ঠ', 'ড', 'ঢ', 'ণ', 'ত', 'থ', 'দ', 'ধ', 'ন', 'প', 'ফ', 'ব', 'ভ', 'ম', 'য', 'ল', 'শ', 'ষ', 'স', 'হ')
    private val romanAssameseMarkers = listOf("kora", "koribo", "logua", "puwa", "pisot", "kailoi", "dekhisa", "ase", "nai", "mur", "mor", "bostu", "eitu", "kiba", "sabo")
    private val hinglishMarkers = listOf("karo", "lagao", "baje", "subah", "baad", "dawa", "yaad", "kya", "kitni", "chalu", "band")

    fun detectLanguage(text: String): NexaDetectedLanguage {
        if (text.any { it in assameseChars }) return NexaDetectedLanguage.ASSAMESE_SCRIPT
        if (text.any { it in '\u0900'..'\u097F' }) return NexaDetectedLanguage.HINDI_SCRIPT
        val lower = text.lowercase(Locale.US)
        if (romanAssameseMarkers.any { lower.contains(it) }) return NexaDetectedLanguage.ROMAN_ASSAMESE
        if (hinglishMarkers.any { lower.contains(it) }) return NexaDetectedLanguage.HINGLISH
        return NexaDetectedLanguage.ENGLISH
    }
}

// =====================================================================
// Power 1 — Hand Gesture Control (On-Device, Explicit Opt-In Only)
// =====================================================================
enum class NexaHandGesture(val actionLabel: String) {
    OPEN_PALM("Pause"),
    THUMBS_UP("Confirm"),
    CLOSED_FIST("Mute"),
    SWIPE_NEXT("Next / Seek"),
    PINCH("Volume"),
    SCROLL("Scroll")
}

object HandGestureEngine {
    const val GESTURE_COOLDOWN_MS = 1400L
    const val HAND_MODEL_URL =
        "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task"
    private const val MIN_MODEL_BYTES = 1_000_000L
    @Volatile private var lastTriggerAtMs = 0L
    @Volatile private var downloadInFlight = false
    @Volatile private var prevIndexX = -1f
    @Volatile private var prevIndexMs = 0L

    fun modelFile(context: Context): java.io.File =
        java.io.File(java.io.File(context.filesDir, "nexa_models").apply { mkdirs() }, "hand_landmarker.task")

    private fun hasValidTaskZipHeader(file: java.io.File): Boolean = runCatching {
        if (!file.exists() || file.length() < MIN_MODEL_BYTES) return false
        java.io.FileInputStream(file).use { fis ->
            val b0 = fis.read()
            val b1 = fis.read()
            b0 == 0x50 && b1 == 0x4B // 'PK' MediaPipe .task zip bundle
        }
    }.getOrDefault(false)

    fun isModelReady(context: Context): Boolean = hasValidTaskZipHeader(modelFile(context))

    fun isEnabled(): Boolean = NexaPrefs.handGestureEnabled

    fun setEnabled(enabled: Boolean): String {
        NexaPrefs.handGestureEnabled = enabled
        return if (enabled) {
            "Hand Gesture control enabled (~7.8 MB MediaPipe model used on-device when Vision opens; camera indicator stays visible)."
        } else {
            "Hand Gesture control disabled and camera released."
        }
    }

    fun ensureModelDownloadedSync(context: Context): Pair<Boolean, String> {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            return false to "Model download must run on background IO thread."
        }
        if (isModelReady(context)) return true to "Hand Gesture model ready on-device."
        if (downloadInFlight) return false to "Downloading Hand Gesture model (~7.8 MB)…"
        downloadInFlight = true
        return try {
            val target = modelFile(context)
            val tmp = java.io.File(target.parentFile, "hand_landmarker.task.part")
            val conn = (java.net.URL(HAND_MODEL_URL).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
            }
            conn.inputStream.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            if (hasValidTaskZipHeader(tmp) && tmp.renameTo(target)) {
                true to "Hand Gesture model downloaded (${target.length() / (1024 * 1024)} MB) — offline gestures ready."
            } else {
                tmp.delete()
                false to "Hand Gesture model verification failed. Connect to internet once (~7.8 MB needed)."
            }
        } catch (_: Exception) {
            false to "Hand Gesture model (~7.8 MB) not found. Connect to internet once to download the official MediaPipe model."
        } finally {
            downloadInFlight = false
        }
    }

    /** Detects real horizontal swipe motion across consecutive frames within 600ms. */
    fun detectMotionSwipe(indexTipX: Float, nowMs: Long = System.currentTimeMillis()): NexaHandGesture? {
        val prevX = prevIndexX
        val prevT = prevIndexMs
        prevIndexX = indexTipX
        prevIndexMs = nowMs
        if (prevX < 0f || nowMs - prevT > 600L) return null
        return if (kotlin.math.abs(indexTipX - prevX) >= 0.14f) NexaHandGesture.SWIPE_NEXT else null
    }

    /**
     * Classifies normalized MediaPipe hand landmarks (0..1 image space, origin top-left):
     * - OPEN_PALM (all 4 fingers extended) -> Pause
     * - CLOSED_FIST (all 4 fingers curled) -> Mute
     * - THUMBS_UP (thumb extended up, fingers curled) -> Confirm
     * - PINCH (thumb tip & index tip close) -> Volume
     * - SCROLL (two-finger scroll pose) -> Scroll
     */
    fun classifyLandmarks(
        wristY: Float,
        thumbTipX: Float,
        thumbTipY: Float,
        indexTipX: Float,
        indexTipY: Float,
        indexPipY: Float,
        middleTipY: Float,
        middlePipY: Float,
        ringTipY: Float,
        ringPipY: Float,
        pinkyTipY: Float,
        pinkyPipY: Float,
        nowMs: Long = System.currentTimeMillis()
    ): NexaHandGesture? {
        val pinchDist = kotlin.math.hypot((thumbTipX - indexTipX).toDouble(), (thumbTipY - indexTipY).toDouble())
        val indexUp = indexTipY < indexPipY - 0.03f
        val middleUp = middleTipY < middlePipY - 0.03f
        val ringUp = ringTipY < ringPipY - 0.03f
        val pinkyUp = pinkyTipY < pinkyPipY - 0.03f
        val thumbUp = thumbTipY < wristY - 0.14f && thumbTipY < indexPipY - 0.04f

        val swipe = if (indexUp && !middleUp && !ringUp && !pinkyUp) detectMotionSwipe(indexTipX, nowMs) else null
        return when {
            pinchDist < 0.055 && !middleUp && !ringUp -> NexaHandGesture.PINCH
            indexUp && middleUp && ringUp && pinkyUp -> NexaHandGesture.OPEN_PALM
            thumbUp && !indexUp && !middleUp && !ringUp && !pinkyUp -> NexaHandGesture.THUMBS_UP
            !indexUp && !middleUp && !ringUp && !pinkyUp && !thumbUp -> NexaHandGesture.CLOSED_FIST
            indexUp && middleUp && !ringUp && !pinkyUp -> NexaHandGesture.SCROLL
            swipe != null -> swipe
            else -> null
        }
    }

    fun shouldTriggerWithCooldown(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (nowMs - lastTriggerAtMs < GESTURE_COOLDOWN_MS) return false
        lastTriggerAtMs = nowMs
        return true
    }

    fun resetCooldownForTest() {
        lastTriggerAtMs = 0L
        prevIndexX = -1f
        prevIndexMs = 0L
    }

    fun mapGestureToCommand(gesture: NexaHandGesture): String = when (gesture) {
        NexaHandGesture.OPEN_PALM -> "pause_session"
        NexaHandGesture.THUMBS_UP -> "confirm_action"
        NexaHandGesture.CLOSED_FIST -> "toggle_mute"
        NexaHandGesture.SWIPE_NEXT -> "media_next"
        NexaHandGesture.PINCH -> "adjust_volume"
        NexaHandGesture.SCROLL -> "screen_scroll"
    }

    fun dispatchGestureAction(context: Context, gesture: NexaHandGesture): String {
        return when (gesture) {
            NexaHandGesture.OPEN_PALM -> {
                NexaUniversalAppAgent.pauseAgent()
                ai.nexa.personal.core.NexaBus.setStatus("Gesture: Pause")
                "Paused via Open Palm gesture."
            }
            NexaHandGesture.CLOSED_FIST -> {
                ai.nexa.personal.service.NexaWakeService.toggleMute(context)
                "Toggled mute via Fist gesture."
            }
            NexaHandGesture.THUMBS_UP -> {
                ai.nexa.personal.core.NexaBus.reportTaskOutcome(true)
                "Confirmed via Thumbs Up gesture."
            }
            NexaHandGesture.SWIPE_NEXT, NexaHandGesture.SCROLL -> {
                ai.nexa.personal.a11y.NexaAccessibilityService.instance?.scroll(true)
                "Scrolled / next via ${gesture.actionLabel} gesture."
            }
            NexaHandGesture.PINCH -> {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
                am?.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_RAISE, 0)
                "Adjusted volume via Pinch gesture."
            }
        }
    }
}

// =====================================================================
// Power 16 — Teachable Automation Macros (Never Records Sensitive Steps)
// =====================================================================
data class TeachableMacro(
    val id: String,
    val name: String,
    val steps: List<String>,
    val createdAt: Long = System.currentTimeMillis()
)

object TeachableMacroEngine {
    private val sensitiveKeywords = listOf("otp", "upi pin", "pin", "password", "passcode", "cvv", "pay now", "bank")

    fun isSensitiveStep(step: String): Boolean {
        val lower = step.lowercase(Locale.US)
        return sensitiveKeywords.any { lower.contains(it) }
    }

    fun listMacros(): List<TeachableMacro> {
        val raw = NexaPrefs.teachableMacrosJson
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.optJSONObject(i) ?: return@List null
                val sArr = o.optJSONArray("steps") ?: JSONArray()
                TeachableMacro(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    steps = List(sArr.length()) { j -> sArr.optString(j) }.filter { it.isNotBlank() },
                    createdAt = o.optLong("createdAt", 0L)
                )
            }.filterNotNull()
        }.getOrDefault(emptyList())
    }

    fun saveMacro(name: String, rawSteps: List<String>): Pair<TeachableMacro?, String> {
        val safeSteps = rawSteps.map { it.trim() }.filter { it.isNotBlank() && !isSensitiveStep(it) }
        if (safeSteps.isEmpty()) {
            return null to "Cannot save macro: no safe non-sensitive steps provided (passwords/OTPs/payments are never recorded)."
        }
        val filtered = listMacros().filterNot { it.name.equals(name.trim(), ignoreCase = true) }
        val macro = TeachableMacro(UUID.randomUUID().toString(), name.trim(), safeSteps)
        val arr = JSONArray()
        (filtered + macro).forEach { m ->
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("name", m.name)
                    .put("steps", JSONArray(m.steps))
                    .put("createdAt", m.createdAt)
            )
        }
        NexaPrefs.teachableMacrosJson = arr.toString()
        val skipped = rawSteps.size - safeSteps.size
        val note = if (skipped > 0) " ($skipped sensitive step(s) excluded for safety)" else ""
        return macro to "Saved teachable macro \"${macro.name}\" with ${macro.steps.size} step(s)$note."
    }

    fun findMacro(nameOrQuery: String): TeachableMacro? {
        val q = nameOrQuery.trim().lowercase(Locale.US)
        return listMacros().firstOrNull { q.contains(it.name.lowercase(Locale.US)) }
    }
}

// =====================================================================
// Power 15 — Multi-Step Planner & Verifier
// =====================================================================
object MultiStepPlannerEngine {
    fun splitSteps(commandText: String): List<String> {
        return commandText
            .split(Regex("""(?i)\b(and then|then|tar pisot|aur phir|and)\b|[,;]"""))
            .map { it.trim() }
            .filter { it.length >= 3 }
    }
}

// =====================================================================
// Power 9 — Document Brain (Local Index & Source-Attributed Search)
// =====================================================================
data class IndexedDocument(val id: String, val title: String, val content: String)

object DocumentBrainEngine {
    private val index = mutableListOf<IndexedDocument>()

    fun indexDocument(id: String, title: String, content: String) {
        index.removeAll { it.id == id }
        index.add(IndexedDocument(id, title.trim(), content.trim()))
    }

    fun search(query: String, limit: Int = 3): List<IndexedDocument> {
        val terms = query.lowercase(Locale.US).split(Regex("""\s+""")).filter { it.length >= 2 }
        if (terms.isEmpty()) return emptyList()
        return index
            .map { doc ->
                val hay = "${doc.title} ${doc.content}".lowercase(Locale.US)
                val hits = terms.count { hay.contains(it) }
                doc to hits
            }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    fun clearForTest() {
        index.clear()
    }
}
