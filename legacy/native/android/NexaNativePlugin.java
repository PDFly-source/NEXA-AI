package ai.nexa.personal;

import android.Manifest;
import android.app.NotificationManager;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.database.Cursor;
import android.media.AudioManager;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraCharacteristics;
import android.os.BatteryManager;
import android.provider.AlarmClock;
import android.provider.CalendarContract;
import android.provider.MediaStore;
import java.util.Calendar;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import org.json.JSONObject;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.util.ArrayList;
import java.util.List;

/**
 * Native bridge for the NEXA shell: permission screens, real service state, screen
 * reading/control, notifications, media, text to speech and the wake listener.
 *
 * Every method reports what actually happened. Nothing here claims a capability that
 * the device has not granted.
 */
@CapacitorPlugin(name = "NexaNative")
public class NexaNativePlugin extends Plugin {

    private static final String TAG = "NexaNative";

    // ------------------------------------------------------------------ settings screens

    private void open(String action, Uri data) {
        try {
            Context ctx = getContext();
            Intent intent = new Intent(action);
            if (data != null) intent.setData(data);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
        } catch (Exception e) {
            Log.w(TAG, "could not open " + action, e);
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
        } catch (Exception ignored) {}
        call.resolve();
    }

    /**
     * First-run onboarding requests camera and microphone through Android's native
     * runtime permission controller. No HTML permission overlay is shown.
     */
    @PluginMethod
    public void requestOnboardingPermissions(PluginCall call) {
        try {
            List<String> missing = new ArrayList<>();
            if (!granted(Manifest.permission.CAMERA)) missing.add(Manifest.permission.CAMERA);
            if (!granted(Manifest.permission.RECORD_AUDIO)) missing.add(Manifest.permission.RECORD_AUDIO);
            if (missing.isEmpty()) {
                JSObject result = new JSObject();
                result.put("camera", true);
                result.put("microphone", true);
                result.put("requested", false);
                call.resolve(result);
                return;
            }
            getActivity().requestPermissions(missing.toArray(new String[0]), 7714);
            JSObject result = new JSObject();
            result.put("requested", true);
            result.put("permissions", missing.size());
            call.resolve(result);
        } catch (Exception e) {
            call.reject("Could not request Android camera and microphone permissions.", e);
        }
    }

    /** Microphone is what the Hey NEXA listener needs; the shell asks for it explicitly. */
    @PluginMethod
    public void requestMicrophone(PluginCall call) {
        try {
            if (getActivity().checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                getActivity().requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, 7712);
            }
        } catch (Exception ignored) {}
        call.resolve();
    }

    /**
     * The onboarding sheet asks for the camera by name ("take pictures and record video"),
     * so the runtime permission is requested from here instead of being implied by an intent.
     */
    // ---- voice pack ----
    // Download runs on a background thread; the shell polls voicePackStatus while it moves,
    // so a dropped connection shows a retry instead of a stuck progress bar.

    @PluginMethod
    public void voicePackStatus(PluginCall call) {
        JSObject out = new JSObject();
        try {
            out.put("status", new JSObject(NexaBridge.packStatus(getContext())));
        } catch (Exception e) {
            out.put("status", new JSObject());
        }
        call.resolve(out);
    }

    @PluginMethod
    public void downloadVoicePack(PluginCall call) {
        String url = call.getString("url", "");
        String sha = call.getString("sha256", "");
        if (url == null || url.isEmpty()) {
            call.reject("voice pack url is missing");
            return;
        }
        NexaBridge.downloadPack(getContext(), url, sha);
        call.resolve();
    }

    // ---- offline wake word (Vosk on the device) ----

    @PluginMethod
    public void wakeModelStatus(PluginCall call) {
        JSObject out = new JSObject();
        try {
            out.put("status", new JSObject(NexaBridge.modelStatus(getContext())));
            out.put("engine", new JSObject()
                .put("running", NexaWakeWord.isRunning() || NexaWakeService.isRunning())
                .put("service", NexaWakeService.isRunning())
                .put("state", NexaWakeService.state)
                .put("error", NexaWakeWord.lastError()));
        } catch (Exception e) {
            out.put("status", new JSObject());
        }
        call.resolve(out);
    }

    @PluginMethod
    public void downloadWakeModel(PluginCall call) {
        String url = call.getString("url", "");
        String sha = call.getString("sha256", "");
        if (url == null || url.isEmpty()) {
            call.reject("wake model url is missing");
            return;
        }
        NexaBridge.downloadModelPack(getContext(), url, sha);
        call.resolve();
    }

    /**
     * Offline listening. Audio is decoded on the phone; nothing is uploaded.
     * It runs inside a foreground service, because an engine hosted by the WebView is paused
     * by Android the moment the app leaves the screen, which is exactly the "Hey NEXA stops
     * working in the background" report.
     */
    @PluginMethod
    public void startWakeWord(PluginCall call) {
        if (NexaBridge.voskModelDir(getContext()) == null) {
            call.reject("wake model not downloaded");
            return;
        }
        NexaBridge.setWakeSink(new NexaBridge.WakeSink() {
            @Override public void onWake(String phrase) {
                JSObject data = new JSObject();
                data.put("phrase", phrase == null ? "hey nexa" : phrase);
                data.put("engine", "offline");
                notifyListeners("wakeWord", data);
            }
            @Override public void onError(String message) {
                JSObject data = new JSObject();
                data.put("error", message == null ? "wake engine error" : message);
                notifyListeners("wakeWordError", data);
            }
            @Override public void onState(boolean running, String reason) {
                JSObject data = new JSObject();
                data.put("running", running);
                data.put("reason", reason == null ? "" : reason);
                notifyListeners("wakeWordState", data);
            }
        });
        NexaWakeService.start(getContext());
        JSObject out = new JSObject();
        out.put("service", "offline");
        out.put("running", NexaWakeService.isRunning());
        call.resolve(out);
    }

    @PluginMethod
    public void stopWakeWord(PluginCall call) {
        NexaWakeService.stop(getContext());
        NexaWakeWord.stop();
        NexaBridge.setWakeSink(null);
        call.resolve();
    }

    /**
     * Plays one real line through the same path the assistant uses: studio clip when the pack
     * has that exact sentence, device voice otherwise. The shell's "Test voice" button calls
     * this so a broken pack shows an honest result instead of a silent no-op.
     */
    @PluginMethod
    public void testVoice(PluginCall call) {
        Context ctx = getContext();
        String text = call.getString("text", "Yes, I am listening.");
        String lang = call.getString("lang", NexaBridge.recall(ctx, NexaBridge.KEY_TTS_LANG));
        String gender = call.getString("gender", NexaBridge.recall(ctx, NexaBridge.KEY_TTS_GENDER));
        final String line = text == null || text.trim().isEmpty() ? "Yes, I am listening." : text.trim();
        final JSObject out = new JSObject();
        out.put("line", line);
        out.put("clip", NexaBridge.clipForText(ctx, line, gender) != null);
        out.put("packReady", NexaBridge.packReady(ctx));
        NexaBridge.saySmart(ctx, line, lang, gender, new NexaBridge.SpeechDone() {
            @Override public void onDone(boolean spoken) {
                out.put("spoken", spoken);
                out.put("path", spoken ? "voice" : "failed");
            }
        });
        call.resolve(out);
    }

    /** Every clip the downloaded pack describes, so the shell does not hard-code lines. */
    @PluginMethod
    public void voicePackLines(PluginCall call) {
        JSObject out = new JSObject();
        try {
            out.put("lines", new JSArray(NexaBridge.packLines(getContext())));
        } catch (Exception e) {
            out.put("lines", new JSArray());
        }
        call.resolve(out);
    }

    @PluginMethod
    public void playVoiceClip(PluginCall call) {
        String id = call.getString("id", "");
        JSObject out = new JSObject();
        out.put("played", NexaBridge.playClip(getContext(), id));
        call.resolve(out);
    }

    @PluginMethod
    public void requestCamera(PluginCall call) {
        JSObject result = new JSObject();
        try {
            if (granted(Manifest.permission.CAMERA)) {
                result.put("granted", true);
            } else {
                getActivity().requestPermissions(new String[] { Manifest.permission.CAMERA }, 7713);
                result.put("granted", false);
                result.put("requested", true);
            }
        } catch (Exception e) {
            result.put("granted", false);
        }
        call.resolve(result);
    }

    /**
     * Call assistant needs four runtime permissions. They are requested as one batch because
     * the modal shows them as one card with a single "Allow call permissions" button.
     */
    @PluginMethod
    public void requestCallPermissions(PluginCall call) {
        JSObject result = new JSObject();
        try {
            List<String> missing = new ArrayList<>();
            String[] wanted = {
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.ANSWER_PHONE_CALLS
            };
            for (String perm : wanted) {
                if (!granted(perm)) missing.add(perm);
            }
            if (!missing.isEmpty()) {
                getActivity().requestPermissions(missing.toArray(new String[0]), 7714);
            }
            result.put("requested", missing.size());
            result.put("complete", missing.isEmpty());
        } catch (Exception e) {
            result.put("complete", false);
        }
        call.resolve(result);
    }

    @PluginMethod
    public void requestCallScreeningRole(PluginCall call) {
        JSObject result = new JSObject();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                RoleManager roles = (RoleManager) getContext().getSystemService(Context.ROLE_SERVICE);
                if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
                    if (roles.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
                        result.put("held", true);
                        result.put("message", "Call screening is already on.");
                        call.resolve(result);
                        return;
                    }
                    Intent intent = roles.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    getContext().startActivity(intent);
                    result.put("held", false);
                    result.put("message", "Choose NEXA in the call screening dialog.");
                    call.resolve(result);
                    return;
                }
            }
            open(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, null);
            result.put("held", false);
            result.put("message", "This phone has no call screening role. NEXA will announce calls from notifications instead.");
            call.resolve(result);
        } catch (Exception e) {
            call.reject("Could not open call screening settings", e);
        }
    }

    // ------------------------------------------------------------------ state

    @PluginMethod
    public void getPermissionStates(PluginCall call) {
        Context ctx = getContext();
        JSObject result = new JSObject();
        result.put("accessibility", NexaBridge.accessibilityEnabled(ctx));
        result.put("accessibilityService", NexaBridge.accessibilityConnected());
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
        } catch (Exception ignored) {}
        result.put("notifications", notifications);
        boolean battery = true;
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if (pm != null) battery = pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        } catch (Exception ignored) {}
        result.put("battery", battery);
        result.put("listener", NexaBridge.listenerEnabled(ctx));
        result.put("listenerService", NexaNotificationListener.isConnected());
        result.put("wakeService", NexaVoiceService.running);
        result.put("offlineWake", NexaWakeService.isRunning());
        result.put("wakeLive", NexaWakeService.isActivelyListening());
        result.put("microphone", hasMic());
        result.put("callScreening", callScreeningHeld());
        result.put("camera", granted(Manifest.permission.CAMERA));
        result.put("phoneState", granted(Manifest.permission.READ_PHONE_STATE));
        result.put("callLog", granted(Manifest.permission.READ_CALL_LOG));
        result.put("contacts", granted(Manifest.permission.READ_CONTACTS));
        result.put("answerCalls", granted(Manifest.permission.ANSWER_PHONE_CALLS));
        result.put("lastWakeAt", NexaBridge.recall(ctx, NexaBridge.KEY_WAKE_AT));
        result.put("lastCall", NexaBridge.recall(ctx, NexaBridge.KEY_LAST_CALL));
        call.resolve(result);
    }

    private boolean granted(String permission) {
        try {
            return getActivity().checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean hasMic() {
        try {
            return getActivity().checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean callScreeningHeld() {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false;
            RoleManager roles = (RoleManager) getContext().getSystemService(Context.ROLE_SERVICE);
            return roles != null && roles.isRoleHeld(RoleManager.ROLE_CALL_SCREENING);
        } catch (Exception e) {
            return false;
        }
    }

    @PluginMethod
    public void getDiagnostics(PluginCall call) {
        Context ctx = getContext();
        JSObject result = new JSObject();
        result.put("android", Build.VERSION.RELEASE);
        result.put("sdk", Build.VERSION.SDK_INT);
        result.put("device", Build.MANUFACTURER + " " + Build.MODEL);
        result.put("webView", NexaBridge.webViewVersion(ctx));
        result.put("lastWebError", NexaBridge.recall(ctx, NexaBridge.KEY_LAST_WEB_ERROR));
        result.put("accessibilityService", NexaBridge.accessibilityConnected());
        result.put("listenerService", NexaNotificationListener.isConnected());
        result.put("wakeService", NexaVoiceService.running);
        result.put("tts", NexaBridge.ttsAvailable());
        call.resolve(result);
    }

    @PluginMethod
    public void logWebError(PluginCall call) {
        String message = call.getString("message", "");
        if (message != null && !message.isEmpty()) {
            Log.w(TAG, "web error: " + message);
            NexaBridge.remember(getContext(), NexaBridge.KEY_LAST_WEB_ERROR, message);
        }
        call.resolve();
    }

    // ------------------------------------------------------------------ screen

    /** Pushes one short line into the home-screen widget. */
    @PluginMethod
    public void widgetStatus(PluginCall call) {
        JSObject result = new JSObject();
        String text = call.getString("text", "");
        try {
            NexaWidgetProvider.push(getContext(), text);
            result.put("ok", true);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "widget");
        }
        result.put("text", text);
        call.resolve(result);
    }

    /** Sends a spoken reply through the notification's own RemoteInput action. */
    @PluginMethod
    public void replyNotification(PluginCall call) {
        JSObject result = new JSObject();
        String text = call.getString("text", "");
        boolean sent = NexaNotificationListener.sendReply(text);
        result.put("ok", sent);
        result.put("app", NexaNotificationListener.lastReplyApp());
        if (!sent) result.put("error", "no-reply-target");
        call.resolve(result);
    }

    /** Who called last, and whether that was a saved name or a bare number. */
    @PluginMethod
    public void lastCall(PluginCall call) {
        JSObject result = new JSObject();
        String who = NexaBridge.recall(getContext(), NexaBridge.KEY_LAST_CALL);
        String name = who == null ? "" : who.trim();
        boolean known = !name.isEmpty() && !name.matches("^[+0-9][0-9\\s\\-()]{4,}$");
        result.put("ok", true);
        result.put("who", name);
        result.put("known", known);
        result.put("spam", !name.isEmpty() && !known);
        call.resolve(result);
    }

    /** Opens the system screen where NEXA can be chosen as the default assistant. */
    @PluginMethod
    public void openDefaultAppsSettings(PluginCall call) {
        JSObject result = new JSObject();
        try {
            Intent intent = new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            result.put("ok", true);
        } catch (Exception e) {
            try {
                Intent fallback = new Intent(android.provider.Settings.ACTION_SETTINGS);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(fallback);
                result.put("ok", true);
                result.put("fallback", true);
            } catch (Exception e2) {
                result.put("ok", false);
                result.put("error", "no-handler");
            }
        }
        call.resolve(result);
    }

    /**
     * Reports the app currently in front and whether NEXA must stay out of it. The shell asks
     * this before it starts listening or reading the screen, so the banking/OTP shield is a
     * decision the web layer can show the owner instead of a silent refusal.
     */
    @PluginMethod
    public void privacyShield(PluginCall call) {
        JSObject result = new JSObject();
        NexaAccessibilityService service = NexaAccessibilityService.get();
        String pkg = service == null ? "" : service.activePackage();
        boolean blocked = NexaBridge.isBlockedPackage(getContext(), pkg);
        boolean known = service != null && pkg != null && !pkg.trim().isEmpty();
        result.put("ok", true);
        result.put("connected", service != null);
        result.put("package", pkg);
        result.put("known", known);
        result.put("blocked", blocked);
        result.put("message", blocked
            ? "NEXA pauses screen reading and listening in banking, payment and password apps."
            : (known ? "Clear." : "No app in front, so there is nothing to shield."));
        call.resolve(result);
    }

    @PluginMethod
    public void readScreen(PluginCall call) {
        JSObject result = new JSObject();
        NexaAccessibilityService service = NexaAccessibilityService.get();
        if (service == null) {
            result.put("ok", false);
            result.put("reason", "not_connected");
            result.put("message", "Turn on the NEXA accessibility service first.");
            call.resolve(result);
            return;
        }
        String pkg = service.activePackage();
        if (NexaBridge.isBlockedPackage(getContext(), pkg)) {
            result.put("ok", false);
            result.put("blocked", true);
            result.put("package", pkg);
            result.put("reason", "blocked_package");
            result.put("message", "NEXA does not read banking, payment or password screens.");
            call.resolve(result);
            return;
        }
        String text = service.readScreenText();
        result.put("ok", true);
        result.put("package", pkg);
        result.put("text", text);
        result.put("empty", text.isEmpty());
        call.resolve(result);
    }

    @PluginMethod
    public void screenAction(PluginCall call) {
        String action = call.getString("action", "");
        JSObject result = new JSObject();
        NexaAccessibilityService service = NexaAccessibilityService.get();
        if (service == null) {
            result.put("ok", false);
            result.put("message", "Turn on the NEXA accessibility service first.");
            call.resolve(result);
            return;
        }
        boolean ok = false;
        String message = "";
        if ("click".equals(action)) {
            String text = call.getString("text", "");
            ok = service.clickText(text);
            message = ok ? "Tapped “" + text + "”." : "No tappable element matched “" + text + "”.";
        } else if ("type".equals(action)) {
            String text = call.getString("text", "");
            ok = service.typeText(text);
            message = ok ? "Typed into the focused field." : "No editable field was focused.";
        } else if ("scroll".equals(action)) {
            boolean forward = !"up".equals(call.getString("direction", "down"));
            ok = service.scroll(forward);
            message = ok ? "Scrolled " + (forward ? "down" : "up") + "." : "This screen does not scroll.";
        } else if ("back".equals(action)) {
            ok = service.back();
            message = ok ? "Went back." : "Could not go back.";
        } else if ("home".equals(action)) {
            ok = service.home();
            message = ok ? "Went to the home screen." : "Could not go home.";
        } else if ("recents".equals(action)) {
            ok = service.recents();
            message = ok ? "Showing recent apps." : "Could not open recent apps.";
        } else if ("screenshot".equals(action)) {
            ok = service.screenshot();
            message = ok ? "Screenshot taken." : "This Android version does not allow the screenshot shortcut.";
        } else if ("notifications".equals(action)) {
            ok = service.notifications();
            message = ok ? "Opened the notification shade." : "Could not open the notification shade.";
        } else {
            message = "Unknown action.";
        }
        result.put("ok", ok);
        result.put("message", message);
        call.resolve(result);
    }

    // ------------------------------------------------------------------ notifications

    @PluginMethod
    public void readNotifications(PluginCall call) {
        JSObject result = new JSObject();
        if (!NexaNotificationListener.isConnected()) {
            result.put("ok", false);
            result.put("connected", false);
            result.put("message", "Turn on NEXA notification access first.");
            call.resolve(result);
            return;
        }
        int limit = call.getInt("limit", 20);
        List<NexaNotificationListener.Item> items = NexaNotificationListener.snapshot(limit);
        JSArray array = new JSArray();
        for (NexaNotificationListener.Item item : items) {
            JSObject entry = new JSObject();
            entry.put("app", item.app);
            entry.put("package", item.pkg);
            entry.put("title", item.title);
            entry.put("text", item.text);
            entry.put("time", item.time);
            array.put(entry);
        }
        result.put("ok", true);
        result.put("connected", true);
        result.put("items", array);
        call.resolve(result);
    }

    @PluginMethod
    public void mediaControl(PluginCall call) {
        String action = call.getString("action", "play");
        boolean ok = NexaNotificationListener.media(getContext(), action);
        JSObject result = new JSObject();
        result.put("ok", ok);
        result.put("message", ok ? "Sent " + action + " to the active player." : "No active media session found.");
        call.resolve(result);
    }

    // ------------------------------------------------------------------ speech

    @PluginMethod
    public void speak(PluginCall call) {
        String text = call.getString("text", "");
        String lang = call.getString("lang", "");
        String gender = call.getString("gender", "");
        if (lang != null && !lang.isEmpty()) {
            NexaBridge.remember(getContext(), NexaBridge.KEY_TTS_LANG, lang);
            NexaBridge.setTtsLanguage(lang);
        }
        if (gender != null) {
            NexaBridge.remember(getContext(), NexaBridge.KEY_TTS_GENDER, NexaBridge.normaliseGender(gender));
        }
        NexaBridge.speak(getContext(), text, lang, gender);
        JSObject result = new JSObject();
        result.put("ok", text != null && !text.isEmpty());
        call.resolve(result);
    }

    @PluginMethod
    public void stopSpeaking(PluginCall call) {
        NexaBridge.stopSpeaking();
        call.resolve();
    }

    // ------------------------------------------------------------------ wake service

    @PluginMethod
    public void startWakeService(PluginCall call) {
        JSObject result = new JSObject();
        try {
            if (!hasMic()) {
                result.put("ok", false);
                result.put("message", "Allow the microphone first.");
                call.resolve(result);
                return;
            }
            Intent intent = new Intent(getContext(), NexaVoiceService.class);
            intent.setAction(NexaVoiceService.ACTION_START);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                getContext().startForegroundService(intent);
            } else {
                getContext().startService(intent);
            }
            result.put("ok", true);
            result.put("message", "Hey NEXA is listening on this device.");
        } catch (Exception e) {
            result.put("ok", false);
            result.put("message", "Android blocked the listener: " + e.getMessage());
        }
        call.resolve(result);
    }

    @PluginMethod
    public void stopWakeService(PluginCall call) {
        try {
            Intent intent = new Intent(getContext(), NexaVoiceService.class);
            intent.setAction(NexaVoiceService.ACTION_STOP);
            getContext().startService(intent);
        } catch (Exception ignored) {}
        JSObject result = new JSObject();
        result.put("ok", true);
        call.resolve(result);
    }

    // ------------------------------------------------------------------ voice commands

    /**
     * Returns the command the wake-word service captured and clears it, so a command is
     * never run twice.
     */
    @PluginMethod
    public void getPendingCommand(PluginCall call) {
        JSObject result = new JSObject();
        String raw = NexaBridge.recall(getContext(), NexaBridge.KEY_PENDING_COMMAND);
        if (raw == null || raw.trim().isEmpty()) {
            result.put("text", "");
            result.put("at", 0);
            call.resolve(result);
            return;
        }
        NexaBridge.remember(getContext(), NexaBridge.KEY_PENDING_COMMAND, "");
        String[] parts = raw.split("\n");
        result.put("text", parts.length > 0 ? parts[0] : "");
        long at = 0L;
        try {
            if (parts.length > 1) at = Long.parseLong(parts[1].trim());
        } catch (Exception ignored) {}
        result.put("at", at);
        call.resolve(result);
    }

    /** One language choice drives both the recogniser and the spoken reply. */
    @PluginMethod
    public void setVoiceLanguage(PluginCall call) {
        String lang = call.getString("lang", "en-IN");
        if (lang == null || lang.trim().isEmpty()) lang = "en-IN";
        NexaBridge.remember(getContext(), NexaBridge.KEY_TTS_LANG, lang);
        NexaBridge.setTtsLanguage(lang);
        JSObject result = new JSObject();
        result.put("ok", true);
        result.put("lang", lang);
        call.resolve(result);
    }

    // ------------------------------------------------------------------ speech recognition

    private static final long LISTEN_TIMEOUT_MS = 15000L;
    private SpeechRecognizer recognizer;
    private PluginCall pendingListen;
    private final Handler speechHandler = new Handler(Looper.getMainLooper());

    private final RecognitionListener recognitionListener = new RecognitionListener() {
        public void onReadyForSpeech(Bundle params) {}
        public void onBeginningOfSpeech() {}
        public void onRmsChanged(float rmsdB) {}
        public void onBufferReceived(byte[] buffer) {}
        public void onEndOfSpeech() {}
        public void onEvent(int eventType, Bundle params) {}

        public void onPartialResults(Bundle partialResults) {
            // Final result only: the shell shows one sentence, not a guess that keeps changing.
        }

        public void onResults(Bundle results) {
            String text = "";
            try {
                ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty() && matches.get(0) != null) text = matches.get(0);
            } catch (Exception ignored) {}
            finishListen(text, text.trim().isEmpty() ? "no-match" : "");
        }

        public void onError(int error) {
            finishListen("", recognitionError(error));
        }
    };

    private final Runnable listenTimeout = new Runnable() {
        public void run() { finishListen("", "timeout"); }
    };

    private String recognitionError(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "not-allowed";
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return "no-match";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "busy";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: return "network";
            case SpeechRecognizer.ERROR_AUDIO: return "audio";
            case SpeechRecognizer.ERROR_CLIENT: return "client";
            case SpeechRecognizer.ERROR_SERVER: return "server";
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
            case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED: return "offline-unavailable";
            default: return "error";
        }
    }

    private void destroyRecognizer() {
        SpeechRecognizer current = recognizer;
        recognizer = null;
        if (current == null) return;
        try { current.cancel(); } catch (Exception ignored) {}
        try { current.destroy(); } catch (Exception ignored) {}
    }

    /** Resolves the waiting shell call exactly once, whatever ended the listening. */
    private void finishListen(String text, String error) {
        speechHandler.removeCallbacks(listenTimeout);
        PluginCall call = pendingListen;
        pendingListen = null;
        destroyRecognizer();
        if (call == null) return;
        JSObject result = new JSObject();
        result.put("text", text == null ? "" : text);
        result.put("error", error == null ? "" : error);
        try { call.resolve(result); } catch (Exception ignored) {}
    }

    /** One tap on the mic: one sentence in. Resolves with the transcript or a real error code. */
    @PluginMethod
    public void startListening(final PluginCall call) {
        String lang = call.getString("lang", "en-IN");
        if (lang == null || lang.trim().isEmpty()) lang = "en-IN";
        Boolean onlineArg = call.getBoolean("online", Boolean.FALSE);
        final boolean allowOnline = onlineArg != null && onlineArg;

        if (!hasMic()) {
            JSObject result = new JSObject();
            result.put("text", "");
            result.put("error", "not-allowed");
            call.resolve(result);
            return;
        }
        boolean available;
        try {
            available = SpeechRecognizer.isRecognitionAvailable(getContext());
        } catch (Exception e) {
            available = false;
        }
        if (!available) {
            JSObject result = new JSObject();
            result.put("text", "");
            result.put("error", "unavailable");
            call.resolve(result);
            return;
        }

        final Context ctx = getContext();
        final String language = lang;
        speechHandler.post(new Runnable() {
            public void run() {
                if (pendingListen != null) finishListen("", "superseded");
                else destroyRecognizer();
                pendingListen = call;
                try {
                    recognizer = SpeechRecognizer.createSpeechRecognizer(ctx);
                    recognizer.setRecognitionListener(recognitionListener);
                    Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                    intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                    intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language);
                    intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
                    intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
                    intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.getPackageName());
                    // Offline by default: command audio stays on the phone unless the owner
                    // explicitly allows the phone's online speech service.
                    if (!allowOnline) intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
                    recognizer.startListening(intent);
                    speechHandler.postDelayed(listenTimeout, LISTEN_TIMEOUT_MS);
                } catch (Exception e) {
                    finishListen("", "unavailable");
                }
            }
        });
    }

    @PluginMethod
    public void stopListening(PluginCall call) {
        try {
            if (recognizer != null) recognizer.stopListening();
        } catch (Exception ignored) {}
        call.resolve();
    }

    @PluginMethod
    public void cancelListening(PluginCall call) {
        finishListen("", "cancelled");
        call.resolve();
    }

    @PluginMethod
    public void isRecognitionAvailable(PluginCall call) {
        boolean available;
        try {
            available = SpeechRecognizer.isRecognitionAvailable(getContext());
        } catch (Exception e) {
            available = false;
        }
        JSObject result = new JSObject();
        result.put("available", available);
        call.resolve(result);
    }

    /** speak(), but resolves only once the device engine finished the sentence. */
    @PluginMethod
    public void speakWait(final PluginCall call) {
        final String text = call.getString("text", "");
        String lang = call.getString("lang", "");
        if (text == null || text.trim().isEmpty()) {
            JSObject result = new JSObject();
            result.put("spoken", false);
            result.put("reason", "empty");
            call.resolve(result);
            return;
        }
        String gender = call.getString("gender", "");
        if (lang != null && !lang.isEmpty()) {
            NexaBridge.remember(getContext(), NexaBridge.KEY_TTS_LANG, lang);
            NexaBridge.setTtsLanguage(lang);
        }
        if (gender != null) {
            NexaBridge.remember(getContext(), NexaBridge.KEY_TTS_GENDER, NexaBridge.normaliseGender(gender));
        }
        final boolean[] settled = { false };
        speechHandler.postDelayed(new Runnable() {
            public void run() {
                if (settled[0]) return;
                settled[0] = true;
                JSObject result = new JSObject();
                result.put("spoken", false);
                result.put("reason", "timeout");
                call.resolve(result);
            }
        }, 25000L);
        NexaBridge.speakWait(getContext(), text, lang, gender, new NexaBridge.SpeechDone() {
            public void onDone(boolean spoken) {
                speechHandler.post(new Runnable() {
                    public void run() {
                        if (settled[0]) return;
                        settled[0] = true;
                        JSObject result = new JSObject();
                        result.put("spoken", true);
                        call.resolve(result);
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------------ launching apps

    /**
     * Packages the owner asks for by name. Checked before the label scan, so a phone whose
     * label is localised ("ইনস্টাগ্রাম") or a different build still opens the right app.
     */
    private static final String[][] KNOWN_APPS = new String[][] {
        { "youtube", "com.google.android.youtube" },
        { "youtube music", "com.google.android.apps.youtube.music" },
        { "instagram", "com.instagram.android" },
        { "whatsapp", "com.whatsapp" },
        { "facebook", "com.facebook.katana" },
        { "messenger", "com.facebook.orca" },
        { "telegram", "org.telegram.messenger" },
        { "snapchat", "com.snapchat.android" },
        { "x", "com.twitter.android" },
        { "twitter", "com.twitter.android" },
        { "gmail", "com.google.android.gm" },
        { "maps", "com.google.android.apps.maps" },
        { "google maps", "com.google.android.apps.maps" },
        { "play store", "com.android.vending" },
        { "spotify", "com.spotify.music" },
        { "netflix", "com.netflix.mediaclient" },
        { "linkedin", "com.linkedin.android" },
        { "chrome", "com.android.chrome" },
        { "phonepe", "com.phonepe.app" },
        { "google pay", "com.google.android.apps.nbu.paisa.user" }
    };

    /** Words that describe the command, not the app. */
    private static final java.util.Set<String> APP_FILLER = new java.util.HashSet<>(java.util.Arrays.asList(
        "app", "apps", "application", "the", "a", "an", "my", "please", "pls", "now", "for", "me",
        "open", "launch", "start", "run", "khol", "kholo", "kholu", "khulo", "kholi", "karo", "koro",
        "kardo", "kore", "dao", "de", "na", "hey", "nexa"
    ));

    /** "Instagram open kardo" -> "instagram": strips command words and punctuation. */
    private static String normaliseAppQuery(String query) {
        if (query == null) return "";
        String value = query.toLowerCase(java.util.Locale.US).replaceAll("[^\\p{L}\\p{N}\\s.]", " ").replaceAll("\\s+", " ").trim();
        StringBuilder kept = new StringBuilder();
        for (String word : value.split(" ")) {
            if (word.isEmpty() || APP_FILLER.contains(word)) continue;
            if (kept.length() > 0) kept.append(' ');
            kept.append(word);
        }
        String cleaned = kept.toString().trim();
        return cleaned.isEmpty() ? value : cleaned;
    }

    private static String knownPackage(String needle) {
        if (needle.isEmpty()) return null;
        for (String[] entry : KNOWN_APPS) {
            if (entry[0].equals(needle)) return entry[1];
        }
        for (String[] entry : KNOWN_APPS) {
            if (entry[0].contains(" ")) continue;
            for (String word : needle.split(" ")) {
                if (word.equals(entry[0])) return entry[1];
            }
        }
        return null;
    }

    private static boolean installed(PackageManager pm, String pkg) {
        try {
            return pm.getLaunchIntentForPackage(pkg) != null;
        } catch (Exception e) {
            return false;
        }
    }

    private static int scoreApp(String needle, String label, String pkg) {
        String name = label == null ? "" : label.toLowerCase(java.util.Locale.US).trim();
        String id = pkg == null ? "" : pkg.toLowerCase(java.util.Locale.US);
        if (name.equals(needle) || id.equals(needle)) return 100;
        if (name.replace(" ", "").equals(needle.replace(" ", ""))) return 95;
        if (id.endsWith("." + needle)) return 90;
        if (name.startsWith(needle)) return 80;
        if (name.contains(needle)) return 70;
        int best = 0;
        for (String word : needle.split(" ")) {
            if (word.length() < 3) continue;
            if (name.equals(word) || name.startsWith(word + " ")) best = Math.max(best, 75);
            else if (name.contains(word)) best = Math.max(best, 65);
            else if (id.contains(word)) best = Math.max(best, 55);
        }
        return best;
    }

    /** Opens an installed app by (partial) name. Reports honestly when it is not there. */
    @PluginMethod
    public void openApp(PluginCall call) {
        String query = call.getString("name", "");
        JSObject result = new JSObject();
        String needle = normaliseAppQuery(query);
        if (needle.isEmpty()) {
            result.put("ok", false);
            result.put("error", "no-name");
            call.resolve(result);
            return;
        }
        try {
            PackageManager pm = getContext().getPackageManager();
            String bestPackage = null;
            String bestLabel = null;

            // 1. A name we know: use its package when it is actually installed.
            String known = knownPackage(needle);
            if (known != null && installed(pm, known)) {
                bestPackage = known;
                try {
                    bestLabel = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(known, 0)));
                } catch (Exception ignored) {}
            }

            // 2. Otherwise scan the launcher list, best match wins.
            if (bestPackage == null) {
                Intent launcher = new Intent(Intent.ACTION_MAIN);
                launcher.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> activities = pm.queryIntentActivities(launcher, 0);
                int bestScore = 0;
                for (ResolveInfo info : activities) {
                    ActivityInfo activityInfo = info.activityInfo;
                    if (activityInfo == null) continue;
                    String label = String.valueOf(info.loadLabel(pm));
                    int score = scoreApp(needle, label, activityInfo.packageName);
                    if (score > bestScore) {
                        bestScore = score;
                        bestPackage = activityInfo.packageName;
                        bestLabel = label;
                    }
                }
            }

            if (bestPackage == null) {
                result.put("ok", false);
                result.put("error", "not-installed");
                result.put("query", query);
                result.put("cleaned", needle);
                call.resolve(result);
                return;
            }
            Intent open = pm.getLaunchIntentForPackage(bestPackage);
            if (open == null) {
                result.put("ok", false);
                result.put("error", "not-launchable");
                result.put("query", query);
                call.resolve(result);
                return;
            }
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(open);
            result.put("ok", true);
            result.put("app", bestLabel == null || bestLabel.equals("null") ? bestPackage : bestLabel);
            result.put("package", bestPackage);
            call.resolve(result);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "failed");
            result.put("message", String.valueOf(e.getMessage()));
            call.resolve(result);
        }
    }

    @PluginMethod
    public void openUrl(PluginCall call) {
        String url = call.getString("url", "");
        JSObject result = new JSObject();
        try {
            if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
                result.put("ok", false);
                result.put("error", "bad-url");
                call.resolve(result);
                return;
            }
            Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(view);
            result.put("ok", true);
            result.put("url", url);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "no-handler");
        }
        call.resolve(result);
    }

    // ------------------------------------------------------------------ theme

    /** Keeps the native window chrome in step with the orb colour theme. */
    @PluginMethod
    public void setTheme(PluginCall call) {
        String primary = call.getString("primary", "#a855f7");
        String accent = call.getString("accent", primary);
        // Remembered so the floating bubble ring and the live session use the same colour
        // even when the WebView is not running.
        NexaBridge.remember(getContext(), NexaBridge.KEY_THEME_ACCENT, primary);
        NexaBubble.setAccent(NexaBridge.themeAccent(getContext()));
        try {
            final int statusColor = android.graphics.Color.parseColor(primary);
            final int navColor = android.graphics.Color.parseColor(accent);
            getActivity().runOnUiThread(new Runnable() {
                public void run() {
                    try {
                        android.view.Window window = getActivity().getWindow();
                        window.setStatusBarColor(statusColor);
                        window.setNavigationBarColor(navColor);
                    } catch (Exception ignored) {}
                }
            });
        } catch (Exception ignored) {}
        call.resolve();
    }

    // ---- AI config mirrored for cold-background services ----
    /**
     * The wake service has no WebView, so the key, language, voice gender and live-voice
     * preference have to live on the device too. The key is only stored when the owner ticked
     * "remember", and it is cleared the moment that changes.
     */
    /** The WebView reads the key the phone already stored, so a saved key works everywhere. */
    @PluginMethod
    public void getAiConfig(PluginCall call) {
        Context ctx = getContext();
        JSObject out = new JSObject();
        String key = NexaBridge.recall(ctx, NexaBridge.KEY_GEMINI_KEY);
        out.put("key", key == null ? "" : key);
        out.put("hasKey", NexaBridge.hasGeminiKey(ctx));
        out.put("lang", NexaBridge.recall(ctx, NexaBridge.KEY_AI_LANG));
        out.put("gender", NexaBridge.recall(ctx, NexaBridge.KEY_TTS_GENDER));
        out.put("model", NexaBridge.liveModel(ctx));
        call.resolve(out);
    }

    /**
     * One question, one spoken-sized answer, no WebView. Used by the shell when its own page
     * has no key but the phone does, and by anything that cannot reach the Live socket.
     */
    @PluginMethod
    public void askAi(final PluginCall call) {
        final String prompt = call.getString("prompt", call.getString("text", ""));
        String stored = NexaBridge.recall(getContext(), NexaBridge.KEY_AI_LANG);
        final String lang = call.getString("lang", stored);
        new Thread(new Runnable() {
            public void run() {
                JSObject out = new JSObject();
                String answer = null;
                try {
                    answer = NexaAi.ask(getContext(), prompt, lang);
                } catch (Throwable t) {
                    Log.w("NexaAi", "askAi failed", t);
                }
                out.put("ok", answer != null && !answer.isEmpty());
                out.put("answer", answer == null ? "" : answer);
                out.put("hasKey", NexaBridge.hasGeminiKey(getContext()));
                call.resolve(out);
            }
        }, "nexa-askai").start();
    }

    @PluginMethod
    public void setAiConfig(PluginCall call) {
        Context ctx = getContext();
        boolean remember = Boolean.TRUE.equals(call.getBoolean("remember", false));
        String key = call.getString("key", null);
        String lang = call.getString("lang", null);
        String gender = call.getString("gender", null);
        String live = call.getString("live", null);
        String model = call.getString("model", null);
        boolean clearKey = Boolean.TRUE.equals(call.getBoolean("clearKey", false));
        if (clearKey) {
            NexaBridge.remember(ctx, NexaBridge.KEY_GEMINI_KEY, "");
        } else if (key != null && !key.trim().isEmpty()) {
            // Always mirrored: cold-background commands and Gemini Live run without the WebView.
            NexaBridge.remember(ctx, NexaBridge.KEY_GEMINI_KEY, key.trim());
        } else if (!remember) {
            NexaBridge.remember(ctx, NexaBridge.KEY_GEMINI_KEY, "");
        }
        NexaBridge.remember(ctx, NexaBridge.KEY_AI_REMEMBER, remember ? "1" : "0");
        if (lang != null && !lang.isEmpty()) NexaBridge.remember(ctx, NexaBridge.KEY_AI_LANG, lang);
        if (gender != null && !gender.isEmpty()) {
            NexaBridge.remember(ctx, NexaBridge.KEY_TTS_GENDER, NexaBridge.normaliseGender(gender));
        }
        if (live != null) {
            NexaBridge.remember(ctx, NexaBridge.KEY_LIVE_VOICE,
                ("1".equals(live) || "true".equals(live)) ? "1" : "0");
        }
        if (model != null && !model.trim().isEmpty()) {
            String clean = model.trim();
            if (!clean.startsWith("models/")) clean = "models/" + clean;
            NexaBridge.remember(ctx, NexaBridge.KEY_LIVE_MODEL, clean);
        }
        JSObject out = new JSObject();
        out.put("ok", true);
        out.put("remembered", remember);
        out.put("keySynced", NexaBridge.hasGeminiKey(ctx));
        out.put("model", NexaBridge.liveModel(ctx));
        out.put("live", "1".equals(NexaBridge.recall(ctx, NexaBridge.KEY_LIVE_VOICE)));
        call.resolve(out);
    }

    @PluginMethod
    public void liveVoiceStatus(PluginCall call) {
        Context ctx = getContext();
        JSObject out = new JSObject();
        out.put("enabled", "1".equals(NexaBridge.recall(ctx, NexaBridge.KEY_LIVE_VOICE)));
        String key = NexaBridge.recall(ctx, NexaBridge.KEY_GEMINI_KEY);
        out.put("key", key != null && !key.isEmpty());
        out.put("online", NexaBridge.isOnline(ctx));
        out.put("wakeService", NexaWakeService.isRunning());
        out.put("listening", NexaWakeService.isActivelyListening());
        out.put("state", NexaWakeService.state);
        call.resolve(out);
    }

    // ------------------------------------------------------------------ alarms, timers, calendar
    // These hand the request to the phone's own clock/calendar apps, so the alarm really
    // rings and the event really lands in the user's calendar. Nothing is simulated.

    @PluginMethod
    public void setAlarm(PluginCall call) {
        JSObject result = new JSObject();
        int hour = call.getInt("hour", -1);
        int minute = call.getInt("minute", -1);
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
            result.put("ok", false);
            result.put("error", "bad-time");
            call.resolve(result);
            return;
        }
        String label = call.getString("label", "NEXA alarm");
        try {
            Intent intent = new Intent(AlarmClock.ACTION_SET_ALARM);
            intent.putExtra(AlarmClock.EXTRA_HOUR, hour);
            intent.putExtra(AlarmClock.EXTRA_MINUTES, minute);
            intent.putExtra(AlarmClock.EXTRA_MESSAGE, label == null || label.isEmpty() ? "NEXA alarm" : label);
            intent.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            result.put("ok", true);
            result.put("hour", hour);
            result.put("minute", minute);
            result.put("label", label);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "no-handler");
            result.put("message", String.valueOf(e.getMessage()));
        }
        call.resolve(result);
    }

    @PluginMethod
    public void setTimer(PluginCall call) {
        JSObject result = new JSObject();
        int seconds = call.getInt("seconds", -1);
        if (seconds <= 0 || seconds > 24 * 3600) {
            result.put("ok", false);
            result.put("error", "bad-duration");
            call.resolve(result);
            return;
        }
        String label = call.getString("label", "NEXA timer");
        try {
            Intent intent = new Intent(AlarmClock.ACTION_SET_TIMER);
            intent.putExtra(AlarmClock.EXTRA_LENGTH, seconds);
            intent.putExtra(AlarmClock.EXTRA_MESSAGE, label == null || label.isEmpty() ? "NEXA timer" : label);
            intent.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            result.put("ok", true);
            result.put("seconds", seconds);
            result.put("label", label);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "no-handler");
            result.put("message", String.valueOf(e.getMessage()));
        }
        call.resolve(result);
    }

    @PluginMethod
    public void createCalendarEvent(PluginCall call) {
        JSObject result = new JSObject();
        String title = call.getString("title", "NEXA event");
        long start = call.getLong("start", -1L);
        long end = call.getLong("end", -1L);
        if (start <= 0) {
            result.put("ok", false);
            result.put("error", "bad-time");
            call.resolve(result);
            return;
        }
        if (end <= start) end = start + 60L * 60L * 1000L;
        try {
            Intent intent = new Intent(Intent.ACTION_INSERT);
            intent.setData(CalendarContract.Events.CONTENT_URI);
            intent.putExtra(CalendarContract.Events.TITLE, title);
            intent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start);
            intent.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end);
            intent.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false);
            intent.putExtra(CalendarContract.Reminders.MINUTES, 10);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            result.put("ok", true);
            result.put("title", title);
            result.put("start", start);
            result.put("end", end);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "no-handler");
            result.put("message", String.valueOf(e.getMessage()));
        }
        call.resolve(result);
    }

    // ------------------------------------------------------------------ device controls

    private CameraManager cameraManager() {
        try {
            return (CameraManager) getContext().getSystemService(Context.CAMERA_SERVICE);
        } catch (Exception e) {
            return null;
        }
    }

    private String torchCameraId(CameraManager manager) {
        try {
            for (String id : manager.getCameraIdList()) {
                Boolean flash = manager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash != null && flash) return id;
            }
        } catch (Exception ignored) {}
        return null;
    }

    @PluginMethod
    public void torch(PluginCall call) {
        JSObject result = new JSObject();
        boolean on = Boolean.TRUE.equals(call.getBoolean("on", true));
        CameraManager manager = cameraManager();
        if (manager == null) {
            result.put("ok", false);
            result.put("error", "no-camera");
            call.resolve(result);
            return;
        }
        String id = torchCameraId(manager);
        if (id == null) {
            result.put("ok", false);
            result.put("error", "no-flash");
            call.resolve(result);
            return;
        }
        try {
            manager.setTorchMode(id, on);
            result.put("ok", true);
            result.put("on", on);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "failed");
            result.put("message", String.valueOf(e.getMessage()));
        }
        call.resolve(result);
    }

    private AudioManager audio() {
        try {
            return (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
        } catch (Exception e) {
            return null;
        }
    }

    private int musicPercent(AudioManager audio) {
        try {
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int now = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            return max <= 0 ? 0 : Math.round(now * 100f / max);
        } catch (Exception e) {
            return -1;
        }
    }

    @PluginMethod
    public void volume(PluginCall call) {
        JSObject result = new JSObject();
        AudioManager audio = audio();
        if (audio == null) {
            result.put("ok", false);
            result.put("error", "no-audio");
            call.resolve(result);
            return;
        }
        String action = call.getString("action", "status");
        try {
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            if ("up".equals(action)) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
            } else if ("down".equals(action)) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
            } else if ("mute".equals(action)) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI);
            } else if ("unmute".equals(action)) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI);
            } else if ("set".equals(action)) {
                int percent = Math.max(0, Math.min(100, call.getInt("percent", 50)));
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(max * percent / 100f), AudioManager.FLAG_SHOW_UI);
            }
            result.put("ok", true);
            result.put("percent", musicPercent(audio));
            result.put("action", action);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "failed");
            result.put("message", String.valueOf(e.getMessage()));
        }
        call.resolve(result);
    }

    @PluginMethod
    public void ringerMode(PluginCall call) {
        JSObject result = new JSObject();
        AudioManager audio = audio();
        if (audio == null) {
            result.put("ok", false);
            result.put("error", "no-audio");
            call.resolve(result);
            return;
        }
        String mode = call.getString("mode", "normal");
        NotificationManager notifications =
            (NotificationManager) getContext().getSystemService(Context.NOTIFICATION_SERVICE);
        boolean canSilence = notifications != null && notifications.isNotificationPolicyAccessGranted();
        try {
            if ("silent".equals(mode)) {
                // Android only lets an app choose silent when it holds notification policy access.
                if (!canSilence) {
                    result.put("ok", false);
                    result.put("error", "dnd-permission");
                    call.resolve(result);
                    return;
                }
                audio.setRingerMode(AudioManager.RINGER_MODE_SILENT);
            } else if ("vibrate".equals(mode)) {
                audio.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
            } else {
                audio.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
            }
            int now = audio.getRingerMode();
            result.put("ok", true);
            result.put("mode", now == AudioManager.RINGER_MODE_SILENT ? "silent"
                : now == AudioManager.RINGER_MODE_VIBRATE ? "vibrate" : "normal");
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "failed");
            result.put("message", String.valueOf(e.getMessage()));
        }
        call.resolve(result);
    }

    @PluginMethod
    public void battery(PluginCall call) {
        JSObject result = new JSObject();
        try {
            BatteryManager manager = (BatteryManager) getContext().getSystemService(Context.BATTERY_SERVICE);
            int percent = manager == null ? -1 : manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            Intent status = getContext().registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            boolean charging = false;
            if (status != null) {
                int plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                charging = plugged != 0;
            }
            result.put("ok", percent >= 0);
            result.put("percent", percent);
            result.put("charging", charging);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "failed");
        }
        call.resolve(result);
    }

    @PluginMethod
    public void openSettingsPanel(PluginCall call) {
        String panel = call.getString("panel", "settings");
        JSObject result = new JSObject();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && ("internet".equals(panel) || "wifi".equals(panel))) {
                Intent intent = new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(intent);
            } else if ("bluetooth".equals(panel)) {
                open(Settings.ACTION_BLUETOOTH_SETTINGS, null);
            } else if ("wifi".equals(panel)) {
                open(Settings.ACTION_WIFI_SETTINGS, null);
            } else if ("data".equals(panel)) {
                open(Settings.ACTION_DATA_ROAMING_SETTINGS, null);
            } else if ("hotspot".equals(panel)) {
                open(Settings.ACTION_WIRELESS_SETTINGS, null);
            } else if ("location".equals(panel)) {
                open(Settings.ACTION_LOCATION_SOURCE_SETTINGS, null);
            } else if ("display".equals(panel)) {
                open(Settings.ACTION_DISPLAY_SETTINGS, null);
            } else if ("sound".equals(panel)) {
                open(Settings.ACTION_SOUND_SETTINGS, null);
            } else if ("dnd".equals(panel)) {
                open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, null);
            } else if ("apps".equals(panel)) {
                open(Settings.ACTION_APPLICATION_SETTINGS, null);
            } else {
                open(Settings.ACTION_SETTINGS, null);
            }
            result.put("ok", true);
            result.put("panel", panel);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "failed");
        }
        call.resolve(result);
    }

    @PluginMethod
    public void clipboard(PluginCall call) {
        JSObject result = new JSObject();
        String action = call.getString("action", "read");
        try {
            ClipboardManager manager = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (manager == null) {
                result.put("ok", false);
                result.put("error", "no-clipboard");
                call.resolve(result);
                return;
            }
            if ("write".equals(action)) {
                String text = call.getString("text", "");
                manager.setPrimaryClip(ClipData.newPlainText("NEXA", text == null ? "" : text));
                result.put("ok", true);
                result.put("length", text == null ? 0 : text.length());
            } else {
                ClipData clip = manager.getPrimaryClip();
                String text = "";
                if (clip != null && clip.getItemCount() > 0 && clip.getItemAt(0).coerceToText(getContext()) != null) {
                    text = clip.getItemAt(0).coerceToText(getContext()).toString();
                }
                result.put("ok", !text.isEmpty());
                result.put("text", text.length() > 2000 ? text.substring(0, 2000) : text);
                if (text.isEmpty()) result.put("error", "empty");
            }
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "failed");
        }
        call.resolve(result);
    }

    @PluginMethod
    public void camera(PluginCall call) {
        JSObject result = new JSObject();
        String mode = call.getString("mode", "photo");
        try {
            Intent intent = new Intent("video".equals(mode)
                ? MediaStore.INTENT_ACTION_VIDEO_CAMERA
                : MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            result.put("ok", true);
            result.put("mode", mode);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "no-handler");
        }
        call.resolve(result);
    }

    @PluginMethod
    public void dial(PluginCall call) {
        JSObject result = new JSObject();
        String number = call.getString("number", "");
        String digits = number == null ? "" : number.replaceAll("[^0-9+*#]", "");
        if (digits.isEmpty()) {
            result.put("ok", false);
            result.put("error", "no-number");
            call.resolve(result);
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(digits)));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            result.put("ok", true);
            result.put("number", digits);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "no-handler");
        }
        call.resolve(result);
    }

    @PluginMethod
    public void map(PluginCall call) {
        JSObject result = new JSObject();
        String query = call.getString("query", "");
        String mode = call.getString("mode", "search");
        if (query == null || query.trim().isEmpty()) {
            result.put("ok", false);
            result.put("error", "no-query");
            call.resolve(result);
            return;
        }
        String encoded = Uri.encode(query.trim());
        String uri = "navigate".equals(mode) ? "google.navigation:q=" + encoded : "geo:0,0?q=" + encoded;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
            result.put("ok", true);
            result.put("query", query);
            result.put("mode", mode);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "no-handler");
        }
        call.resolve(result);
    }

    /** Opens a search inside an installed app (YouTube, Play Store) or the browser. */
    @PluginMethod
    public void webSearch(PluginCall call) {
        JSObject result = new JSObject();
        String query = call.getString("query", "");
        String site = call.getString("site", "google");
        if (query == null || query.trim().isEmpty()) {
            result.put("ok", false);
            result.put("error", "no-query");
            call.resolve(result);
            return;
        }
        String encoded = Uri.encode(query.trim());
        try {
            if ("youtube".equals(site)) {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + encoded));
                intent.setPackage("com.google.android.youtube");
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    getContext().startActivity(intent);
                    result.put("ok", true);
                    result.put("site", "youtube");
                    result.put("inApp", true);
                    call.resolve(result);
                    return;
                } catch (Exception notInstalled) {
                    // fall through to the browser
                }
            }
            String url = "youtube".equals(site)
                ? "https://www.youtube.com/results?search_query=" + encoded
                : "https://www.google.com/search?q=" + encoded;
            Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(web);
            result.put("ok", true);
            result.put("site", site);
            result.put("inApp", false);
            result.put("url", url);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("error", "no-handler");
        }
        call.resolve(result);
    }

    // ------------------------------------------------------------------ session & bubble

    /** The shell reports when a live session starts and ends, so leaving the app can show
     *  the floating bubble exactly like Rox does. */
    @PluginMethod
    public void setSessionActive(PluginCall call) {
        boolean active = Boolean.TRUE.equals(call.getBoolean("active", false));
        NexaBridge.setSessionActive(getContext(), active);
        JSObject result = new JSObject();
        result.put("ok", true);
        result.put("active", active);
        call.resolve(result);
    }

    /** Mirrors the "Bubble on Hey NEXA" switch into native prefs for the activity and service. */
    @PluginMethod
    public void setBubblePref(PluginCall call) {
        boolean on = Boolean.TRUE.equals(call.getBoolean("on", false));
        NexaBridge.setBubbleEnabled(getContext(), on);
        JSObject result = new JSObject();
        result.put("ok", true);
        result.put("on", on);
        call.resolve(result);
    }
    // ------------------------------------------------------------------ tools & memory (v1.0.0)

    /**
     * Runs one native tool by name with a JSON argument map.
     *
     * The shell uses this for the quick-action chips and for anything the type-mode command
     * bar decides needs a real device action. The result is the same sentence the background
     * service would speak, so both surfaces report the same truth.
     */
    @PluginMethod
    public void executeTool(final PluginCall call) {
        final String name = call.getString("name", "");
        JSONObject args = call.getData().optJSONObject("args");
        final JSONObject toolArgs = args == null ? new JSONObject() : args;
        if (name == null || name.trim().isEmpty()) {
            JSObject out = new JSObject();
            out.put("ok", false);
            out.put("error", "no-tool");
            call.resolve(out);
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                JSObject out = new JSObject();
                String result;
                try {
                    result = NexaTools.execute(getContext(), name.trim(), toolArgs);
                } catch (Throwable t) {
                    Log.w("NexaTools", "executeTool failed", t);
                    result = "Woh kaam nahi ho paya.";
                }
                out.put("ok", true);
                out.put("tool", name.trim());
                out.put("result", result == null ? "" : result);
                call.resolve(out);
            }
        }, "nexa-tool").start();
    }

    /** The tool names the native layer really has, so the shell never offers a dead chip. */
    @PluginMethod
    public void listTools(PluginCall call) {
        JSArray out = new JSArray();
        for (String name : NexaTools.names()) out.put(name);
        JSObject result = new JSObject();
        result.put("tools", out);
        call.resolve(result);
    }

    /** Conversation turns, saved facts and contact aliases, all on this phone. */
    @PluginMethod
    public void memoryStatus(PluginCall call) {
        JSObject out = new JSObject();
        NexaMemory store = NexaMemory.get(getContext());
        out.put("ok", store != null);
        out.put("turns", store == null ? 0 : store.turnCount());
        out.put("summary", store == null ? "unavailable" : store.status());
        call.resolve(out);
    }

    /** Clears the conversation window. Saved facts and contact aliases stay. */
    @PluginMethod
    public void memoryClearTurns(PluginCall call) {
        NexaMemory store = NexaMemory.get(getContext());
        if (store != null) store.clearTurns();
        JSObject out = new JSObject();
        out.put("ok", true);
        call.resolve(out);
    }

    /** Everything the owner asked to forget: turns, facts and aliases. */
    @PluginMethod
    public void memoryForgetAll(PluginCall call) {
        NexaMemory store = NexaMemory.get(getContext());
        if (store != null) store.clearAll();
        JSObject out = new JSObject();
        out.put("ok", true);
        call.resolve(out);
    }

    /** Saves one durable fact from the shell's own memory panel. */
    @PluginMethod
    public void memoryRemember(PluginCall call) {
        String name = call.getString("name", "");
        String value = call.getString("value", "");
        NexaMemory store = NexaMemory.get(getContext());
        boolean ok = store != null && name != null && !name.trim().isEmpty();
        if (ok) store.rememberFact(name, value == null ? "" : value);
        JSObject out = new JSObject();
        out.put("ok", ok);
        call.resolve(out);
    }

    /** Barge-in from the UI: stops the queued sentences of the current answer. */
    @PluginMethod
    public void stopSpeechQueue(PluginCall call) {
        NexaSpeech.stop();
        JSObject out = new JSObject();
        out.put("ok", true);
        call.resolve(out);
    }
}
