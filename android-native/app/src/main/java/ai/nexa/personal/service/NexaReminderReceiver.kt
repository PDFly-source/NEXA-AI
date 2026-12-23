package ai.nexa.personal.service

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import ai.nexa.personal.R
import ai.nexa.personal.core.NexaPrefs
import java.util.Base64
import java.security.MessageDigest
import android.net.Uri

/** Exact local reminders. The payload is stored in encrypted NexaPrefs and restored after reboot. */
private const val NEXA_REMINDER_CHANNEL_ID = "nexa_reminders"

object NexaReminderScheduler {

    private fun identityUri(text: String) = NexaReminderIdentity.uri(text)

    fun schedule(context: Context, text: String, atMillis: Long): Boolean {
        // Do not create an alarm that cannot be durably restored after reboot.
        if (!NexaPrefs.secureStorageAvailable || text.isBlank() || atMillis <= System.currentTimeMillis()) return false
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarm.canScheduleExactAlarms()) {
            return false
        }
        val intent = Intent(context, NexaReminderReceiver::class.java)
            .setData(Uri.parse(identityUri(text)))
            .putExtra("reminder_text", text)
        val pending = PendingIntent.getBroadcast(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))
        val entry = "$atMillis|$encoded"
        NexaPrefs.reminderSchedules = NexaPrefs.reminderSchedules.filterNot { it.substringAfter('|', "") == encoded } + entry
        return true
    }

    fun cancel(context: Context, text: String) {
        val intent = Intent(context, NexaReminderReceiver::class.java)
            .setData(Uri.parse(identityUri(text)))
        val pending = PendingIntent.getBroadcast(
            context, requestCode(text), intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
            pending.cancel()
        }
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))
        NexaPrefs.reminderSchedules = NexaPrefs.reminderSchedules.filterNot { it.substringAfter('|', "") == encoded }
    }

    fun restore(context: Context) {
        NexaPrefs.reminderSchedules.forEach { entry ->
            val parts = entry.split('|', limit = 2)
            val at = parts.getOrNull(0)?.toLongOrNull() ?: return@forEach
            val encoded = parts.getOrNull(1) ?: return@forEach
            val text = runCatching { String(Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8) }.getOrNull() ?: return@forEach
            if (at <= System.currentTimeMillis()) {
                cancel(context, text)
            } else {
                schedule(context, text, at)
            }
        }
    }
}

class NexaReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val text = intent?.getStringExtra("reminder_text")?.take(160) ?: return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(NEXA_REMINDER_CHANNEL_ID, "NEXA reminders", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val notification = NotificationCompat.Builder(context, NEXA_REMINDER_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("NEXA reminder")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        manager.notify(NexaReminderIdentity.notificationId(text), notification)
        NexaReminderScheduler.cancel(context, text)
    }
}


/** SHA-256 URI identity avoids PendingIntent collisions from String.hashCode(). */
internal object NexaReminderIdentity {
    fun uri(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return "nexa-reminder://schedule/$digest"
    }

    /** Stable notification IDs derived from SHA-256, not String.hashCode(). */
    fun notificationId(text: String): Int {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return ((digest[0].toInt() and 0xff) shl 24) or
            ((digest[1].toInt() and 0xff) shl 16) or
            ((digest[2].toInt() and 0xff) shl 8) or
            (digest[3].toInt() and 0xff)
    }
}
