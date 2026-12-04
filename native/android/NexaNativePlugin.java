package ai.nexa.personal;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Native bridge for the NEXA voice shell.
 * Opens the Android permission screens the in-app setup sheets point at and
 * reports back whether each permission is currently granted.
 */
@CapacitorPlugin(name = "NexaNative")
public class NexaNativePlugin extends Plugin {

    private void open(String action, Uri data) {
        try {
            Context ctx = getContext();
            Intent intent = new Intent(action);
            if (data != null) intent.setData(data);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
        } catch (Exception ignored) {
        }
    }

    private Uri pkgUri() {
        return Uri.parse("package:" + getContext().getPackageName());
    }

    @PluginMethod
    public void openAccessibilitySettings(PluginCall call) {
        open(Settings.ACTION_ACCESSIBILITY_SETTINGS, null);
        call.resolve();
    }

    @PluginMethod
    public void openOverlaySettings(PluginCall call) {
        open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri());
        call.resolve();
    }

    @PluginMethod
    public void openNotificationSettings(PluginCall call) {
        open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, null);
        call.resolve();
    }

    @PluginMethod
    public void openAppInfo(PluginCall call) {
        open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri());
        call.resolve();
    }

    @PluginMethod
    public void openBatterySettings(PluginCall call) {
        open(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, null);
        call.resolve();
    }

    @PluginMethod
    public void requestNotifications(PluginCall call) {
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                String perm = "android.permission.POST_NOTIFICATIONS";
                if (getActivity().checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
                    getActivity().requestPermissions(new String[] { perm }, 7711);
                }
            } else {
                open(Settings.ACTION_APP_NOTIFICATION_SETTINGS, null);
            }
        } catch (Exception ignored) {
        }
        call.resolve();
    }

    @PluginMethod
    public void getPermissionStates(PluginCall call) {
        Context ctx = getContext();
        JSObject result = new JSObject();
        result.put("accessibility", isAccessibilityOn(ctx));
        try {
            result.put("overlay", Settings.canDrawOverlays(ctx));
        } catch (Exception e) {
            result.put("overlay", false);
        }
        boolean notifications = true;
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                notifications = nm.areNotificationsEnabled();
            }
        } catch (Exception ignored) {
        }
        result.put("notifications", notifications);
        boolean battery = true;
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if (pm != null) battery = pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        } catch (Exception ignored) {
        }
        result.put("battery", battery);
        result.put("listener", isNotificationListenerOn(ctx));
        call.resolve(result);
    }

    /** Keeps the native window chrome in step with the orb colour theme. */
    @PluginMethod
    public void setTheme(PluginCall call) {
        String primary = call.getString("primary", "#a855f7");
        String accent = call.getString("accent", primary);
        try {
            final int statusColor = android.graphics.Color.parseColor(primary);
            final int navColor = android.graphics.Color.parseColor(accent);
            getActivity().runOnUiThread(new Runnable() {
                public void run() {
                    try {
                        android.view.Window window = getActivity().getWindow();
                        window.setStatusBarColor(statusColor);
                        window.setNavigationBarColor(navColor);
                    } catch (Exception ignored) {
                    }
                }
            });
        } catch (Exception ignored) {
        }
        call.resolve();
    }

    private boolean isAccessibilityOn(Context ctx) {
        try {
            String enabled = Settings.Secure.getString(
                ctx.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            );
            if (enabled == null) return false;
            return enabled.toLowerCase().contains(ctx.getPackageName().toLowerCase());
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isNotificationListenerOn(Context ctx) {
        try {
            String enabled = Settings.Secure.getString(
                ctx.getContentResolver(),
                "enabled_notification_listeners"
            );
            if (enabled == null) return false;
            return enabled.toLowerCase().contains(ctx.getPackageName().toLowerCase());
        } catch (Exception e) {
            return false;
        }
    }
}
