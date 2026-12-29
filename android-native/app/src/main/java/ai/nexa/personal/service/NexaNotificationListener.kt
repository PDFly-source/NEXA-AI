package ai.nexa.personal.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import ai.nexa.personal.core.NexaPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Notification Brain: persists recent notifications across restarts, masks OTP/PIN codes
 * before any summary or TTS output, and ranks entries by priority.
 */
class NexaNotificationListener : NotificationListenerService() {

    data class Entry(
        val app: String,
        val title: String,
        val text: String,
        val at: Long,
        val priority: Int = 1
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("app", app)
            .put("title", title)
            .put("text", text)
            .put("at", at)
            .put("priority", priority)

        companion object {
            fun fromJson(o: JSONObject): Entry? = runCatching {
                Entry(
                    app = o.getString("app"),
                    title = o.optString("title", ""),
                    text = o.optString("text", ""),
                    at = o.optLong("at", 0L),
                    priority = o.optInt("priority", 1)
                )
            }.getOrNull()
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureLoaded()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        if (sbn.packageName == packageName) return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val rawText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && rawText.isBlank()) return
        val safeText = maskSensitiveOtp(rawText)
        val priority = computePriority(sbn.packageName, title, safeText)
        record(Entry(sbn.packageName, maskSensitiveOtp(title), safeText, System.currentTimeMillis(), priority))
    }

    companion object {
        val recent = CopyOnWriteArrayList<Entry>()
        @Volatile private var loaded = false
        private val otpRegex = Regex("""(?i)\b(otp|code|pin|verification|passcode|cvv)\b([^0-9]{0,16})(\d{4,8})\b|\b(\d{4,8})\b([^a-z0-9]{0,12})\b(otp|verification code|one[- ]time)\b""")
        private val standaloneSixDigit = Regex("""\b\d{4,8}\b""")

        @Synchronized
        fun ensureLoaded() {
            if (loaded) return
            loaded = true
            val raw = runCatching { NexaPrefs.recentNotificationsJson }.getOrDefault("")
            if (raw.isBlank()) return
            runCatching {
                val arr = JSONArray(raw)
                val restored = List(arr.length()) { i -> arr.optJSONObject(i)?.let { Entry.fromJson(it) } }.filterNotNull()
                recent.clear()
                recent.addAll(restored.take(30))
            }
        }

        fun record(entry: Entry) {
            ensureLoaded()
            recent.add(0, entry)
            while (recent.size > 30) recent.removeAt(recent.size - 1)
            persist()
        }

        private fun persist() {
            runCatching {
                val arr = JSONArray()
                recent.take(30).forEach { arr.put(it.toJson()) }
                NexaPrefs.recentNotificationsJson = arr.toString()
            }
        }

        fun latest(limit: Int = 4): List<Entry> {
            ensureLoaded()
            return recent.take(limit)
        }

        fun maskSensitiveOtp(text: String): String {
            if (text.isBlank()) return text
            val lower = text.lowercase(Locale.US)
            val isOtpContext = listOf("otp", "verification", "one-time", "one time", "passcode", "pin", "cvv", "do not share").any { lower.contains(it) }
            if (!isOtpContext) return otpRegex.replace(text) { "[PROTECTED]" }
            return standaloneSixDigit.replace(text, "••••")
        }

        fun computePriority(pkg: String, title: String, text: String): Int {
            val combined = "$pkg $title $text".lowercase(Locale.US)
            return when {
                combined.contains("missed call") || combined.contains("urgent") || combined.contains("emergency") -> 3
                combined.contains("whatsapp") || combined.contains("sms") || combined.contains("message") || combined.contains("alarm") -> 2
                else -> 1
            }
        }

        fun summarizeByPriority(limit: Int = 5): String {
            ensureLoaded()
            if (recent.isEmpty()) return "No recent notifications."
            val top = recent.sortedWith(compareByDescending<Entry> { it.priority }.thenByDescending { it.at }).take(limit)
            return top.joinToString(" | ") { e ->
                val tag = if (e.priority >= 3) "[Urgent] " else if (e.priority == 2) "[Important] " else ""
                val safeTitle = maskSensitiveOtp(e.title)
                val safeBody = maskSensitiveOtp(e.text)
                "$tag$safeTitle: $safeBody".trim().trimEnd(':')
            }
        }
    }
}
