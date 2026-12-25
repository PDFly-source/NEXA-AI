package ai.nexa.personal.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import ai.nexa.personal.core.NexaPrefs

/** Brings the wake listener back after a reboot or an app update, if the owner left it on. */
class NexaBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        NexaPrefs.init(context)
        // Restore local smart-rule checks and alarms/reminders after reboot, app update, or timezone change.
        NexaSmartRuleScheduler.sync(context)
        NexaReminderScheduler.restore(context)
        NexaAlarmEngine.restoreAll(context)
        if (!NexaPrefs.heyNexa) return
        try {
            NexaWakeService.start(context)
        } catch (e: Exception) {
            Log.w("NexaBoot", "could not start the wake service", e)
        }
    }
}
