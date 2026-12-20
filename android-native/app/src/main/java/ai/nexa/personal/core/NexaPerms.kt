package ai.nexa.personal.core

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Real permission state, read from the OS every time the UI asks. Nothing is remembered. */
object NexaPerms {

    fun mic(ctx: Context): Boolean = granted(ctx, Manifest.permission.RECORD_AUDIO)

    fun contacts(ctx: Context): Boolean = granted(ctx, Manifest.permission.READ_CONTACTS)

    fun phone(ctx: Context): Boolean = granted(ctx, Manifest.permission.CALL_PHONE)

    fun phoneState(ctx: Context): Boolean = granted(ctx, Manifest.permission.READ_PHONE_STATE)

    fun fullScreenIntent(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return false
        return nm.canUseFullScreenIntent()
    }

    fun callScreeningRole(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        val rm = ctx.getSystemService(Context.ROLE_SERVICE) as? android.app.role.RoleManager ?: return false
        return rm.isRoleAvailable(android.app.role.RoleManager.ROLE_CALL_SCREENING) && rm.isRoleHeld(android.app.role.RoleManager.ROLE_CALL_SCREENING)
    }

    fun requestCallScreeningRole(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 29) try {
            val rm = ctx.getSystemService(Context.ROLE_SERVICE) as android.app.role.RoleManager
            if (rm.isRoleAvailable(android.app.role.RoleManager.ROLE_CALL_SCREENING))
                open(ctx, rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_CALL_SCREENING))
        } catch (_: Exception) { }
    }

    fun openFullScreenIntentSettings(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 34) {
            open(ctx, Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${ctx.packageName}")))
        } else {
            fix(ctx, "notifications")
        }
    }

    fun camera(ctx: Context): Boolean = granted(ctx, Manifest.permission.CAMERA)

    fun notifications(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT < 33) true
        else granted(ctx, Manifest.permission.POST_NOTIFICATIONS)

    fun overlay(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    fun accessibility(ctx: Context): Boolean {
        val expected = "${ctx.packageName}/${ai.nexa.personal.a11y.NexaAccessibilityService::class.java.name}"
        val enabled = Settings.Secure.getString(
            ctx.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun notificationAccess(ctx: Context): Boolean {
        val enabled = Settings.Secure.getString(
            ctx.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return enabled.split(':').any { it.contains(ctx.packageName) }
    }

    fun batteryExempt(ctx: Context): Boolean {
        val power = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return power.isIgnoringBatteryOptimizations(ctx.packageName)
    }


    /** One row per line on the Self Test screen. Runtime rows are requested by the UI. */
    data class Item(val id: String, val label: String, val runtime: String?)

    fun items(): List<Item> = listOf(
        Item("overlay", "Display over other apps", null),
        Item("accessibility", "Accessibility", null),
        Item("mic", "Microphone", Manifest.permission.RECORD_AUDIO),
        Item("notifications", "Notifications", if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null),
        Item("battery", "Battery unrestricted", null),
        Item("notif_access", "Notification access", null),
        Item("phone", "Phone", Manifest.permission.CALL_PHONE),
        Item("calllog", "Call log", Manifest.permission.READ_CALL_LOG),
        Item("contacts", "Contacts", Manifest.permission.READ_CONTACTS),
        Item("sms", "SMS", Manifest.permission.READ_SMS),
        Item("camera", "Camera", Manifest.permission.CAMERA),
        Item("exact", "Alarms & reminders", null),
        Item("dnd", "Do Not Disturb access", null)
    )

    fun allowed(ctx: Context, id: String): Boolean = when (id) {
        "overlay" -> overlay(ctx)
        "accessibility" -> accessibility(ctx)
        "mic" -> mic(ctx)
        "notifications" -> notifications(ctx)
        "battery" -> batteryExempt(ctx)
        "notif_access" -> notificationAccess(ctx)
        "phone" -> phone(ctx)
        "phone_state" -> phoneState(ctx)
        "calllog" -> granted(ctx, Manifest.permission.READ_CALL_LOG)
        "contacts" -> contacts(ctx)
        "sms" -> granted(ctx, Manifest.permission.READ_SMS) && granted(ctx, Manifest.permission.SEND_SMS)
        "camera" -> camera(ctx)
        "exact" -> exactAlarms(ctx)
        "dnd" -> dnd(ctx)
        else -> false
    }

    fun allowedCount(ctx: Context): Int = items().count { allowed(ctx, it.id) }

    fun exactAlarms(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager ?: return false
        return am.canScheduleExactAlarms()
    }

    fun dnd(ctx: Context): Boolean {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return false
        return nm.isNotificationPolicyAccessGranted
    }

    /** Opens the exact system screen that grants this row. Runtime rows fall back to app info. */
    fun fix(ctx: Context, id: String) {
        val intent = when (id) {
            "overlay" -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
            "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            "battery" -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            "notif_access" -> Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
            "exact" -> if (Build.VERSION.SDK_INT >= 31)
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))
            else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            "dnd" -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            "notifications" -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
        }
        open(ctx, intent)
    }

    private fun granted(ctx: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

    fun openOverlay(ctx: Context) = open(ctx, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))

    fun openAccessibility(ctx: Context) = open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    fun openNotificationAccess(ctx: Context) = open(ctx, Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))

    fun openBattery(ctx: Context) = open(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))

    fun openAppInfo(ctx: Context) = open(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))

    private fun open(ctx: Context, intent: Intent) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        } catch (_: Exception) {
        }
    }
}
