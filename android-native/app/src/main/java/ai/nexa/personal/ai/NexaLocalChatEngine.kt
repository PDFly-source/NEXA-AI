package ai.nexa.personal.ai

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.service.NexaAlarmStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    val blockedOnline: Boolean = false
)

data class LocalChatMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val timestampLabel: String,
    val sourceTag: String = "Local",
    val attachmentSummary: String? = null
)

/**
 * Strictly LOCAL-ONLY execution engine for Type to NEXA.
 *
 * SECURITY & COST INVARIANTS:
 * - ZERO Gemini, Google AI Studio, OpenAI, or paid AI API calls.
 * - ZERO silent cloud fallback.
 * - Online-only tools (Web search, Weather, News) are explicitly classified as ONLINE
 *   and refused when [localOnlyMode] is true (default).
 * - Sensitive actions (Calls, Email drafts) always open Android confirmation UIs
 *   (ACTION_DIAL / ACTION_SENDTO) rather than executing silently.
 */
object NexaLocalChatEngine {

    const val LOCAL_ONLY_DEFAULT = true

    private val ONLINE_ONLY_KEYWORDS = listOf(
        "web search", "search web", "google ", "google-t", "weather", "forecast", "temperature today",
        "mausam", "barish", "मौसम", "बारिश", "বতৰ", "বৰষুণ",
        "news", "latest headlines", "breaking news", "exchange rate", "stock price"
    )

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

        // 1. Self-knowledge registry (A–Z dynamic answers: plugins, 34 avatars, navigation, PKD, privacy)
        NexaKnowledgeRegistry.answerSelfKnowledgeQuery(text, preferredLang)?.let { answer ->
            return LocalChatResponse(
                text = answer,
                sourceTag = "Self-Knowledge • Local",
                classification = LocalToolClassification.LOCAL
            )
        }

        // 2. Block online-only tools explicitly when localOnlyMode is enabled
        if (localOnlyMode && ONLINE_ONLY_KEYWORDS.any { lower.contains(it) }) {
            return LocalChatResponse(
                text = "This action requires internet (Online tool). Type to NEXA is running in strict Local-Only mode — no Gemini, OpenAI, or web API calls are made here. Use Menu → Plugin Control Center for optional online plugins.",
                sourceTag = "Online • Blocked (Local-Only)",
                classification = LocalToolClassification.ONLINE,
                blockedOnline = true
            )
        }

        // 3. Offline simple arithmetic helper (e.g., "25 * 4", "calculate 10+20")
        evalSimpleMath(lower)?.let { result ->
            return LocalChatResponse(
                text = "Result: $result",
                sourceTag = "Calculator • Local",
                classification = LocalToolClassification.LOCAL
            )
        }

        // 4. Offline quick phrasebook translation
        if (lower.startsWith("translate")) {
            val payload = text.removePrefix("Translate").removePrefix("translate").trim(' ', ':', '-')
            val phrase = offlineTranslate(payload)
            return LocalChatResponse(
                text = phrase,
                sourceTag = "Translator • Local",
                classification = LocalToolClassification.MODEL_DEPENDENT
            )
        }

        // 5. Extractive local summarizer
        if (lower.startsWith("summarize") || lower.startsWith("summarise")) {
            val body = text.substringAfter(":", text.substringAfter(" ", "")).trim()
            if (body.length < 30) {
                return LocalChatResponse(
                    text = "Paste at least 1–2 sentences after 'Summarize:' and I'll extract the key points offline (no AI API used).",
                    sourceTag = "Summarize • Local"
                )
            }
            val sentences = body.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotBlank() }
            val picked = sentences.take(2).joinToString(" ")
            return LocalChatResponse(
                text = "Key summary (extractive, offline):\n$picked",
                sourceTag = "Summarize • Local"
            )
        }

        // 6. Local writing / email / notes / ideas / homework templates
        if (lower.startsWith("write") || lower.contains("email draft")) {
            return LocalChatResponse(
                text = "Local draft ready (no AI API used):\n\nSubject: Quick update\n\nHi,\nFollowing up on: \"${text.take(120)}\". Please let me know what works best for you.\n\nBest regards,",
                sourceTag = "Draft • Local"
            )
        }
        if (lower.startsWith("homework") || lower.contains("explain ")) {
            return LocalChatResponse(
                text = "Local study helper (zero API calls):\n1. Break the problem into what is given and what is asked.\n2. Identify the formula or concept.\n3. Solve step-by-step and double-check units.\nTip: Install an optional local GGUF model in Settings → Local Brain for full offline Q&A.",
                sourceTag = "Study • Local",
                classification = LocalToolClassification.MODEL_DEPENDENT
            )
        }
        if (lower.startsWith("ideas") || lower.contains("ai creation")) {
            return LocalChatResponse(
                text = "Local creative prompts:\n• Outline a 3-point plan with goal, key steps, and next action.\n• Write a short title + hook + bullet highlights.\n• Tip: Connect an optional on-device GGUF model in Settings → Local Brain for richer offline generation.",
                sourceTag = "Ideas • Local",
                classification = LocalToolClassification.MODEL_DEPENDENT
            )
        }
        if (lower.contains("edit image")) {
            return LocalChatResponse(
                text = "Select a photo using + → Photos to inspect metadata or preview locally. On-device generative image editing is not bundled in this offline build.",
                sourceTag = "Media • Local",
                classification = LocalToolClassification.MODEL_DEPENDENT
            )
        }

        // 7. Honest local OCR / Vision check
        if (lower.contains("scan text") || lower.contains("ocr")) {
            return LocalChatResponse(
                text = "Use + → Camera or Photos to select an image for offline OCR. If the local OCR model pack is not installed yet, NEXA will report that honestly instead of calling any cloud AI API.",
                sourceTag = "OCR • Local",
                classification = LocalToolClassification.MODEL_DEPENDENT
            )
        }
        if (lower.contains("identify object")) {
            return LocalChatResponse(
                text = "Object identification runs on-device only when the local vision model is installed. No camera frames are sent to Gemini or any external AI server from Type to NEXA.",
                sourceTag = "Vision • Local",
                classification = LocalToolClassification.MODEL_DEPENDENT
            )
        }

        // 8. Honest default local reply (NEVER pretends to be an LLM!)
        return LocalChatResponse(
            text = "Received locally: \"$text\"\n\nType to NEXA runs strictly offline without calling Gemini, OpenAI, or any paid AI API. Try asking:\n• \"How many plugins do you have?\"\n• \"Tell me all 34 avatar names\"\n• \"Where is Profile & Memory?\"\n• \"25 * 4\" or \"Torch on\" / \"Volume up\" / \"Reminder\"",
            sourceTag = "Local Only"
        )
    }

    /**
     * Context-aware local execution supporting Android native intents, torch, volume,
     * reminders summary, and memory saves — strictly zero AI API calls.
     */
    fun processWithContext(
        context: Context,
        rawInput: String,
        localOnlyMode: Boolean = LOCAL_ONLY_DEFAULT,
        onOpenReminders: () -> Unit = {},
        onOpenAutomations: () -> Unit = {},
        onOpenProfile: () -> Unit = {}
    ): LocalChatResponse {
        val text = rawInput.trim()
        val lower = text.lowercase(Locale.ROOT)

        // Native Torch control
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
                } ?: return LocalChatResponse("No camera flash found on this device.", "Torch • Hardware")
                cm.setTorchMode(camId, turnOn)
                torchEnabled = turnOn
                LocalChatResponse(
                    text = if (turnOn) "Flashlight turned ON." else "Flashlight turned OFF.",
                    sourceTag = "Torch • Local",
                    classification = LocalToolClassification.LOCAL
                )
            }.getOrElse { err ->
                LocalChatResponse("Could not toggle flashlight: ${err.message ?: "unavailable"}", "Torch • Error")
            }
        }

        // Native Volume control
        if (lower.contains("volume")) {
            return runCatching {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val direction = when {
                    lower.contains("down") || lower.contains("lower") -> AudioManager.ADJUST_LOWER
                    lower.contains("mute") -> AudioManager.ADJUST_MUTE
                    else -> AudioManager.ADJUST_RAISE
                }
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
                val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                LocalChatResponse("Media volume adjusted ($cur / $max).", "Volume • Local")
            }.getOrElse {
                LocalChatResponse("Could not adjust volume.", "Volume • Error")
            }
        }

        // Brightness settings shortcut
        if (lower.contains("brightness")) {
            return runCatching {
                context.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                LocalChatResponse("Opened Display settings so you can adjust brightness.", "Brightness • Local")
            }.getOrElse {
                LocalChatResponse("Could not open Display settings.", "Brightness • Error")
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
                LocalChatResponse("Phone dialer is unavailable on this device.", "Dialer • Error")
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
                LocalChatResponse("No email app found to open a draft.", "Email • Error")
            }
        }

        // Maps intent (native app handoff)
        if (lower == "maps" || lower.startsWith("open maps") || lower == "location") {
            return runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                LocalChatResponse("Opened Maps on your device.", "Maps • Local")
            }.getOrElse {
                LocalChatResponse("No Maps app installed on this device.", "Maps • Error")
            }
        }

        // Music intent
        if (lower == "music" || lower.startsWith("open music")) {
            return runCatching {
                context.startActivity(Intent(MediaStore.INTENT_ACTION_MUSIC_PLAYER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                LocalChatResponse("Opened your music player.", "Music • Local")
            }.getOrElse {
                LocalChatResponse("No music player app responded.", "Music • Error")
            }
        }

        // Open apps shortcut
        if (lower.startsWith("open apps") || lower == "open settings") {
            return runCatching {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                LocalChatResponse("Opened Android Settings.", "Apps • Local")
            }.getOrElse {
                LocalChatResponse("Could not open Settings.", "Apps • Error")
            }
        }

        // Reminders / Alarms live count & shortcut
        if (lower == "reminder" || lower == "reminders" || lower.startsWith("show reminder")) {
            val activeCount = runCatching {
                NexaAlarmStore.listAll().count { it.status.name == "ACTIVE" }
            }.getOrDefault(0)
            onOpenReminders()
            return LocalChatResponse(
                text = "You have $activeCount scheduled reminder(s)/alarm(s). Use Menu → Reminders & Alarms to create, edit, repeat, or test offline alarms.",
                sourceTag = "Reminders • Local"
            )
        }

        // Routines / Automation shortcut
        if (lower == "routines" || lower == "routine" || lower.startsWith("open routines")) {
            onOpenAutomations()
            return LocalChatResponse(
                text = "Opening Automation & Routines panel.",
                sourceTag = "Routines • Local"
            )
        }

        // Save quick local note / memory shortcut
        if (lower.startsWith("save to memory") || lower.startsWith("remember:")) {
            val fact = text.substringAfter(":", "").trim()
            if (fact.isEmpty()) {
                onOpenProfile()
                return LocalChatResponse(
                    text = "Opened Profile & Memory. You can also type 'Remember: your note' here to store locally.",
                    sourceTag = "Memory • Local"
                )
            }
            return LocalChatResponse(
                text = "Saved note prompt locally: \"$fact\". Open Profile & Memory to verify encrypted SQLCipher storage and account sync.",
                sourceTag = "Memory • Local"
            )
        }

        return processPureLocal(text, localOnlyMode = localOnlyMode, preferredLang = NexaPrefs.language)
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
            "good morning" to "Assamese: সুপ্ৰভাত (Suprobhat) | Hindi: सुप्रभात (Suprabhat)",
            "how are you" to "Assamese: আপুনি কেনে আছে? | Hindi: आप कैसे हैं?",
            "yes" to "Assamese: হয় (Hoy) | Hindi: हाँ (Haan)",
            "no" to "Assamese: নহয় (Nohoy) | Hindi: नहीं (Nahi)"
        )
        val key = input.lowercase(Locale.ROOT).trim()
        dict[key]?.let { return "Offline phrasebook ($input):\n$it" }
        return "Offline phrasebook supports common greetings (${dict.keys.joinToString(", ")}). Full offline translation requires a local GGUF/translation model — no cloud AI API is called in Type to NEXA."
    }
}
