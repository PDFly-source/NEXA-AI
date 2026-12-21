package ai.nexa.personal.service

import android.telecom.Call
import android.telecom.CallScreeningService
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaPrefs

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

        try {
            if (NexaPrefs.callAssistant) {
                val number = callDetails.handle
                    ?.takeIf { it.scheme.equals("tel", ignoreCase = true) }
                    ?.schemeSpecificPart
                    ?.takeIf { it.isNotBlank() }
                if (number != null) {
                    // In-memory status only. No call log, database, analytics, or network write.
                    NexaBus.setStatus("Incoming caller: $number")
                } else {
                    NexaBus.setStatus("Incoming call · number unavailable")
                }
            }
        } finally {
            // Never delay or block an incoming call while NEXA performs any other work.
            respondToCall(callDetails, response)
        }
    }
}
