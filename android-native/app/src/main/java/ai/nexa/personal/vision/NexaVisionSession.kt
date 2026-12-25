package ai.nexa.personal.vision

import ai.nexa.personal.core.NexaPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class VisionHistoryEntry(
    val timestamp: Long,
    val mode: String,
    val summary: String,
    val objects: List<String>,
    val ocrText: String,
    val barcodes: List<String>
)

data class VisionLiveSnapshot(
    val cameraOpen: Boolean = false,
    val cameraEnabled: Boolean = true,
    val useFrontCamera: Boolean = false,
    val torchEnabled: Boolean = false,
    val hasFlash: Boolean = false,
    val frozen: Boolean = false,
    val mode: String = "auto",
    val backend: String = "CameraX + EfficientDet-Lite0 / ML Kit",
    val objects: List<DetectedObjectBox> = emptyList(),
    val objectCounts: Map<String, Int> = emptyMap(),
    val ocrText: String = "",
    val barcodes: List<String> = emptyList(),
    val updatedAt: Long = 0L
)

/**
 * Single source of truth for live CameraX vision analysis, voice Q&A ("what can you see?"),
 * object counting, OCR text, QR/barcodes, and opt-in analysis history.
 * Never fabricates detections; always reports actual latest frame inference results.
 */
object NexaVisionSession {
    private val _snapshot = MutableStateFlow(VisionLiveSnapshot())
    val snapshot: StateFlow<VisionLiveSnapshot> = _snapshot.asStateFlow()

    private val _history = MutableStateFlow<List<VisionHistoryEntry>>(emptyList())
    val history: StateFlow<List<VisionHistoryEntry>> = _history.asStateFlow()

    fun updateState(transform: (VisionLiveSnapshot) -> VisionLiveSnapshot) {
        _snapshot.value = transform(_snapshot.value)
    }

    fun updateDetections(
        objects: List<DetectedObjectBox>,
        backend: String? = null
    ) {
        val counts = objects.groupingBy { it.label }.eachCount()
        _snapshot.value = _snapshot.value.copy(
            objects = objects,
            objectCounts = counts,
            backend = backend ?: _snapshot.value.backend,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun updateOcr(text: String) {
        _snapshot.value = _snapshot.value.copy(
            ocrText = text.trim().take(4000),
            updatedAt = System.currentTimeMillis()
        )
    }

    fun updateBarcodes(codes: List<String>) {
        _snapshot.value = _snapshot.value.copy(
            barcodes = codes.distinct().take(10),
            updatedAt = System.currentTimeMillis()
        )
    }

    fun recordHistoryIfConsented(mode: String, summary: String) {
        if (!NexaPrefs.visionHistoryConsent) return
        val snap = _snapshot.value
        val entry = VisionHistoryEntry(
            timestamp = System.currentTimeMillis(),
            mode = mode,
            summary = summary.take(300),
            objects = snap.objects.map { "${it.label} ${(it.confidence * 100).toInt()}%" }.distinct().take(10),
            ocrText = snap.ocrText.take(600),
            barcodes = snap.barcodes.take(5)
        )
        val updated = (listOf(entry) + _history.value).take(25)
        _history.value = updated
        persistHistory(updated)
    }

    fun loadHistory() {
        val raw = NexaPrefs.visionHistoryJson
        if (raw.isBlank()) {
            _history.value = emptyList()
            return
        }
        val list = runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        VisionHistoryEntry(
                            timestamp = o.optLong("timestamp", 0L),
                            mode = o.optString("mode", "auto"),
                            summary = o.optString("summary", ""),
                            objects = o.optJSONArray("objects")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty(),
                            ocrText = o.optString("ocrText", ""),
                            barcodes = o.optJSONArray("barcodes")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
        _history.value = list
    }

    fun clearHistory() {
        _history.value = emptyList()
        NexaPrefs.visionHistoryJson = ""
    }

    private fun persistHistory(entries: List<VisionHistoryEntry>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("timestamp", e.timestamp)
                    put("mode", e.mode)
                    put("summary", e.summary)
                    put("objects", JSONArray(e.objects))
                    put("ocrText", e.ocrText)
                    put("barcodes", JSONArray(e.barcodes))
                }
            )
        }
        NexaPrefs.visionHistoryJson = arr.toString()
    }

    /**
     * Answers voice questions like "What can you see?", "Read this text", "Count objects"
     * strictly from real frame inference results.
     */
    fun describeCurrentScene(question: String? = null): String {
        val snap = _snapshot.value
        val q = question.orEmpty().lowercase()
        val ageMs = System.currentTimeMillis() - snap.updatedAt
        val isFresh = snap.updatedAt > 0L && (snap.frozen || ageMs <= 15_000L)

        if (snap.updatedAt == 0L || (!snap.cameraOpen && !isFresh)) {
            return "Opening NEXA Live Camera Vision. Point your camera at the scene, object, receipt, or QR code and I will analyze it."
        }
        if (!isFresh) {
            return "Camera frame is stale (${ageMs / 1000}s old). Point the camera steadily at the subject to refresh offline detection."
        }

        if (q.contains("text") || q.contains("read") || q.contains("receipt") || q.contains("written") || q.contains("ocr")) {
            return if (snap.ocrText.isNotBlank()) {
                "Visible text: ${snap.ocrText.take(600)}"
            } else {
                "Camera is active, but no readable text is currently detected in frame. Hold steady or switch to OCR mode."
            }
        }

        if (q.contains("qr") || q.contains("barcode") || q.contains("scan")) {
            return if (snap.barcodes.isNotEmpty()) {
                "Detected QR/barcode: ${snap.barcodes.joinToString(", ")}"
            } else {
                "No QR code or barcode is currently visible in the camera frame."
            }
        }

        if (q.contains("count") || q.contains("how many")) {
            return if (snap.objectCounts.isNotEmpty()) {
                val countsStr = snap.objectCounts.entries.joinToString(", ") { "${it.value} ${it.key}" }
                "Object count in current frame: $countsStr."
            } else {
                "No objects are currently detected in the camera frame to count."
            }
        }

        val parts = mutableListOf<String>()
        if (snap.objects.isNotEmpty()) {
            val summary = snap.objectCounts.entries.joinToString(", ") { (label, count) ->
                val topConf = snap.objects.filter { it.label == label }.maxOfOrNull { (it.confidence * 100).toInt() } ?: 0
                if (count > 1) "$count $label ($topConf%)" else "$label ($topConf%)"
            }
            parts += "Objects detected: $summary"
        }
        if (snap.ocrText.isNotBlank()) {
            parts += "Text visible: \"${snap.ocrText.take(240)}\""
        }
        if (snap.barcodes.isNotEmpty()) {
            parts += "Codes: ${snap.barcodes.joinToString(", ")}"
        }
        return if (parts.isEmpty()) {
            "Live camera is scanning, but no objects, text, or codes have been detected yet."
        } else {
            parts.joinToString(". ")
        }
    }
}
