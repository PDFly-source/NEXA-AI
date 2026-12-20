package ai.nexa.personal.ai

/** Pure, deterministic rule model shared by the UI, background worker and unit tests. */
data class NexaRuleSnapshot(
    val batteryPercent: Int,
    val isCharging: Boolean,
    /** Physical cable/wireless power connection; distinct from a full battery not charging. */
    val isPlugged: Boolean = isCharging
)

data class NexaAutomationRule(
    val name: String,
    val trigger: String,
    val threshold: Int?,
    val action: String,
    val encoded: String
) {
    fun conditionLabel(): String = when (trigger) {
        NexaAutomationRules.BATTERY_BELOW -> "Battery below ${threshold}%"
        NexaAutomationRules.BATTERY_ABOVE -> "Battery above ${threshold}%"
        NexaAutomationRules.CHARGING -> "Phone starts charging"
        NexaAutomationRules.UNPLUGGED -> "Phone is unplugged"
        else -> "Unsupported condition"
    }
}

object NexaAutomationRules {
    const val BATTERY_BELOW = "battery_below"
    const val BATTERY_ABOVE = "battery_above"
    const val CHARGING = "charging"
    const val UNPLUGGED = "unplugged"

    val triggers = listOf(BATTERY_BELOW, BATTERY_ABOVE, CHARGING, UNPLUGGED)
    val actions = listOf("Mute media", "Unmute media", "Volume 20 percent", "Volume 50 percent")

    /** Four-field storage keeps existing battery_below rules backward compatible. */
    fun parse(encoded: String): NexaAutomationRule? {
        val fields = encoded.split("|", limit = 4)
        if (fields.size != 4) return null
        val name = fields[0].trim()
        val trigger = fields[1].trim()
        val action = fields[3].trim()
        if (name.isBlank() || name.contains("|") || trigger !in triggers || action !in actions) return null
        val threshold = when (trigger) {
            BATTERY_BELOW, BATTERY_ABOVE -> fields[2].toIntOrNull()?.takeIf { it in 1..99 } ?: return null
            else -> null
        }
        return NexaAutomationRule(name, trigger, threshold, action, encoded)
    }

    fun encode(name: String, trigger: String, threshold: Int?, action: String): String? {
        val safeName = name.trim().take(40)
        if (safeName.isBlank() || safeName.contains("|") || trigger !in triggers || action !in actions) return null
        val value = when (trigger) {
            BATTERY_BELOW, BATTERY_ABOVE -> threshold?.takeIf { it in 1..99 }?.toString() ?: return null
            else -> "-"
        }
        return "$safeName|$trigger|$value|$action"
    }

    fun matches(rule: NexaAutomationRule, snapshot: NexaRuleSnapshot): Boolean = when (rule.trigger) {
        BATTERY_BELOW -> rule.threshold?.let { snapshot.batteryPercent in 0..100 && snapshot.batteryPercent < it } ?: false
        BATTERY_ABOVE -> rule.threshold?.let { snapshot.batteryPercent in 0..100 && snapshot.batteryPercent > it } ?: false
        CHARGING -> snapshot.isCharging
        UNPLUGGED -> !snapshot.isPlugged
        else -> false
    }

    fun supportsBackgroundAction(action: String): Boolean = action in actions

    /** Treat null/blank results and explicit failure language as failed executions. */
    fun isFailureResult(result: String?): Boolean {
        if (result.isNullOrBlank()) return true
        val normalized = result.lowercase()
        return listOf(
            "could not", "couldn't", "not available", "not installed",
            "permission", "failed", "failure", "unavailable", "error"
        ).any { normalized.contains(it) }
    }
}
