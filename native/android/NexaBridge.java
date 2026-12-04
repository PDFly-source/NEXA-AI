package ai.nexa.personal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.util.Log;
import android.webkit.WebSettings;

import java.util.Locale;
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
    public static final String KEY_WAKE_AT = "lastWakeAt";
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

    public static boolean isBlockedPackage(String pkg) {
        if (pkg == null) return true;
        String value = pkg.toLowerCase(Locale.US);
        if (value.isEmpty()) return true;
        for (String needle : BLOCKED) {
            if (value.contains(needle)) return true;
        }
        return false;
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
                locale = Locale.getDefault();
                tts.setLanguage(locale);
            }
            tts.setSpeechRate(0.98f);
            String want = normaliseGender(gender);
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
        if ("female".equals(gender)) return 1.18f;
        if ("male".equals(gender)) return 0.82f;
        return 1f;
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

    public static void stopSpeaking() {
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

    public static boolean isAtLeast(int sdk) {
        return Build.VERSION.SDK_INT >= sdk;
    }
}
