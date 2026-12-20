package ai.nexa.personal.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.ui.MainActivity

/**
 * Restores scheduled automations after boot. Android 14+ restricts starting a microphone
 * foreground service from BOOT_COMPLETED, so ask the owner to tap a notification instead
 * of silently attempting a start that the OS will reject.
 */
class NexaBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        NexaPrefs.init(context)
        NexaSmartRuleScheduler.sync(context)
        if (!NexaPrefs.heyNexa) return

        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "Hey NEXA resume",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "Tap to resume the offline Hey NEXA microphone service after restart."
                    }
                )
            }
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                Log.i(TAG, "Hey NEXA is enabled; open NEXA after reboot to resume microphone listening")
                return
            }
            val open = PendingIntent.getActivity(
                context,
                REQUEST_CODE,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(ai.nexa.personal.R.mipmap.ic_launcher)
                .setContentTitle("Hey NEXA is ready to resume")
                .setContentText("Tap to reopen NEXA and start offline wake listening.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            manager.notify(NOTIFICATION_ID, notification)
        } catch (error: Exception) {
            Log.w(TAG, "Could not post Hey NEXA resume notification", error)
        }
    }

    companion object {
        private const val TAG = "NexaBoot"
        private const val CHANNEL_ID = "nexa_wake_resume"
        private const val NOTIFICATION_ID = 4107
        private const val REQUEST_CODE = 4108
    }
}
