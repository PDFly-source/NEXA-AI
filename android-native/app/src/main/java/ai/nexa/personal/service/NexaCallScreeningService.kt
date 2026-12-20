package ai.nexa.personal.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import androidx.core.app.NotificationCompat
import ai.nexa.personal.R
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.ui.NexaCallAlertActivity

/**
 * Android's official caller-ID / call-screening role integration.
 * Does not query READ_CALL_LOG: the incoming number is supplied by Call.Details.handle.
 * Every call is allowed through unchanged; NEXA only presents caller information.
 */
class NexaCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        NexaPrefs.init(this)
        val number = callDetails.handle
            ?.takeIf { it.scheme == "tel" }
            ?.schemeSpecificPart
            ?.takeIf { it.isNotBlank() }
            ?: "Private or unavailable number"

        // Preserve the user's normal call flow; this is caller ID only, not spam blocking.
        val response = CallResponse.Builder()
            .setDisallowCall(false)
            .setRejectCall(false)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()
        try {
            respondToCall(callDetails, response)
        } catch (_: Exception) {
            // Never interfere with the carrier/system call if response handling fails.
        }

        if (NexaPrefs.callAssistant) showCallerAlert(number)
    }

    private fun showCallerAlert(number: String) {
        val manager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelId = CHANNEL_ID
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "Call Assistant", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Incoming caller ID and full-screen call alerts"
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                }
            )
        }
        val alert = PendingIntent.getActivity(
            this,
            4104,
            Intent(this, NexaCallAlertActivity::class.java)
                .putExtra(NexaCallAlertActivity.EXTRA_CALLER, number)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val answer = PendingIntent.getBroadcast(
            this, 501,
            Intent(this, NexaCallActionReceiver::class.java).setAction(NexaCallActionReceiver.ACTION_ANSWER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val reject = PendingIntent.getBroadcast(
            this, 502,
            Intent(this, NexaCallActionReceiver::class.java).setAction(NexaCallActionReceiver.ACTION_REJECT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Incoming caller")
            .setContentText(number)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOngoing(false)
            .setFullScreenIntent(alert, true)
            .addAction(0, "Answer", answer)
            .addAction(0, "Reject", reject)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS may be denied. The call itself is still passed through.
        }
    }

    companion object {
        const val CHANNEL_ID = "nexa_call_assistant"
        const val NOTIFICATION_ID = 4103
    }
}
