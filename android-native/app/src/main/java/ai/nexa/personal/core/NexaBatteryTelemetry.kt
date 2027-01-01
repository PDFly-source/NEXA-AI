package ai.nexa.personal.core

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlin.math.roundToInt

data class NexaBatterySnapshot(
    val percent: Int,
    val charging: Boolean
)

/**
 * Single canonical battery reader for NEXA ONE.
 * Prioritizes ACTION_BATTERY_CHANGED (EXTRA_LEVEL / EXTRA_SCALE with roundToInt, matching AOSP
 * SystemUI BatteryControllerImpl) and falls back to BATTERY_PROPERTY_CAPACITY when the sticky
 * broadcast is unavailable, so Home badge, Orb HUD, and voice responses always match the status bar.
 */
object NexaBatteryTelemetry {

    fun computeCanonicalPercent(propCapacity: Int, intentLevel: Int, intentScale: Int): Int {
        if (intentLevel >= 0 && intentScale > 0) {
            return ((intentLevel * 100f) / intentScale).roundToInt().coerceIn(0, 100)
        }
        if (propCapacity in 0..100) return propCapacity
        return 0
    }

    fun read(context: Context, batteryIntent: Intent? = null): NexaBatterySnapshot {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val intent = batteryIntent ?: runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val prop = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = computeCanonicalPercent(prop, level, scale)
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            (bm?.isCharging == true)
        return NexaBatterySnapshot(percent = pct, charging = charging)
    }
}
