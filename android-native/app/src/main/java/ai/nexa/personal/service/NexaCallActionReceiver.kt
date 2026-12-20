package ai.nexa.personal.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaPrefs

/** Explicit owner-tap actions from NEXA's incoming-call assistant notification. */
class NexaCallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        NexaPrefs.init(context)
        if (!NexaPrefs.callAssistant) return
        val succeeded = when (intent?.action) {
            ACTION_ANSWER -> NexaCallControls.answerIncoming(context)
            ACTION_REJECT -> NexaCallControls.rejectOrEnd(context)
            else -> false
        }
        NexaBus.setStatus(
            when (intent?.action) {
                ACTION_ANSWER -> if (succeeded) "Call answered" else "Android could not answer this call"
                ACTION_REJECT -> if (succeeded) "Call rejected or ended" else "Android could not reject this call"
                else -> "Call action unavailable"
            }
        )
    }

    companion object {
        const val ACTION_ANSWER = "ai.nexa.action.CALL_ANSWER"
        const val ACTION_REJECT = "ai.nexa.action.CALL_REJECT"
    }
}
