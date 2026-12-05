package __PACKAGE__;

import android.app.SearchManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.provider.AlarmClock;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The native tool layer: the only place where a model's decision becomes a real phone action.
 *
 * The cloud model never touches Android directly. It returns a function call, this class runs
 * the matching intent, accessibility gesture or system manager call, and the model gets a plain
 * result string back to speak. Every tool reports honestly: a refusal from Android becomes a
 * sentence the owner can act on, never a fake "done".
 *
 * Nothing here is called from the UI thread: WhatsApp and YouTube automation wait for another
 * app's window, so callers must be on a background thread.
 */
public final class NexaTools {

    private static final String TAG = "NexaTools";

    public static final String OPEN_APP = "open_app";
    public static final String TORCH = "torch";
    public static final String SET_VOLUME = "set_volume";
    public static final String SEND_WHATSAPP = "send_whatsapp";
    public static final String PLAY_YOUTUBE = "play_youtube";
    public static final String CALL_CONTACT = "call_contact";
    public static final String SET_ALARM = "set_alarm";
    public static final String SET_TIMER = "set_timer";
    public static final String OPEN_SETTINGS = "open_settings";
    public static final String MEDIA_CONTROL = "media_control";
    public static final String DEVICE_STATUS = "device_status";
    public static final String SCREEN_ACTION = "screen_action";
    public static final String REMEMBER = "remember";
    public static final String RECALL = "recall";
    public static final String SAVE_CONTACT = "save_contact";

    private NexaTools() {}

    // ------------------------------------------------------------------ schema

    /** Gemini function declarations for every action NEXA can really perform. */
    public static JSONArray schema() {
        JSONArray tools = new JSONArray();
        try {
            tools.put(fn(OPEN_APP, "Opens an installed app by name on this phone.",
                props(new String[] { "app_name", "STRING", "App name as the owner said it, e.g. Instagram, YouTube, WhatsApp" }),
                new String[] { "app_name" }));
            tools.put(fn(TORCH, "Turns the phone flashlight on or off.",
                props(new String[] { "state", "STRING", "on or off" }), new String[] { "state" }));
            tools.put(fn(SET_VOLUME, "Sets the media volume, or steps it up, down or mute.",
                props(
                    new String[] { "level", "NUMBER", "Target media volume 0-100" },
                    new String[] { "direction", "STRING", "up, down or mute when no level is given" }),
                new String[] {}));
            tools.put(fn(SEND_WHATSAPP, "Sends a WhatsApp message to a contact on this phone.",
                props(
                    new String[] { "contact", "STRING", "Contact name or phone number" },
                    new String[] { "message", "STRING", "Exact message text to send" }),
                new String[] { "contact", "message" }));
            tools.put(fn(PLAY_YOUTUBE, "Searches YouTube and starts the first result.",
                props(new String[] { "query", "STRING", "What to play, e.g. Arijit Singh songs" }),
                new String[] { "query" }));
            tools.put(fn(CALL_CONTACT, "Places a phone call to a contact.",
                props(new String[] { "contact", "STRING", "Contact name or phone number" }),
                new String[] { "contact" }));
            tools.put(fn(SET_ALARM, "Sets an alarm at a clock time.",
                props(
                    new String[] { "hour", "NUMBER", "24-hour clock hour" },
                    new String[] { "minute", "NUMBER", "Minute 0-59" }),
                new String[] { "hour", "minute" }));
            tools.put(fn(SET_TIMER, "Starts a countdown timer.",
                props(new String[] { "seconds", "NUMBER", "Timer length in seconds" }),
                new String[] { "seconds" }));
            tools.put(fn(OPEN_SETTINGS, "Opens a phone settings panel.",
                props(new String[] { "panel", "STRING",
                    "wifi, bluetooth, battery, display, sound, apps, location, accessibility, overlay, data, date, language" }),
                new String[] { "panel" }));
            tools.put(fn(MEDIA_CONTROL, "Controls media playback on the phone.",
                props(new String[] { "action", "STRING", "play, pause, next, previous, stop" }),
                new String[] { "action" }));
            tools.put(fn(DEVICE_STATUS, "Reports battery, charging state, time and screen state.", props(), new String[] {}));
            tools.put(fn(SCREEN_ACTION, "Controls the screen through accessibility: back, home, recents, screenshot, notifications, scroll down, scroll up.",
                props(new String[] { "action", "STRING", "back, home, recents, screenshot, notifications, scroll_down, scroll_up" }),
                new String[] { "action" }));
            tools.put(fn(REMEMBER, "Saves a durable fact about the owner on this phone.",
                props(
                    new String[] { "name", "STRING", "Short label, e.g. home city" },
                    new String[] { "value", "STRING", "The fact to keep" }),
                new String[] { "name", "value" }));
            tools.put(fn(RECALL, "Reads back a fact saved on this phone.",
                props(new String[] { "name", "STRING", "Short label used when it was saved" }),
                new String[] { "name" }));
            tools.put(fn(SAVE_CONTACT, "Saves a contact name to a phone number so later commands can use the name.",
                props(
                    new String[] { "name", "STRING", "Name the owner uses" },
                    new String[] { "number", "STRING", "Phone number with country code" }),
                new String[] { "name", "number" }));
        } catch (Exception e) {
            Log.w(TAG, "schema failed: " + e);
        }
        return tools;
    }

    private static JSONObject fn(String name, String description, JSONObject parameters, String[] required) {
        JSONObject out = new JSONObject();
        try {
            out.put("name", name);
            out.put("description", description);
            out.put("parameters", parameters);
            if (required != null && required.length > 0) {
                JSONArray list = new JSONArray();
                for (String key : required) list.put(key);
                parameters.put("required", list);
            }
        } catch (Exception e) {
            Log.w(TAG, "fn failed: " + e);
        }
        return out;
    }

    /** Builds a properties object from flat triples of {name, type, description}. */
    private static JSONObject props(String[]... triples) {
        JSONObject properties = new JSONObject();
        try {
            properties.put("type", "OBJECT");
            JSONObject fields = new JSONObject();
            for (String[] triple : triples) {
                if (triple == null || triple.length < 3) continue;
                JSONObject field = new JSONObject();
                field.put("type", triple[1]);
                field.put("description", triple[2]);
                fields.put(triple[0], field);
            }
            properties.put("properties", fields);
        } catch (Exception e) {
            Log.w(TAG, "props failed: " + e);
        }
        return properties;
    }

    // ------------------------------------------------------------------ execute

    /**
     * Runs one tool call. Always returns a short sentence the model can speak or the owner
     * can read; an unknown tool or a refused action says so instead of pretending.
     */
    public static String execute(Context ctx, String name, JSONObject args) {
        if (ctx == null || name == null) return "Woh kaam nahi ho paya.";
        Context app = ctx.getApplicationContext();
        JSONObject a = args == null ? new JSONObject() : args;
        try {
            if (OPEN_APP.equals(name)) return openApp(app, str(a, "app_name"));
            if (TORCH.equals(name)) return torch(app, str(a, "state"));
            if (SET_VOLUME.equals(name)) return volume(app, a);
            if (SEND_WHATSAPP.equals(name)) return whatsapp(app, str(a, "contact"), str(a, "message"));
            if (PLAY_YOUTUBE.equals(name)) return youtube(app, str(a, "query"));
            if (CALL_CONTACT.equals(name)) return call(app, str(a, "contact"));
            if (SET_ALARM.equals(name)) return alarm(app, num(a, "hour", -1), num(a, "minute", 0));
            if (SET_TIMER.equals(name)) return timer(app, num(a, "seconds", 0));
            if (OPEN_SETTINGS.equals(name)) return settings(app, str(a, "panel"));
            if (MEDIA_CONTROL.equals(name)) return media(app, str(a, "action"));
            if (DEVICE_STATUS.equals(name)) return status(app);
            if (SCREEN_ACTION.equals(name)) return screen(str(a, "action"));
            if (REMEMBER.equals(name)) return remember(app, str(a, "name"), str(a, "value"));
            if (RECALL.equals(name)) return recall(app, str(a, "name"));
            if (SAVE_CONTACT.equals(name)) return saveContact(app, str(a, "name"), str(a, "number"));
        } catch (Exception e) {
            Log.w(TAG, "execute " + name + " failed", e);
            return "Woh kaam nahi ho paya.";
        }
        return "Woh kaam main nahi kar sakti.";
    }

    private static String str(JSONObject args, String key) {
        if (args == null) return "";
        String value = args.optString(key, "");
        return value == null ? "" : value.trim();
    }

    private static int num(JSONObject args, String key, int fallback) {
        if (args == null || !args.has(key)) return fallback;
        return args.optInt(key, fallback);
    }

    // ------------------------------------------------------------------ apps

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

    private static final java.util.Set<String> APP_FILLER = new java.util.HashSet<>(java.util.Arrays.asList(
        "app", "apps", "application", "the", "a", "an", "my", "please", "pls", "now", "for", "me",
        "open", "launch", "start", "run", "khol", "kholo", "kholu", "khulo", "kholi", "karo", "koro",
        "kardo", "kore", "dao", "de", "na", "hey", "nexa"
    ));

    private static String cleanAppName(String query) {
        if (query == null) return "";
        String value = query.toLowerCase(Locale.US).replaceAll("[^\\p{L}\\p{N}\\s.]", " ")
            .replaceAll("\\s+", " ").trim();
        StringBuilder kept = new StringBuilder();
        for (String word : value.split(" ")) {
            if (word.isEmpty() || APP_FILLER.contains(word)) continue;
            if (kept.length() > 0) kept.append(' ');
            kept.append(word);
        }
        String cleaned = kept.toString().trim();
        return cleaned.isEmpty() ? value : cleaned;
    }

    /** Opens an installed app by fuzzy name, then falls back to a store search. */
    public static String openApp(Context ctx, String query) {
        String needle = cleanAppName(query);
        if (needle.isEmpty()) return "Kaunsa app kholna hai?";
        try {
            PackageManager pm = ctx.getPackageManager();
            String pkg = null;
            String label = null;
            for (String[] entry : KNOWN_APPS) {
                if (entry[0].equals(needle) && pm.getLaunchIntentForPackage(entry[1]) != null) {
                    pkg = entry[1];
                    break;
                }
            }
            if (pkg == null) {
                Intent launcher = new Intent(Intent.ACTION_MAIN);
                launcher.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> activities = pm.queryIntentActivities(launcher, 0);
                int best = 0;
                for (ResolveInfo info : activities) {
                    ActivityInfo activityInfo = info.activityInfo;
                    if (activityInfo == null) continue;
                    String appLabel = String.valueOf(info.loadLabel(pm));
                    int score = scoreApp(needle, appLabel, activityInfo.packageName);
                    if (score > best) {
                        best = score;
                        pkg = activityInfo.packageName;
                        label = appLabel;
                    }
                }
                if (best < 55) pkg = null;
            }
            if (pkg == null) {
                Intent store = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/search?q=" + URLEncoder.encode(needle, "UTF-8")));
                store.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(store);
                return needle + " phone me installed nahi hai. Play Store me search khol diya.";
            }
            Intent open = pm.getLaunchIntentForPackage(pkg);
            if (open == null) return needle + " khol nahi payi.";
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(open);
            return (label == null ? needle : label) + " khol diya.";
        } catch (Exception e) {
            Log.w(TAG, "openApp failed", e);
            return needle + " khol nahi payi.";
        }
    }

    private static int scoreApp(String needle, String label, String pkg) {
        String name = label == null ? "" : label.toLowerCase(Locale.US).trim();
        String id = pkg == null ? "" : pkg.toLowerCase(Locale.US);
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

    // ------------------------------------------------------------------ hardware

    private static String torch(Context ctx, String state) {
        boolean on = !"off".equalsIgnoreCase(state) && !"band".equalsIgnoreCase(state);
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return "Torch control nahi mila.";
            String id = cm.getCameraIdList()[0];
            cm.setTorchMode(id, on);
            return on ? "Torch on." : "Torch off.";
        } catch (Exception e) {
            return "Is phone par torch control nahi mila.";
        }
    }

    private static String volume(Context ctx, JSONObject args) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return "Volume control nahi mila.";
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int now = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            if (args.has("level")) {
                int percent = Math.max(0, Math.min(100, args.optInt("level", 50)));
                int target = Math.round(max * percent / 100f);
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
                return "Volume " + percent + " percent.";
            }
            String direction = str(args, "direction").toLowerCase(Locale.US);
            if (direction.contains("mute") || direction.contains("band")) {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
                return "Mute kar diya.";
            }
            int step = direction.contains("down") || direction.contains("kam") ? -1 : 1;
            int target = Math.max(0, Math.min(max, now + step * Math.max(1, max / 10)));
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
            return "Volume " + Math.round(target * 100f / max) + " percent.";
        } catch (Exception e) {
            return "Volume set nahi ho paya.";
        }
    }

    private static String media(Context ctx, String action) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return "Media control nahi mila.";
            String what = action == null ? "" : action.toLowerCase(Locale.US);
            int code;
            if (what.contains("next")) code = KeyEvent.KEYCODE_MEDIA_NEXT;
            else if (what.contains("prev")) code = KeyEvent.KEYCODE_MEDIA_PREVIOUS;
            else if (what.contains("stop")) code = KeyEvent.KEYCODE_MEDIA_STOP;
            else if (what.contains("pause") || what.contains("band")) code = KeyEvent.KEYCODE_MEDIA_PAUSE;
            else code = KeyEvent.KEYCODE_MEDIA_PLAY;
            long now = android.os.SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0));
            return "Media " + (what.isEmpty() ? "play" : what) + ".";
        } catch (Exception e) {
            return "Media control nahi chala.";
        }
    }

    private static String status(Context ctx) {
        try {
            BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
            int level = bm == null ? -1 : bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            boolean charging = false;
            if (bm != null && Build.VERSION.SDK_INT >= 23) {
                charging = bm.isCharging();
            }
            String time = new SimpleDateFormat("h:mm a", Locale.US).format(new Date());
            StringBuilder out = new StringBuilder();
            out.append("Battery ").append(level < 0 ? "unknown" : level + " percent");
            if (charging) out.append(" (charging)");
            out.append(", time ").append(time);
            if (pm != null) out.append(pm.isInteractive() ? ", screen on" : ", screen off");
            return out.append('.').toString();
        } catch (Exception e) {
            return "Phone status nahi padh payi.";
        }
    }

    // ------------------------------------------------------------------ communication

    /** Resolves a spoken contact to a number using the owner's saved aliases, then contacts. */
    public static String resolveNumber(Context ctx, String contact) {
        String raw = contact == null ? "" : contact.trim();
        if (raw.isEmpty()) return "";
        String digitsOnly = raw.replaceAll("[^0-9+]", "");
        if (digitsOnly.replace("+", "").length() >= 7) return digitsOnly;
        NexaMemory memory = NexaMemory.get(ctx);
        if (memory != null) {
            String saved = memory.aliasFor(raw);
            if (saved != null && !saved.isEmpty()) return saved;
        }
        Cursor cursor = null;
        try {
            ContentResolver resolver = ctx.getContentResolver();
            String[] projection = new String[] {
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
            };
            cursor = resolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
                new String[] { "%" + raw + "%" }, null);
            String bestNumber = null;
            String bestName = null;
            while (cursor != null && cursor.moveToNext()) {
                String number = cursor.getString(0);
                String name = cursor.getString(1);
                if (number == null) continue;
                String clean = number.replaceAll("[^0-9+]", "");
                if (clean.length() < 7) continue;
                if (name != null && name.equalsIgnoreCase(raw)) {
                    bestNumber = clean;
                    bestName = name;
                    break;
                }
                if (bestNumber == null) {
                    bestNumber = clean;
                    bestName = name;
                }
            }
            if (bestNumber != null) {
                if (memory != null && bestName != null) memory.rememberAlias(raw, bestNumber);
                return bestNumber;
            }
        } catch (Exception e) {
            Log.w(TAG, "contact lookup failed", e);
        } finally {
            if (cursor != null) try { cursor.close(); } catch (Exception ignored) {}
        }
        return "";
    }

    private static String call(Context ctx, String contact) {
        String number = resolveNumber(ctx, contact);
        if (number.isEmpty()) {
            return contact + " ka number nahi mila. Contacts permission check karo.";
        }
        try {
            Intent intent = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + number));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            return contact + " ko call kar rahi hoon.";
        } catch (Exception e) {
            try {
                Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number));
                dial.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(dial);
                return "Call permission nahi hai, dialer khol diya.";
            } catch (Exception ignored) {
                return "Call nahi kar payi.";
            }
        }
    }

    /**
     * WhatsApp send: open the chat with the text already typed, then tap Send through
     * accessibility. If accessibility is off, the message stays typed for one tap and the
     * answer says exactly that instead of claiming it was sent.
     */
    private static String whatsapp(Context ctx, String contact, String message) {
        if (message == null || message.trim().isEmpty()) return "Kya message bhejna hai?";
        String number = resolveNumber(ctx, contact);
        if (number.isEmpty()) return contact + " ka number nahi mila. Contacts permission check karo.";
        String digits = number.replaceAll("[^0-9]", "");
        try {
            String url = "https://api.whatsapp.com/send?phone=" + digits
                + "&text=" + URLEncoder.encode(message, "UTF-8");
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                intent.setPackage("com.whatsapp");
                ctx.startActivity(intent);
            } catch (Exception noWhatsApp) {
                Intent business = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                business.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                business.setPackage("com.whatsapp.w4b");
                try {
                    ctx.startActivity(business);
                } catch (Exception neither) {
                    Intent plain = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    plain.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(plain);
                }
            }
        } catch (Exception e) {
            return "WhatsApp nahi khul paya.";
        }
        NexaAccessibilityService service = NexaAccessibilityService.get();
        if (service == null) {
            return "WhatsApp khol diya, message typed hai. Send tap karna hai (accessibility off hai).";
        }
        // WhatsApp needs a moment to build the chat screen before the send button exists.
        for (int attempt = 0; attempt < 10; attempt++) {
            sleep(450);
            if (service.clickSendButton()) {
                return contact + " ko WhatsApp message bhej diya.";
            }
        }
        return "WhatsApp khol diya, message typed hai. Send tap nahi kar payi.";
    }

    private static String youtube(Context ctx, String query) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return "YouTube par kya chalana hai?";
        try {
            Intent search = new Intent(Intent.ACTION_SEARCH);
            search.setPackage("com.google.android.youtube");
            search.putExtra(SearchManager.QUERY, q);
            search.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                ctx.startActivity(search);
            } catch (Exception noApp) {
                Intent web = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/results?search_query=" + URLEncoder.encode(q, "UTF-8")));
                web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(web);
            }
        } catch (Exception e) {
            return "YouTube nahi khul paya.";
        }
        NexaAccessibilityService service = NexaAccessibilityService.get();
        if (service == null) {
            return "YouTube par " + q + " search khol diya. Play tap karna hai.";
        }
        for (int attempt = 0; attempt < 8; attempt++) {
            sleep(500);
            if (service.clickFirstVideoResult()) {
                return "YouTube par " + q + " chala rahi hoon.";
            }
        }
        return "YouTube par " + q + " search khol diya. Play tap nahi kar payi.";
    }

    private static String alarm(Context ctx, int hour, int minute) {
        if (hour < 0) return "Kitne baje ka alarm?";
        try {
            Intent intent = new Intent(AlarmClock.ACTION_SET_ALARM);
            intent.putExtra(AlarmClock.EXTRA_HOUR, Math.max(0, Math.min(23, hour)));
            intent.putExtra(AlarmClock.EXTRA_MINUTES, Math.max(0, Math.min(59, minute)));
            intent.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            return String.format(Locale.US, "Alarm set %02d:%02d.", hour, minute);
        } catch (Exception e) {
            return "Alarm set nahi ho paya.";
        }
    }

    private static String timer(Context ctx, int seconds) {
        if (seconds <= 0) return "Kitne der ka timer?";
        try {
            Intent intent = new Intent(AlarmClock.ACTION_SET_TIMER);
            intent.putExtra(AlarmClock.EXTRA_LENGTH, seconds);
            intent.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            return "Timer " + seconds + " second ka set kar diya.";
        } catch (Exception e) {
            return "Timer set nahi ho paya.";
        }
    }

    private static String settings(Context ctx, String panel) {
        String key = panel == null ? "" : panel.toLowerCase(Locale.US);
        String action = Settings.ACTION_SETTINGS;
        if (key.contains("wifi") || key.contains("wi-fi")) action = Settings.ACTION_WIFI_SETTINGS;
        else if (key.contains("blue")) action = Settings.ACTION_BLUETOOTH_SETTINGS;
        else if (key.contains("battery")) action = Settings.ACTION_BATTERY_SAVER_SETTINGS;
        else if (key.contains("display")) action = Settings.ACTION_DISPLAY_SETTINGS;
        else if (key.contains("sound")) action = Settings.ACTION_SOUND_SETTINGS;
        else if (key.contains("app")) action = Settings.ACTION_APPLICATION_SETTINGS;
        else if (key.contains("location")) action = Settings.ACTION_LOCATION_SOURCE_SETTINGS;
        else if (key.contains("accessib")) action = Settings.ACTION_ACCESSIBILITY_SETTINGS;
        else if (key.contains("overlay")) action = Settings.ACTION_MANAGE_OVERLAY_PERMISSION;
        else if (key.contains("data")) action = Settings.ACTION_DATA_USAGE_SETTINGS;
        else if (key.contains("date") || key.contains("time")) action = Settings.ACTION_DATE_SETTINGS;
        else if (key.contains("language")) action = Settings.ACTION_LOCALE_SETTINGS;
        else if (key.contains("notif")) action = Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS;
        try {
            Intent intent = new Intent(action);
            if (Settings.ACTION_MANAGE_OVERLAY_PERMISSION.equals(action)) {
                intent.setData(Uri.parse("package:" + ctx.getPackageName()));
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            return "Settings khol diya.";
        } catch (Exception e) {
            return "Woh settings panel nahi khul paya.";
        }
    }

    // ------------------------------------------------------------------ screen

    private static String screen(String action) {
        NexaAccessibilityService service = NexaAccessibilityService.get();
        if (service == null) return "Screen control ke liye accessibility on karo.";
        String what = action == null ? "" : action.toLowerCase(Locale.US);
        boolean ok;
        if (what.contains("back")) ok = service.back();
        else if (what.contains("home")) ok = service.home();
        else if (what.contains("recent")) ok = service.recents();
        else if (what.contains("shot")) ok = service.screenshot();
        else if (what.contains("notif")) ok = service.notifications();
        else if (what.contains("down")) ok = service.scroll(true);
        else if (what.contains("up")) ok = service.scroll(false);
        else ok = false;
        return ok ? "Ho gaya." : "Woh screen action nahi chala.";
    }

    // ------------------------------------------------------------------ memory

    private static String remember(Context ctx, String name, String value) {
        if (name == null || name.trim().isEmpty()) return "Kya yaad rakhna hai?";
        NexaMemory memory = NexaMemory.get(ctx);
        if (memory == null) return "Memory save nahi ho payi.";
        memory.rememberFact(name, value);
        return "Yaad rakh liya.";
    }

    private static String recall(Context ctx, String name) {
        NexaMemory memory = NexaMemory.get(ctx);
        if (memory == null) return "Memory nahi mili.";
        String value = memory.fact(name);
        if (value == null || value.isEmpty()) return "Yeh maine save nahi kiya.";
        return value;
    }

    private static String saveContact(Context ctx, String name, String number) {
        if (name == null || name.trim().isEmpty()) return "Kis naam se save karna hai?";
        String digits = number == null ? "" : number.replaceAll("[^0-9+]", "");
        if (digits.replace("+", "").length() < 7) return "Number theek nahi lag raha.";
        NexaMemory memory = NexaMemory.get(ctx);
        if (memory == null) return "Contact save nahi ho paya.";
        memory.rememberAlias(name, digits);
        return name + " ko yaad rakh liya.";
    }

    // ------------------------------------------------------------------ helpers

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    /** Names the model may call, used to reject an invented tool name early. */
    public static List<String> names() {
        List<String> out = new ArrayList<>();
        out.add(OPEN_APP);
        out.add(TORCH);
        out.add(SET_VOLUME);
        out.add(SEND_WHATSAPP);
        out.add(PLAY_YOUTUBE);
        out.add(CALL_CONTACT);
        out.add(SET_ALARM);
        out.add(SET_TIMER);
        out.add(OPEN_SETTINGS);
        out.add(MEDIA_CONTROL);
        out.add(DEVICE_STATUS);
        out.add(SCREEN_ACTION);
        out.add(REMEMBER);
        out.add(RECALL);
        out.add(SAVE_CONTACT);
        return out;
    }

}
