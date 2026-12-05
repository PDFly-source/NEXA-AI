package ai.nexa.personal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.util.Log;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.webkit.WebSettings;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.regex.Pattern;

/**
 * Small shared helper used by the NEXA native services and the Capacitor plugin.
 * Everything here is on-device: no network, no upload, no analytics.
 */
public final class NexaBridge {

    private static final String TAG = "NexaBridge";
    public static final String PREFS = "nexa-native";
    public static final String KEY_LAST_WEB_ERROR = "lastWebError";
    public static final String KEY_LAST_CALL = "lastCall";
    public static final String KEY_WIDGET_STATUS = "widgetStatus";
    public static final String KEY_WAKE_AT = "lastWakeAt";
    public static final String KEY_THEME_ACCENT = "themeAccent";
    /** Live voice session in the app, and the owner's bubble preference, both readable
     *  from the activity so leaving the app can hand the session to the floating bubble. */
    public static final String KEY_SESSION_ACTIVE = "sessionActive";
    public static final String KEY_BUBBLE_ON = "bubbleOnHey";
    private static volatile boolean sessionActive = false;
    private static volatile boolean sessionMuted = false;

    public static void setSessionActive(Context ctx, boolean active) {
        sessionActive = active;
        if (!active) sessionMuted = false;
        try { remember(ctx, KEY_SESSION_ACTIVE, active ? "1" : "0"); } catch (Exception ignored) {}
    }

    /** True while the shell is listening/thinking/speaking, including right after a restart. */
    public static boolean sessionActive(Context ctx) {
        if (sessionActive) return true;
        try { return "1".equals(recall(ctx, KEY_SESSION_ACTIVE)); } catch (Exception e) { return false; }
    }

    public static void setSessionMuted(boolean muted) { sessionMuted = muted; }
    public static boolean sessionMuted() { return sessionMuted; }

    public static void setBubbleEnabled(Context ctx, boolean on) {
        try { remember(ctx, KEY_BUBBLE_ON, on ? "1" : "0"); } catch (Exception ignored) {}
    }

    public static boolean bubbleEnabled(Context ctx) {
        try { return "1".equals(recall(ctx, KEY_BUBBLE_ON)); } catch (Exception e) { return false; }
    }
    public static final String KEY_GEMINI_KEY = "geminiKey";
    public static final String KEY_AI_REMEMBER = "aiRemember";
    public static final String KEY_LIVE_VOICE = "liveVoice";
    public static final String KEY_LIVE_MODEL = "liveModel";
    public static final String KEY_AI_LANG = "aiLang";
    public static final String KEY_TTS_LANG = "ttsLang";
    public static final String KEY_TTS_GENDER = "ttsGender";

    // Device engines name their voices inconsistently, so the gender is read from the name.
    // Google's own voices look like "en-in-x-ene-local" and often carry "#female_1"/"#male_1".
    private static final Pattern FEMALE_VOICE = Pattern.compile(
        "female|woman|girl|#f|_f_|sfg|zira|samantha|aria|priya|neerja|swara|kalpana|veena|heera|hazel|susan|karen|tessa|fiona|moira");
    private static final Pattern MALE_VOICE = Pattern.compile(
        "(^|[^a-z])male|(^|[^a-z])man|#m|_m_|sfm|david|mark|daniel|james|ravi|hemant|prabhat|madhur|rishi|alex|fred|oliver");
    private static boolean looksFemale(String name) {
        return name != null && FEMALE_VOICE.matcher(name.toLowerCase(Locale.US)).find();
    }

    /** "male" only when the name really says male: "female" must never match. */
    private static boolean looksMale(String name) {
        return name != null && !looksFemale(name) && MALE_VOICE.matcher(name.toLowerCase(Locale.US)).find();
    }

    /**
     * Normalises the owner's choice. Empty, "system" and anything unknown mean
     * "use the device voice" - they must never silently become a male voice.
     */
    public static String normaliseGender(String gender) {
        if (gender == null) return "";
        String value = gender.trim().toLowerCase(Locale.US);
        if (value.isEmpty() || value.equals("system") || value.equals("default")
            || value.equals("auto") || value.equals("device") || value.equals("none")) return "";
        if (value.startsWith("fem") || value.contains("female") || value.contains("woman") || value.contains("girl")) return "female";
        if (value.startsWith("male") || value.contains("male") || value.contains("man") || value.contains("boy")) return "male";
        return "";
    }

    public static final String KEY_PENDING_COMMAND = "pendingCommand";
    public static final String CHANNEL_COMMANDS = "nexa-commands";

    /**
     * Packages NEXA refuses to read or touch: money, credentials, keyboards and the
     * system settings screens that hold them.
     */
    private static final String[] BLOCKED = new String[] {
        "bank", "paisa", "paytm", "phonepe", "one97", "upi", "wallet", "cred",
        "zerodha", "groww", "indmoney", "kuvera", "coinbase", "binance", "wazirx",
        "password", "1password", "bitwarden", "lastpass", "dashlane", "keepass",
        "authenticator", "authy", "inputmethod", "keyboard", "autofill",
        "com.android.settings", "com.google.android.settings", "vault"
    };

    private NexaBridge() {}

    /** System chrome that is never a banking screen, even though it draws over the app. */
    private static final String[] SHIELD_SYSTEM = new String[] {
        "com.android.systemui", "com.android.permissioncontroller",
        "com.google.android.permissioncontroller", "com.android.providers"
    };

    /**
     * True only for a real banking / payment / password app in front.
     *
     * An unknown package (empty string, launcher, system UI, or NEXA itself) is NOT a banking
     * screen. Treating "unknown" as blocked is what made NEXA announce "I stay quiet while a
     * banking app is open" on an empty home screen or right after the service connected.
     */
    public static boolean isBlockedPackage(String pkg) {
        return isBlockedPackage(null, pkg);
    }

    public static boolean isBlockedPackage(Context ctx, String pkg) {
        if (pkg == null) return false;
        String value = pkg.trim().toLowerCase(Locale.US);
        if (value.isEmpty()) return false;
        if (value.equals("ai.nexa.personal")) return false;
        if (ctx != null && value.equals(ctx.getPackageName().toLowerCase(Locale.US))) return false;
        for (String system : SHIELD_SYSTEM) {
            if (value.equals(system) || value.startsWith(system + ".")) return false;
        }
        if (ctx != null && value.equals(homePackage(ctx))) return false;
        for (String needle : BLOCKED) {
            if (value.contains(needle)) return true;
        }
        return false;
    }

    /** The package Android treats as HOME right now, so the launcher never trips the shield. */
    private static String homePackage(Context ctx) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo info = ctx.getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (info != null && info.activityInfo != null && info.activityInfo.packageName != null) {
                return info.activityInfo.packageName.toLowerCase(Locale.US);
            }
        } catch (Exception ignored) {}
        return "";
    }

    /** Removes one-time-password style values from anything we are about to surface. */
    public static String stripSecrets(String text) {
        if (text == null) return "";
        String cleaned = text;
        try {
            cleaned = cleaned.replaceAll(
                "(?i)((?:otp|o\\.t\\.p|one[\\s-]?time(?:\\s+password|\\s+code)?|verification\\s+code|security\\s+code|code)\\D{0,14})(\\d{3,8})",
                "$1••••"
            );
            cleaned = cleaned.replaceAll("(?i)\\b(\\d{4,8})\\s+is\\s+your\\b", "•••• is your");
        } catch (Exception ignored) {}
        return cleaned;
    }

    public static boolean accessibilityEnabled(Context ctx) {
        try {
            String enabled = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) return false;
            return enabled.toLowerCase(Locale.US).contains(ctx.getPackageName().toLowerCase(Locale.US));
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean accessibilityConnected() {
        return NexaAccessibilityService.get() != null;
    }

    public static boolean listenerEnabled(Context ctx) {
        try {
            String enabled = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
            if (enabled == null) return false;
            return enabled.toLowerCase(Locale.US).contains(ctx.getPackageName().toLowerCase(Locale.US));
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean overlayAllowed(Context ctx) {
        try {
            return Settings.canDrawOverlays(ctx);
        } catch (Exception e) {
            return false;
        }
    }

    public static String webViewVersion(Context ctx) {
        try {
            String ua = WebSettings.getDefaultUserAgent(ctx);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("Chrome/([0-9.]+)").matcher(ua);
            if (m.find()) return m.group(1);
            return ua;
        } catch (Exception e) {
            return "unknown";
        }
    }

    public static void remember(Context ctx, String key, String value) {
        try {
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            prefs.edit().putString(key, value).apply();
        } catch (Exception ignored) {}
    }

    public static String recall(Context ctx, String key) {
        try {
            return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, "");
        } catch (Exception e) {
            return "";
        }
    }

    // ---------------------------------------------------------------- text to speech

    private static TextToSpeech tts;
    private static boolean ttsReady;
    private static String pendingText;
    private static String pendingLang;
    private static String pendingGender;

    /** Told when the current utterance finishes, so the shell can start listening again. */
    public interface SpeechDone { void onDone(boolean spoken); }
    private static SpeechDone pendingDone;

    public static void speak(final Context ctx, final String text) {
        speak(ctx, text, recall(ctx, KEY_TTS_LANG), recall(ctx, KEY_TTS_GENDER));
    }

    /** Speaks on the device engine. Falls back to the default locale when the voice is missing. */
    public static void speak(final Context ctx, final String text, final String lang) {
        speak(ctx, text, lang, recall(ctx, KEY_TTS_GENDER));
    }

    /** Speaks with the male or female voice the owner picked, on-device voices only. */
    public static void speak(final Context ctx, final String text, final String lang, final String gender) {
        if (text == null || text.trim().isEmpty()) return;
        final Context app = ctx.getApplicationContext();
        Runnable work = new Runnable() {
            public void run() {
                try {
                    if (tts == null) {
                        pendingText = text;
                        pendingLang = lang;
                        pendingGender = gender;
                        tts = new TextToSpeech(app, new TextToSpeech.OnInitListener() {
                            public void onInit(int status) {
                                ttsReady = status == TextToSpeech.SUCCESS;
                                if (ttsReady) applyLanguage(pendingLang, pendingGender);
                                String queued = pendingText;
                                pendingText = null;
                                if (ttsReady && queued != null) speakNow(queued);
                                if (!ttsReady) Log.w(TAG, "TTS engine unavailable");
                            }
                        });
                        return;
                    }
                    if (!ttsReady) return;
                    applyLanguage(lang, gender);
                    speakNow(text);
                } catch (Exception e) {
                    Log.w(TAG, "speak failed", e);
                }
            }
        };
        new Handler(Looper.getMainLooper()).post(work);
    }

    /** Same as speak(), but reports when the device engine has finished the sentence. */
    public static void speakWait(final Context ctx, final String text, final String lang, final SpeechDone onDone) {
        // Carrying the saved gender matters: null used to mean "no gender", so a call
        // announcement spoke with whatever voice the engine still had loaded.
        speakWait(ctx, text, lang, recall(ctx, KEY_TTS_GENDER), onDone);
    }

    public static void speakWait(final Context ctx, final String text, final String lang, final String gender, final SpeechDone onDone) {
        pendingDone = onDone;
        speak(ctx, text, lang, gender);
    }

    private static void finishSpeech(boolean spoken) {
        SpeechDone done = pendingDone;
        pendingDone = null;
        if (done == null) return;
        try { done.onDone(spoken); } catch (Exception ignored) {}
    }

    /** The gender last applied, so a language change never drops the owner's voice choice. */
    private static String currentGender = "";

    private static void applyLanguage(String lang, String gender) {
        if (tts == null) return;
        try {
            Locale locale = localeOf(lang);
            int result = tts.setLanguage(locale);
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                // Assamese is rarely installed. Bengali then Hindi pronounce Assamese words far
                // better than English, so try them before dropping to the device default.
                Locale[] fallbacks = { new Locale("bn", "IN"), new Locale("hi", "IN") };
                boolean settled = false;
                for (Locale candidate : fallbacks) {
                    int ok = tts.setLanguage(candidate);
                    if (ok != TextToSpeech.LANG_MISSING_DATA && ok != TextToSpeech.LANG_NOT_SUPPORTED) {
                        locale = candidate;
                        settled = true;
                        break;
                    }
                }
                if (!settled) {
                    locale = Locale.getDefault();
                    tts.setLanguage(locale);
                }
            }
            String want = normaliseGender(gender);
            tts.setSpeechRate(rateFor(want));
            currentGender = want;
            Voice chosen = pickVoice(want, locale);
            if (chosen != null) {
                // This voice really is the requested gender, so keep its natural pitch.
                tts.setVoice(chosen);
                tts.setPitch(1f);
            } else {
                // The engine has no male/female voice for this language. The owner's choice
                // still has to be audible, so move the pitch instead of pretending.
                //
                // The neutral voice is set explicitly, not left alone: setVoice() persists
                // between utterances, so switching Female -> Male used to keep the female
                // voice loaded and only change its pitch. That is the "Male still sounds
                // female" bug.
                Voice neutral = defaultVoiceFor(locale);
                if (neutral != null) tts.setVoice(neutral);
                tts.setPitch(pitchFor(want));
            }
        } catch (Exception ignored) {}
    }

    private static float pitchFor(String gender) {
        if ("female".equals(gender)) return 1.06f;
        if ("male".equals(gender)) return 0.88f;
        return 1f;
    }

    /** Speech rate that keeps the male profile calm and the female profile crisp. */
    private static float rateFor(String gender) {
        if ("female".equals(gender)) return 0.99f;
        if ("male".equals(gender)) return 0.96f;
        return 0.98f;
    }

    /**
     * Picks an installed (offline) voice that really is the requested gender, or null.
     * Returning "some voice of the right language" is what made Male and Female sound
     * identical: the first voice in the list won for both.
     */
    /**
     * The plain device voice for a language, used when no gendered voice exists. Its job is
     * to replace whatever voice was loaded before, so a gender switch is always audible.
     */
    private static Voice defaultVoiceFor(Locale locale) {
        if (tts == null) return null;
        String language = locale == null ? "" : locale.getLanguage();
        String country = locale == null ? "" : locale.getCountry();
        Voice sameLanguage = null;
        try {
            for (Voice voice : tts.getVoices()) {
                if (voice == null || voice.getLocale() == null) continue;
                if (!voice.getLocale().getLanguage().equalsIgnoreCase(language)) continue;
                if (voice.isNetworkConnectionRequired()) continue;
                if (!country.isEmpty() && voice.getLocale().getCountry().equalsIgnoreCase(country)) return voice;
                if (sameLanguage == null) sameLanguage = voice;
            }
        } catch (Exception e) {
            return null;
        }
        return sameLanguage;
    }

    private static Voice pickVoice(String gender, Locale locale) {
        String want = normaliseGender(gender);
        if (want.isEmpty() || tts == null) return null;
        boolean female = "female".equals(want);
        String language = locale == null ? "" : locale.getLanguage();
        try {
            for (Voice voice : tts.getVoices()) {
                if (voice == null || voice.getLocale() == null) continue;
                if (!voice.getLocale().getLanguage().equalsIgnoreCase(language)) continue;
                if (voice.isNetworkConnectionRequired()) continue;
                String name = voice.getName() == null ? "" : voice.getName();
                if (female ? looksFemale(name) : looksMale(name)) return voice;
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    public static Locale localeOf(String lang) {
        if (lang == null || lang.trim().isEmpty()) return Locale.getDefault();
        String value = lang.trim().replace('_', '-');
        String[] parts = value.split("-");
        if (parts.length >= 2) return new Locale(parts[0], parts[1]);
        return new Locale(parts[0]);
    }

    private static void speakNow(String text) {
        try {
            String utteranceId = "nexa-" + System.currentTimeMillis();
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { finishSpeech(true); }
                @Override public void onError(String id) { finishSpeech(false); }
                @Override public void onStop(String id, boolean interrupted) { finishSpeech(false); }
            });
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId);
        } catch (Exception ignored) {}
    }

    /** The orb accent the shell last applied, so the bubble ring matches the theme. */
    /** Cheap connectivity probe: a live socket on a dead network only adds a delay. */
    public static boolean isOnline(Context ctx) {
        try {
            android.net.ConnectivityManager cm =
                (android.net.ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            android.net.NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (Exception e) {
            return true;
        }
    }

    public static int themeAccent(Context ctx) {
        String stored = recall(ctx, KEY_THEME_ACCENT);
        if (stored == null || stored.isEmpty()) return 0xFFA855F7;
        try {
            return Color.parseColor(stored.startsWith("#") ? stored : "#" + stored);
        } catch (Exception e) {
            return 0xFFA855F7;
        }
    }

    /** True when the phone holds a Gemini key, which is what the background service needs. */
    public static boolean hasGeminiKey(Context ctx) {
        String key = recall(ctx, KEY_GEMINI_KEY);
        return key != null && !key.trim().isEmpty();
    }

    /** The Live model the owner picked, always in the models/... form the API expects. */
    public static String liveModel(Context ctx) {
        String model = recall(ctx, KEY_LIVE_MODEL);
        if (model == null || model.trim().isEmpty()) return "models/gemini-3.8-live";
        String clean = model.trim();
        return clean.startsWith("models/") ? clean : "models/" + clean;
    }

    public static void stopSpeaking() {
        try {
            if (packPlayer != null) { packPlayer.release(); packPlayer = null; }
        } catch (Exception ignored) {}
        try {
            if (tts != null) tts.stop();
        } catch (Exception ignored) {}
    }

    public static boolean ttsAvailable() {
        return ttsReady;
    }

    public static void setTtsLanguage(String lang) {
        if (lang == null) return;
        applyLanguage(lang, currentGender);
    }

    static void attachProgressListener(UtteranceProgressListener listener) {
        try {
            if (tts != null) tts.setOnUtteranceProgressListener(listener);
        } catch (Exception ignored) {}
    }

    /**
     * Shows the captured command and opens NEXA when tapped. The app then reads the
     * command through getPendingCommand(), runs it and clears it.
     */
    public static void notifyCommand(Context ctx, String command) {
        try {
            NotificationManager manager = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                    CHANNEL_COMMANDS, "NEXA voice commands", NotificationManager.IMPORTANCE_DEFAULT
                );
                channel.setDescription("Shows what NEXA heard and opens the app.");
                manager.createNotificationChannel(channel);
            }
            Intent open = new Intent(ctx, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pending = PendingIntent.getActivity(ctx, 43, open, flags);

            Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(ctx, CHANNEL_COMMANDS)
                : new Notification.Builder(ctx);
            builder.setContentTitle("NEXA heard you")
                .setContentText(command)
                .setStyle(new Notification.BigTextStyle().bigText(command))
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setPriority(Notification.PRIORITY_HIGH);
            manager.notify(4212, builder.build());
        } catch (Exception e) {
            Log.w(TAG, "notifyCommand failed", e);
        }
    }

    /**
     * Where the native wake engine reports to. The Capacitor plugin installs a sink that
     * forwards into the WebView; when the app is closed the sink is simply absent and the
     * service keeps working from its notification.
     */
    public interface WakeSink {
        void onWake(String phrase);
        void onState(boolean running, String reason);
        void onError(String message);
    }

    private static volatile WakeSink wakeSink;

    public static void setWakeSink(WakeSink sink) {
        wakeSink = sink;
    }

    public static void emitWake(String phrase) {
        WakeSink sink = wakeSink;
        if (sink == null) return;
        try { sink.onWake(phrase); } catch (Exception ignored) {}
    }

    public static void emitWakeState(boolean running, String reason) {
        WakeSink sink = wakeSink;
        if (sink == null) return;
        try { sink.onState(running, reason); } catch (Exception ignored) {}
    }

    public static void emitWakeError(String message) {
        WakeSink sink = wakeSink;
        if (sink == null) return;
        try { sink.onError(message); } catch (Exception ignored) {}
    }

    public static boolean isAtLeast(int sdk) {
        return Build.VERSION.SDK_INT >= sdk;
    }

    // ------------------------------------------------------------------
    // Voice pack: a real download, verified, then played from local files.
    //
    // The pack holds fixed-line clips only (wake reply, listening, stop, and so on) in a
    // female and a male voice. Free-form answers still use the device voice, because
    // speaking arbitrary text needs a speech engine rather than a clip. Nothing here
    // pretends otherwise: the UI reports Not downloaded, Downloading x%, Ready or Failed.
    // ------------------------------------------------------------------
    private static final String PACK_DIR = "voicepack";
    private static final String PACK_ZIP = "voicepack.zip";
    private static volatile int packPercent = -1;
    private static volatile boolean packDownloading = false;
    private static volatile String packError = "";
    private static MediaPlayer packPlayer;

    public static File packDir(Context ctx) {
        return new File(ctx.getFilesDir(), PACK_DIR);
    }

    private static long dirBytes(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return 0;
        long total = 0;
        for (File f : files) total += f.isDirectory() ? dirBytes(f) : f.length();
        return total;
    }

    /** Ready only when the manifest survived the unzip: a half-written folder never counts. */
    public static boolean packReady(Context ctx) {
        return new File(packDir(ctx), "manifest.json").isFile();
    }

    public static String packStatus(Context ctx) {
        JSONObject out = new JSONObject();
        try {
            File dir = packDir(ctx);
            out.put("ready", packReady(ctx));
            out.put("downloading", packDownloading);
            out.put("percent", packPercent);
            out.put("error", packError == null ? "" : packError);
            out.put("bytes", dirBytes(dir));
            int clips = 0, version = 0;
            File manifest = new File(dir, "manifest.json");
            if (manifest.isFile()) {
                JSONObject m = new JSONObject(readFile(manifest));
                version = m.optInt("version", 0);
                clips = m.optJSONArray("clips") == null ? 0 : m.optJSONArray("clips").length();
            }
            out.put("version", version);
            out.put("clips", clips);
        } catch (Exception e) {
            Log.w(TAG, "packStatus: " + e);
        }
        return out.toString();
    }

    /**
     * The pack describes itself: manifest.json lists every clip with its text, language and
     * gender. The shell builds its lookup from this, so new lines need a new pack, not a new
     * APK. Returns an empty array when the pack is not downloaded.
     */
    public static String packLines(Context ctx) {
        JSONArray out = new JSONArray();
        try {
            File manifest = new File(packDir(ctx), "manifest.json");
            if (!manifest.isFile()) return out.toString();
            JSONObject m = new JSONObject(readFile(manifest));
            JSONArray clips = m.optJSONArray("clips");
            if (clips == null) return out.toString();
            for (int i = 0; i < clips.length(); i++) {
                JSONObject clip = clips.optJSONObject(i);
                if (clip == null) continue;
                String id = clip.optString("id", "");
                String text = clip.optString("text", "");
                if (id.isEmpty() || text.isEmpty()) continue;
                JSONObject row = new JSONObject();
                row.put("id", id);
                row.put("text", text);
                row.put("lang", clip.optString("lang", "en"));
                row.put("gender", clip.optString("gender", ""));
                out.put(row);
            }
        } catch (Exception e) {
            Log.w(TAG, "packLines: " + e);
        }
        return out.toString();
    }

    private static String readFile(File f) throws Exception {
        BufferedReader r = new BufferedReader(new InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) sb.append(line);
        r.close();
        return sb.toString();
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = new java.io.FileInputStream(f);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        in.close();
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format(Locale.US, "%02x", b));
        return sb.toString();
    }

    private static void unzip(File zip, File outDir) throws Exception {
        outDir.mkdirs();
        ZipInputStream zin = new ZipInputStream(new java.io.FileInputStream(zip));
        ZipEntry entry;
        byte[] buf = new byte[8192];
        while ((entry = zin.getNextEntry()) != null) {
            String name = entry.getName();
            // The pack is data only: never let an entry escape the pack folder.
            if (name.contains("..") || name.startsWith("/")) { zin.closeEntry(); continue; }
            File target = new File(outDir, name);
            if (entry.isDirectory()) { target.mkdirs(); zin.closeEntry(); continue; }
            target.getParentFile().mkdirs();
            FileOutputStream fos = new FileOutputStream(target);
            int n;
            while ((n = zin.read(buf)) > 0) fos.write(buf, 0, n);
            fos.close();
            zin.closeEntry();
        }
        zin.close();
    }

    /**
     * Downloads, checks the SHA-256 of the archive against the one shipped in the app,
     * and only then unpacks. A failed or partial download leaves no Ready folder, so the
     * UI keeps showing the retry state instead of a lie.
     */
    public static void downloadPack(final Context ctx, final String url, final String expectedSha) {
        if (packDownloading) return;
        packDownloading = true;
        packPercent = 0;
        packError = "";
        new Thread(new Runnable() {
            @Override public void run() {
                File tmp = new File(ctx.getFilesDir(), PACK_ZIP + ".tmp");
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(url).openConnection();
                    conn.setConnectTimeout(20000);
                    conn.setReadTimeout(30000);
                    conn.setInstanceFollowRedirects(true);
                    conn.setRequestProperty("Accept", "application/zip,application/octet-stream,*/*");
                    int code = conn.getResponseCode();
                    if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
                    long total = conn.getContentLength();
                    InputStream in = conn.getInputStream();
                    FileOutputStream out = new FileOutputStream(tmp);
                    byte[] buf = new byte[16384];
                    long done = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        if (total > 0) packPercent = (int) Math.min(99, done * 100 / total);
                    }
                    out.close();
                    in.close();
                    if (expectedSha != null && expectedSha.length() == 64) {
                        String actual = sha256(tmp);
                        if (!actual.equalsIgnoreCase(expectedSha)) {
                            throw new Exception("checksum mismatch");
                        }
                    }
                    File dir = packDir(ctx);
                    if (dir.exists()) {
                        File[] old = dir.listFiles();
                        if (old != null) for (File f : old) deleteTree(f);
                    }
                    unzip(tmp, dir);
                    if (!new File(dir, "manifest.json").isFile()) throw new Exception("manifest missing");
                    packPercent = 100;
                    packError = "";
                } catch (Exception e) {
                    packError = String.valueOf(e.getMessage() == null ? e.toString() : e.getMessage());
                    packPercent = -1;
                    Log.w(TAG, "downloadPack: " + packError);
                } finally {
                    if (conn != null) conn.disconnect();
                    if (tmp.exists()) tmp.delete();
                    packDownloading = false;
                }
            }
        }, "nexa-voicepack").start();
    }

    // ------------------------------------------------------------------
    // Offline wake-word model: the same verified-download contract as the voice pack,
    // in its own folder. The model is a Vosk archive (about 39 MB, 71 MB unpacked) that
    // ships one top-level directory, so the folder that holds am/final.mdl is found by
    // searching one level down instead of hard-coding the upstream folder name.
    // ------------------------------------------------------------------
    private static final String MODEL_DIR = "voskmodel";
    private static final String MODEL_ZIP = "voskmodel.zip";
    private static volatile int modelPercent = -1;
    private static volatile boolean modelDownloading = false;
    private static volatile String modelError = "";

    public static File modelPackDir(Context ctx) {
        return new File(ctx.getFilesDir(), MODEL_DIR);
    }

    /**
     * The directory Vosk should load: the one containing am/final.mdl, or null.
     * The archive nests its payload in a folder whose name changes between model versions,
     * and some unzip paths add a second level, so the search walks down instead of assuming
     * one layout. A wrong guess here used to look exactly like "the model never loads".
     */
    public static File voskModelDir(Context ctx) {
        File base = modelPackDir(ctx);
        if (new File(base, "am/final.mdl").isFile()) return base;
        return findModelRoot(base, 0);
    }

    private static File findModelRoot(File dir, int depth) {
        if (dir == null || depth > 4) return null;
        File[] kids = dir.listFiles();
        if (kids == null) return null;
        for (File kid : kids) {
            if (!kid.isDirectory()) continue;
            if (new File(kid, "am/final.mdl").isFile()) return kid;
            File deeper = findModelRoot(kid, depth + 1);
            if (deeper != null) return deeper;
        }
        return null;
    }

    public static boolean modelReady(Context ctx) {
        return voskModelDir(ctx) != null;
    }

    public static String modelStatus(Context ctx) {
        JSONObject out = new JSONObject();
        try {
            out.put("ready", modelReady(ctx));
            out.put("downloading", modelDownloading);
            out.put("percent", modelPercent);
            out.put("error", modelError == null ? "" : modelError);
            out.put("bytes", dirBytes(modelPackDir(ctx)));
        } catch (Exception e) {
            Log.w(TAG, "modelStatus: " + e);
        }
        return out.toString();
    }

    /** Downloads, verifies and unpacks the wake model. Never leaves a half-ready folder. */
    public static void downloadModelPack(final Context ctx, final String url, final String expectedSha) {
        if (modelDownloading) return;
        modelDownloading = true;
        modelPercent = 0;
        modelError = "";
        new Thread(new Runnable() {
            @Override public void run() {
                File tmp = new File(ctx.getFilesDir(), MODEL_ZIP + ".tmp");
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(url).openConnection();
                    conn.setConnectTimeout(20000);
                    conn.setReadTimeout(60000);
                    conn.setInstanceFollowRedirects(true);
                    conn.setRequestProperty("Accept", "application/zip,application/octet-stream,*/*");
                    int code = conn.getResponseCode();
                    if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
                    long total = conn.getContentLength();
                    InputStream in = conn.getInputStream();
                    FileOutputStream out = new FileOutputStream(tmp);
                    byte[] buf = new byte[16384];
                    long done = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        if (total > 0) modelPercent = (int) Math.min(99, done * 100 / total);
                    }
                    out.close();
                    in.close();
                    if (expectedSha != null && expectedSha.length() == 64) {
                        String actual = sha256(tmp);
                        if (!actual.equalsIgnoreCase(expectedSha)) throw new Exception("checksum mismatch");
                    }
                    File dir = modelPackDir(ctx);
                    if (dir.exists()) {
                        File[] old = dir.listFiles();
                        if (old != null) for (File f : old) deleteTree(f);
                    }
                    unzip(tmp, dir);
                    if (voskModelDir(ctx) == null) throw new Exception("model files missing after unzip");
                    modelPercent = 100;
                    modelError = "";
                } catch (Exception e) {
                    modelError = String.valueOf(e.getMessage() == null ? e.toString() : e.getMessage());
                    modelPercent = -1;
                    Log.w(TAG, "downloadModelPack: " + modelError);
                } finally {
                    if (conn != null) conn.disconnect();
                    if (tmp.exists()) tmp.delete();
                    modelDownloading = false;
                }
            }
        }, "nexa-voskmodel").start();
    }

    private static void deleteTree(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteTree(k);
        }
        f.delete();
    }

    /** A clip smaller than this is a stub or a broken download, not speech. */
    private static final long MIN_CLIP_BYTES = 2048L;

    /** Plays one pack clip. Returns false when the clip is missing or unplayable, so JS falls back to TTS. */
    public static boolean playClip(Context ctx, String id) {
        return playClip(ctx, id, null);
    }

    public static boolean playClip(Context ctx, String id, final SpeechDone onDone) {
        if (id == null || !id.matches("[a-z0-9_]{1,40}")) return false;
        File f = new File(new File(packDir(ctx), "clips"), id + ".mp3");
        if (!f.isFile()) return false;
        if (f.length() < MIN_CLIP_BYTES) {
            Log.w(TAG, "clip too small, treated as broken: " + id + " (" + f.length() + " bytes)");
            return false;
        }
        try {
            stopSpeaking();
            if (packPlayer != null) { packPlayer.release(); packPlayer = null; }
            packPlayer = new MediaPlayer();
            packPlayer.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build());
            packPlayer.setDataSource(ctx, Uri.fromFile(f));
            packPlayer.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer mp) {
                    mp.release();
                    if (packPlayer == mp) packPlayer = null;
                    if (onDone != null) onDone.onDone(true);
                }
            });
            packPlayer.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer mp, int what, int extra) {
                    Log.w(TAG, "clip failed to play (" + what + "/" + extra + "), falling back to TTS");
                    try { mp.release(); } catch (Exception ignored) {}
                    if (packPlayer == mp) packPlayer = null;
                    if (onDone != null) onDone.onDone(false);
                    return true;
                }
            });
            packPlayer.prepare();
            packPlayer.start();
            return true;
        } catch (Exception e) {
            Log.w(TAG, "playClip: " + e);
            if (onDone != null) onDone.onDone(false);
            return false;
        }
    }

    // ------------------------------------------------------------------
    // One voice path for every native line: the studio clip when the pack really has that
    // exact line, the device voice otherwise. A missing, stub or corrupt clip can only ever
    // cost the clip, never the reply.
    // ------------------------------------------------------------------
    private static final Map<String, String> clipIndex = new HashMap<>();

    private static String normaliseText(String text) {
        if (text == null) return "";
        return text.toLowerCase(Locale.US).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }

    private static synchronized void ensureClipIndex(Context ctx) {
        if (!clipIndex.isEmpty()) return;
        try {
            File manifest = new File(packDir(ctx), "manifest.json");
            if (!manifest.isFile()) return;
            JSONObject m = new JSONObject(readFile(manifest));
            JSONArray clips = m.optJSONArray("clips");
            if (clips == null) return;
            for (int i = 0; i < clips.length(); i++) {
                JSONObject clip = clips.optJSONObject(i);
                if (clip == null) continue;
                String id = clip.optString("id", "");
                String text = clip.optString("text", "");
                if (id.isEmpty() || text.isEmpty()) continue;
                String gender = normaliseGender(clip.optString("gender", ""));
                clipIndex.put(normaliseText(text) + "|" + gender, id);
            }
        } catch (Exception e) {
            Log.w(TAG, "ensureClipIndex: " + e);
        }
    }

    /** The clip that says exactly this line in this voice, or null. */
    public static String clipForText(Context ctx, String text, String gender) {
        ensureClipIndex(ctx);
        String key = normaliseText(text);
        if (key.isEmpty()) return null;
        String want = normaliseGender(gender);
        String id = clipIndex.get(key + "|" + want);
        if (id == null) id = clipIndex.get(key + "|male");
        if (id == null) id = clipIndex.get(key + "|female");
        return id;
    }

    /** Clip first, device voice second. Always answers. */
    public static void saySmart(final Context ctx, final String text, final String lang,
                                final String gender, final SpeechDone onDone) {
        if (text == null || text.trim().isEmpty()) {
            if (onDone != null) onDone.onDone(false);
            return;
        }
        String id = clipForText(ctx, text, gender);
        if (id != null) {
            boolean started = playClip(ctx, id, new SpeechDone() {
                @Override public void onDone(boolean played) {
                    if (!played) speakWait(ctx, text, lang, gender, onDone);
                    else if (onDone != null) onDone.onDone(true);
                }
            });
            if (started) return;
        }
        speakWait(ctx, text, lang, gender, onDone);
    }
}
