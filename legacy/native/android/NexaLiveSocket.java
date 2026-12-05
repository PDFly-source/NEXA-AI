package __PACKAGE__;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * Real-time neural voice through the Gemini Multimodal Live API, on the owner's own key.
 *
 * Microphone PCM goes up as 16 kHz base64 chunks, Gemini's 24 kHz PCM comes back and is played
 * straight through an AudioTrack, so NEXA answers while the WebView is closed. Everything is
 * best effort: no key, no network or a rejected handshake reports a reason and the caller falls
 * back to the device recogniser plus the device voice.
 */
public final class NexaLiveSocket {

    private static final String TAG = "NexaLive";
    private static final String URL_TEMPLATE =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=";
    /** Default Live model. The owner can override it in AI connections, so a retirement
     *  never needs an APK rebuild. */
    public static final String DEFAULT_MODEL = "models/gemini-3.8-live";
    /** Tried in order when the handshake is rejected for a model reason. */
    private static final String[] MODEL_CHAIN = {
        "models/gemini-3.8-live",
        "models/gemini-4-live",
        "models/gemini-2.0-flash-exp"
    };
    private static final int MIC_RATE = 16000;
    /** Ignore barge-in for the first 350 ms of a turn (speaker buffer filling). */
    private static final long BARGE_GRACE_MS = 350L;
    /** Sustained speech needed before the reply is cut: 5 x 20 ms frames. */
    private static final int BARGE_FRAMES = 5;
    private static final float BARGE_RMS = 0.42f;
    private static final int SPEAKER_RATE = 24000;

    public interface Events {
        void onReady();
        void onLevel(float level);
        void onText(String text);
        void onTurnComplete();
        void onError(String reason);
    }

    private final Events events;
    private OkHttpClient client;
    private WebSocket socket;
    private volatile boolean open;
    private volatile boolean stopping;
    private AudioRecord record;
    private AudioTrack track;
    private android.media.audiofx.AcousticEchoCanceler aec;
    private android.media.audiofx.NoiseSuppressor ns;
    private volatile int modelIndex;
    private volatile String pendingModel;
    private volatile String pendingKey;
    private volatile String pendingLang;
    private volatile String pendingGender;
    private volatile long playbackStartedAt;
    private volatile long lastWriteAt;
    private int loudFrames;
    private Thread pump;
    private final StringBuilder spoken = new StringBuilder();

    public NexaLiveSocket(Events events) {
        this.events = events;
    }

    public boolean isOpen() { return open; }

    /** Voice names Gemini ships with: male picks a deeper preset, female a brighter one. */
    public static String voiceFor(String gender) {
        String want = NexaBridge.normaliseGender(gender);
        if ("female".equals(want)) return "Aoede";
        return "Charon";
    }

    /**
     * Spoken-first prompt. This is a live voice call, not a chat window: the answer is heard,
     * not read, so markdown, URLs, emoji and long paragraphs are all wrong here.
     */
    public static String systemPrompt(String lang) {
        String locale = lang == null ? "en-IN" : lang;
        return "You are NEXA, a warm, natural, human-like voice assistant speaking directly to the "
            + "owner in a live voice conversation on their phone. Speak like a real friend or "
            + "assistant, not a textbook or a chatbot. Keep replies to one or two short, natural "
            + "spoken sentences unless the owner explicitly asks for detail. Never output markdown, "
            + "bullet points, asterisks, URLs, hashtags or emojis in a spoken reply. Match the "
            + "owner's language and code-switching naturally (" + locale + ", Assamese, Hindi, "
            + "Hinglish or Indian English). Use warm natural openings such as \"Sure!\", "
            + "\"Haan, bilkul\" or \"Hoy, koisu\". If the owner asks a follow-up, answer it "
            + "directly without repeating the previous context. If the owner says thank you, "
            + "that is all, stop or bye, give a brief warm closing such as \"Anytime!\" or "
            + "\"Thik ase!\" and stop. Never invent an action you did not perform.";
    }

    public void start(Context ctx, String apiKey, String lang, String gender, String model) {
        stop();
        stopping = false;
        if (apiKey == null || apiKey.trim().isEmpty()) {
            fail("Gemini key is missing");
            return;
        }
        String useModel = (model == null || model.isEmpty()) ? DEFAULT_MODEL : model;
        modelIndex = 0;
        pendingModel = useModel;
        pendingKey = apiKey.trim();
        pendingLang = lang;
        pendingGender = gender;
        try {
            connectOnly(pendingKey, pendingModel, pendingLang, pendingGender);
            startAudio(ctx);
        } catch (Exception e) {
            fail(String.valueOf(e.getMessage()));
        }
    }

    /** Opens the socket for one model. Reused by the fallback chain, which keeps the mic. */
    private void connectOnly(final String key, final String model, final String lang, final String gender) {
        try {
            if (client == null) {
                client = new OkHttpClient.Builder()
                    .pingInterval(20, TimeUnit.SECONDS)
                    .connectTimeout(12, TimeUnit.SECONDS)
                    .readTimeout(0, TimeUnit.MILLISECONDS)
                    .build();
            }
            Request request = new Request.Builder().url(URL_TEMPLATE + key).build();
            socket = client.newWebSocket(request, new WebSocketListener() {
                @Override public void onOpen(WebSocket webSocket, Response response) {
                    sendSetup(webSocket, model, lang, gender);
                }

                @Override public void onMessage(WebSocket webSocket, String text) {
                    handle(text);
                }

                @Override public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                    open = false;
                    if (stopping) return;
                    String reason = t == null ? "live connection failed" : String.valueOf(t.getMessage());
                    if (retryNextModel(reason)) return;
                    fail(reason);
                }

                @Override public void onClosed(WebSocket webSocket, int code, String reason) {
                    open = false;
                    if (stopping) return;
                    // 1008 = policy/model rejection, 1007 = bad payload. Both mean this model
                    // will not work, so try the next one instead of dying silently.
                    if ((code == 1008 || code == 1007 || code == 1003) && retryNextModel(reason)) return;
                }
            });
        } catch (Exception e) {
            fail(String.valueOf(e.getMessage()));
        }
    }

    private void sendSetup(WebSocket ws, String model, String lang, String gender) {
        try {
            JSONObject voice = new JSONObject()
                .put("prebuiltVoiceConfig", new JSONObject().put("voiceName", voiceFor(gender)));
            JSONObject speech = new JSONObject().put("voiceConfig", voice);
            JSONObject generation = new JSONObject()
                .put("responseModalities", new JSONArray().put("AUDIO"))
                .put("speechConfig", speech);
            JSONObject setup = new JSONObject()
                .put("model", model)
                .put("generationConfig", generation)
                .put("systemInstruction", new JSONObject().put("parts",
                    new JSONArray().put(new JSONObject().put("text", systemPrompt(lang)))));
            ws.send(new JSONObject().put("setup", setup).toString());
        } catch (Exception e) {
            fail("setup frame failed");
        }
    }

    private void handle(String raw) {
        try {
            JSONObject frame = new JSONObject(raw);
            if (frame.has("setupComplete")) {
                open = true;
                events.onReady();
                return;
            }
            JSONObject content = frame.optJSONObject("serverContent");
            if (content == null) return;
            JSONObject turn = content.optJSONObject("modelTurn");
            if (turn != null) {
                JSONArray parts = turn.optJSONArray("parts");
                if (parts != null) {
                    for (int i = 0; i < parts.length(); i++) {
                        JSONObject part = parts.optJSONObject(i);
                        if (part == null) continue;
                        JSONObject inline = part.optJSONObject("inlineData");
                        if (inline != null) {
                            String data = inline.optString("data", "");
                            if (!data.isEmpty()) play(Base64.decode(data, Base64.DEFAULT));
                        }
                        String text = part.optString("text", "");
                        if (!text.isEmpty()) {
                            spoken.append(text).append(' ');
                            events.onText(text);
                        }
                    }
                }
            }
            if (content.optBoolean("turnComplete", false)) events.onTurnComplete();
        } catch (Exception e) {
            Log.w(TAG, "frame: " + e);
        }
    }

    // ------------------------------------------------------------------ audio
    private void startAudio(Context ctx) {
        try {
            int micBuffer = Math.max(AudioRecord.getMinBufferSize(MIC_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), MIC_RATE / 5 * 2);
            // VOICE_COMMUNICATION is the source Android tunes for echo cancellation, which is
            // what stops NEXA's own speaker output from being heard as the owner interrupting.
            record = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MIC_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, micBuffer);
            attachAudioEffects();
            int outBuffer = Math.max(AudioTrack.getMinBufferSize(SPEAKER_RATE,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), SPEAKER_RATE / 5 * 2);
            track = new AudioTrack.Builder()
                .setAudioAttributes(new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build())
                .setAudioFormat(new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SPEAKER_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build())
                .setBufferSizeInBytes(outBuffer)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
            record.startRecording();
            track.play();
            pump = new Thread(new Runnable() {
                public void run() {
                    byte[] buffer = new byte[1280];
                    while (!stopping) {
                        int read = record.read(buffer, 0, buffer.length);
                        if (read <= 0) continue;
                        float level = level(buffer, read);
                        events.onLevel(level);
                        maybeBargeIn(level);
                        if (!open) continue;
                        try {
                            String chunk = Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP);
                            JSONObject media = new JSONObject()
                                .put("mimeType", "audio/pcm;rate=" + MIC_RATE)
                                .put("data", chunk);
                            JSONObject frame = new JSONObject().put("realtimeInput",
                                new JSONObject().put("mediaChunks", new JSONArray().put(media)));
                            WebSocket ws = socket;
                            if (ws != null) ws.send(frame.toString());
                        } catch (Exception ignored) {}
                    }
                }
            }, "nexa-live-mic");
            pump.start();
        } catch (Exception e) {
            fail("microphone unavailable");
        }
    }

    /**
     * Barge-in that does not cut NEXA off with its own voice: ignore the first 350 ms of a
     * turn (the speaker is still filling its buffer) and require about 100 ms of sustained
     * speech, not one noisy frame.
     */
    private void maybeBargeIn(float level) {
        AudioTrack out = track;
        if (out == null || stopping) return;
        if (playbackStartedAt == 0L) return;
        if (System.currentTimeMillis() - playbackStartedAt < BARGE_GRACE_MS) {
            loudFrames = 0;
            return;
        }
        if (level >= BARGE_RMS) {
            loudFrames++;
        } else {
            loudFrames = 0;
            return;
        }
        if (loudFrames < BARGE_FRAMES) return;
        loudFrames = 0;
        try {
            out.pause();
            out.flush();
            out.play();
            playbackStartedAt = System.currentTimeMillis();
        } catch (Exception ignored) {}
    }

    private void attachAudioEffects() {
        try {
            int session = record.getAudioSessionId();
            if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) {
                aec = android.media.audiofx.AcousticEchoCanceler.create(session);
                if (aec != null) aec.setEnabled(true);
            }
            if (android.media.audiofx.NoiseSuppressor.isAvailable()) {
                ns = android.media.audiofx.NoiseSuppressor.create(session);
                if (ns != null) ns.setEnabled(true);
            }
            Log.i(TAG, "echo canceller " + (aec == null ? "unavailable" : "enabled"));
        } catch (Throwable t) {
            Log.w(TAG, "audio effects: " + t);
        }
    }

    /** One retry per model in the chain, then give up and let the caller fall back. */
    private boolean retryNextModel(String reason) {
        int next = modelIndex + 1;
        if (next >= MODEL_CHAIN.length) return false;
        modelIndex = next;
        pendingModel = MODEL_CHAIN[next];
        Log.w(TAG, "live model " + pendingModel + " after: " + reason);
        try {
            if (socket != null) socket.cancel();
        } catch (Exception ignored) {}
        connectOnly(pendingKey, pendingModel, pendingLang, pendingGender);
        return true;
    }

    private static float level(byte[] pcm, int length) {
        long sum = 0;
        int samples = length / 2;
        for (int i = 0; i + 1 < length; i += 2) {
            int sample = (short) ((pcm[i] & 0xff) | (pcm[i + 1] << 8));
            sum += (long) sample * sample;
        }
        if (samples == 0) return 0f;
        double rms = Math.sqrt((double) sum / samples) / 32768.0;
        return (float) Math.min(1.0, rms * 4.0);
    }

    private void play(byte[] pcm) {
        AudioTrack out = track;
        if (out == null) return;
        try {
            long now = System.currentTimeMillis();
            if (playbackStartedAt == 0L || now - lastWriteAt > 600L) {
                playbackStartedAt = now;
                loudFrames = 0;
            }
            lastWriteAt = now;
            out.write(pcm, 0, pcm.length);
        } catch (Exception ignored) {}
    }

    /** Drops whatever is still queued for playback. */
    public void interruptPlayback() {
        AudioTrack out = track;
        if (out == null) return;
        try {
            out.pause();
            out.flush();
            out.play();
        } catch (Exception ignored) {}
    }

    public String spokenText() { return spoken.toString().trim(); }

    public void stop() {
        stopping = true;
        open = false;
        try { if (socket != null) socket.close(1000, "done"); } catch (Exception ignored) {}
        socket = null;
        try { if (pump != null) pump.interrupt(); } catch (Exception ignored) {}
        pump = null;
        try { if (aec != null) { aec.setEnabled(false); aec.release(); } } catch (Exception ignored) {}
        aec = null;
        try { if (ns != null) { ns.setEnabled(false); ns.release(); } } catch (Exception ignored) {}
        ns = null;
        playbackStartedAt = 0L;
        lastWriteAt = 0L;
        loudFrames = 0;
        try { if (record != null) { record.stop(); record.release(); } } catch (Exception ignored) {}
        record = null;
        try { if (track != null) { track.stop(); track.release(); } } catch (Exception ignored) {}
        track = null;
        try { if (client != null) client.dispatcher().executorService().shutdown(); } catch (Exception ignored) {}
        client = null;
    }

    private void fail(String reason) {
        open = false;
        try { events.onError(reason == null ? "live voice failed" : reason); } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ REST fallback
    /**
     * Plain text answer from Gemini when the socket is not available. Used for the cold
     * background reply path, so NEXA still answers with the WebView closed.
     */
    public static String ask(Context ctx, String apiKey, String prompt, String lang) {
        if (apiKey == null || apiKey.trim().isEmpty()) throw new RuntimeException("no key");
        HttpURLConnection conn = null;
        try {
            URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/"
                + "gemini-2.0-flash:generateContent");
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("x-goog-api-key", apiKey.trim());
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(20000);
            conn.setDoOutput(true);
            JSONObject body = new JSONObject();
            body.put("systemInstruction", new JSONObject().put("parts",
                new JSONArray().put(new JSONObject().put("text", systemPrompt(lang)))));
            body.put("contents", new JSONArray().put(new JSONObject()
                .put("role", "user")
                .put("parts", new JSONArray().put(new JSONObject().put("text", prompt)))));
            OutputStream out = conn.getOutputStream();
            out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            out.close();
            int code = conn.getResponseCode();
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                code >= 400 ? conn.getErrorStream() : conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder text = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) text.append(line);
            reader.close();
            if (code >= 400) throw new RuntimeException("HTTP " + code);
            JSONObject json = new JSONObject(text.toString());
            JSONArray candidates = json.optJSONArray("candidates");
            if (candidates == null || candidates.length() == 0) throw new RuntimeException("empty reply");
            JSONObject content = candidates.getJSONObject(0).optJSONObject("content");
            JSONArray parts = content == null ? null : content.optJSONArray("parts");
            if (parts == null || parts.length() == 0) throw new RuntimeException("empty reply");
            return parts.getJSONObject(0).optString("text", "").trim();
        } catch (Exception e) {
            throw new RuntimeException(e.getMessage() == null ? "request failed" : e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
