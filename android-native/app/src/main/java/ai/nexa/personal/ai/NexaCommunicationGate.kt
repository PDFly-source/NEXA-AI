package ai.nexa.personal.ai

/**
 * One-shot, short-lived owner confirmation for consequential communication.
 * The pending action is bound to the exact contact, number and message; any new
 * communication request replaces it and every terminal decision consumes it.
 */
internal object NexaCommunicationGate {
    enum class Decision { CONFIRMED, CANCELLED, REJECTED, EXPIRED, NO_PENDING }

    data class Pending(
        val kind: String,
        val contact: String,
        val number: String,
        val message: String,
        val expiresAtMillis: Long
    )

    private var pending: Pending? = null
    private const val WINDOW_MS = 25_000L

    @Synchronized
    fun request(kind: String, contact: String, number: String, message: String, now: Long = System.currentTimeMillis()): Pending {
        return Pending(kind, contact, number, message, now + WINDOW_MS).also { pending = it }
    }

    @Synchronized
    fun peek(now: Long = System.currentTimeMillis()): Pending? {
        val current = pending ?: return null
        if (now > current.expiresAtMillis) {
            pending = null
            return null
        }
        return current
    }

    @Synchronized
    fun decide(transcript: String, now: Long = System.currentTimeMillis()): Pair<Decision, Pending?> {
        val current = pending ?: return Decision.NO_PENDING to null
        pending = null
        if (now > current.expiresAtMillis) return Decision.EXPIRED to current
        val text = transcript.trim().lowercase()
            .replace(Regex("[.!?,।॥]+"), " ")
            .replace(Regex("\\s+"), " ")
        val yes = setOf("yes", "yeah", "yep", "send", "call", "confirm", "হয়", "হয়", "হʼয়", "হʼয়", "পঠোৱা", "কৰা", "হ্যাঁ", "हाँ", "জি", "ঠিক আছে", "করো", "পাঠাও", "হां", "haan", "han", "ji", "theek hai", "thik hai", "bhejo", "bhej do", "kar do", "call karo", "yes send", "yes call", "yes confirm", "হয় পঠোৱা", "হয় পঠোৱা", "হ্যাঁ পাঠাও", "haan bhejo", "yes please send", "yes please call")
        val no = setOf("no", "nope", "cancel", "stop", "নহয়", "নহয়", "নকৰিবা", "বন্ধ", "না", "मत", "रद्द", "रुको", "mat karo", "no cancel", "no send", "no call", "please cancel")
        return when {
            text in yes -> Decision.CONFIRMED to current
            text in no -> Decision.CANCELLED to current
            else -> Decision.REJECTED to current
        }
    }

    @Synchronized
    fun clear() { pending = null }
}
