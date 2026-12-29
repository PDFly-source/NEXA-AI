package ai.nexa.personal.service

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import androidx.annotation.RequiresApi
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaPrefs
import org.json.JSONArray

enum class CallShieldVerdict { ALLOW, WARN_SILENCE, BLOCK }

/**
 * Genuine Android CallScreeningService enabling RoleManager.ROLE_CALL_SCREENING
 * with real user blocklist enforcement and spam/telemarketer warning.
 */
@RequiresApi(Build.VERSION_CODES.N)
class NexaCallScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        val number = callDetails.handle?.schemeSpecificPart.orEmpty().trim()
        val verdict = if (NexaPrefs.callAssistant && number.isNotBlank()) {
            evaluateCall(number)
        } else {
            CallShieldVerdict.ALLOW
        }

        when (verdict) {
            CallShieldVerdict.BLOCK -> {
                NexaBus.setStatus("Call Shield blocked: $number")
                respondToCall(
                    callDetails,
                    CallResponse.Builder()
                        .setDisallowCall(true)
                        .setRejectCall(true)
                        .setSkipNotification(false)
                        .build()
                )
            }
            CallShieldVerdict.WARN_SILENCE -> {
                NexaBus.setStatus("Call Shield warning (suspected spam): $number")
                respondToCall(
                    callDetails,
                    CallResponse.Builder()
                        .setSilenceCall(true)
                        .build()
                )
            }
            CallShieldVerdict.ALLOW -> {
                if (NexaPrefs.callAssistant && number.isNotBlank()) {
                    NexaBus.setStatus("Incoming call: $number")
                }
                respondToCall(callDetails, CallResponse.Builder().build())
            }
        }
    }

    companion object {
        private val emergencyNumbers = setOf("100", "101", "102", "108", "112", "911")

        fun normalizeNumber(raw: String): String =
            raw.filter { it.isDigit() || it == '+' }.trim()

        fun listBlockedNumbers(): List<String> {
            val raw = NexaPrefs.blockedNumbersJson
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                List(arr.length()) { i -> arr.optString(i) }.filter { it.isNotBlank() }
            }.getOrDefault(emptyList())
        }

        fun blockNumber(raw: String): Boolean {
            val norm = normalizeNumber(raw)
            if (norm.length < 3 || norm in emergencyNumbers) return false
            val current = listBlockedNumbers().toMutableList()
            if (norm !in current) {
                current.add(norm)
                NexaPrefs.blockedNumbersJson = JSONArray(current).toString()
            }
            return true
        }

        fun unblockNumber(raw: String): Boolean {
            val norm = normalizeNumber(raw)
            val current = listBlockedNumbers()
            val updated = current.filterNot { it == norm }
            if (updated.size == current.size) return false
            NexaPrefs.blockedNumbersJson = JSONArray(updated).toString()
            return true
        }

        fun evaluateCall(rawNumber: String): CallShieldVerdict {
            val norm = normalizeNumber(rawNumber)
            if (norm.isBlank() || norm in emergencyNumbers) return CallShieldVerdict.ALLOW
            val blocked = listBlockedNumbers()
            if (blocked.any { norm == it || (norm.length >= 10 && it.endsWith(norm.takeLast(10))) }) {
                return CallShieldVerdict.BLOCK
            }
            // Indian DND telemarketer prefix (140xxxxxxx) or repeated-digit spoof patterns
            val digitsOnly = norm.filter { it.isDigit() }
            if ((digitsOnly.length == 10 && digitsOnly.startsWith("140")) ||
                (digitsOnly.length >= 7 && digitsOnly.toSet().size == 1)
            ) {
                return CallShieldVerdict.WARN_SILENCE
            }
            return CallShieldVerdict.ALLOW
        }
    }
}
