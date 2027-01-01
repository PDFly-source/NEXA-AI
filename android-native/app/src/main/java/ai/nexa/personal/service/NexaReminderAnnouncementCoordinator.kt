package ai.nexa.personal.service

import android.content.Context
import android.speech.tts.TextToSpeech
import ai.nexa.personal.core.NexaPrefs
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates spoken alarm & reminder announcements through NEXA's primary voice engine
 * (NexaWakeService -> Gemini Live primary voice, with managed NexaTts fallback when offline).
 * Guarantees: includes reminder title & scheduled time, respects language, prevents duplicates.
 */
object NexaReminderAnnouncementCoordinator {

    private val recentlyAnnounced = ConcurrentHashMap<String, Long>()
    private const val ANNOUNCE_DEDUP_MS = 15_000L

    fun resolveAnnouncementLanguage(
        prefLang: String = NexaPrefs.language,
        enabledLangs: Set<String> = NexaPrefs.enabledLanguages
    ): String {
        val raw = prefLang.trim().ifBlank { enabledLangs.firstOrNull().orEmpty() }.lowercase(Locale.US)
        return when {
            raw.startsWith("hi") || raw.contains("hindi") || raw.contains("हिन्दी") -> "hi-IN"
            raw.startsWith("as") || raw.contains("assamese") || raw.contains("অসমীয়া") -> "as-IN"
            raw.startsWith("en") || raw.contains("english") -> "en-IN"
            else -> enabledLangs.firstOrNull()?.takeIf { it.isNotBlank() } ?: "en-IN"
        }
    }

    fun formatAnnouncement(item: NexaScheduledItem, language: String = resolveAnnouncementLanguage()): String {
        val resolvedLang = resolveAnnouncementLanguage(language, emptySet())
        val tz = NexaReminderTimeCalculator.safeTimeZone(item.timezoneId)
        val fmt = java.text.SimpleDateFormat("h:mm a", Locale.ENGLISH).apply { timeZone = tz }
        val timeStr = fmt.format(Date(item.triggerAtMillis))
        val cleanTitle = item.title.trim().ifBlank { "your scheduled reminder" }
        val purpose = item.remarks.trim()
        val lang = resolvedLang.lowercase(Locale.US)
        return when {
            lang.startsWith("as") -> {
                val base = "তোমাৰ ৰিমাইণ্ডাৰ। $cleanTitle-ৰ সময় $timeStr।"
                if (purpose.isNotBlank()) "$base উদ্দেশ্য: $purpose।" else base
            }
            lang.startsWith("hi") -> {
                val base = "आपका रिमाइंडर। $cleanTitle का समय $timeStr है।"
                if (purpose.isNotBlank()) "$base उद्देश्य: $purpose।" else base
            }
            else -> {
                val base = "Your reminder. $cleanTitle is scheduled for $timeStr."
                if (purpose.isNotBlank()) "$base Purpose: $purpose." else base
            }
        }
    }

    fun shouldAnnounce(itemId: String, triggerAtMillis: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        recentlyAnnounced.entries.removeIf { nowMs - it.value > ANNOUNCE_DEDUP_MS }
        val key = "$itemId:$triggerAtMillis"
        val prev = recentlyAnnounced.putIfAbsent(key, nowMs)
        if (prev != null && nowMs - prev <= ANNOUNCE_DEDUP_MS) {
            return false
        }
        recentlyAnnounced[key] = nowMs
        return true
    }

    fun clearDedupForTest() {
        recentlyAnnounced.clear()
    }

    fun announce(context: Context, item: NexaScheduledItem) {
        if (!item.speakAloud || !NexaPrefs.speakRemindersAloud) return
        if (!shouldAnnounce(item.id, item.triggerAtMillis)) return

        val appCtx = context.applicationContext
        val lang = resolveAnnouncementLanguage()
        val text = formatAnnouncement(item, lang)

        // Primary path: route through NexaWakeService (single owner of NEXA primary voice & audio focus)
        val serviceDispatched = runCatching {
            NexaWakeService.speakText(appCtx, text, lang)
            true
        }.getOrDefault(false)

        if (!serviceDispatched) {
            // Background fallback if OS blocks FGS start from BroadcastReceiver — still uses single NexaMainVoice
            runCatching {
                ai.nexa.personal.audio.NexaMainVoice.speak(
                    context = appCtx,
                    text = text,
                    language = lang,
                    gender = NexaPrefs.voiceGender,
                    queueIfBusy = true
                )
            }
        }
    }
}
