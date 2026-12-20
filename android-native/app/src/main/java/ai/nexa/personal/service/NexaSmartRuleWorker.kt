package ai.nexa.personal.service

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import ai.nexa.personal.ai.NexaAutomation
import ai.nexa.personal.ai.NexaAutomationRules
import ai.nexa.personal.ai.NexaRuleSnapshot
import ai.nexa.personal.core.NexaPrefs
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Evaluates saved local rules. Android may defer periodic work under Doze/battery restrictions. */
class NexaSmartRuleWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        NexaPrefs.init(applicationContext)
        val battery = applicationContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        if (level !in 0..100) return Result.retry()

        val sticky = runCatching {
            applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val status = sticky?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val rules = NexaPrefs.smartRuleList.mapNotNull(NexaAutomationRules::parse)
        val chargingStateKnown = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            status == BatteryManager.BATTERY_STATUS_DISCHARGING ||
            status == BatteryManager.BATTERY_STATUS_NOT_CHARGING
        // Do not equate "not charging" with physically unplugged: a full battery can remain
        // connected. Read the sticky intent's plugged flags to distinguish connected from absent.
        val pluggedFlags = sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) ?: -1
        val pluggedStateKnown = pluggedFlags >= 0
        if ((!chargingStateKnown || !pluggedStateKnown) && rules.any {
                it.trigger == NexaAutomationRules.CHARGING || it.trigger == NexaAutomationRules.UNPLUGGED
            }) return Result.retry()
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val physicallyPlugged = pluggedFlags != 0
        val snapshot = NexaRuleSnapshot(level, charging, physicallyPlugged)
        val fired = NexaPrefs.smartRuleFiredList.toMutableSet()
        val activeRuleIds = rules.map { it.encoded }.toSet()
        // Remove stale IDs when a rule was deleted/edited so a recreated rule can fire.
        if (fired.retainAll(activeRuleIds)) NexaPrefs.smartRuleFiredList = fired.toList()
        var changed = false
        val history = NexaPrefs.smartRuleHistory.toMutableList()

        rules.forEach { rule ->
            val encoded = rule.encoded
            val matches = NexaAutomationRules.matches(rule, snapshot)
            if (matches && encoded !in fired) {
                // Background work only runs actions explicitly allow-listed as safe, local audio changes.
                if (NexaAutomationRules.supportsBackgroundAction(rule.action)) {
                    val result = runCatching { NexaAutomation.route(applicationContext, rule.action) }.getOrNull()
                    if (result != null) {
                        val failed = listOf("could not", "not available", "not installed", "permission", "failed", "unavailable")
                            .any { result.contains(it, ignoreCase = true) }
                        history.add("${System.currentTimeMillis()}|${rule.name}|${if (failed) "failed" else "success"}|${result.take(180).replace("|", "/")}")
                        if (!failed) {
                            fired.add(encoded)
                            changed = true
                        }
                    } else {
                        history.add("${System.currentTimeMillis()}|${rule.name}|failed|Action returned no result")
                    }
                }
            } else if (!matches && encoded in fired) {
                fired.remove(encoded)
                changed = true
            }
        }
        if (changed) NexaPrefs.smartRuleFiredList = fired.toList()
        if (history.size > 50) history.subList(0, history.size - 50).clear()
        NexaPrefs.smartRuleHistory = history
        return Result.success()
    }
}

object NexaSmartRuleScheduler {
    private const val UNIQUE_WORK = "nexa-smart-rule-periodic-check"

    fun sync(context: Context) {
        val app = context.applicationContext
        NexaPrefs.init(app)
        val manager = WorkManager.getInstance(app)
        if (NexaPrefs.smartRuleList.none { NexaAutomationRules.parse(it) != null }) {
            manager.cancelUniqueWork(UNIQUE_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<NexaSmartRuleWorker>(15, TimeUnit.MINUTES).build()
        manager.enqueueUniquePeriodicWork(UNIQUE_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Power broadcasts enqueue a prompt one-shot evaluation; periodic work remains the fallback. */
    fun enqueueEventCheck(context: Context) {
        val app = context.applicationContext
        NexaPrefs.init(app)
        if (NexaPrefs.smartRuleList.none { NexaAutomationRules.parse(it) != null }) return
        val request = androidx.work.OneTimeWorkRequestBuilder<NexaSmartRuleWorker>().build()
        WorkManager.getInstance(app).enqueueUniqueWork(
            "nexa-smart-rule-event-check",
            androidx.work.ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
