import fs from "node:fs";
import path from "node:path";

const root = process.cwd();
const main = path.join(root, "android/app/src/main");
const manifestPath = path.join(main, "AndroidManifest.xml");
const manifest = fs.readFileSync(manifestPath, "utf8");
const packageName = "ai.nexa.personal";
const javaDir = path.join(main, "java", ...packageName.split("."));
fs.mkdirSync(javaDir, { recursive: true });

function addPermission(xml, name) {
  if (xml.includes('android:name="' + name + '"')) return xml;
  const tag = xml.match(/<manifest\\b[^>]*>/);
  if (!tag) throw new Error("Android manifest root is missing");
  return xml.replace(tag[0], tag[0] + '\\n    <uses-permission android:name="' + name + '"/>');
}

let xml = manifest;
xml = addPermission(xml, "android.permission.RECORD_AUDIO");
xml = addPermission(xml, "android.permission.MODIFY_AUDIO_SETTINGS");
xml = addPermission(xml, "android.permission.SYSTEM_ALERT_WINDOW");
fs.writeFileSync(manifestPath, xml);

const plugin = `package ai.nexa.personal;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.os.Build;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;\nimport com.getcapacitor.annotation.PermissionCallback;
import androidx.core.content.ContextCompat;
import android.content.pm.PackageManager;
import java.util.Locale;
import java.util.Set;

@CapacitorPlugin(
    name = "NexaNative",
    permissions = { @Permission(alias = "microphone", strings = { Manifest.permission.RECORD_AUDIO }) }
)
public class NexaNativePlugin extends Plugin implements TextToSpeech.OnInitListener {
    private TextToSpeech tts;
    private boolean ttsReady = false;

    @Override
    public void load() {
        super.load();
        tts = new TextToSpeech(getContext(), this);
    }

    @Override
    public void onInit(int status) {
        ttsReady = status == TextToSpeech.SUCCESS;
        if (ttsReady) {
            int result = tts.setLanguage(new Locale("en", "IN"));
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale.getDefault());
            }
        }
    }

    @PluginMethod
    public void getCapabilities(PluginCall call) {
        JSObject out = new JSObject();
        boolean mic = ContextCompat.checkSelfPermission(getContext(), Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        out.put("platform", "android");
        out.put("microphonePermission", mic);
        out.put("overlayPermission", Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(getContext()));
        out.put("accessibilityEnabled", isAccessibilityEnabled());
        out.put("notificationAccessEnabled", isNotificationAccessEnabled());
        out.put("nativeTtsAvailable", ttsReady);
        out.put("wakeWordImplemented", false);
        out.put("floatingBubbleImplemented", false);
        out.put("screenControlImplemented", false);
        call.resolve(out);
    }

    @PluginMethod
    public void requestMicrophonePermission(PluginCall call) {
        if (getPermissionState("microphone") == com.getcapacitor.PermissionState.GRANTED) {
            JSObject out = new JSObject(); out.put("granted", true); call.resolve(out); return;
        }
        requestPermissionForAlias("microphone", call, "microphonePermissionCallback");
    }

    @PermissionCallback
    private void microphonePermissionCallback(PluginCall call) {
        JSObject out = new JSObject();
        boolean granted = getPermissionState("microphone") == com.getcapacitor.PermissionState.GRANTED;
        out.put("granted", granted);
        call.resolve(out);
    }

    @PluginMethod
    public void speak(PluginCall call) {
        String text = call.getString("text", "");
        String locale = call.getString("locale", "en-IN");
        String voiceId = call.getString("voiceId", "");
        double pitch = call.getDouble("pitch", 1.0);
        double rate = call.getDouble("rate", 1.0);
        if (text == null || text.trim().isEmpty()) { call.reject("Text is empty"); return; }
        if (!ttsReady || tts == null) { call.reject("Android text-to-speech is not ready"); return; }
        try {
            Locale selected = Locale.forLanguageTag(locale);
            if (selected != null) tts.setLanguage(selected);
            if (voiceId != null && !voiceId.isEmpty()) {
                Set<Voice> voices = tts.getVoices();
                if (voices != null) for (Voice voice : voices) if (voice.getName().equals(voiceId)) { tts.setVoice(voice); break; }
            }
            tts.setPitch((float)Math.max(0.5, Math.min(2.0, pitch)));
            tts.setSpeechRate((float)Math.max(0.5, Math.min(2.0, rate)));
            int result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nexa-native-" + System.currentTimeMillis());
            if (result == TextToSpeech.ERROR) { call.reject("Android TTS could not start"); return; }
            JSObject out = new JSObject(); out.put("accepted", true); call.resolve(out);
        } catch (Exception error) { call.reject("Native speech failed: " + error.getMessage()); }
    }

    @PluginMethod
    public void stopSpeaking(PluginCall call) {
        if (tts != null) tts.stop();
        call.resolve();
    }

    @PluginMethod
    public void openAccessibilitySettings(PluginCall call) {
        try { getActivity().startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); call.resolve(); }
        catch (Exception error) { call.reject("Could not open Accessibility settings"); }
    }

    @PluginMethod
    public void openNotificationAccessSettings(PluginCall call) {
        try { getActivity().startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); call.resolve(); }
        catch (Exception error) { call.reject("Could not open Notification access settings"); }
    }

    @PluginMethod
    public void openOverlaySettings(PluginCall call) {
        if (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(getContext())) { call.resolve(); return; }
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
            intent.setData(android.net.Uri.parse("package:" + getContext().getPackageName()));
            getActivity().startActivity(intent);
            call.resolve();
        } catch (Exception error) { call.reject("Could not open overlay settings"); }
    }

    private boolean isAccessibilityEnabled() {
        String enabled = Settings.Secure.getString(getContext().getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return enabled != null && enabled.toLowerCase(Locale.ROOT).contains("ai.nexa.personal");
    }

    private boolean isNotificationAccessEnabled() {
        String enabled = Settings.Secure.getString(getContext().getContentResolver(), "enabled_notification_listeners");
        return enabled != null && enabled.toLowerCase(Locale.ROOT).contains("ai.nexa.personal");
    }

    @Override
    protected void handleOnDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        super.handleOnDestroy();
    }
}
`;
fs.writeFileSync(path.join(javaDir, "NexaNativePlugin.java"), plugin);

const activityPath = path.join(javaDir, "MainActivity.java");
if (!fs.existsSync(activityPath)) throw new Error("Capacitor MainActivity.java was not generated");
let activity = fs.readFileSync(activityPath, "utf8");
if (!activity.includes("NexaNativePlugin.class")) {
  activity = activity.replace(/import com\\.getcapacitor\\.BridgeActivity;/, "import com.getcapacitor.BridgeActivity;\\nimport ai.nexa.personal.NexaNativePlugin;");
  activity = activity.replace(/public class MainActivity extends BridgeActivity \\{/, "public class MainActivity extends BridgeActivity {\\n    @Override\\n    public void onCreate(android.os.Bundle savedInstanceState) {\\n        registerPlugin(NexaNativePlugin.class);\\n        super.onCreate(savedInstanceState);\\n    }");
  fs.writeFileSync(activityPath, activity);
}
console.log("Installed NEXA Capacitor native foundation: capabilities, runtime microphone permission, Android TTS and privileged-settings launchers.");
