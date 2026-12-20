package ai.nexa.personal.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.Manifest
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.util.Locale
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaPerms
import java.util.concurrent.CopyOnWriteArrayList

/** Notification access, used only for "read my notifications" and the call assistant. */
class NexaNotificationListener : NotificationListenerService() {
    private var callerAnnouncer: TextToSpeech? = null
    private var lastAnnouncedCallKey: String? = null
    private var ttsReady = false
    private var pendingAnnouncement: String? = null

    override fun onCreate() {
        super.onCreate()
        NexaPrefs.init(this)
        callerAnnouncer = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                callerAnnouncer?.language = Locale.getDefault()
                pendingAnnouncement?.let { speakCaller(it) }
                pendingAnnouncement = null
            }
        }
    }

    override fun onDestroy() {
        callerAnnouncer?.stop()
        callerAnnouncer?.shutdown()
        callerAnnouncer = null
        ttsReady = false
        pendingAnnouncement = null
        super.onDestroy()
    }

    data class Entry(val key: String, val app: String, val title: String, val text: String, val at: Long, val isCall: Boolean = false)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        if (sbn.packageName == packageName) return
        val extras = notification.extras ?: return
        val isCall = notification.category == Notification.CATEGORY_CALL
        // Collect notification content only while its matching feature is explicitly enabled.
        // Call Assistant needs call-category notifications; Notification Reading may cache others.
        if (!NexaNotificationPolicy.shouldCapture(
                notificationReading = NexaPrefs.notificationReading,
                callAssistant = NexaPrefs.callAssistant,
                isCall = isCall
            )) return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        recent.removeAll { it.key == sbn.key }
        recent.add(0, Entry(sbn.key, sbn.packageName, title, text, System.currentTimeMillis(), isCall))
        while (recent.size > 30) recent.removeAt(recent.size - 1)

        // Opt-in: announce only caller text already exposed by Android's call notification.
        // This does not read call logs, record audio, or control the phone call.
        if (isCall && NexaPrefs.callAssistant && lastAnnouncedCallKey != sbn.key) {
            val rawCaller = sequenceOf(title, text).firstOrNull { value ->
                value.isNotBlank() && !value.equals("Incoming call", ignoreCase = true) &&
                    !value.equals("Ongoing call", ignoreCase = true) && !value.equals("Call in progress", ignoreCase = true)
            }
            if (rawCaller != null) {
                lastAnnouncedCallKey = sbn.key
                val caller = resolveContactName(rawCaller) ?: rawCaller
                if (ttsReady) speakCaller(caller) else pendingAnnouncement = caller
                // The official CallScreeningService owns the full-screen notification and action buttons
                // whenever NEXA holds the Caller ID role. Keep this notification fallback otherwise.
                if (!NexaPerms.callScreeningRole(this)) postCallActionNotification(caller)
            }
        }
    }

    private fun postCallActionNotification(caller: String) {
        val manager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelId = "nexa_call_assistant"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "Call Assistant", NotificationManager.IMPORTANCE_HIGH))
        }
        val answer = PendingIntent.getBroadcast(this, 501,
            Intent(this, NexaCallActionReceiver::class.java).setAction(NexaCallActionReceiver.ACTION_ANSWER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val reject = PendingIntent.getBroadcast(this, 502,
            Intent(this, NexaCallActionReceiver::class.java).setAction(NexaCallActionReceiver.ACTION_REJECT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(ai.nexa.personal.R.mipmap.ic_launcher)
            .setContentTitle("Incoming call").setContentText(caller)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX).setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Answer", answer).addAction(0, "Reject", reject).build()
        try { manager.notify(NOTIF_CALL_ASSISTANT, notification) } catch (_: SecurityException) { }
    }

    private fun cancelCallActionNotification() {
        try { (getSystemService(NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(NOTIF_CALL_ASSISTANT) }
        catch (_: Exception) { }
    }

    private fun speakCaller(caller: String) {
        try {
            callerAnnouncer?.speak("Incoming call from $caller", TextToSpeech.QUEUE_FLUSH, null, "nexa-incoming-call")
        } catch (_: Exception) { }
    }

    /** Resolve a phone number only when the owner granted Contacts permission. */
    private fun resolveContactName(value: String): String? {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val number = Regex("""\+?[0-9][0-9 ()-]{5,}[0-9]""").find(value)?.value ?: return null
        return try {
            val uri = android.net.Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, android.net.Uri.encode(number))
            contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        } catch (_: SecurityException) { null } catch (_: Exception) { null }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        recent.removeAll { it.key == key }
        if (recent.none { it.isCall }) cancelCallActionNotification()
    }

    companion object {
        const val NOTIF_CALL_ASSISTANT = 4103
        val recent = CopyOnWriteArrayList<Entry>()

        fun latest(limit: Int = 4): List<Entry> = recent.take(limit)

        /** Ignore stale call notifications; only return a recent call notification. */
        fun latestCall(maxAgeMs: Long = 2 * 60 * 1000L): Entry? {
            val cutoff = System.currentTimeMillis() - maxAgeMs
            return recent.firstOrNull {
                NexaNotificationPolicy.isFreshCall(it.isCall, it.at, System.currentTimeMillis(), maxAgeMs)
            }
        }
    }
}
