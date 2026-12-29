package ai.nexa.personal.ai

import android.util.Base64

/** Typed, versioned representation for local battery/charging rules. */
data class NexaRuleSnapshot(val level: Int, val charging: Boolean, val plugged: Boolean)

data class NexaAutomationRule(
    val name: String,
    val trigger: String,
    val threshold: Int?,
    val action: String
) {
    fun conditionLabel(): String = when (trigger) {
        NexaAutomationRules.BATTERY_BELOW -> "battery below ${threshold}%"
        NexaAutomationRules.BATTERY_ABOVE -> "battery above ${threshold}%"
        NexaAutomationRules.CHARGING -> "phone starts charging"
        NexaAutomationRules.UNPLUGGED -> "phone is unplugged"
        else -> "unknown condition"
    }
}

object NexaAutomationRules {
    const val BATTERY_BELOW = "battery_below"
    const val BATTERY_ABOVE = "battery_above"
    const val CHARGING = "charging"
    const val UNPLUGGED = "unplugged"

    // Only actions already supported by the deterministic local command router are offered.
    val actions: List<String> = listOf(
        "Mute media", "Unmute media", "Volume up", "Volume down",
        "Flashlight on", "Flashlight off"
    )

    fun encode(name: String, trigger: String, threshold: Int?, action: String): String? {
        val cleanName = name.trim().take(40)
        if (cleanName.isBlank() || trigger !in setOf(BATTERY_BELOW, BATTERY_ABOVE, CHARGING, UNPLUGGED)) return null
        val needsThreshold = trigger == BATTERY_BELOW || trigger == BATTERY_ABOVE
        if (needsThreshold && (threshold == null || threshold !in 1..99)) return null
        if (!needsThreshold && threshold != null) return null
        if (action !in actions) return null
        val fields = listOf(cleanName, trigger, threshold?.toString().orEmpty(), action)
        return "v1|" + fields.joinToString("|") { Base64.encodeToString(it.toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE) }
    }

    fun parse(encoded: String): NexaAutomationRule? = runCatching {
        val parts = encoded.split("|")
        require(parts.size == 5 && parts[0] == "v1")
        val values = parts.drop(1).map {
            String(Base64.decode(it, Base64.NO_WRAP or Base64.URL_SAFE), Charsets.UTF_8)
        }
        val threshold = values[2].takeIf { it.isNotBlank() }?.toInt()
        val rule = NexaAutomationRule(values[0], values[1], threshold, values[3])
        require(encode(rule.name, rule.trigger, rule.threshold, rule.action) == encoded)
        rule
    }.getOrNull()

    fun matches(rule: NexaAutomationRule, snapshot: NexaRuleSnapshot): Boolean = when (rule.trigger) {
        BATTERY_BELOW -> rule.threshold?.let { snapshot.level < it } == true
        BATTERY_ABOVE -> rule.threshold?.let { snapshot.level > it } == true
        CHARGING -> snapshot.charging
        UNPLUGGED -> !snapshot.plugged
        else -> false
    }
}
