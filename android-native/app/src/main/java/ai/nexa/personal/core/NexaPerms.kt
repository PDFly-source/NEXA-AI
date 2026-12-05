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
