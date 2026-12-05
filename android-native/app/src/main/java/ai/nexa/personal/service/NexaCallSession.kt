package ai.nexa.personal.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import ai.nexa.personal.NexaApp
import ai.nexa.personal.R
import ai.nexa.personal.core.NexaState

/**
 * Makes an active NEXA session behave like a phone call.
 *
 * AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE pauses music, MODE_IN_COMMUNICATION plus the speaker
 * routing gives the assistant call-grade audio, and a CallStyle notification gives the session
 * OS-level priority with working Mute and Hang Up actions.
 */
class NexaCallSession(private val ctx: Context) {

    private val manager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var startedAt: Long = 0L
    private var listening = true
    private var muted = false

    fun begin() {
        startedAt = System.currentTimeMillis()
        requestFocus()
        try {
            manager?.mode = AudioManager.MODE_IN_COMMUNICATION
            if (!headsetConnected()) manager?.isSpeakerphoneOn = true
        } catch (e: Exception) {
            Log.w(TAG, "audio routing failed", e)
        }
    }

    fun end() {
        try {
            manager?.isSpeakerphoneOn = false
            manager?.mode = AudioManager.MODE_NORMAL
        } catch (_: Exception) {
        }
        abandonFocus()
        cancelNotification()
        startedAt = 0L
    }

    fun update(state: NexaState, muted: Boolean) {
        this.muted = muted
        listening = state == NexaState.ACTIVE_LISTENING || state == NexaState.FOLLOWUP_4S
        if (startedAt == 0L) startedAt = System.currentTimeMillis()
        postNotification(state)
    }

    private fun requestFocus() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setWillPauseWhenDucked(false)
                    .build()
                focusRequest = request
                manager?.requestAudioFocus(request)
            } else {
                @Suppress("DEPRECATION")
                manager?.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            }
        } catch (e: Exception) {
            Log.w(TAG, "focus request failed", e)
        }
    }

    private fun abandonFocus() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                focusRequest?.let { manager?.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                manager?.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
        }
        focusRequest = null
    }

    private fun headsetConnected(): Boolean {
        return try {
            val am = manager ?: return false
            am.isBluetoothScoOn || am.isWiredHeadsetOn || am.isBluetoothA2dpOn
        } catch (e: Exception) {
            false
        }
    }

    private fun muteIntent(): PendingIntent = PendingIntent.getService(
        ctx, 11,
        Intent(ctx, NexaWakeService::class.java).setAction(NexaWakeService.ACTION_TOGGLE_MUTE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun hangUpIntent(): PendingIntent = PendingIntent.getService(
        ctx, 12,
        Intent(ctx, NexaWakeService::class.java).setAction(NexaWakeService.ACTION_HANGUP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun openIntent(): PendingIntent {
        val intent = Intent(ctx, ai.nexa.personal.ui.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(ctx, 13, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun postNotification(state: NexaState) {
        val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(NexaApp.CHANNEL_CALL, "NEXA voice session", NotificationManager.IMPORTANCE_HIGH).apply {
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }
        val title = when {
            muted -> "NEXA • Muted"
            state == NexaState.SPEAKING_WITH_BARGE_IN -> "NEXA • Speaking"
            state == NexaState.THINKING_OR_EXECUTING -> "NEXA • Working"
            listening -> "NEXA • Listening"
            else -> "NEXA • Connected"
        }
        val notification: Notification = if (Build.VERSION.SDK_INT >= 31) {
            // CallStyle takes a platform Person; the androidx one is only for compat notifications.
            val person = android.app.Person.Builder().setName("NEXA").setImportant(true).build()
            Notification.Builder(ctx, NexaApp.CHANNEL_CALL)
                .setStyle(Notification.CallStyle.forOngoingCall(person, hangUpIntent()))
                .setContentTitle(title)
                .setContentText("Tap to open NEXA")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setUsesChronometer(true)
                .setWhen(startedAt)
                .setContentIntent(openIntent())
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(
                    Notification.Action.Builder(
                        null,
                        if (muted) "Unmute" else "Mute",
                        muteIntent()
                    ).build()
                )
                .build()
        } else {
            NotificationCompat.Builder(ctx, NexaApp.CHANNEL_CALL)
                .setContentTitle(title)
                .setContentText("Tap to open NEXA")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setUsesChronometer(true)
                .setWhen(startedAt)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(openIntent())
                .addAction(0, if (muted) "Unmute" else "Mute", muteIntent())
                .addAction(0, "Hang up", hangUpIntent())
                .build()
        }
        try {
            manager.notify(NexaWakeService.NOTIF_CALL, notification)
        } catch (e: Exception) {
            Log.w(TAG, "call notification failed", e)
        }
    }

    private fun cancelNotification() {
        val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        try {
            manager.cancel(NexaWakeService.NOTIF_CALL)
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "NexaCall"
    }
}
