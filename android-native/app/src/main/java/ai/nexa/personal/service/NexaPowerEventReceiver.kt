package ai.nexa.personal.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import ai.nexa.personal.core.NexaPrefs

/**
 * Enqueues a local rule evaluation when Android reports power connected/disconnected.
 * The receiver does no long-running work and never performs network or payment actions.
 */
class NexaPowerEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_POWER_CONNECTED &&
            action != Intent.ACTION_POWER_DISCONNECTED &&
            action != Intent.ACTION_BATTERY_LOW &&
            action != Intent.ACTION_BATTERY_OKAY) return
        try {
            NexaPrefs.init(context)
            NexaSmartRuleScheduler.enqueueEventCheck(context)
        } catch (error: Exception) {
            Log.w("NexaPowerEvent", "Could not enqueue power-event automation", error)
        }
    }
}
