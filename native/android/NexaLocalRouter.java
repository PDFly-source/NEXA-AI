package __PACKAGE__;

import android.app.AlarmManager;
import android.app.SearchManager;
import android.content.Context;
import android.content.Intent;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.util.Log;

import java.util.Calendar;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phone actions that must work with the WebView closed.
 *
 * The shell already has a JavaScript intent router, but a cold background wake has no page to
 * run it. Everything here is a real Android intent or a real hardware call: nothing is faked,
 * and anything the phone refuses (no camera flash, no alarm permission) is reported back so the
 * service can say why instead of pretending it worked.
 */
public final class NexaLocalRouter {

    private static final String TAG = "NexaRouter";

    /** handled=false means "not a local phone action, send it to the AI". */
    public static final class Result {
        public final boolean handled;
        public final String reply;
        public final boolean error;

        Result(boolean handled, String reply, boolean error) {
            this.handled = handled;
            this.reply = reply;
            this.error = error;
        }

        static Result ok(String reply) { return new Result(true, reply, false); }
        static Result fail(String reply) { return new Result(true, reply, true); }
        static Result pass() { return new Result(false, "", false); }
    }

    private static final Pattern NUMBER = Pattern.compile("(\\d{1,4})");

    private NexaLocalRouter() {}

    public static Result route(Context ctx, String raw) {
        if (raw == null) return Result.pass();
        String text = raw.toLowerCase(Locale.US).trim();
        if (text.isEmpty()) return Result.pass();
        try {
            if (matches(text, "stop", "cancel", "chup", "band karo", "ruko")) {
                return Result.ok("Theek hai.");
            }
            Result torch = torch(ctx, text);
            if (torch != null) return torch;
            Result alarm = alarm(ctx, text);
            if (alarm != null) return alarm;
            Result timer = timer(ctx, text);
            if (timer != null) return timer;
            Result volume = volume(ctx, text);
            if (volume != null) return volume;
            Result call = call(ctx, text);
            if (call != null) return call;
            Result settings = settings(ctx, text);
            if (settings != null) return settings;
            Result app = app(ctx, text);
            if (app != null) return app;
        } catch (Exception e) {
            Log.w(TAG, "route failed: " + e);
            return Result.fail("Woh kaam nahi ho paya.");
        }
        return Result.pass();
    }

    private static boolean matches(String text, String... words) {
        for (String word : words) {
            if (text.contains(word)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ torch
    private static Result torch(Context ctx, String text) {
        boolean on = matches(text, "torch on", "flashlight on", "light on", "torch chalu", "flash chalu");
        boolean off = matches(text, "torch off", "flashlight off", "light off", "torch band", "flash band");
        if (!on && !off) return null;
        if (!matches(text, "torch", "flashlight", "flash", "light")) return null;
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            String id = cm.getCameraIdList()[0];
            cm.setTorchMode(id, on);
            return Result.ok(on ? "Torch on." : "Torch off.");
        } catch (Exception e) {
            return Result.fail("Is phone par torch control nahi mila.");
        }
    }

    // ------------------------------------------------------------------ alarm
    private static Result alarm(Context ctx, String text) {
        if (!matches(text, "alarm")) return null;
        if (matches(text, "cancel", "band", "hatao", "delete")) {
            try {
                Intent i = new Intent(AlarmClock.ACTION_DISMISS_ALARM);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return Result.ok("Alarm band kar diya.");
            } catch (Exception e) {
                return Result.fail("Alarm band nahi ho paya.");
            }
        }
        int hour = -1, minute = 0;
        Matcher m = Pattern.compile("(\\d{1,2})[:.]?(\\d{2})?").matcher(text);
        if (m.find()) {
            hour = parseInt(m.group(1), -1);
            if (m.group(2) != null) minute = parseInt(m.group(2), 0);
        }
        boolean pm = matches(text, "pm", "shaam", "sham", "raat");
        boolean am = matches(text, "am", "subah", "saver");
        if (hour >= 0) {
            if (pm && hour < 12) hour += 12;
            if (am && hour == 12) hour = 0;
        }
        if (hour < 0 || hour > 23) return Result.fail("Alarm ka time samajh nahi aaya.");
        try {
            Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return Result.ok(String.format(Locale.US, "Alarm %02d:%02d par set ho gaya.", hour, minute));
        } catch (Exception e) {
            return Result.fail("Alarm set nahi ho paya.");
        }
    }

    // ------------------------------------------------------------------ timer
    private static Result timer(Context ctx, String text) {
        if (!matches(text, "timer", "countdown")) return null;
        Matcher m = NUMBER.matcher(text);
        int value = m.find() ? parseInt(m.group(1), 0) : 0;
        if (value <= 0) return Result.fail("Kitne minute ka timer?");
        int seconds = value;
        if (matches(text, "minute", "min", "mint")) seconds = value * 60;
        else if (matches(text, "hour", "ghanta")) seconds = value * 3600;
        try {
            Intent i = new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return Result.ok("Timer set ho gaya.");
        } catch (Exception e) {
            return Result.fail("Timer set nahi ho paya.");
        }
    }

    // ------------------------------------------------------------------ volume
    private static Result volume(Context ctx, String text) {
        if (!matches(text, "volume", "awaaz", "sound", "mute", "silent")) return null;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return Result.fail("Volume control nahi mila.");
            if (matches(text, "mute", "silent", "band karo awaaz")) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
                return Result.ok("Mute kar diya.");
            }
            if (matches(text, "unmute", "chalu")) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
                return Result.ok("Sound on.");
            }
            boolean up = matches(text, "up", "badhao", "increase", "zyada");
            boolean down = matches(text, "down", "kam", "decrease", "ghata");
            if (up) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0);
                return Result.ok("Volume badha diya.");
            }
            if (down) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0);
                return Result.ok("Volume kam kar diya.");
            }
            if (matches(text, "full", "max", "poora")) {
                int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                am.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0);
                return Result.ok("Volume full.");
            }
        } catch (Exception e) {
            return Result.fail("Volume change nahi ho paya.");
        }
        return Result.pass();
    }

    // ------------------------------------------------------------------ call / dial
    private static Result call(Context ctx, String text) {
        if (!matches(text, "call ", "phone karo", "dial")) return null;
        Matcher m = Pattern.compile("(\\+?\\d[\\d ]{6,})").matcher(text);
        if (!m.find()) return Result.fail("Number samajh nahi aaya.");
        String number = m.group(1).replace(" ", "");
        try {
            Intent i = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return Result.ok("Dialer khol diya.");
        } catch (Exception e) {
            return Result.fail("Call nahi kar paya.");
        }
    }

    // ------------------------------------------------------------------ settings screens
    private static Result settings(Context ctx, String text) {
        String action = null;
        String said = null;
        if (matches(text, "wifi", "wi-fi")) { action = Settings.ACTION_WIFI_SETTINGS; said = "Wi-Fi"; }
        else if (matches(text, "bluetooth")) { action = Settings.ACTION_BLUETOOTH_SETTINGS; said = "Bluetooth"; }
        else if (matches(text, "battery")) { action = Settings.ACTION_BATTERY_SAVER_SETTINGS; said = "Battery"; }
        else if (matches(text, "location", "gps")) { action = Settings.ACTION_LOCATION_SOURCE_SETTINGS; said = "Location"; }
        else if (matches(text, "settings", "setting")) { action = Settings.ACTION_SETTINGS; said = "Settings"; }
        if (action == null) return null;
        if (!matches(text, "kholo", "open", "jaao", "dikhao", "launch")) return null;
        try {
            Intent i = new Intent(action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return Result.ok(said + " settings khol diye.");
        } catch (Exception e) {
            return Result.fail(said + " settings nahi khul payi.");
        }
    }

    // ------------------------------------------------------------------ apps
    private static final String[][] APPS = {
        {"youtube", "com.google.android.youtube"},
        {"instagram", "com.instagram.android"},
        {"whatsapp", "com.whatsapp"},
        {"telegram", "org.telegram.messenger"},
        {"facebook", "com.facebook.katana"},
        {"spotify", "com.spotify.music"},
        {"chrome", "com.android.chrome"},
        {"gmail", "com.google.android.gm"},
        {"maps", "com.google.android.apps.maps"},
        {"camera", "com.android.camera"},
        {"play store", "com.android.vending"},
        {"settings", "com.android.settings"},
    };

    private static Result app(Context ctx, String text) {
        if (!matches(text, "kholo", "open", "launch", "chalu karo", "start")) return null;
        for (String[] entry : APPS) {
            if (!text.contains(entry[0])) continue;
            Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(entry[1]);
            if (launch == null) {
                // Not installed: search the store instead of claiming it opened.
                try {
                    Intent store = new Intent(Intent.ACTION_VIEW,
                        Uri.parse("market://search?q=" + Uri.encode(entry[0])));
                    store.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(store);
                    return Result.fail(cap(entry[0]) + " install nahi hai, Play Store khol diya.");
                } catch (Exception e) {
                    return Result.fail(cap(entry[0]) + " is phone par nahi hai.");
                }
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                ctx.startActivity(launch);
                return Result.ok(cap(entry[0]) + " open kar diya.");
            } catch (Exception e) {
                return Result.fail(cap(entry[0]) + " open nahi ho paya.");
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ helpers
    public static String searchUrl(Context ctx, String query) {
        try {
            Intent i = new Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return "Search khol diya.";
        } catch (Exception e) {
            return "Search nahi khul paya.";
        }
    }

    private static String cap(String s) {
        if (s.isEmpty()) return s;
        return s.substring(0, 1).toUpperCase(Locale.US) + s.substring(1);
    }

    private static int parseInt(String s, int fallback) {
        try { return Integer.parseInt(s); } catch (Exception e) { return fallback; }
    }

    /** Used by the service for "what time is it" style questions without waking the AI. */
    public static String clock() {
        Calendar c = Calendar.getInstance();
        return String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }
}
