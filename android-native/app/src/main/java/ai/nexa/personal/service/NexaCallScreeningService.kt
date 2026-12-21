package ai.nexa.personal.service

import android.telecom.Call
import android.telecom.CallScreeningService
import android.os.Handler
import android.os.Looper
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaPerms

/**
 * Android's real Caller ID & spam role integration.
 *
 * Caller-ID only: displays the number Android supplies for the active screening callback,
 * then always allows the call. No call-log access, persistence, network upload or blocking.
 */
class NexaCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        val decision = NexaCallerIdPolicy.decision()
        val response = CallResponse.Builder()
            .setDisallowCall(decision.disallowCall)
            .setRejectCall(decision.rejectCall)
            .setSkipCallLog(decision.skipCallLog)
            .setSkipNotification(decision.skipNotification)
            .build()

        // Always answer promptly before any role lookup or UI work.
        respondToCall(callDetails, response)
        if (!NexaCallerIdPolicy.shouldPublish(
                enabled = NexaPrefs.callAssistant,
                roleHeld = NexaPerms.callScreeningRole(this)
            )
        ) return

        val number = callDetails.handle
            ?.takeIf { it.scheme.equals("tel", ignoreCase = true) }
            ?.schemeSpecificPart
        val status = NexaCallerIdPolicy.status(number)
        Handler(Looper.getMainLooper()).post {
            if (NexaPrefs.callAssistant && NexaPerms.callScreeningRole(this)) {
                NexaBus.setStatus(status)
            }
        }
    }
}
