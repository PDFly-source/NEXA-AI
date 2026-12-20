package ai.nexa.personal.service

/**
 * Pure consent/freshness rules for notification features.
 * Keep this independent of Android APIs so the privacy boundary is unit-testable.
 */
internal object NexaNotificationPolicy {
    fun shouldCapture(notificationReading: Boolean, callAssistant: Boolean, isCall: Boolean): Boolean =
        notificationReading || (callAssistant && isCall)

    fun isFreshCall(
        isCall: Boolean,
        notificationAtMillis: Long,
        nowMillis: Long,
        maxAgeMillis: Long = 2 * 60 * 1000L
    ): Boolean {
        if (!isCall || notificationAtMillis <= 0L || maxAgeMillis < 0L) return false
        val age = nowMillis - notificationAtMillis
        return age in 0L..maxAgeMillis
    }
}
