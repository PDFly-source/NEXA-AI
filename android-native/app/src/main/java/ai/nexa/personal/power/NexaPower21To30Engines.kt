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
