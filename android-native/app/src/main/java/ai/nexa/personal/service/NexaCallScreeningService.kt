package ai.nexa.personal.service

import android.telecom.Call
import android.telecom.CallScreeningService
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaPrefs
import android.os.Handler
import android.os.Looper

/**
 * Android's real Caller ID & spam role integration.
 *
 * This first safe implementation is caller-ID only: it surfaces the number Android supplies
 * to this callback for the active session, then always allows the call. It does not read call
 * logs, store numbers, upload numbers, or automatically block/reject any caller.
 */
class NexaCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        val response = CallResponse.Builder()
            .setDisallowCall(false)
            .setRejectCall(false)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()

        // The platform requires a prompt response. Reply first, then publish a UI status;
        // a slow or failing UI observer must never hold up call screening.
        respondToCall(callDetails, response)
        if (!NexaPrefs.callAssistant) return

        val number = callDetails.handle
            ?.takeIf { it.scheme.equals("tel", ignoreCase = true) }
            ?.schemeSpecificPart
            ?.takeIf { it.isNotBlank() }
        val status = if (number != null) {
            "Incoming caller: $number"
        } else {
            "Incoming call · number unavailable"
        }
        Handler(Looper.getMainLooper()).post {
            if (NexaPrefs.callAssistant) NexaBus.setStatus(status)
        }
    }
}
