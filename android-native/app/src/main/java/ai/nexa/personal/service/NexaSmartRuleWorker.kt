package ai.nexa.personal.service

import android.content.Context
import android.os.BatteryManager
import ai.nexa.personal.ai.NexaAutomation
import ai.nexa.personal.core.NexaPrefs
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Persistent on-device evaluator for saved Smart IF → THEN rules. */
class NexaSmartRuleWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        NexaPrefs.init(applicationContext)
        val battery = applicationContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (level !in 0..100) return Result.retry()

        val fired = NexaPrefs.smartRuleFiredList.toMutableSet()
        var changed = false
        NexaPrefs.smartRuleList.forEach { rule ->
            val fields = rule.split("|", limit = 4)
            if (fields.size != 4 || fields[1] != "battery_below") return@forEach
            val threshold = fields[2].toIntOrNull()?.takeIf { it in 1..99 } ?: return@forEach
            if (level < threshold && rule !in fired) {
                // Avoid launching activities from a background worker. Only execute supported,
                // background-safe audio actions automatically.
                if (fields[3] == "Mute media" || fields[3] == "Volume 20 percent") {
                    val result = runCatching { NexaAutomation.route(applicationContext, fields[3]) }.getOrNull()
                    if (result != null) { fired.add(rule); changed = true }
                }
            } else if (level >= threshold && rule in fired) {
                fired.remove(rule)
                changed = true
            }
        }
        if (changed) NexaPrefs.smartRuleFiredList = fired.toList()
        return Result.success()
    }
}

object NexaSmartRuleScheduler {
    private const val UNIQUE_WORK = "nexa-smart-rule-periodic-check"

    fun sync(context: Context) {
        val app = context.applicationContext
        NexaPrefs.init(app)
        val manager = WorkManager.getInstance(app)
        if (NexaPrefs.smartRuleList.isEmpty()) {
            manager.cancelUniqueWork(UNIQUE_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<NexaSmartRuleWorker>(15, TimeUnit.MINUTES).build()
        manager.enqueueUniquePeriodicWork(UNIQUE_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
