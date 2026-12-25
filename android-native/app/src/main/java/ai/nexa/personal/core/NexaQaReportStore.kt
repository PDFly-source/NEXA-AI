package ai.nexa.personal.core

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Build
import androidx.core.content.FileProvider
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class QaResultState { PASS, FAIL, BLOCKED, PENDING, NOT_TESTED }

data class QaSectionEntry(
    val id: String,
    val name: String,
    val state: QaResultState = QaResultState.NOT_TESTED,
    val timestamp: Long = 0L,
    val errorDetails: String = "",
    val logs: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("state", state.name)
        put("timestamp", timestamp)
        put("errorDetails", errorDetails)
        put("logs", logs)
    }

    companion object {
        fun fromJson(o: JSONObject): QaSectionEntry = QaSectionEntry(
            id = o.optString("id"),
            name = o.optString("name"),
            state = runCatching { QaResultState.valueOf(o.optString("state")) }.getOrDefault(QaResultState.NOT_TESTED),
            timestamp = o.optLong("timestamp", 0L),
            errorDetails = o.optString("errorDetails", ""),
            logs = o.optString("logs", "")
        )
    }
}

data class QaTestCaseResult(
    val id: String,
    val name: String,
    val category: String,
    val status: QaResultState,
    val expected: String,
    val actual: String,
    val reason: String = "",
    val rootCause: String = "",
    val recommendedFix: String = "",
    val evidence: String = "",
    val manualActionRequired: String = "",
    val reproducible: Boolean = true,
    val timestamp: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("category", category)
        put("status", status.name)
        put("expected", expected)
        put("actual", actual)
        put("reason", NexaQaReportStore.redactSecrets(reason))
        put("rootCause", NexaQaReportStore.redactSecrets(rootCause))
        put("recommendedFix", recommendedFix)
        put("evidence", NexaQaReportStore.redactSecrets(evidence))
        put("manualActionRequired", manualActionRequired)
        put("reproducible", reproducible)
        put("timestamp", timestamp)
    }

    companion object {
        fun fromJson(o: JSONObject): QaTestCaseResult = QaTestCaseResult(
            id = o.optString("id"),
            name = o.optString("name"),
            category = o.optString("category"),
            status = runCatching { QaResultState.valueOf(o.optString("status")) }.getOrDefault(QaResultState.NOT_TESTED),
            expected = o.optString("expected"),
            actual = o.optString("actual"),
            reason = o.optString("reason"),
            rootCause = o.optString("rootCause"),
            recommendedFix = o.optString("recommendedFix"),
            evidence = o.optString("evidence"),
            manualActionRequired = o.optString("manualActionRequired"),
            reproducible = o.optBoolean("reproducible", true),
            timestamp = o.optLong("timestamp", 0L)
        )
    }
}

data class QaRunReport(
    val schemaVersion: String = "1.1.4-qa-1",
    val qaRunId: String = UUID.randomUUID().toString(),
    val appVersion: String = "1.1.4",
    val buildNumber: Int = 10104,
    val commitSha: String = "unknown",
    val device: String = "${Build.MANUFACTURER} ${Build.MODEL}",
    val androidVersion: String = "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString()} (API ${Build.VERSION.SDK_INT})",
    val startedAt: Long = System.currentTimeMillis(),
    val completedAt: Long = System.currentTimeMillis(),
    val tests: List<QaTestCaseResult> = emptyList()
) {
    val durationMs: Long get() = (completedAt - startedAt).coerceAtLeast(0L)
    val passCount: Int get() = tests.count { it.status == QaResultState.PASS }
    val failCount: Int get() = tests.count { it.status == QaResultState.FAIL }
    val blockedCount: Int get() = tests.count { it.status == QaResultState.BLOCKED }
    val pendingCount: Int get() = tests.count { it.status == QaResultState.PENDING }
    val notTestedCount: Int get() = tests.count { it.status == QaResultState.NOT_TESTED }

    fun summaryLine(): String =
        "Total: ${tests.size} · PASS: $passCount · FAIL: $failCount · BLOCKED: $blockedCount · PENDING: $pendingCount · NOT TESTED: $notTestedCount"

    fun categoryCounts(): Map<String, Map<QaResultState, Int>> =
        tests.groupBy { it.category }.mapValues { (_, list) ->
            QaResultState.entries.associateWith { st -> list.count { it.status == st } }
        }

    fun toJson(): JSONObject {
        val summaryObj = JSONObject().apply {
            put("total", tests.size)
            put("pass", passCount)
            put("fail", failCount)
            put("blocked", blockedCount)
            put("pending", pendingCount)
            put("notTested", notTestedCount)
            put("acceptanceAssessment", if (failCount == 0 && blockedCount == 0 && pendingCount == 0 && notTestedCount == 0) "ALL_AUTOMATED_AND_MANUAL_VERIFIED" else "PARTIAL_OR_PENDING_MANUAL_VERIFICATION")
        }
        val categoriesObj = JSONObject()
        categoryCounts().forEach { (cat, counts) ->
            categoriesObj.put(cat, JSONObject().apply {
                counts.forEach { (st, c) -> put(st.name, c) }
            })
        }
        return JSONObject().apply {
            put("schemaVersion", schemaVersion)
            put("qaRunId", qaRunId)
            put("appVersion", appVersion)
            put("buildNumber", buildNumber)
            put("commitSha", commitSha)
            put("device", device)
            put("androidVersion", androidVersion)
            put("startedAt", startedAt)
            put("completedAt", completedAt)
            put("durationMs", durationMs)
            put("summary", summaryObj)
            put("categories", categoriesObj)
            put("tests", JSONArray().apply { tests.forEach { put(it.toJson()) } })
        }
    }

    companion object {
        fun fromJson(o: JSONObject): QaRunReport {
            val arr = o.optJSONArray("tests") ?: JSONArray()
            val tests = (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { QaTestCaseResult.fromJson(it) }
            }
            return QaRunReport(
                schemaVersion = o.optString("schemaVersion", "1.1.4-qa-1"),
                qaRunId = o.optString("qaRunId", UUID.randomUUID().toString()),
                appVersion = o.optString("appVersion", "1.1.4"),
                buildNumber = o.optInt("buildNumber", 10104),
                commitSha = o.optString("commitSha", "unknown"),
                device = o.optString("device", "Android"),
                androidVersion = o.optString("androidVersion", "API ${Build.VERSION.SDK_INT}"),
                startedAt = o.optLong("startedAt", 0L),
                completedAt = o.optLong("completedAt", 0L),
                tests = tests
            )
        }
    }
}

data class QaRunDiff(
    val newlyFailed: List<String>,
    val newlyFixed: List<String>
)

/**
 * Persistent QA Report System:
 * - Supports both the 20 manual physical-device sections and full automated Self QA runs.
 * - Stores run history scoped by active Firebase UID (no cross-account leakage).
 * - Redacts secrets/tokens before persisting or exporting.
 * - Exports multi-page PDF (Android PdfDocument) and versioned UTF-8 JSON.
 */
object NexaQaReportStore {

    val DEFAULT_SECTIONS = listOf(
        "installation" to "1. Installation",
        "basic_ui" to "2. Basic UI",
        "voice" to "3. Voice",
        "multilingual" to "4. Assamese/Hindi/English",
        "wake_word" to "5. Wake word",
        "local_ai" to "6. Local AI",
        "offline_mode" to "7. Offline mode",
        "memory_crud" to "8. Memory CRUD",
        "account_backup" to "9. Account backup",
        "account_restore" to "10. Account restore",
        "account_isolation" to "11. Account isolation",
        "camera_vision" to "12. Camera Vision",
        "alarm" to "13. Alarm",
        "reminder" to "14. Reminder",
        "bubble_controls" to "15. Bubble controls",
        "permissions" to "16. Permissions",
        "fcm" to "17. FCM",
        "stability" to "18. Stability",
        "battery_thermal" to "19. Battery and thermal",
        "self_test" to "20. Self Test"
    )

    internal fun redactSecrets(input: String): String {
        if (input.isBlank()) return input
        return input
            .replace(Regex("AIza[0-9A-Za-z\\-_]{20,}"), "[REDACTED_KEY]")
            .replace(Regex("Bearer\\s+[A-Za-z0-9\\-._~+/]+=*"), "Bearer [REDACTED_TOKEN]")
            .replace(Regex("eyJ[A-Za-z0-9_\\-]+\\.[A-Za-z0-9_\\-]+\\.[A-Za-z0-9_\\-]+"), "[REDACTED_JWT]")
    }

    private fun accountScopeId(): String {
        val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
        return if (uid.isNullOrBlank()) "local" else uid.replace(Regex("[^a-zA-Z0-9_-]"), "_")
    }

    private fun historyFile(context: Context): File {
        val dir = File(context.filesDir, "qa_history").apply { mkdirs() }
        return File(dir, "qa_runs_${accountScopeId()}.json")
    }

    fun loadRunHistory(context: Context): List<QaRunReport> {
        val file = historyFile(context)
        if (!file.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { QaRunReport.fromJson(it) }
            }
        }.getOrDefault(emptyList())
    }

    fun saveRun(context: Context, run: QaRunReport) {
        val updated = (listOf(run) + loadRunHistory(context)).take(10)
        val arr = JSONArray().apply { updated.forEach { put(it.toJson()) } }
        historyFile(context).writeText(arr.toString(2), Charsets.UTF_8)
    }

    fun clearHistory(context: Context) {
        runCatching { historyFile(context).delete() }
        NexaPrefs.qaReportsJson = ""
    }

    fun compareRuns(newer: QaRunReport, older: QaRunReport): QaRunDiff {
        val oldMap = older.tests.associateBy { it.id }
        val newFail = newer.tests.filter { it.status == QaResultState.FAIL && oldMap[it.id]?.status != QaResultState.FAIL }.map { it.name }
        val fixed = newer.tests.filter { it.status == QaResultState.PASS && oldMap[it.id]?.status == QaResultState.FAIL }.map { it.name }
        return QaRunDiff(newlyFailed = newFail, newlyFixed = fixed)
    }

    fun loadEntries(): List<QaSectionEntry> {
        val raw = NexaPrefs.qaReportsJson
        val saved = if (raw.isNotBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let { QaSectionEntry.fromJson(it) }
                }.associateBy { it.id }
            }.getOrDefault(emptyMap())
        } else emptyMap()

        return DEFAULT_SECTIONS.map { (id, name) ->
            saved[id] ?: QaSectionEntry(id = id, name = name, state = QaResultState.NOT_TESTED)
        }
    }

    fun updateEntry(id: String, state: QaResultState, errorDetails: String = "", logs: String = ""): List<QaSectionEntry> {
        val list = loadEntries().map { entry ->
            if (entry.id == id) {
                entry.copy(
                    state = state,
                    timestamp = System.currentTimeMillis(),
                    errorDetails = redactSecrets(errorDetails).take(500),
                    logs = redactSecrets(logs).take(1000)
                )
            } else entry
        }
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        NexaPrefs.qaReportsJson = arr.toString()
        return list
    }

    fun countsSummary(entries: List<QaSectionEntry> = loadEntries()): String {
        val p = entries.count { it.state == QaResultState.PASS }
        val f = entries.count { it.state == QaResultState.FAIL }
        val b = entries.count { it.state == QaResultState.BLOCKED }
        val pending = entries.count { it.state == QaResultState.PENDING }
        val n = entries.count { it.state == QaResultState.NOT_TESTED }
        return "PASS: $p · FAIL: $f · BLOCKED: $b · PENDING: $pending · NOT TESTED: $n"
    }

    fun exportJsonFile(context: Context): File {
        val latest = loadRunHistory(context).firstOrNull()
        if (latest != null) return exportRunJsonFile(context, latest)
        val entries = loadEntries()
        val root = JSONObject().apply {
            put("schemaVersion", "1.1.4-qa-1")
            put("qaRunId", UUID.randomUUID().toString())
            put("appVersion", "1.1.4")
            put("buildNumber", 10104)
            put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("androidVersion", "API ${Build.VERSION.SDK_INT}")
            put("generatedAt", System.currentTimeMillis())
            put("summary", countsSummary(entries))
            put("sections", JSONArray().apply { entries.forEach { put(it.toJson()) } })
        }
        val dir = File(context.cacheDir, "qa_reports").apply { mkdirs() }
        val file = File(dir, "nexa-qa-report-${System.currentTimeMillis()}.json")
        file.writeText(root.toString(2), Charsets.UTF_8)
        return file
    }

    fun exportRunJsonFile(context: Context, run: QaRunReport): File {
        val dir = File(context.cacheDir, "qa_reports").apply { mkdirs() }
        val file = File(dir, "nexa-qa-report-${run.qaRunId.take(8)}.json")
        file.writeText(run.toJson().toString(2), Charsets.UTF_8)
        return file
    }

    fun exportPdfFile(context: Context): File {
        val latest = loadRunHistory(context).firstOrNull()
        if (latest != null) return exportRunPdfFile(context, latest)
        val entries = loadEntries()
        val syntheticRun = QaRunReport(
            tests = entries.map {
                QaTestCaseResult(
                    id = it.id,
                    name = it.name,
                    category = "Manual Checklist",
                    status = it.state,
                    expected = "Physical QA verification",
                    actual = it.errorDetails.ifBlank { it.state.name },
                    reason = it.errorDetails,
                    evidence = it.logs,
                    timestamp = it.timestamp
                )
            }
        )
        return exportRunPdfFile(context, syntheticRun)
    }

    fun exportRunPdfFile(context: Context, run: QaRunReport): File {
        val doc = PdfDocument()
        val titlePaint = Paint().apply { textSize = 15f; isFakeBoldText = true; isAntiAlias = true }
        val headingPaint = Paint().apply { textSize = 12f; isFakeBoldText = true; isAntiAlias = true }
        val bodyPaint = Paint().apply { textSize = 10f; isAntiAlias = true }
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US)

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNum).create())
        var y = 42f

        fun ensureSpace(needed: Float) {
            if (y + needed > 804f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNum).create())
                y = 42f
                page.canvas.drawText("NEXA ONE Self QA Report (Page $pageNum) · Run ${run.qaRunId.take(8)}", 36f, y, bodyPaint)
                y += 20f
            }
        }

        fun drawWrapped(text: String, paint: Paint, x: Float = 36f, maxChars: Int = 88, lineHeight: Float = 13f) {
            val clean = redactSecrets(text).replace('\n', ' ')
            var idx = 0
            while (idx < clean.length) {
                val end = (idx + maxChars).coerceAtMost(clean.length)
                ensureSpace(lineHeight)
                page.canvas.drawText(clean.substring(idx, end), x, y, paint)
                y += lineHeight
                idx = end
            }
            if (clean.isEmpty()) {
                ensureSpace(lineHeight)
                y += lineHeight
            }
        }

        drawWrapped("NEXA ONE — Self QA Report", titlePaint, lineHeight = 18f)
        drawWrapped("Run ID: ${run.qaRunId}", bodyPaint)
        drawWrapped("App: NEXA ONE v${run.appVersion} (Build ${run.buildNumber}) · Commit: ${run.commitSha}", bodyPaint)
        drawWrapped("Device: ${run.device} · ${run.androidVersion}", bodyPaint)
        drawWrapped("Started: ${fmt.format(Date(run.startedAt))} · Duration: ${run.durationMs} ms", bodyPaint)
        y += 6f
        drawWrapped("Summary: ${run.summaryLine()}", headingPaint, lineHeight = 16f)
        y += 6f

        drawWrapped("Category Breakdown:", headingPaint, lineHeight = 16f)
        run.categoryCounts().forEach { (cat, counts) ->
            val line = "$cat -> P:${counts[QaResultState.PASS] ?: 0} F:${counts[QaResultState.FAIL] ?: 0} B:${counts[QaResultState.BLOCKED] ?: 0} PEND:${counts[QaResultState.PENDING] ?: 0}"
            drawWrapped(line, bodyPaint, x = 44f)
        }
        y += 8f

        drawWrapped("Detailed Test Results:", headingPaint, lineHeight = 16f)
        run.tests.forEach { t ->
            ensureSpace(44f)
            drawWrapped("[${t.status.name}] ${t.category} — ${t.name}", headingPaint, lineHeight = 14f)
            drawWrapped("Expected: ${t.expected}", bodyPaint, x = 44f)
            drawWrapped("Actual: ${t.actual}", bodyPaint, x = 44f)
            if (t.reason.isNotBlank()) drawWrapped("Reason: ${t.reason}", bodyPaint, x = 44f)
            if (t.recommendedFix.isNotBlank()) drawWrapped("Fix: ${t.recommendedFix}", bodyPaint, x = 44f)
            if (t.manualActionRequired.isNotBlank()) drawWrapped("Manual Action: ${t.manualActionRequired}", bodyPaint, x = 44f)
            y += 4f
        }

        doc.finishPage(page)
        val dir = File(context.cacheDir, "qa_reports").apply { mkdirs() }
        val file = File(dir, "nexa-qa-report-${run.qaRunId.take(8)}.pdf")
        FileOutputStream(file).use { out -> doc.writeTo(out) }
        doc.close()
        return file
    }

    fun shareFile(context: Context, file: File, mimeType: String): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share NEXA QA Report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}
