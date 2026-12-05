package ai.nexa.personal.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.CopyOnWriteArrayList

/** Notification access, used only for "read my notifications" and the call assistant. */
class NexaNotificationListener : NotificationListenerService() {

    data class Entry(val app: String, val title: String, val text: String, val at: Long)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        if (sbn.packageName == packageName) return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        recent.add(0, Entry(sbn.packageName, title, text, System.currentTimeMillis()))
        while (recent.size > 30) recent.removeAt(recent.size - 1)
    }

    companion object {
        val recent = CopyOnWriteArrayList<Entry>()

        fun latest(limit: Int = 4): List<Entry> = recent.take(limit)
    }
}
