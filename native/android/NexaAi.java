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
 * call the AI. This asks Gemini directly with the key the owner already saved on the phone.
 *
 * Two brains, one entry point:
 *  - a plain text answer for questions ("what is the capital of Assam"),
 *  - function calling for anything that touches the phone ("WhatsApp Rahul I'm coming in
 *    10 mins"). The model returns a tool call, {@link NexaTools} runs it natively, and the
 *    model gets the real result back to speak. A refusal from Android is spoken as a
 *    refusal, never as success.
 *
 * Conversation turns and saved facts come from {@link NexaMemory}, which never leaves the
 * device except as a short context block inside the owner's own request.
 */
public final class NexaAi {

    private static final String TAG = "NexaAi";
    private static final String[] MODELS = { "gemini-2.5-flash", "gemini-2.0-flash", "gemini-flash-latest" };
    private static final int TIMEOUT_MS = 12000;
    /** A tool round is a model turn plus a device action; three is enough and stays quick. */
    private static final int MAX_TOOL_ROUNDS = 3;

    private NexaAi() {}

    public static boolean ready(Context ctx) {
        return NexaBridge.hasGeminiKey(ctx);
    }

    /** Answer with device tools available. Falls back to a plain answer when tools are refused. */
    public static String ask(Context ctx, String prompt, String lang) {
        return ask(ctx, prompt, lang, true);
    }

    /** Answer without any tool access, for surfaces that must never act on the phone. */
    public static String askPlain(Context ctx, String prompt, String lang) {
        return ask(ctx, prompt, lang, false);
    }

    private static String ask(Context ctx, String prompt, String lang, boolean useTools) {
        if (prompt == null || prompt.trim().isEmpty()) return null;
        String key = NexaBridge.recall(ctx, NexaBridge.KEY_GEMINI_KEY);
        if (key == null || key.trim().isEmpty()) return null;

        String memory = "";
        try {
            NexaMemory store = NexaMemory.get(ctx);
            if (store != null) memory = store.contextBlock(NexaMemory.CONTEXT_TURNS);
        } catch (Exception e) {
            Log.w(TAG, "memory context failed: " + e);
        }
        String system = systemPrompt(lang, memory, useTools);

        for (String model : MODELS) {
            try {
                String out = useTools
                    ? callWithTools(ctx, key.trim(), model, system, prompt.trim())
                    : call(key.trim(), model, system, prompt.trim());
                if (out != null && !out.trim().isEmpty()) {
                    remember(ctx, prompt.trim(), out.trim());
                    return out.trim();
                }
            } catch (Exception e) {
                Log.w(TAG, "ask failed on " + model, e);
            }
        }
        return null;
    }

    private static void remember(Context ctx, String prompt, String answer) {
        try {
            NexaMemory store = NexaMemory.get(ctx);
            if (store == null) return;
            store.addTurn("owner", prompt);
            store.addTurn("nexa", answer);
        } catch (Exception e) {
            Log.w(TAG, "remember failed: " + e);
        }
    }

    private static String systemPrompt(String lang, String memory, boolean useTools) {
        StringBuilder builder = new StringBuilder();
        builder.append("You are NEXA, the assistant built into this Android phone. Answer in ")
            .append(languageName(lang))
            .append(". Keep it to one or two short sentences that sound natural when spoken. ")
            .append("No markdown, no bullet lists, no emoji. ");
        if (useTools) {
            builder.append("When the owner asks for something this phone can do, call the matching ")
                .append("tool instead of describing it. Never claim an action succeeded unless a tool ")
                .append("result says it did. If a tool reports a failure, say plainly what failed. ")
                .append("For a message, use the owner's exact words as the message text. ");
        }
        builder.append("If the owner asks what you can do, name real phone actions in one sentence: ")
            .append("opening apps, torch, volume, alarms, timers, calls, WhatsApp, YouTube and settings.");
        if (memory != null && !memory.trim().isEmpty()) {
            builder.append("\n\nRecent conversation on this phone (private, for context only):\n")
                .append(memory.trim());
        }
        return builder.toString();
    }

    private static String languageName(String lang) {
        if (lang == null) return "the language the owner used";
        if (lang.startsWith("hi")) return "Hindi (Devanagari script)";
        if (lang.startsWith("as")) return "Assamese (Bengali script)";
        if (lang.startsWith("bn")) return "Bengali";
        return "English";
    }

    // ------------------------------------------------------------------ tool loop

    /**
     * One request that can come back with text or with a function call. Function calls are
     * executed on this thread and their real results are sent back until the model answers
     * in words or the round budget runs out.
     */
    private static String callWithTools(Context ctx, String key, String model, String system, String prompt)
            throws Exception {
        JSONArray contents = new JSONArray();
        contents.put(new JSONObject().put("role", "user")
            .put("parts", new JSONArray().put(new JSONObject().put("text", prompt))));

        JSONArray tools = new JSONArray().put(new JSONObject()
            .put("functionDeclarations", NexaTools.schema()));

        String lastText = null;
        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            JSONObject body = new JSONObject();
            body.put("systemInstruction", new JSONObject().put("parts",
                new JSONArray().put(new JSONObject().put("text", system))));
            body.put("contents", contents);
            body.put("tools", tools);
            body.put("generationConfig", new JSONObject()
                .put("temperature", 0.6)
                .put("maxOutputTokens", 400));

            JSONObject candidate = post(key, model, body);
            if (candidate == null) return lastText;

            JSONObject content = candidate.optJSONObject("content");
            if (content == null) return lastText;
            JSONArray parts = content.optJSONArray("parts");
            if (parts == null || parts.length() == 0) return lastText;

            JSONArray functionCalls = new JSONArray();
            StringBuilder textOut = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) {
                JSONObject part = parts.optJSONObject(i);
                if (part == null) continue;
                JSONObject call = part.optJSONObject("functionCall");
                if (call != null) {
                    functionCalls.put(call);
                    continue;
                }
                String text = part.optString("text", "");
                if (text != null && !text.trim().isEmpty()) {
                    if (textOut.length() > 0) textOut.append(' ');
                    textOut.append(text.trim());
                }
            }

            if (functionCalls.length() == 0) {
                String answer = textOut.toString().trim();
                return answer.isEmpty() ? lastText : answer;
            }

            // The model asked for device work: run it, then hand the real result back.
            contents.put(new JSONObject().put("role", "model").put("parts", parts));
            JSONArray responses = new JSONArray();
            for (int i = 0; i < functionCalls.length(); i++) {
                JSONObject call = functionCalls.optJSONObject(i);
                if (call == null) continue;
                String name = call.optString("name", "");
                JSONObject args = call.optJSONObject("args");
                String result = NexaTools.execute(ctx, name, args == null ? new JSONObject() : args);
                Log.i(TAG, "tool " + name + " -> " + result);
                responses.put(new JSONObject().put("functionResponse", new JSONObject()
                    .put("name", name)
                    .put("response", new JSONObject().put("result", result))));
            }
            contents.put(new JSONObject().put("role", "user").put("parts", responses));
            lastText = textOut.toString().trim().isEmpty() ? lastText : textOut.toString().trim();
        }
        return lastText;
    }

    // ------------------------------------------------------------------ transport

    private static JSONObject post(String key, String model, JSONObject body) throws Exception {
        URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/" + model
            + ":generateContent?key=" + key);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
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
                Log.w(TAG, "HTTP " + code + " on " + model + ": " + sb);
                return null;
            }
            JSONArray candidates = new JSONObject(sb.toString()).optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) return null;
            return candidates.optJSONObject(0);
        } finally {
            c.disconnect();
        }
    }

    /** Plain text answer: no tools, used as the fallback when a tool request is refused. */
    private static String call(String key, String model, String system, String prompt) throws Exception {
        JSONObject body = new JSONObject();
        body.put("systemInstruction", new JSONObject().put("parts",
            new JSONArray().put(new JSONObject().put("text", system))));
        body.put("contents", new JSONArray().put(new JSONObject().put("role", "user")
            .put("parts", new JSONArray().put(new JSONObject().put("text", prompt)))));
        body.put("generationConfig", new JSONObject().put("temperature", 0.6).put("maxOutputTokens", 220));
        JSONObject candidate = post(key, model, body);
        if (candidate == null) return null;
        JSONObject content = candidate.optJSONObject("content");
        if (content == null) return null;
        JSONArray parts = content.optJSONArray("parts");
        if (parts == null || parts.length() == 0) return null;
        return parts.getJSONObject(0).optString("text", null);
    }
}
