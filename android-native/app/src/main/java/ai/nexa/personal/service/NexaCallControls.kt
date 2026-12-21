package ai.nexa.personal.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import android.os.Build
import androidx.core.content.ContextCompat

/** Reports OS capability only; it does not answer or reject calls without an explicit user action. */
object NexaCallControls {
    fun canAnswerOrEnd(context: Context): Boolean {
        val telephony = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY)
        val permission = ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
        if (!telephony || !permission) return false
        return runCatching {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && telecom.isInCall
        }.getOrDefault(false)
    }
}
