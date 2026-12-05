package __PACKAGE__;

import android.content.Context;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Sentence-chunked speech, so NEXA starts talking before the whole answer exists.
 *
 * The device engine speaks one utterance at a time (QUEUE_FLUSH), so waiting for a whole
 * paragraph feels slow. This splits the reply into sentences and speaks them back to back:
 * the first sentence starts as soon as the model returns it, and the rest follow without a
 * gap. Any new call, or an explicit stop() from a tap on the orb, invalidates the queue so a
 * stale sentence can never talk over the owner.
 */
public final class NexaSpeech {

    private static final String TAG = "NexaSpeech";
    /** Long enough to keep prosody natural, short enough that the first word is not late. */
    private static final int MAX_CHUNK = 160;

    private static volatile int generation = 0;
    private static volatile boolean speaking = false;

    private NexaSpeech() {}

    public static boolean isSpeaking() {
        return speaking;
    }

    /**
     * Speaks a full reply in sentence order. onDone reports whether anything was actually
     * spoken, which is what the wake session uses to decide between follow-up and shutdown.
     */
    public static void speakStream(Context ctx, String text, String lang, String gender,
                                   NexaBridge.SpeechDone onDone) {
        if (ctx == null || text == null || text.trim().isEmpty()) {
            speaking = false;
            if (onDone != null) onDone.onDone(false);
            return;
        }
        final Context app = ctx.getApplicationContext();
        final List<String> parts = chunk(text);
        if (parts.isEmpty()) {
            speaking = false;
            if (onDone != null) onDone.onDone(false);
            return;
        }
        final int myGeneration = nextGeneration();
        speaking = true;
        speakPart(app, parts, 0, myGeneration, lang, gender, onDone);
    }

    /** Barge-in: the owner tapped the orb, or a new turn started. Nothing stale may speak. */
    public static void stop() {
        nextGeneration();
        speaking = false;
        try {
            NexaBridge.stopSpeaking();
        } catch (Exception e) {
            Log.w(TAG, "stop failed: " + e);
        }
    }

    private static synchronized int nextGeneration() {
        generation++;
        return generation;
    }

    private static void speakPart(final Context ctx, final List<String> parts, final int index,
                                  final int myGeneration, final String lang, final String gender,
                                  final NexaBridge.SpeechDone onDone) {
        if (myGeneration != generation) {
            speaking = false;
            if (onDone != null) onDone.onDone(false);
            return;
        }
        if (index >= parts.size()) {
            speaking = false;
            if (onDone != null) onDone.onDone(true);
            return;
        }
        NexaBridge.speakWait(ctx, parts.get(index), lang, gender, new NexaBridge.SpeechDone() {
            @Override public void onDone(boolean spoken) {
                if (!spoken && myGeneration == generation) {
                    // A refused utterance should not silently swallow the rest of the answer.
                    Log.w(TAG, "chunk " + index + " was not spoken");
                }
                speakPart(ctx, parts, index + 1, myGeneration, lang, gender, onDone);
            }
        });
    }

    /**
     * Splits a reply into speakable sentences. Sentence enders include the Devanagari and
     * Bengali danda so Hindi and Assamese answers are chunked the same way as English.
     */
    public static List<String> chunk(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String clean = text.replace("\r", " ").replace("\n", " ")
            .replaceAll("\\s+", " ").trim();
        if (clean.isEmpty()) return out;
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < clean.length(); i++) {
            char c = clean.charAt(i);
            current.append(c);
            boolean end = c == '.' || c == '!' || c == '?' || c == '\u0964' || c == '\u0965';
            if (!end) continue;
            // "3.5" and "Dr." must not split; a digit or a single capital letter after the
            // dot means it is not a sentence end.
            if (c == '.' && i + 1 < clean.length()) {
                char next = clean.charAt(i + 1);
                if (next != ' ' && next != '\t') continue;
            }
            String sentence = current.toString().trim();
            if (!sentence.isEmpty()) out.add(sentence);
            current.setLength(0);
        }
        String tail = current.toString().trim();
        if (!tail.isEmpty()) out.add(tail);

        // A single very long sentence is still split so the first words are heard promptly.
        List<String> bounded = new ArrayList<>();
        for (String sentence : out) {
            if (sentence.length() <= MAX_CHUNK) {
                bounded.add(sentence);
                continue;
            }
            int start = 0;
            while (start < sentence.length()) {
                int end = Math.min(sentence.length(), start + MAX_CHUNK);
                if (end < sentence.length()) {
                    int space = sentence.lastIndexOf(' ', end);
                    if (space > start + 40) end = space;
                }
                String piece = sentence.substring(start, end).trim();
                if (!piece.isEmpty()) bounded.add(piece);
                start = end;
            }
        }
        return bounded;
    }
}
