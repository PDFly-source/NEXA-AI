package ai.nexa.personal.core

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import ai.nexa.personal.audio.NexaMainVoice
import ai.nexa.personal.service.NexaReminderAnnouncementCoordinator
import java.util.Locale

data class NexaBatteryReport(
    val percent: Int,
    val charging: Boolean,
    val powerSaveMode: Boolean,
    val temperatureCelsius: Float?,
    val thermalStatusLabel: String,
    val thresholdPercent: Int,
    val alertEnabled: Boolean
)

/**
 * Priority D: Unified Battery Intelligence & Spoken Low-Battery Alert (< 20% default).
 * Uses canonical [NexaBatteryTelemetry], speaks via [NexaMainVoice] in Assamese / Hindi / English,
 * and enforces threshold-crossing + persistent cooldown so alerts never spam.
 */
object NexaBatteryIntelligence {

    private const val PREFS = "nexa_battery_intel"
    private const val KEY_THRESHOLD = "low_threshold_pct"
    private const val KEY_ENABLED = "low_alert_enabled"
    private const val KEY_WAS_BELOW = "was_below_threshold"
    private const val KEY_LAST_ALERT_MS = "last_alert_ms"
    private const val DEFAULT_THRESHOLD = 20
    private const val COOLDOWN_MS = 30 * 60_000L

    fun getThreshold(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_THRESHOLD, DEFAULT_THRESHOLD)
            .coerceIn(5, 50)

    fun setThreshold(context: Context, pct: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_THRESHOLD, pct.coerceIn(5, 50))
            .apply()
    }

    fun isAlertEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

    fun setAlertEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun readReport(context: Context, batteryIntent: Intent? = null): NexaBatteryReport {
        val intent = batteryIntent ?: runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val snap = NexaBatteryTelemetry.read(context, intent)
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val powerSave = pm?.isPowerSaveMode == true
        val rawTemp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val tempC = if (rawTemp != Int.MIN_VALUE && rawTemp > -300 && rawTemp < 1500) rawTemp / 10f else null
        val thermalLabel = if (Build.VERSION.SDK_INT >= 29 && pm != null) {
            when (pm.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "Normal"
                PowerManager.THERMAL_STATUS_LIGHT -> "Warm (Light)"
                PowerManager.THERMAL_STATUS_MODERATE -> "Warm (Moderate)"
                PowerManager.THERMAL_STATUS_SEVERE -> "Hot (Severe)"
                PowerManager.THERMAL_STATUS_CRITICAL,
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "Critical"
                else -> "Normal"
            }
        } else {
            if (tempC != null && tempC >= 42f) "Warm (${tempC.toInt()}°C)" else "Normal"
        }
        return NexaBatteryReport(
            percent = snap.percent,
            charging = snap.charging,
            powerSaveMode = powerSave,
            temperatureCelsius = tempC,
            thermalStatusLabel = thermalLabel,
            thresholdPercent = getThreshold(context),
            alertEnabled = isAlertEnabled(context)
        )
    }

    fun formatLowBatteryAnnouncement(
        percent: Int,
        threshold: Int,
        language: String = NexaReminderAnnouncementCoordinator.resolveAnnouncementLanguage()
    ): String {
        val lang = language.lowercase(Locale.US)
        return when {
            lang.startsWith("as") ->
                "Battery $threshold percent-তকৈ কম হৈছে (এতিয়া $percent percent)। ফোনটো charge কৰিবলৈ মনত ৰাখিবা।"
            lang.startsWith("hi") ->
                "बैटरी $threshold प्रतिशत से कम हो गई है (अभी $percent प्रतिशत है)। कृपया फोन को चार्ज पर लगाएँ।"
            else ->
                "Battery is below $threshold percent (currently $percent percent). Please remember to charge your phone."
        }
    }

    /**
     * Pure deterministic check for unit tests & runtime gating.
     */
    fun shouldTriggerLowBatteryAlert(
        percent: Int,
        charging: Boolean,
        threshold: Int,
        enabled: Boolean,
        muted: Boolean,
        wasBelow: Boolean,
        lastAlertMs: Long,
        nowMs: Long
    ): Boolean {
        if (!enabled || muted || charging) return false
        if (percent <= 0 || percent >= threshold) return false
        if (wasBelow && (nowMs - lastAlertMs) < COOLDOWN_MS) return false
        return true
    }

    fun evaluateAndAlertIfNeeded(context: Context, batteryIntent: Intent? = null, isMuted: Boolean = false): Boolean {
        val appCtx = context.applicationContext
        val report = readReport(appCtx, batteryIntent)
        val prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val wasBelow = prefs.getBoolean(KEY_WAS_BELOW, false)
        val lastAlertMs = prefs.getLong(KEY_LAST_ALERT_MS, 0L)
        val now = System.currentTimeMillis()

        // Reset hysteresis when charging or safely above threshold + 2%
        if (report.charging || report.percent >= report.thresholdPercent + 2) {
            if (wasBelow) prefs.edit().putBoolean(KEY_WAS_BELOW, false).apply()
            return false
        }

        val shouldAlert = shouldTriggerLowBatteryAlert(
            percent = report.percent,
            charging = report.charging,
            threshold = report.thresholdPercent,
            enabled = report.alertEnabled,
            muted = isMuted,
            wasBelow = wasBelow,
            lastAlertMs = lastAlertMs,
            nowMs = now
        )
        if (!shouldAlert) return false

        prefs.edit()
            .putBoolean(KEY_WAS_BELOW, true)
            .putLong(KEY_LAST_ALERT_MS, now)
            .apply()

        val lang = NexaReminderAnnouncementCoordinator.resolveAnnouncementLanguage()
        val msg = formatLowBatteryAnnouncement(report.percent, report.thresholdPercent, lang)
        NexaBus.setStatus(msg)
        NexaMainVoice.speak(appCtx, msg, lang, NexaPrefs.voiceGender, queueIfBusy = true)
        return true
    }

    fun triggerTestAlert(context: Context): String {
        val appCtx = context.applicationContext
        val report = readReport(appCtx)
        val lang = NexaReminderAnnouncementCoordinator.resolveAnnouncementLanguage()
        val msg = formatLowBatteryAnnouncement(report.percent, report.thresholdPercent, lang)
        NexaMainVoice.speak(appCtx, msg, lang, NexaPrefs.voiceGender, queueIfBusy = true)
        return msg
    }
}
