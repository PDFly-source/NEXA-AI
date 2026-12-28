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
    val dominantColor: String = "",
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
        val now = System.currentTimeMillis()
        val engine = backend ?: _snapshot.value.backend
        _snapshot.value = _snapshot.value.copy(
            objects = objects,
            objectCounts = counts,
            backend = engine,
            updatedAt = now
        )
        NexaCameraSessionCoordinator.markFrameAnalyzed(engine, now)
    }

    fun updateOcr(text: String) {
        val now = System.currentTimeMillis()
        _snapshot.value = _snapshot.value.copy(
            ocrText = text.trim().take(4000),
            updatedAt = now
        )
        NexaCameraSessionCoordinator.markFrameAnalyzed("ML Kit OCR", now)
    }

    fun updateBarcodes(codes: List<String>) {
        val now = System.currentTimeMillis()
        _snapshot.value = _snapshot.value.copy(
            barcodes = codes.distinct().take(10),
            updatedAt = now
        )
        NexaCameraSessionCoordinator.markFrameAnalyzed("ML Kit Barcode", now)
    }

    fun updateColor(colorLabel: String) {
        if (colorLabel.isBlank()) return
        _snapshot.value = _snapshot.value.copy(
            dominantColor = colorLabel.trim(),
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

    fun clearSession() {
        _snapshot.value = VisionLiveSnapshot()
    }

    private fun describeRegion(box: DetectedObjectBox): String {
        val cx = (box.left + box.right) / 2f
        val cy = (box.top + box.bottom) / 2f
        val horiz = when {
            cx < 0.35f -> "on the left"
            cx > 0.65f -> "on the right"
            else -> "in the center"
        }
        val vert = when {
            cy < 0.33f -> "upper"
            cy > 0.67f -> "lower"
            else -> "middle"
        }
        return "$vert $horiz"
    }

    private fun explainObjectPurpose(label: String): String {
        return when (label.lowercase()) {
            "person" -> "A person is visible in the frame."
            "laptop", "computer", "keyboard", "mouse" -> "Used for computing, typing, or productivity tasks."
            "cell phone", "mobile phone", "phone" -> "Used for communication, apps, and mobile tasks."
            "cup", "mug", "bottle", "glass" -> "A container typically used for drinking water or beverages."
            "book", "notebook" -> "Used for reading, writing, or studying."
            "chair", "couch", "sofa", "bed", "dining table", "table", "desk" -> "Furniture for seating, resting, or placing items."
            "tv", "monitor" -> "A display screen for viewing media or computer output."
            "clock", "watch" -> "Used to tell time."
            "car", "motorcycle", "bicycle", "bus", "truck" -> "A vehicle used for transportation."
            else -> "Detected as '$label'; exact function depends on the specific item in front of the camera."
        }
    }

    /**
     * Hindi camera summary for the dedicated Explain scene / Speak actions.
     * Uses only current, fresh on-device detections; never invents scene content.
     */
    fun describeCurrentSceneHindi(): String {
        val snap = _snapshot.value
        val ageMs = System.currentTimeMillis() - snap.updatedAt
        val fresh = snap.updatedAt > 0L && (snap.frozen || ageMs <= 15_000L)
        if (snap.updatedAt == 0L || (!snap.cameraOpen && !fresh)) {
            return "कैमरा अभी तैयार नहीं है। कृपया कैमरा खोलकर सामने की चीज़ दिखाएँ।"
        }
        if (!fresh) {
            return "कैमरे की तस्वीर पुरानी हो गई है। कृपया वस्तु को कैमरे के सामने स्थिर रखें ताकि मैं दोबारा देख सकूँ।"
        }
        val labels = mapOf(
            "person" to "एक व्यक्ति", "laptop" to "एक लैपटॉप", "computer" to "एक कंप्यूटर",
            "keyboard" to "एक कीबोर्ड", "mouse" to "एक माउस", "cell phone" to "एक मोबाइल फोन",
            "mobile phone" to "एक मोबाइल फोन", "phone" to "एक फोन", "cup" to "एक कप",
            "mug" to "एक मग", "bottle" to "एक बोतल", "glass" to "एक गिलास",
            "book" to "एक किताब", "notebook" to "एक नोटबुक", "chair" to "एक कुर्सी",
            "couch" to "एक सोफ़ा", "sofa" to "एक सोफ़ा", "bed" to "एक बिस्तर",
            "dining table" to "एक डाइनिंग टेबल", "table" to "एक मेज़", "desk" to "एक डेस्क",
            "clock" to "एक घड़ी", "watch" to "एक घड़ी", "car" to "एक कार",
            "motorcycle" to "एक मोटरसाइकिल", "bicycle" to "एक साइकिल",
            "bus" to "एक बस", "truck" to "एक ट्रक"
        )
        val parts = mutableListOf<String>()
        if (snap.objects.isNotEmpty()) {
            val objects = snap.objectCounts.entries.joinToString("، ") { (label, count) ->
                val hindi = labels[label.lowercase()] ?: label
                if (count > 1) "$count $hindi" else hindi
            }
            parts += "मुझे सामने $objects दिखाई दे रहे हैं।"
        }
        if (snap.dominantColor.isNotBlank()) {
            val colorNames = mapOf(
                "red" to "लाल", "blue" to "नीला", "green" to "हरा",
                "yellow" to "पीला", "black" to "काला", "white" to "सफ़ेद",
                "orange" to "नारंगी", "purple" to "बैंगनी"
            )
            val color = colorNames[snap.dominantColor.lowercase()] ?: snap.dominantColor
            parts += "बीच में मुख्य रंग $color दिखाई दे रहा है।"
        }
        if (snap.ocrText.isNotBlank()) {
            parts += "तस्वीर में यह लिखा हुआ दिखाई दे रहा है: ${snap.ocrText.take(240)}।"
        }
        if (snap.barcodes.isNotEmpty()) {
            parts += "मुझे ${snap.barcodes.size} क्यूआर या बारकोड दिखाई दे रहे हैं।"
        }
        return if (parts.isEmpty()) {
            "कैमरा चालू है, लेकिन अभी कोई साफ़ वस्तु या पढ़ने योग्य जानकारी नहीं मिली। कृपया कैमरे को थोड़ा पास और स्थिर रखें।"
        } else {
            parts.joinToString(" ") + " क्या आप किसी एक चीज़ के बारे में और जानना चाहेंगे?"
        }
    }

    /**
     * Answers voice questions like "What can you see?", "Hey NEXA, moi ki dekhi asu?",
     * "Table uporot ki ase?", "Ei bostuto ki kaam hoi?", "Read this text", "Count objects"
     * strictly from real frame inference results and short-lived session context.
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

        if (q.contains("text") || q.contains("read") || q.contains("receipt") || q.contains("written") ||
            q.contains("ocr") || q.contains("porho") || q.contains("padho") || q.contains("likha") || q.contains("kagoj")
        ) {
            return if (snap.ocrText.isNotBlank()) {
                "Visible text: ${snap.ocrText.take(600)}"
            } else {
                "Camera is active, but no readable text is currently detected in frame. Hold steady or switch to OCR mode."
            }
        }

        if (q.contains("qr") || q.contains("barcode") || q.contains("scan") || q.contains("স্কেন") || q.contains("स्कैन")) {
            return if (snap.barcodes.isNotEmpty()) {
                "Detected QR/barcode: ${snap.barcodes.joinToString(", ")}"
            } else {
                "No QR code or barcode is currently visible in the camera frame."
            }
        }

        if (q.contains("count") || q.contains("how many") || q.contains("kitne") || q.contains("kiman")) {
            return if (snap.objectCounts.isNotEmpty()) {
                val countsStr = snap.objectCounts.entries.joinToString(", ") { "${it.value} ${it.key}" }
                "Object count in current frame: $countsStr."
            } else {
                "No objects are currently detected in the camera frame to count."
            }
        }

        if (q.contains("kaam") || q.contains("purpose") || q.contains("used for") || q.contains("what does")) {
            val top = snap.objects.maxByOrNull { it.confidence }
            return if (top != null) {
                "${top.label} (${(top.confidence * 100).toInt()}% confidence): ${explainObjectPurpose(top.label)}"
            } else {
                "I haven't identified a clear object yet to explain its purpose. Point the camera closer to the item."
            }
        }

        if (q.contains("left") || q.contains("right") || q.contains("center") || q.contains("side") || q.contains("fale") || q.contains("sonsor")) {
            if (snap.objects.isEmpty()) {
                return "No objects are currently detected in any region of the live frame."
            }
            val spatial = snap.objects.take(5).joinToString("; ") {
                "${it.label} (${(it.confidence * 100).toInt()}%) ${describeRegion(it)}"
            }
            return "In the analyzed frame: $spatial."
        }

        if (q.contains("color") || q.contains("colour") || q.contains("ৰং") || q.contains("रंग") || q.contains("rong")) {
            return if (snap.dominantColor.isNotBlank()) {
                "The center of the current camera frame appears mostly ${snap.dominantColor}."
            } else {
                "Live camera is active, but the color reading isn't ready yet. Hold the item steadily in the center of the frame."
            }
        }

        val parts = mutableListOf<String>()
        if (snap.objects.isNotEmpty()) {
            val summary = snap.objectCounts.entries.joinToString(", ") { (label, count) ->
                val topBox = snap.objects.filter { it.label == label }.maxByOrNull { it.confidence }
                val topConf = ((topBox?.confidence ?: 0f) * 100).toInt()
                val region = topBox?.let { describeRegion(it) } ?: "in frame"
                if (count > 1) "$count $label ($topConf%, $region)" else "$label ($topConf%, $region)"
            }
            parts += "Visible scene (${snap.backend}): $summary"
        }
        if (snap.dominantColor.isNotBlank()) {
            parts += "Center color: ${snap.dominantColor}"
        }
        if (snap.ocrText.isNotBlank()) {
            parts += "Text visible: \"${snap.ocrText.take(240)}\""
        }
        if (snap.barcodes.isNotEmpty()) {
            parts += "Codes: ${snap.barcodes.joinToString(", ")}"
        }
        return if (parts.isEmpty()) {
            "Live camera is actively scanning, but no clear objects, text, or QR codes are detected in this frame yet."
        } else {
            parts.joinToString(". ")
        }
    }
}
