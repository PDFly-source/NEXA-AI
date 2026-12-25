package ai.nexa.personal.core

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Build
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

enum class QaResultState { PASS, FAIL, BLOCKED, NOT_TESTED }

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

/**
 * Persistent QA Report System (Priority 11):
 * Covers all 20 required NEXA ONE physical-device test sections with PASS/FAIL/BLOCKED/NOT_TESTED,
 * device metadata, error logs, JSON & Android PdfDocument PDF export, and share sheet.
 * Never automatically marks untested features as PASS.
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
                    errorDetails = errorDetails.take(500),
                    logs = logs.take(1000)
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
        val n = entries.count { it.state == QaResultState.NOT_TESTED }
        return "PASS: $p · FAIL: $f · BLOCKED: $b · NOT TESTED: $n"
    }

    fun exportJsonFile(context: Context): File {
        val entries = loadEntries()
        val root = JSONObject().apply {
            put("app", "NEXA ONE v1.1.4")
            put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("androidSdk", Build.VERSION.SDK_INT)
            put("generatedAt", System.currentTimeMillis())
            put("summary", countsSummary(entries))
            put("sections", JSONArray().apply { entries.forEach { put(it.toJson()) } })
        }
        val dir = File(context.cacheDir, "qa_reports").apply { mkdirs() }
        val file = File(dir, "nexa-qa-report-${System.currentTimeMillis()}.json")
        file.writeText(root.toString(2))
        return file
    }

    fun exportPdfFile(context: Context): File {
        val entries = loadEntries()
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = doc.startPage(pageInfo)
        val paint = Paint().apply { textSize = 11f; isAntiAlias = true }
        val titlePaint = Paint().apply { textSize = 15f; isFakeBoldText = true; isAntiAlias = true }

        var y = 44f
        page.canvas.drawText("NEXA ONE v1.1.4 — Physical QA Report", 36f, y, titlePaint)
        y += 20f
        page.canvas.drawText("Device: ${Build.MANUFACTURER} ${Build.MODEL} · API ${Build.VERSION.SDK_INT}", 36f, y, paint)
        y += 16f
        page.canvas.drawText(countsSummary(entries), 36f, y, paint)
        y += 22f

        entries.forEach { e ->
            if (y > 800f) return@forEach
            val line = "${e.name}: [${e.state.name}]" + if (e.errorDetails.isNotBlank()) " — ${e.errorDetails.take(65)}" else ""
            page.canvas.drawText(line, 36f, y, paint)
            y += 16f
        }
        doc.finishPage(page)

        val dir = File(context.cacheDir, "qa_reports").apply { mkdirs() }
        val file = File(dir, "nexa-qa-report-${System.currentTimeMillis()}.pdf")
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
