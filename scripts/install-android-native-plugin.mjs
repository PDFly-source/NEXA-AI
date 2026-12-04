import fs from "node:fs";
import path from "node:path";

const root = process.cwd();
const main = path.join(root, "android/app/src/main");
const manifestPath = path.join(main, "AndroidManifest.xml");
let manifest = fs.readFileSync(manifestPath, "utf8");
const packageName = "ai.nexa.personal";
const javaDir = path.join(main, "java", ...packageName.split("."));
fs.mkdirSync(javaDir, { recursive: true });

function addPermission(xml, permission) {
  if (xml.includes('android:name="' + permission + '"')) return xml;
  const start = xml.indexOf("<manifest");
  const end = xml.indexOf(">", start);
  if (start < 0 || end < 0) throw new Error("Android manifest root is missing");
  return xml.slice(0, end + 1) + '\n    <uses-permission android:name="' + permission + '"/>' + xml.slice(end + 1);
}
for (const permission of [
  "android.permission.RECORD_AUDIO",
  "android.permission.MODIFY_AUDIO_SETTINGS",
  "android.permission.SYSTEM_ALERT_WINDOW"
]) manifest = addPermission(manifest, permission);
fs.writeFileSync(manifestPath, manifest);

const java = String.raw`package ai.nexa.personal;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.media.AudioManager;
import android.view.KeyEvent;
import org.json.JSONArray;
import ai.nexa.personal.NexaAccessibilityService;
import ai.nexa.personal.NexaNotificationListener;
import androidx.core.content.ContextCompat;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.PermissionState;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import java.util.Locale;
import java.util.Set;

@CapacitorPlugin(name = "NexaNative", permissions = {
    @Permission(alias = "microphone", strings = { Manifest.permission.RECORD_AUDIO })
})
public class NexaNativePlugin extends Plugin implements TextToSpeech.OnInitListener {
    private TextToSpeech tts;
    private volatile boolean ttsReady = false;
    private PluginCall activeSpeakCall;
    private String activeUtteranceId = "";

    @Override public void load() {
        super.load();
        tts = new TextToSpeech(getContext(), this);
    }

    @Override public void onInit(int status) {
        ttsReady = status == TextToSpeech.SUCCESS;
        if (ttsReady && tts != null) {
            int result = tts.setLanguage(new Locale("en", "IN"));
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale.getDefault());
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String utteranceId) { notifySpeaking(true, utteranceId); }
                @Override public void onDone(String utteranceId) { finishSpeak(utteranceId, null); }
                @Override public void onError(String utteranceId) { finishSpeak(utteranceId, "Android TTS playback failed"); }
                @Override public void onStop(String utteranceId, boolean interrupted) { finishSpeak(utteranceId, interrupted ? "Speech stopped" : null); }
            });
        }
    }

    private void notifySpeaking(boolean speaking, String utteranceId) {
        JSObject event = new JSObject();
        event.put("speaking", speaking);
        event.put("utteranceId", utteranceId);
        notifyListeners("speakingState", event);
    }

    private void finishSpeak(String utteranceId, String error) {
        if (activeSpeakCall == null || !utteranceId.equals(activeUtteranceId)) return;
        PluginCall finished = activeSpeakCall;
        activeSpeakCall = null;
        activeUtteranceId = "";
        getActivity().runOnUiThread(() -> {
            notifySpeaking(false, utteranceId);
            if (error == null) {
                JSObject result = new JSObject(); result.put("completed", true); finished.resolve(result);
            } else finished.reject(error);
        });
    }

    @PluginMethod public void setTheme(PluginCall call) {
        String primary = call.getString("primary", "#22d3ee");
        String secondary = call.getString("secondary", "#6366f1");
        String accent = call.getString("accent", "#a855f7");
        if (!isHexColor(primary) || !isHexColor(secondary) || !isHexColor(accent)) { call.reject("Theme colors must be #RRGGBB values."); return; }
        getContext().getSharedPreferences("nexa_native_theme", android.content.Context.MODE_PRIVATE).edit()
            .putString("primary", primary).putString("secondary", secondary).putString("accent", accent)
            .putBoolean("autoShift", call.getBoolean("autoShift", false)).apply();
        Intent changed = new Intent("ai.nexa.personal.THEME_CHANGED");
        changed.setPackage(getContext().getPackageName());
        changed.putExtra("primary", primary); changed.putExtra("secondary", secondary); changed.putExtra("accent", accent);
        getContext().sendBroadcast(changed);
        JSObject out = new JSObject(); out.put("synced", true); call.resolve(out);
    }

    private boolean isHexColor(String value) {
        return value != null && value.matches("^#[0-9a-fA-F]{6}$");
    }

    @PluginMethod public void getCapabilities(PluginCall call) {
        JSObject out = new JSObject();
        boolean mic = ContextCompat.checkSelfPermission(getContext(), Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        out.put("platform", "android");
        out.put("microphonePermission", mic);
        out.put("overlayPermission", Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(getContext()));
        out.put("accessibilityEnabled", isSpecialAccessEnabled(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES));
        out.put("notificationAccessEnabled", isSpecialAccessEnabled("enabled_notification_listeners"));
        out.put("nativeTtsAvailable", ttsReady);
        out.put("wakeWordImplemented", false);
        out.put("floatingBubbleImplemented", true);
        out.put("screenControlImplemented", true);
        out.put("notificationReadImplemented", true);
        call.resolve(out);
    }

    @PluginMethod public void requestMicrophonePermission(PluginCall call) {
        if (getPermissionState("microphone") == PermissionState.GRANTED) {
            JSObject out = new JSObject(); out.put("granted", true); call.resolve(out); return;
        }
        requestPermissionForAlias("microphone", call, "microphonePermissionCallback");
    }

    @PermissionCallback private void microphonePermissionCallback(PluginCall call) {
        JSObject out = new JSObject();
        out.put("granted", getPermissionState("microphone") == PermissionState.GRANTED);
        call.resolve(out);
    }

    @PluginMethod public void speak(PluginCall call) {
        String text = call.getString("text", "");
        String locale = call.getString("locale", "en-IN");
        String voiceId = call.getString("voiceId", "");
        Double pitchValue = call.getDouble("pitch", 1.0);
        Double rateValue = call.getDouble("rate", 1.0);
        if (text == null || text.trim().isEmpty()) { call.reject("Text is empty"); return; }
        if (!ttsReady || tts == null) { call.reject("Android text-to-speech is not ready"); return; }
        try {
            Locale selected = Locale.forLanguageTag(locale == null ? "en-IN" : locale);
            int languageResult = tts.setLanguage(selected);
            if (languageResult == TextToSpeech.LANG_MISSING_DATA || languageResult == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale.getDefault());
            if (voiceId != null && !voiceId.isEmpty()) {
                Set<Voice> voices = tts.getVoices();
                if (voices != null) for (Voice voice : voices) if (voice.getName().equals(voiceId)) { tts.setVoice(voice); break; }
            }
            tts.setPitch((float)Math.max(0.5, Math.min(2.0, pitchValue == null ? 1.0 : pitchValue)));
            tts.setSpeechRate((float)Math.max(0.5, Math.min(2.0, rateValue == null ? 1.0 : rateValue)));
            if (activeSpeakCall != null) {
                PluginCall previous = activeSpeakCall;
                activeSpeakCall = null;
                activeUtteranceId = "";
                JSObject stopped = new JSObject(); stopped.put("completed", false);
                previous.resolve(stopped);
            }
            String utteranceId = "nexa-native-" + System.currentTimeMillis();
            activeSpeakCall = call;
            activeUtteranceId = utteranceId;
            call.setKeepAlive(true);
            int result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId);
            if (result == TextToSpeech.ERROR) {
                activeSpeakCall = null; activeUtteranceId = "";
                call.reject("Android TTS could not start"); return;
            }
        } catch (Exception error) { call.reject("Native speech failed: " + error.getMessage()); }
    }

    @PluginMethod public void stopSpeaking(PluginCall call) {
        if (tts != null) tts.stop();
        if (activeSpeakCall != null) {
            PluginCall previous = activeSpeakCall;
            activeSpeakCall = null; activeUtteranceId = "";
            JSObject stopped = new JSObject(); stopped.put("completed", false);
            previous.resolve(stopped);
        }
        call.resolve();
    }

    @PluginMethod public void openAccessibilitySettings(PluginCall call) {
        try { getActivity().startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); call.resolve(); }
        catch (Exception error) { call.reject("Could not open Accessibility settings"); }
    }

    @PluginMethod public void openNotificationAccessSettings(PluginCall call) {
        try { getActivity().startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); call.resolve(); }
        catch (Exception error) { call.reject("Could not open Notification access settings"); }
    }

    @PluginMethod public void showFloatingBubble(PluginCall call) {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(getContext())) { call.reject("Overlay permission is not granted."); return; }
        try { getContext().startService(new Intent(getContext(), NexaFloatingBubbleService.class)); call.resolve(); }
        catch (Exception error) { call.reject("Could not show NEXA bubble: " + error.getMessage()); }
    }

    @PluginMethod public void hideFloatingBubble(PluginCall call) {
        try { Intent intent = new Intent(getContext(), NexaFloatingBubbleService.class); intent.setAction("hide"); getContext().startService(intent); call.resolve(); }
        catch (Exception error) { call.reject("Could not hide NEXA bubble: " + error.getMessage()); }
    }

    @PluginMethod public void openOverlaySettings(PluginCall call) {
        if (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(getContext())) { call.resolve(); return; }
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
            intent.setData(android.net.Uri.parse("package:" + getContext().getPackageName()));
            getActivity().startActivity(intent);
            call.resolve();
        } catch (Exception error) { call.reject("Could not open overlay settings"); }
    }

    @PluginMethod public void readScreen(PluginCall call) {
        NexaAccessibilityService service = NexaAccessibilityService.instance;
        if (service == null) { call.reject("NEXA Accessibility is not enabled. Enable it in Android Settings first."); return; }
        JSObject result = new JSObject();
        result.put("text", service.visibleText());
        call.resolve(result);
    }

    @PluginMethod public void tapText(PluginCall call) {
        String target = call.getString("text", "");
        if (target == null || target.trim().isEmpty()) { call.reject("A visible control label is required."); return; }
        NexaAccessibilityService service = NexaAccessibilityService.instance;
        if (service == null) { call.reject("NEXA Accessibility is not enabled."); return; }
        JSObject result = new JSObject();
        result.put("clicked", service.tapText(target));
        call.resolve(result);
    }

    @PluginMethod public void getRecentNotifications(PluginCall call) {
        JSONArray rows = new JSONArray();
        for (org.json.JSONObject item : NexaNotificationListener.snapshot()) rows.put(item);
        JSObject result = new JSObject();
        result.put("items", rows);
        call.resolve(result);
    }

    @PluginMethod public void controlMedia(PluginCall call) {
        String action = call.getString("action", "").toLowerCase(Locale.ROOT);
        int keyCode;
        switch (action) {
            case "play": case "pause": case "toggle": keyCode = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE; break;
            case "next": keyCode = KeyEvent.KEYCODE_MEDIA_NEXT; break;
            case "previous": case "prev": keyCode = KeyEvent.KEYCODE_MEDIA_PREVIOUS; break;
            default: call.reject("Unsupported media action."); return;
        }
        AudioManager audio = (AudioManager)getContext().getSystemService(android.content.Context.AUDIO_SERVICE);
        if (audio == null) { call.reject("Media controls are unavailable."); return; }
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, keyCode));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, keyCode));
        call.resolve();
    }

    private boolean isSpecialAccessEnabled(String setting) {
        String enabled = Settings.Secure.getString(getContext().getContentResolver(), setting);
        return enabled != null && enabled.toLowerCase(Locale.ROOT).contains(getContext().getPackageName().toLowerCase(Locale.ROOT));
    }

    @Override protected void handleOnDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        super.handleOnDestroy();
    }
}
`;;
fs.writeFileSync(path.join(javaDir, "NexaNativePlugin.java"), java);

const activityPath = path.join(javaDir, "MainActivity.java");
if (!fs.existsSync(activityPath)) throw new Error("Capacitor MainActivity.java was not generated");
let activity = fs.readFileSync(activityPath, "utf8");
if (!activity.includes("NexaNativePlugin.class")) {
  activity = activity.replace("import com.getcapacitor.BridgeActivity;", "import com.getcapacitor.BridgeActivity;\nimport ai.nexa.personal.NexaNativePlugin;");
  activity = activity.replace("public class MainActivity extends BridgeActivity {", "public class MainActivity extends BridgeActivity {\n    @Override public void onCreate(android.os.Bundle savedInstanceState) {\n        registerPlugin(NexaNativePlugin.class);\n        super.onCreate(savedInstanceState);\n    }");
  fs.writeFileSync(activityPath, activity);
}
console.log("Installed NEXA native plugin: capability state, runtime microphone permission, Android TTS and system-settings launchers.");
