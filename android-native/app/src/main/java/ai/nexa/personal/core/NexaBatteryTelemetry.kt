package ai.nexa.personal.core

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

data class NexaBatterySnapshot(
    val percent: Int,
    val charging: Boolean
)

/**
 * Single canonical battery reader for NEXA ONE.
 * Prioritizes BatteryManager.BATTERY_PROPERTY_CAPACITY (same property Android SystemUI status bar uses)
 * with ACTION_BATTERY_CHANGED level/scale fallback so Home badge and voice responses always match.
 */
object NexaBatteryTelemetry {

    fun computeCanonicalPercent(propCapacity: Int, intentLevel: Int, intentScale: Int): Int {
        if (propCapacity in 0..100) return propCapacity
        if (intentLevel >= 0 && intentScale > 0) return ((intentLevel * 100) / intentScale).coerceIn(0, 100)
        return 0
    }

    fun read(context: Context): NexaBatterySnapshot {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val intent = runCatching {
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
