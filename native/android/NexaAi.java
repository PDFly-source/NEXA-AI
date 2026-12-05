package __PACKAGE__;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Real Gemini answer for sessions that have no WebView.
 *
 * The bubble and a cold "Hey NEXA" run inside a foreground service, so there is no page to
 * call the AI. This asks Gemini directly with the key the owner already saved on the phone and
 * returns one or two short sentences that can be spoken. No key means no answer: callers decide
 * what to say, and nothing here ever invents a "connect your AI service" reply.
 */
public final class NexaAi {

    private static final String TAG = "NexaAi";
    private static final String[] MODELS = { "gemini-2.5-flash", "gemini-2.0-flash", "gemini-flash-latest" };
    private static final int TIMEOUT_MS = 12000;

    private NexaAi() {}

    public static boolean ready(Context ctx) {
        return NexaBridge.hasGeminiKey(ctx);
    }

    public static String ask(Context ctx, String prompt, String lang) {
        if (prompt == null || prompt.trim().isEmpty()) return null;
        String key = NexaBridge.recall(ctx, NexaBridge.KEY_GEMINI_KEY);
        if (key == null || key.trim().isEmpty()) return null;
        String system = "You are NEXA, the assistant built into this Android phone. Answer in "
            + languageName(lang) + ". Keep it to one or two short sentences that sound natural when spoken. "
            + "No markdown, no bullet lists, no emoji. If the owner asks what you can do, name real phone "
            + "actions in one sentence: opening apps, torch, volume, alarms, timers, calls and settings.";
        for (String model : MODELS) {
            try {
                String out = call(key.trim(), model, system, prompt);
                if (out != null && !out.trim().isEmpty()) return out.trim();
            } catch (Exception e) {
                Log.w(TAG, "ask failed on " + model, e);
            }
        }
        return null;
    }

    private static String languageName(String lang) {
        if (lang == null) return "the language the owner used";
        if (lang.startsWith("hi")) return "Hindi (Devanagari script)";
        if (lang.startsWith("as")) return "Assamese (Bengali script)";
        if (lang.startsWith("bn")) return "Bengali";
        return "English";
    }

    private static String call(String key, String model, String system, String prompt) throws Exception {
        URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/" + model
            + ":generateContent?key=" + key);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            JSONObject body = new JSONObject();
            body.put("systemInstruction", new JSONObject().put("parts",
                new JSONArray().put(new JSONObject().put("text", system))));
            body.put("contents", new JSONArray().put(new JSONObject().put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", prompt)))));
            body.put("generationConfig", new JSONObject().put("temperature", 0.6).put("maxOutputTokens", 220));
            OutputStream os = c.getOutputStream();
            os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            os.close();
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            StringBuilder sb = new StringBuilder();
            if (in != null) {
                BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                r.close();
            }
            if (code >= 400) {
                Log.w(TAG, "HTTP " + code + " on " + model);
                return null;
            }
            JSONArray candidates = new JSONObject(sb.toString()).optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) return null;
            JSONObject content = candidates.getJSONObject(0).optJSONObject("content");
            if (content == null) return null;
            JSONArray parts = content.optJSONArray("parts");
            if (parts == null || parts.length() == 0) return null;
            return parts.getJSONObject(0).optString("text", null);
        } finally {
            c.disconnect();
        }
    }
}
