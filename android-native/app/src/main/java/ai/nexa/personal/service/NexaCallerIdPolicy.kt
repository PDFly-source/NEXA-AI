package ai.nexa.personal.service

/**
 * Privacy-first policy for Android Caller ID role.
 *
 * The initial release is display-only: it never rejects or silences calls.
 */
internal object NexaCallerIdPolicy {
    fun shouldPublish(enabled: Boolean, roleHeld: Boolean): Boolean = enabled && roleHeld

    fun status(number: String?): String =
        number?.takeIf { it.isNotBlank() }?.let { "Incoming caller: $it" }
            ?: "Incoming call · number unavailable"

    data class Decision(
        val disallowCall: Boolean = false,
        val rejectCall: Boolean = false,
        val skipCallLog: Boolean = false,
        val skipNotification: Boolean = false
    )

    fun decision(): Decision = Decision()
}
