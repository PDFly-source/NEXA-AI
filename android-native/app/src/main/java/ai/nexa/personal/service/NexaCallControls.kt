package ai.nexa.personal.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import ai.nexa.personal.core.NexaPrefs

/**
 * Best-effort public Telecom controls without making NEXA the default dialer.
 *
 * Android/OEM policy may refuse these deprecated platform calls on some devices.
 * Always check the OS permission and report the actual result to the caller.
 */
object NexaCallControls {
    fun canAnswerOrEnd(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ANSWER_PHONE_CALLS) ==
            PackageManager.PERMISSION_GRANTED

    fun isRinging(ctx: Context): Boolean {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return false
        return try {
            val telephony = ctx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            telephony?.callState == TelephonyManager.CALL_STATE_RINGING
        } catch (_: Exception) { false }
    }

    fun answerIncoming(ctx: Context): Boolean {
        if (!NexaPrefs.callAssistant || !canAnswerOrEnd(ctx) || !isRinging(ctx)) return false
        return try {
            val telecom = ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
            @Suppress("DEPRECATION")
            telecom.acceptRingingCall()
            true
        } catch (_: SecurityException) {
            false
        } catch (_: UnsupportedOperationException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun rejectOrEnd(ctx: Context): Boolean {
        if (!NexaPrefs.callAssistant || !canAnswerOrEnd(ctx)) return false
        return try {
            val telecom = ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
            @Suppress("DEPRECATION")
            telecom.endCall()
        } catch (_: SecurityException) {
            false
        } catch (_: UnsupportedOperationException) {
            false
        } catch (_: Exception) {
            false
        }
    }
}
