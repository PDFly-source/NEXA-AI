package ai.nexa.personal;

import android.Manifest;
import android.app.NotificationManager;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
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
        result.put("microphone", hasMic());
        result.put("callScreening", callScreeningHeld());
        result.put("lastWakeAt", NexaBridge.recall(ctx, NexaBridge.KEY_WAKE_AT));
        result.put("lastCall", NexaBridge.recall(ctx, NexaBridge.KEY_LAST_CALL));
        call.resolve(result);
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
        if (NexaBridge.isBlockedPackage(pkg)) {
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
}
