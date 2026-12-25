package ai.nexa.personal.service

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import androidx.annotation.RequiresApi
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaPrefs

/**
 * Genuine Android CallScreeningService enabling RoleManager.ROLE_CALL_SCREENING
 * ("Call screening (Caller ID)" in Call Assistant) without requesting call logs.
 */
@RequiresApi(Build.VERSION_CODES.N)
class NexaCallScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        if (NexaPrefs.callAssistant) {
            val number = callDetails.handle?.schemeSpecificPart.orEmpty()
            if (number.isNotBlank()) {
                NexaBus.setStatus("Incoming call: $number")
            }
        }
        respondToCall(callDetails, CallResponse.Builder().build())
    }
}
