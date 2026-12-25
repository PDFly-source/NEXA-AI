package ai.nexa.personal.core

import android.Manifest
import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

enum class NexaCapabilityId {
    MICROPHONE,
    CAMERA,
    NOTIFICATIONS,
    EXACT_ALARM,
    NOTIFICATION_LISTENER,
    ACCESSIBILITY,
    SCREEN_CAPTURE,
    OVERLAY,
    BOOT_RECOVERY,
    LOCATION
}

data class NexaCapabilityStatus(
    val id: NexaCapabilityId,
    val title: String,
    val description: String,
    val granted: Boolean,
    val requiredFor: String,
    val isSystemSpecialPermission: Boolean = false
)

/**
 * Central capability-based permission & automation registry for NEXA ONE v1.1.4.
 * Maps every assistant capability to real Android runtime/special permission checks
 * and launches native Android settings flows when user action is required.
 */
object NexaCapabilityRegistry {

    fun isGranted(context: Context, id: NexaCapabilityId): Boolean {
        return when (id) {
            NexaCapabilityId.MICROPHONE ->
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            NexaCapabilityId.CAMERA ->
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            NexaCapabilityId.NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                } else {
                    NotificationManagerCompat.from(context).areNotificationsEnabled()
                }
            }
            NexaCapabilityId.EXACT_ALARM -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                    am?.canScheduleExactAlarms() == true
                } else {
                    true
                }
            }
            NexaCapabilityId.NOTIFICATION_LISTENER -> {
                NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
            }
            NexaCapabilityId.ACCESSIBILITY -> isAccessibilityEnabled(context)
            NexaCapabilityId.SCREEN_CAPTURE -> true // Prompted per MediaProjection session by Android OS
            NexaCapabilityId.OVERLAY -> Settings.canDrawOverlays(context)
            NexaCapabilityId.BOOT_RECOVERY ->
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_BOOT_COMPLETED) == PackageManager.PERMISSION_GRANTED
            NexaCapabilityId.LOCATION ->
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun inspectAll(context: Context): List<NexaCapabilityStatus> = listOf(
        NexaCapabilityStatus(
            id = NexaCapabilityId.MICROPHONE,
            title = "Microphone & Voice",
            description = "Voice chat, Whisper dictation, and Hey NEXA wake-word",
            granted = isGranted(context, NexaCapabilityId.MICROPHONE),
            requiredFor = "Voice Engine"
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.CAMERA,
            title = "Live Camera Vision",
            description = "CameraX live feed, EfficientDet-Lite0, and PaddleOCR",
            granted = isGranted(context, NexaCapabilityId.CAMERA),
            requiredFor = "Vision Engine"
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.NOTIFICATIONS,
            title = "Notifications & FCM",
            description = "Alarms, reminders, and Firebase Cloud Messaging alerts",
            granted = isGranted(context, NexaCapabilityId.NOTIFICATIONS),
            requiredFor = "Alerts & Reminders"
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.EXACT_ALARM,
            title = "Exact Alarms & Reminders",
            description = "Guaranteed exact-time AlarmManager scheduling",
            granted = isGranted(context, NexaCapabilityId.EXACT_ALARM),
            requiredFor = "Alarm Engine",
            isSystemSpecialPermission = true
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.NOTIFICATION_LISTENER,
            title = "Notification Reader",
            description = "Read incoming notifications aloud or summarize them",
            granted = isGranted(context, NexaCapabilityId.NOTIFICATION_LISTENER),
            requiredFor = "Notification Assistant",
            isSystemSpecialPermission = true
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.ACCESSIBILITY,
            title = "Screen Control",
            description = "Hands-free UI automation when explicitly enabled",
            granted = isGranted(context, NexaCapabilityId.ACCESSIBILITY),
            requiredFor = "Automation Engine",
            isSystemSpecialPermission = true
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.OVERLAY,
            title = "Floating Bubble Overlay",
            description = "NEXA quick-access floating assistant bubble",
            granted = isGranted(context, NexaCapabilityId.OVERLAY),
            requiredFor = "Overlay UI",
            isSystemSpecialPermission = true
        ),
        NexaCapabilityStatus(
            id = NexaCapabilityId.BOOT_RECOVERY,
            title = "Boot Recovery",
            description = "Restore scheduled alarms and reminders after device reboot",
            granted = isGranted(context, NexaCapabilityId.BOOT_RECOVERY),
            requiredFor = "Alarm Persistence"
        )
    )

    fun launchSettingsIntent(context: Context, id: NexaCapabilityId): Boolean {
        val intent = when (id) {
            NexaCapabilityId.EXACT_ALARM -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                }
            }
            NexaCapabilityId.NOTIFICATION_LISTENER -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            NexaCapabilityId.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            NexaCapabilityId.OVERLAY -> Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            NexaCapabilityId.NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                }
            }
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun summaryText(context: Context): String {
        val statuses = inspectAll(context)
        val grantedCount = statuses.count { it.granted }
        return "$grantedCount/${statuses.size} capabilities ready"
    }

    private fun isAccessibilityEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val expected = ComponentName(context.packageName, "ai.nexa.personal.service.NexaAccessibilityService")
            .flattenToString()
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) || it.contains(context.packageName) }
    }
}
