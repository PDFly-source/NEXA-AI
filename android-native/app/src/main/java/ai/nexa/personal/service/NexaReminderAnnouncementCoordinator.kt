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

    fun formatAnnouncement(item: NexaScheduledItem, language: String = NexaPrefs.language): String {
        val timeStr = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(item.triggerAtMillis))
        val cleanTitle = item.title.trim().ifBlank { "your scheduled reminder" }
        val lang = language.lowercase(Locale.US)
        return when {
            lang.startsWith("as") -> {
                "তোমাৰ ৰিমাইণ্ডাৰটোৰ সময় হৈছে। এতিয়া $timeStr বাজিছে। $cleanTitle কৰাৰ সময় হৈছে।"
            }
            lang.startsWith("hi") -> {
                "आपका रिमाइंडर पूरा करने का समय हो गया है। अभी $timeStr बजे हैं। $cleanTitle का समय है।"
            }
            else -> {
                "Your reminder is due. It is $timeStr. Time for $cleanTitle."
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
        val text = formatAnnouncement(item, NexaPrefs.language)

        // Primary path: route through NexaWakeService (single owner of NEXA primary voice & audio focus)
        val serviceDispatched = runCatching {
            NexaWakeService.speakText(appCtx, text, NexaPrefs.language)
            true
        }.getOrDefault(false)

        if (!serviceDispatched) {
            // Background fallback if OS blocks FGS start from BroadcastReceiver
            runCatching {
                val fallbackTts = ai.nexa.personal.audio.NexaTts(appCtx)
                fallbackTts.speak(text, NexaPrefs.language, NexaPrefs.voiceGender) {
                    fallbackTts.shutdown()
                }
            }
        }
    }
}
