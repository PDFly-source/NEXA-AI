package ai.nexa.personal.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.BatteryManager
import android.util.Log
import ai.nexa.personal.ai.NexaAutomationRules
import ai.nexa.personal.ai.NexaRuleSnapshot
import ai.nexa.personal.core.NexaPrefs

object NexaSmartRuleScheduler {
    const val ACTION_EVALUATE = "ai.nexa.action.EVALUATE_SMART_RULES"
    private const val REQUEST = 7319
    fun sync(context: Context) {
        NexaPrefs.init(context)
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(context, REQUEST,
            Intent(context, NexaSmartRuleReceiver::class.java).setAction(ACTION_EVALUATE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (NexaPrefs.smartRuleList.isEmpty()) alarm.cancel(pi)
        else alarm.setInexactRepeating(AlarmManager.RTC_WAKEUP, System.currentTimeMillis()+60_000L,
            AlarmManager.INTERVAL_FIFTEEN_MINUTES, pi)
    }
}

class NexaSmartRuleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != NexaSmartRuleScheduler.ACTION_EVALUATE) return
        NexaPrefs.init(context)
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val battery = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val state = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = state == BatteryManager.BATTERY_STATUS_CHARGING || state == BatteryManager.BATTERY_STATUS_FULL
        val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val snapshot = NexaRuleSnapshot(level, charging, plugged)
        val fired = NexaPrefs.smartRuleFiredList.toMutableSet()
        val history = NexaPrefs.smartRuleHistory.toMutableList()
        for (encoded in NexaPrefs.smartRuleList) {
            val rule = NexaAutomationRules.parse(encoded) ?: continue
            if (!NexaAutomationRules.matches(rule, snapshot)) { fired.remove(encoded); continue }
            if (!fired.add(encoded)) continue
            val result = runCatching { execute(context, rule.action) }.getOrElse { "Failed: ${it.message}" }
            history.add("${System.currentTimeMillis()}|${rule.name}|$result")
            Log.i("NexaSmartRules", "${rule.name}: $result")
        }
        NexaPrefs.smartRuleFiredList = fired.toList().takeLast(100)
        NexaPrefs.smartRuleHistory = history.takeLast(100)
    }

    private fun execute(context: Context, action: String): String = when (action) {
        "Mute media", "Unmute media", "Volume up", "Volume down" -> {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val direction = when(action) {
                "Mute media" -> AudioManager.ADJUST_MUTE
                "Unmute media" -> AudioManager.ADJUST_UNMUTE
                "Volume up" -> AudioManager.ADJUST_RAISE
                else -> AudioManager.ADJUST_LOWER
            }
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
            action
        }
        "Flashlight on", "Flashlight off" -> {
            val camera = context.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
            val id = camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                ?: return "No flashlight available"
            camera.setTorchMode(id, action == "Flashlight on")
            action
        }
        else -> "Unsupported action"
    }
}
