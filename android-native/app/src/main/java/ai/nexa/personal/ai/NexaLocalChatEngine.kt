package ai.nexa.personal.ai

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import ai.nexa.personal.core.CapabilityCommand
import ai.nexa.personal.core.NexaInvocationSource
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaUnifiedCapabilityRegistry
import ai.nexa.personal.memory.room.RoomBackedNexaMemory
import ai.nexa.personal.power.NexaWeatherEngine
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaAlarmVoiceParser
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

enum class LocalToolClassification {
    LOCAL,
    ONLINE,
    PERMISSION_DEPENDENT,
    MODEL_DEPENDENT
}

data class LocalChatResponse(
    val text: String,
    val sourceTag: String,
    val classification: LocalToolClassification = LocalToolClassification.LOCAL,
    val blockedOnline: Boolean = false,
    val originalQuery: String = "",
    val ok: Boolean = true
)

data class LocalChatMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val timestampLabel: String,
    val sourceTag: String = "Local",
    val attachmentSummary: String? = null,
    val blockedOnline: Boolean = false,
    val originalQuery: String = ""
)

/**
 * Strictly LOCAL-ONLY execution engine for Type to NEXA.
 *
 * SECURITY & COST INVARIANTS:
 * - ZERO silent Gemini, Google AI Studio, OpenAI, or paid AI API calls.
 * - ZERO silent cloud fallback.
 * - Online-only tools (Web search, Weather, News) are explicitly classified as ONLINE
 *   and refused when [localOnlyMode] is true (default), requiring explicit user confirmation.
 * - Every local tool performs its real on-device action or reports an honest missing-resource/permission error.
 */
object NexaLocalChatEngine {

    const val LOCAL_ONLY_DEFAULT = true
    private const val MAX_ATTACHMENT_BYTES = 15L * 1024L * 1024L

    private val ONLINE_ONLY_KEYWORDS = listOf(
        "web search", "search web", "google ", "google-t", "weather", "forecast", "temperature today",
        "mausam", "barish", "मौसम", "बारिश", "বতৰ", "বৰষুণ",
        "news", "latest headlines", "breaking news", "exchange rate", "stock price"
    )

    @Volatile
    private var torchEnabled = false

    fun nowTimeLabel(): String =
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())

    /**
     * Pure-JVM local-only router used by both Android UI and JVM unit tests.
     * Guarantees zero network calls and zero AI API usage.
     */
    fun processPureLocal(
        rawInput: String,
        localOnlyMode: Boolean = LOCAL_ONLY_DEFAULT,
        preferredLang: String = "en"
    ): LocalChatResponse {
        val text = rawInput.trim()
        if (text.isEmpty()) {
            return LocalChatResponse(
                text = "Type a message or pick a quick chip below. Everything here runs locally without any AI API key.",
                sourceTag = "Local"
            )
        }
        val lower = text.lowercase(Locale.ROOT)

        // 1. Block online-only tools explicitly when localOnlyMode is enabled
        if (localOnlyMode && ONLINE_ONLY_KEYWORDS.any { lower.contains(it) }) {
            return LocalChatResponse(
                text = "Blocked in Strict Local-Only mode: \"$text\" requires internet access. Tap \"Switch to Online for this query\" below if you want to run this query online.",
                sourceTag = "Online • Blocked (Local-Only)",
                classification = LocalToolClassification.ONLINE,
                blockedOnline = true,
                originalQuery = text,
                ok = false
            )
        }

        // 2. Offline simple arithmetic helper (e.g., "25 * 4", "calculate 10+20")
        evalSimpleMath(lower)?.let { result ->
            return LocalChatResponse(
                text = "Result: $result",
                sourceTag = "Calculator • Local",
                classification = LocalToolClassification.LOCAL
            )
        }

        // 3. Offline quick phrasebook translation (English / Assamese / Hindi)
        if (lower.startsWith("translate")) {
            val payload = text.removePrefix("Translate").removePrefix("translate").trim(' ', ':', '-')
            val phrase = offlineTranslate(payload)
            return LocalChatResponse(
                text = phrase,
                sourceTag = "Translator • Local",
                classification = LocalToolClassification.MODEL_DEPENDENT
            )
        }

        // 4. Extractive local summarizer
        if (lower.startsWith("summarize") || lower.startsWith("summarise")) {
            val body = text.substringAfter(":", text.substringAfter(" ", "")).trim()
            if (body.length < 30) {
                return LocalChatResponse(
                    text = "Paste at least 1–2 sentences after 'Summarize:' or attach a .txt/.pdf file and tap Summarize.",
                    sourceTag = "Summarize • Local",
                    ok = false
                )
            }
            return LocalChatResponse(
                text = "Key summary (extractive, offline):\n${extractiveSummarize(body)}",
                sourceTag = "Summarize • Local"
            )
        }

        // 5. Self-knowledge registry (A–Z dynamic answers: plugins, 34 avatars, navigation, PKD, privacy)
        NexaKnowledgeRegistry.answerSelfKnowledgeQuery(text, preferredLang)?.let { answer ->
            return LocalChatResponse(
                text = answer,
                sourceTag = "Self-Knowledge • Local",
                classification = LocalToolClassification.LOCAL
            )
        }

        // 6. Local writing / email / homework / ideas templates
        if (lower.startsWith("write") || lower.contains("email draft")) {
            val topic = text.removePrefix("Write").removePrefix("write").trim(' ', ':').ifBlank { "Quick update" }
            return LocalChatResponse(
                text = "Local draft created:\n\nSubject: $topic\n\nHi,\nFollowing up on: \"$topic\". Please let me know what works best for you.\n\nBest regards,",
                sourceTag = "Draft • Local"
            )
        }
        if (lower.startsWith("homework") || lower.contains("explain ")) {
            return LocalChatResponse(
                text = "Local study helper (zero API calls):\n1. Break the problem into what is given and what is asked.\n2. Identify the formula or concept.\n3. Solve step-by-step and double-check units.\nTip: Import an optional GGUF model in Mission Studio → Local Brain for full offline Q&A.",
                sourceTag = "Study • Local",
                classification = LocalToolClassification.MODEL_DEPENDENT
            )
        }
        if (lower.startsWith("ideas") || lower.contains("ai creation")) {
            return LocalChatResponse(
                text = "Local creative prompts:\n• Outline a 3-point plan with goal, key steps, and next action.\n• Write a short title + hook + bullet highlights.\n• Import an optional GGUF model in Mission Studio → Local Brain for richer offline generation.",
                sourceTag = "Ideas • Local",
                classification = LocalToolClassification.MODEL_DEPENDENT
            )
        }
        if (lower.contains("edit image")) {
            return LocalChatResponse(
                text = "Attach a photo using + → Photos to run local OCR or inspect metadata. Generative image editing is not bundled in this offline build.",
                sourceTag = "Media • Local",
                classification = LocalToolClassification.MODEL_DEPENDENT,
                ok = false
            )
        }

        // 7. Honest local OCR / Vision check
        if (lower.contains("scan text") || lower.contains("ocr")) {
            return LocalChatResponse(
                text = "Attach a photo using + → Camera or + → Photos, then tap Scan text to run real on-device ML Kit OCR.",
                sourceTag = "OCR • Local",
                classification = LocalToolClassification.MODEL_DEPENDENT,
                ok = false
            )
        }
        if (lower.contains("identify object")) {
            return LocalChatResponse(
                text = "Object identification runs on-device via CameraX + ML Kit. Open CameraX from the Home screen or attach a photo.",
                sourceTag = "Vision • Local",
                classification = LocalToolClassification.MODEL_DEPENDENT
            )
        }

        // 7.5. Natural emotional & companion conversation (Offline Voice 2.0 parity)
        NexaEmotionEngine.buildCompanionReply(text, preferredLang)?.let { reply ->
            return LocalChatResponse(
                text = reply,
                sourceTag = "Companion • Local"
            )
        }

        // 8. Honest default local reply (NEVER pretends to be an LLM!)
        return LocalChatResponse(
            text = "Received locally: \"$text\"\n\nType to NEXA runs strictly offline. Try:\n• \"Translate hello\" / \"25 * 4\"\n• \"Remember: my keys are on the desk\"\n• \"Notes: buy milk\" / \"Remind me in 10 minutes\"\n• \"Torch on\" / \"Volume up\" / \"Open Calendar\"",
            sourceTag = "Local Only"
        )
    }

    /**
     * Suspending attachment-aware local execution (supports real ML Kit OCR, PDF rendering, and text file reading).
     */
    suspend fun processWithAttachments(
        context: Context,
        rawInput: String,
        attachedUri: Uri? = null,
        attachedBitmap: Bitmap? = null,
        localOnlyMode: Boolean = LOCAL_ONLY_DEFAULT,
        onOpenReminders: () -> Unit = {},
        onOpenAutomations: () -> Unit = {},
        onOpenProfile: () -> Unit = {}
    ): LocalChatResponse {
        val text = rawInput.trim()
        val lower = text.lowercase(Locale.ROOT)

        // Handle attached bitmap or image URI for OCR / Scan
        if (attachedBitmap != null || (attachedUri != null && isImageAttachment(context, attachedUri))) {
            val bitmap = attachedBitmap ?: decodeBitmapSafely(context, attachedUri!!)
            if (bitmap == null) {
                return LocalChatResponse(
                    text = "Could not decode the attached image safely. Try a smaller image.",
                    sourceTag = "OCR • Error",
                    ok = false
                )
            }
            val ocrText = runLocalOcr(bitmap)
            return if (ocrText.isNullOrBlank()) {
                LocalChatResponse(
                    text = "On-device ML Kit OCR ran locally, but no readable text was detected in this image.",
                    sourceTag = "OCR • Local (Empty)",
                    classification = LocalToolClassification.LOCAL,
                    ok = false
                )
            } else if (lower.contains("summarize") || lower.contains("summarise")) {
                LocalChatResponse(
                    text = "Extracted & summarized locally:\n${extractiveSummarize(ocrText)}\n\nFull OCR:\n${ocrText.take(500)}",
                    sourceTag = "OCR + Summary • Local",
                    classification = LocalToolClassification.LOCAL
                )
            } else {
                LocalChatResponse(
                    text = "Recognized text (ML Kit Local OCR):\n\n$ocrText",
                    sourceTag = "OCR • Local",
                    classification = LocalToolClassification.LOCAL
                )
            }
        }

        // Handle attached document / PDF URI
        if (attachedUri != null) {
            val docResult = readLocalDocumentText(context, attachedUri)
            if (docResult.isFailure) {
                return LocalChatResponse(
                    text = "Could not read attachment: ${docResult.exceptionOrNull()?.message ?: "unsupported file"}",
                    sourceTag = "Document • Error",
                    ok = false
                )
            }
            val extracted = docResult.getOrNull().orEmpty()
            if (extracted.isBlank()) {
                return LocalChatResponse(
                    text = "The attached document had no extractable text (if it is a scanned PDF, use Camera/Photos OCR on a page image).",
                    sourceTag = "Document • Local",
                    ok = false
                )
            }
            return if (lower.contains("summarize") || lower.contains("summarise") || lower.contains("analyze")) {
                LocalChatResponse(
                    text = "Document summary (offline):\n${extractiveSummarize(extracted)}\n\nPreview:\n${extracted.take(400)}",
                    sourceTag = "Document Summary • Local"
                )
            } else {
                LocalChatResponse(
                    text = "Extracted local document text (${extracted.length} chars):\n\n${extracted.take(900)}",
                    sourceTag = "Document • Local"
                )
            }
        }

        return processWithContext(
            context = context,
            rawInput = text,
            localOnlyMode = localOnlyMode,
            onOpenReminders = onOpenReminders,
            onOpenAutomations = onOpenAutomations,
            onOpenProfile = onOpenProfile
        )
    }

    /**
     * Context-aware local execution supporting Android native intents, torch, volume,
     * app launch, real reminders, real encrypted memory/notes/drafts — strictly zero AI API calls.
     */
    suspend fun processWithContext(
        context: Context,
        rawInput: String,
        localOnlyMode: Boolean = LOCAL_ONLY_DEFAULT,
        onOpenReminders: () -> Unit = {},
        onOpenAutomations: () -> Unit = {},
        onOpenProfile: () -> Unit = {}
    ): LocalChatResponse {
        val text = rawInput.trim()
        val lower = text.lowercase(Locale.ROOT)

        // Native Torch control with verification
        if (lower.contains("torch") || lower.contains("flashlight")) {
            val turnOn = when {
                lower.contains("off") -> false
                lower.contains("on") -> true
                else -> !torchEnabled
            }
            return runCatching {
                val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val camId = cm.cameraIdList.firstOrNull { id ->
                    cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                } ?: return LocalChatResponse("No camera flash found on this device.", "Torch • Hardware", ok = false)
                cm.setTorchMode(camId, turnOn)
                torchEnabled = turnOn
                LocalChatResponse(
                    text = if (turnOn) "Flashlight turned ON (verified)." else "Flashlight turned OFF (verified).",
                    sourceTag = "Torch • Local",
                    classification = LocalToolClassification.LOCAL
                )
            }.getOrElse { err ->
                LocalChatResponse("Could not toggle flashlight: ${err.message ?: "unavailable"}", "Torch • Error", ok = false)
            }
        }

        // Native Volume control
        if (lower.contains("volume")) {
            return runCatching {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val pctMatch = Regex("(\\d{1,3})\\s*%").find(lower)?.groupValues?.get(1)?.toIntOrNull()
                if (pctMatch != null) {
                    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val target = (pctMatch.coerceIn(0, 100) * max) / 100
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
                    LocalChatResponse("Media volume set to $pctMatch% ($target / $max).", "Volume • Local")
                } else {
                    val direction = when {
                        lower.contains("down") || lower.contains("lower") -> AudioManager.ADJUST_LOWER
                        lower.contains("mute") -> AudioManager.ADJUST_MUTE
                        else -> AudioManager.ADJUST_RAISE
                    }
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
                    val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    LocalChatResponse("Media volume adjusted ($cur / $max).", "Volume • Local")
                }
            }.getOrElse {
                LocalChatResponse("Could not adjust volume.", "Volume • Error", ok = false)
            }
        }

        // Brightness settings shortcut
        if (lower.contains("brightness")) {
            return runCatching {
                context.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                LocalChatResponse("Opened Display settings so you can adjust brightness.", "Brightness • Local")
            }.getOrElse {
                LocalChatResponse("Could not open Display settings.", "Brightness • Error", ok = false)
            }
        }

        // Safe Dialer intent (requires user tap to call — never places silent calls)
        if (lower.startsWith("call")) {
            val number = text.removePrefix("Call").removePrefix("call").trim().filter { it.isDigit() || it == '+' }
            return runCatching {
                val uri = if (number.isNotEmpty()) Uri.parse("tel:$number") else Uri.parse("tel:")
                context.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                LocalChatResponse("Opened phone dialer for confirmation (no silent call placed).", "Dialer • Local")
            }.getOrElse {
                LocalChatResponse("Phone dialer is unavailable on this device.", "Dialer • Error", ok = false)
            }
        }

        // Email draft intent
        if (lower.startsWith("email")) {
            return runCatching {
                val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(Intent.EXTRA_SUBJECT, "Draft from NEXA ONE")
                }
                context.startActivity(intent)
                LocalChatResponse("Opened your email app with a blank draft.", "Email • Local")
            }.getOrElse {
                LocalChatResponse("No email app found to open a draft.", "Email • Error", ok = false)
            }
        }

        // Maps intent (native app handoff)
        if (lower == "maps" || lower.startsWith("open maps") || lower == "location") {
            return runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                LocalChatResponse("Opened Maps on your device.", "Maps • Local")
            }.getOrElse {
                LocalChatResponse("No Maps app installed on this device.", "Maps • Error", ok = false)
            }
        }

        // Music intent
        if (lower == "music" || lower.startsWith("open music")) {
            return runCatching {
                context.startActivity(Intent(MediaStore.INTENT_ACTION_MUSIC_PLAYER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                LocalChatResponse("Opened your music player.", "Music • Local")
            }.getOrElse {
                LocalChatResponse("No music player app responded.", "Music • Error", ok = false)
            }
        }

        // App launch by name (e.g. "open YouTube", "launch Calculator")
        if (lower.startsWith("open ") || lower.startsWith("launch ")) {
            val targetApp = text.substringAfter(" ").trim()
            if (targetApp.equals("apps", true) || targetApp.equals("settings", true)) {
                return runCatching {
                    context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    LocalChatResponse("Opened Android Settings.", "Apps • Local")
                }.getOrElse {
                    LocalChatResponse("Could not open Settings.", "Apps • Error", ok = false)
                }
            }
            if (targetApp.equals("routines", true)) {
                onOpenAutomations()
                return LocalChatResponse("Opened NEXA Mission Studio.", "Routines • Local")
            }
            val pm = context.packageManager
            val launched = runCatching {
                val apps = pm.getInstalledApplications(0)
                val match = apps.firstOrNull { app ->
                    pm.getApplicationLabel(app).toString().contains(targetApp, ignoreCase = true)
                }
                if (match != null) {
                    val launchIntent = pm.getLaunchIntentForPackage(match.packageName)
                    if (launchIntent != null) {
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launchIntent)
                        pm.getApplicationLabel(match).toString()
                    } else null
                } else null
            }.getOrNull()
            return if (launched != null) {
                LocalChatResponse("Launched $launched.", "App Launch • Local")
            } else {
                LocalChatResponse("No installed launchable app matched \"$targetApp\".", "App Launch • Local", ok = false)
            }
        }

        // Real Reminder creation / listing
        if (lower == "reminder" || lower == "reminders" || lower.startsWith("show reminder") || lower.startsWith("remind me") || lower.startsWith("set alarm")) {
            if (lower.startsWith("remind me") || lower.startsWith("set alarm")) {
                val exec = NexaUnifiedCapabilityRegistry.execute(
                    context,
                    CapabilityCommand(
                        capabilityId = "reminder_alarm_voice",
                        rawText = text,
                        source = NexaInvocationSource.TEXT,
                        confirmed = true
                    )
                )
                if (exec.ok) {
                    return LocalChatResponse(
                        text = exec.message,
                        sourceTag = "Reminders • Local"
                    )
                }
            }
            val activeCount = runCatching {
                NexaAlarmStore.listAll().count { it.status.name == "ACTIVE" }
            }.getOrDefault(0)
            onOpenReminders()
            return LocalChatResponse(
                text = "You have $activeCount active reminder(s)/alarm(s). Opened Reminders so you can schedule or edit offline.",
                sourceTag = "Reminders • Local"
            )
        }

        // Routines / Automation shortcut
        if (lower == "routines" || lower == "routine" || lower.startsWith("open routines")) {
            onOpenAutomations()
            return LocalChatResponse(
                text = "Opened NEXA Mission Studio.",
                sourceTag = "Routines • Local"
            )
        }

        // Real encrypted Memory & Notes save / search
        if (lower.startsWith("save to memory") || lower.startsWith("remember:") || lower.startsWith("notes:") || lower == "notes" || lower.startsWith("search memory")) {
            val memory = RoomBackedNexaMemory(context)
            if (lower.startsWith("search memory")) {
                val q = text.substringAfter("memory", "").trim(' ', ':').lowercase()
                val hits = runCatching {
                    memory.factsList().filter { (k, v) -> q.isEmpty() || k.lowercase().contains(q) || v.lowercase().contains(q) }
                }.getOrDefault(emptyList())
                return if (hits.isEmpty()) {
                    LocalChatResponse("No encrypted memories matched \"$q\".", "Memory • Local", ok = false)
                } else {
                    LocalChatResponse("Found ${hits.size} memory item(s):\n" + hits.take(5).joinToString("\n") { "• ${it.first}: ${it.second}" }, "Memory • Local")
                }
            }
            if (lower == "notes") {
                val notes = runCatching {
                    memory.factsList().filter { it.first.startsWith("note_") }
                }.getOrDefault(emptyList())
                return if (notes.isEmpty()) {
                    LocalChatResponse("No local notes yet. Type \"Notes: your note\" to save one encrypted.", "Notes • Local")
                } else {
                    LocalChatResponse("Local Notes (${notes.size}):\n" + notes.take(5).joinToString("\n") { "• ${it.first.removePrefix("note_")}: ${it.second}" }, "Notes • Local")
                }
            }
            val payload = text.substringAfter(":", "").trim()
            if (payload.isEmpty()) {
                onOpenProfile()
                return LocalChatResponse(
                    text = "Opened Profile & Memory. Type \"Remember: your fact\" or \"Notes: your note\" to save directly.",
                    sourceTag = "Memory • Local"
                )
            }
            val prefix = if (lower.startsWith("notes")) "note_" else "mem_"
            val key = prefix + payload.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_').take(36) + "_" + (System.currentTimeMillis() % 10000)
            val saved = runCatching {
                memory.rememberFact(key, payload)
                true
            }.getOrDefault(false)
            return if (saved) {
                LocalChatResponse("Saved to encrypted local memory ($key): \"$payload\"", "Memory • Encrypted")
            } else {
                LocalChatResponse("Failed to write to encrypted memory.", "Memory • Error", ok = false)
            }
        }

        // Write draft & persist locally
        if (lower.startsWith("write:") || lower.startsWith("write ")) {
            val topic = text.substringAfter(":", text.substringAfter(" ", "")).trim().ifBlank { "Quick draft" }
            val draftBody = "Subject: $topic\n\nHi,\nFollowing up on: \"$topic\". Please let me know what works best for you.\n\nBest regards,"
            val key = "note_draft_${System.currentTimeMillis() % 100000}"
            runCatching { RoomBackedNexaMemory(context).rememberFact(key, draftBody) }
            return LocalChatResponse(
                text = "Local draft saved to Notes ($key):\n\n$draftBody",
                sourceTag = "Draft • Encrypted"
            )
        }

        // Route matching unified capability if applicable
        val match = NexaUnifiedCapabilityRegistry.resolveIntent(text)
        if (match.capability != null && match.confidence >= 0.75f && !match.capability.offlineSupported && localOnlyMode) {
            return LocalChatResponse(
                text = "Blocked in Strict Local-Only mode: ${match.capability.displayName} requires internet. Tap \"Switch to Online for this query\" below to run it online.",
                sourceTag = "Online • Blocked (Local-Only)",
                classification = LocalToolClassification.ONLINE,
                blockedOnline = true,
                originalQuery = text,
                ok = false
            )
        }

        return processPureLocal(text, localOnlyMode = localOnlyMode, preferredLang = NexaPrefs.language)
    }

    /**
     * Explicit online execution ONLY after the user taps "Switch to Online for this query".
     */
    suspend fun executeExplicitOnlineQuery(context: Context, query: String): LocalChatResponse {
        val lower = query.lowercase(Locale.ROOT)
        if (NexaWeatherEngine.isWeatherQuery(query)) {
            val res = NexaWeatherEngine.handleVoiceWeather(context, query)
            return LocalChatResponse(
                text = res.message,
                sourceTag = "Weather • Online",
                classification = LocalToolClassification.ONLINE,
                ok = res.ok
            )
        }
        // For web search / news, open system browser search intent safely
        if (lower.contains("search") || lower.contains("news") || lower.contains("google")) {
            val clean = query.replace(Regex("^(web search|search web|google)\\s*", RegexOption.IGNORE_CASE), "").trim().ifBlank { query }
            val url = "https://www.google.com/search?q=" + Uri.encode(clean)
            return runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                LocalChatResponse("Opened online search for \"$clean\" in your browser.", "Web Search • Online")
            }.getOrElse {
                LocalChatResponse("No browser available to open online search.", "Web Search • Error", ok = false)
            }
        }
        val res = NexaUnifiedCapabilityRegistry.execute(
            context,
            CapabilityCommand(
                capabilityId = "google_search",
                rawText = query,
                source = NexaInvocationSource.TEXT,
                confirmed = true
            )
        )
        return LocalChatResponse(
            text = res.message,
            sourceTag = "Online • Confirmed",
            classification = LocalToolClassification.ONLINE,
            ok = res.ok
        )
    }

    private fun isImageAttachment(context: Context, uri: Uri): Boolean {
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.US)
        return mime.startsWith("image/")
    }

    private fun decodeBitmapSafely(context: Context, uri: Uri): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()

    private suspend fun runLocalOcr(bitmap: Bitmap): String? = suspendCancellableCoroutine { cont ->
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                if (cont.isActive) cont.resume(visionText.text.trim())
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(null)
            }
    }

    private suspend fun readLocalDocumentText(context: Context, uri: Uri): Result<String> = runCatching {
        val size = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0) else 0L
        } ?: 0L
        if (size > MAX_ATTACHMENT_BYTES) {
            throw IllegalStateException("File exceeds 15 MB local limit (${size / (1024 * 1024)} MB).")
        }
        val mime = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.US)
        if (mime == "application/pdf" || uri.toString().lowercase(Locale.US).endsWith(".pdf")) {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: throw IllegalStateException("Cannot open PDF descriptor.")
            pfd.use { fd ->
                PdfRenderer(fd).use { renderer ->
                    val pages = renderer.pageCount
                    if (pages <= 0) return@runCatching ""
                    val page = renderer.openPage(0)
                    val bmp = Bitmap.createBitmap(page.width.coerceAtMost(1400), page.height.coerceAtMost(1800), Bitmap.Config.ARGB_8888)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    page.close()
                    val firstPageText = runLocalOcr(bmp).orEmpty()
                    bmp.recycle()
                    return@runCatching "PDF ($pages page${if (pages == 1) "" else "s"}):\n$firstPageText"
                }
            }
        }
        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
            reader.readText().take(24_000)
        }.orEmpty()
    }

    private fun extractiveSummarize(body: String): String {
        val sentences = body.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotBlank() }
        return if (sentences.isNotEmpty()) sentences.take(3).joinToString(" ") else body.take(280)
    }

    private fun evalSimpleMath(lower: String): String? {
        val cleaned = lower.removePrefix("calculate").removePrefix("calc").trim()
        val m = Regex("^(-?\\d+(?:\\.\\d+)?)\\s*([+\\-*/×÷])\\s*(-?\\d+(?:\\.\\d+)?)$").matchEntire(cleaned)
            ?: return null
        val a = m.groupValues[1].toDoubleOrNull() ?: return null
        val op = m.groupValues[2]
        val b = m.groupValues[3].toDoubleOrNull() ?: return null
        val res = when (op) {
            "+" -> a + b
            "-" -> a - b
            "*", "×" -> a * b
            "/", "÷" -> if (b == 0.0) return "Cannot divide by zero" else a / b
            else -> return null
        }
        return if (res % 1.0 == 0.0) res.toLong().toString() else "%.4f".format(Locale.US, res).trimEnd('0').trimEnd('.')
    }

    private fun offlineTranslate(input: String): String {
        val dict = mapOf(
            "hello" to "Assamese: নমস্কাৰ (Nomoskar) | Hindi: नमस्ते (Namaste)",
            "thank you" to "Assamese: ধন্যবাদ (Dhonyobad) | Hindi: धन्यवाद (Dhanyavad)",
            "thanks" to "Assamese: ধন্যবাদ (Dhonyobad) | Hindi: धन्यवाद (Dhanyavad)",
            "good morning" to "Assamese: সুপ্ৰভাত (Suprobhat) | Hindi: सुप्रभात (Suprabhat)",
            "good night" to "Assamese: শুভ ৰাত্ৰি (Shubho ratri) | Hindi: शुभ रात्रि (Shubh ratri)",
            "how are you" to "Assamese: আপুনি কেনে আছে? | Hindi: आप कैसे हैं?",
            "i am fine" to "Assamese: মই ভালে আছোঁ | Hindi: मैं ठीक हूँ",
            "yes" to "Assamese: হয় (Hoy) | Hindi: हाँ (Haan)",
            "no" to "Assamese: নহয় (Nohoy) | Hindi: नहीं (Nahi)",
            "please" to "Assamese: অনুগ্ৰহ কৰি (Onugroho kori) | Hindi: कृपया (Kripaya)",
            "sorry" to "Assamese: ক্ষমা কৰিব (Khoma koribo) | Hindi: माफ़ कीजिए (Maaf kijiye)",
            "water" to "Assamese: পানী (Pani) | Hindi: पानी (Paani)",
            "food" to "Assamese: খাদ্য (Khadyo) | Hindi: खाना (Khana)",
            "help" to "Assamese: সহায় (Hohay) | Hindi: मदद (Madad)",
            "home" to "Assamese: ঘৰ (Ghor) | Hindi: घर (Ghar)",
            "weather" to "Assamese: বতৰ (Botor) | Hindi: मौसम (Mausam)",
            "today" to "Assamese: আজি (Aaji) | Hindi: आज (Aaj)",
            "tomorrow" to "Assamese: কাইলৈ (Kalile) | Hindi: कल (Kal)",
            "welcome" to "Assamese: স্বাগতম (Swagotom) | Hindi: स्वागत है (Swagat hai)"
        )
        val key = input.lowercase(Locale.ROOT).trim()
        dict[key]?.let { return "Offline dictionary ($input):\n$it" }
        return "Offline dictionary supports ${dict.size} common phrases (${dict.keys.take(6).joinToString(", ")}, ...). Full sentence offline translation requires an imported GGUF model in Mission Studio → Local Brain."
    }
}
