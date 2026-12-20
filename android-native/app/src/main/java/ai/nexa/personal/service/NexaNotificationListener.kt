package ai.nexa.personal.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import java.util.Locale
import ai.nexa.personal.core.NexaPrefs
import java.util.concurrent.CopyOnWriteArrayList

/** Notification access, used only for "read my notifications" and the call assistant. */
class NexaNotificationListener : NotificationListenerService() {
    private var callerAnnouncer: TextToSpeech? = null
    private var lastAnnouncedCallKey: String? = null

    override fun onCreate() {
        super.onCreate()
        NexaPrefs.init(this)
        callerAnnouncer = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) callerAnnouncer?.language = Locale.getDefault()
        }
    }

    override fun onDestroy() {
        callerAnnouncer?.stop()
        callerAnnouncer?.shutdown()
        callerAnnouncer = null
        super.onDestroy()
    }

    data class Entry(val key: String, val app: String, val title: String, val text: String, val at: Long, val isCall: Boolean = false)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        if (sbn.packageName == packageName) return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val isCall = notification.category == Notification.CATEGORY_CALL
        recent.removeAll { it.key == sbn.key }
        recent.add(0, Entry(sbn.key, sbn.packageName, title, text, System.currentTimeMillis(), isCall))
        while (recent.size > 30) recent.removeAt(recent.size - 1)

        // Opt-in: announce only caller text already exposed by Android's call notification.
        // This does not read call logs, record audio, or control the phone call.
        if (isCall && NexaPrefs.callAssistant && lastAnnouncedCallKey != sbn.key) {
            lastAnnouncedCallKey = sbn.key
            val caller = sequenceOf(title, text).firstOrNull { value ->
                value.isNotBlank() && !value.equals("Incoming call", ignoreCase = true) && !value.equals("Ongoing call", ignoreCase = true)
            } ?: "an unknown number"
            callerAnnouncer?.speak("Incoming call from $caller", TextToSpeech.QUEUE_FLUSH, null, "nexa-incoming-call")
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        recent.removeAll { it.key == key }
    }

    companion object {
        val recent = CopyOnWriteArrayList<Entry>()

        fun latest(limit: Int = 4): List<Entry> = recent.take(limit)

        fun latestCall(): Entry? = recent.firstOrNull { it.isCall }
    }
}
