package ai.nexa.personal.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import ai.nexa.personal.core.NexaPrefs
import java.util.Locale

/**
 * Sentence-chunked speech with barge-in.
 *
 * The first sentence is spoken the moment it exists, the rest follow without a gap, and any
 * new turn or stop() invalidates the queue so a stale sentence can never talk over the owner.
 */
class NexaTts(context: Context) {

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var queue: List<String> = emptyList()
    private var index = 0
    private var generation = 0
    private var onAllDone: (() -> Unit)? = null
    private val streamBuffer = StringBuilder()
    private var streamActive = false
    private var streamComplete = false
    private var utteranceInFlight = false
    private var lang = "en-IN"
    private var gender = "female"

    val isSpeaking: Boolean get() = queue.isNotEmpty()

    fun prepare() {
        if (tts != null) return
        tts = TextToSpeech(app) { status ->
            main.post {
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    applyVoice(lang, gender)
                    // Streaming can begin before Android finishes loading its TTS engine.
                    // Drain any sentences that arrived during initialization immediately.
                    if (queue.isNotEmpty() && !utteranceInFlight) speakNext(generation)
                } else {
                    finish(generation, false)
                }
            }
        }
    }

    fun speak(text: String, lang: String, gender: String, onDone: (() -> Unit)? = null) {
        val parts = chunk(text)
        if (parts.isEmpty()) {
            onDone?.invoke()
            return
        }
        stopQueueOnly()
        this.lang = lang
        this.gender = gender
        queue = parts
        index = 0
        onAllDone = onDone
        prepare()
        if (tts == null) {
            finish(generation, false)
            return
        }
        speakNext(generation)
    }

    /** Sentence-buffered local speech for token-streaming Ollama / embedded GGUF replies. */
    fun beginStreaming(lang: String, gender: String) {
        main.post {
            stopQueueOnly()
            this.lang = lang
            this.gender = gender
            streamBuffer.setLength(0)
            streamActive = true
            streamComplete = false
            prepare()
        }
    }

    fun appendStreaming(token: String) {
        if (token.isEmpty()) return
        main.post {
            if (!streamActive || streamComplete) return@post
            streamBuffer.append(token)
            enqueueCompleteStreamSentences()
        }
    }

    fun finishStreaming(onDone: (() -> Unit)? = null) {
        main.post {
            if (!streamActive) { onDone?.invoke(); return@post }
            streamComplete = true
            val tail = streamBuffer.toString().trim()
            streamBuffer.setLength(0)
            if (tail.isNotEmpty()) queue = queue + chunk(tail)
            onAllDone = onDone
            if (!utteranceInFlight && index < queue.size) speakNext(generation)
            else if (index >= queue.size && ready) speakNext(generation)
            else if (index >= queue.size && tts == null) finish(generation, false)
        }
    }

    private fun enqueueCompleteStreamSentences() {
        while (streamBuffer.isNotEmpty()) {
            val text = streamBuffer.toString()
            val boundary = text.indexOfFirst { it == '.' || it == '!' || it == '?' || it == '\u0964' || it == '\u0965' || it == '\n' }
            if (boundary < 0 && text.length < MAX_CHUNK) return
            val end = if (boundary >= 0) boundary + 1 else {
                val space = text.lastIndexOf(' ', MAX_CHUNK)
                if (space > 40) space else MAX_CHUNK
            }
            val part = text.substring(0, end).trim()
            streamBuffer.delete(0, end)
            if (part.isNotEmpty()) queue = queue + chunk(part)
            if (index < queue.size && !utteranceInFlight) speakNext(generation)
        }
    }
    private fun speakNext(turn: Int) {
        if (turn != generation || utteranceInFlight) return
        val engine = tts ?: run {
            finish(turn, false)
            return
        }
        if (!ready) {
            // The engine reports readiness on the main thread; stale turns cannot revive themselves.
            main.postDelayed({
                if (turn == generation && index < queue.size) speakNext(turn)
            }, 200)
            return
        }
        if (index >= queue.size) {
            if (streamActive && !streamComplete) return
            finish(turn, true)
            return
        }
        applyVoice(lang, gender)
        val line = queue[index]
        val id = "nexa-${turn}-${index}"
        index++
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                main.post { if (turn == generation) { utteranceInFlight = false; speakNext(turn) } }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                main.post { utteranceInFlight = false; finish(turn, false) }
            }
        })
        utteranceInFlight = true
        if (engine.speak(line, TextToSpeech.QUEUE_ADD, null, id) == TextToSpeech.ERROR) {
            utteranceInFlight = false
            finish(turn, false)
        }
    }

    private fun applyVoice(lang: String, gender: String) {
        val engine = tts ?: return
        val locale = localeOf(lang)
        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.getDefault())
        }
        try {
            // Presets must change the actual local preview even on Android engines whose
            // installed voice catalogue exposes only one gender-labelled voice.
            val preset = NexaPrefs.voicePreset.lowercase(Locale.US)
            val (pitch, rate) = profileForPreset(preset)
            engine.setPitch(pitch)
            engine.setSpeechRate(rate)

            val wantFemale = gender != "male"
            val voices = engine.voices?.filter { it.locale.language == locale.language }?.sortedBy { it.name.lowercase(Locale.US) }
                ?: return
            if (voices.isEmpty()) return
            // IMPORTANT: "female" contains the substring "male". A plain contains("male")
            // therefore classified many female engine voices as male and caused every male
            // preset/preview to sound female. Match explicit voice-name tokens instead.
            val genderMatches = voices.filter { voice ->
                val name = voice.name.lowercase(Locale.US)
                val femaleName = name.contains("female") || name.contains("woman") ||
                    Regex("(^|[^a-z])fem([_-]|$)").containsMatchIn(name)
                val maleName = !femaleName && (
                    Regex("(^|[^a-z])male([_-]|$)").containsMatchIn(name) ||
                    name.contains("#male_") || name.contains("-male_") ||
                    Regex("(^|[^a-z])man([_-]|$)").containsMatchIn(name)
                )
                if (wantFemale) femaleName else maleName
            }
            val candidates = genderMatches.ifEmpty { voices }
            // Prefer a voice whose engine name advertises the selected character. Android
            // engines expose different names, so use a deterministic per-preset fallback.
            val keywords = when (preset) {
                "male_classic", "female_classic" -> listOf("classic", "standard", "default", "natural")
                "male_deep" -> listOf("deep", "low", "bass", "rich")
                "male_fun" -> listOf("fun", "play", "bright", "energetic")
                "female_sweet" -> listOf("sweet", "soft", "warm", "gentle")
                "female_playful" -> listOf("playful", "play", "bright", "cheer")
                "female_bold" -> listOf("bold", "confident", "expressive", "strong")
                else -> emptyList()
            }
            val matched = candidates.firstOrNull { voice ->
                val name = voice.name.lowercase(Locale.US)
                keywords.any { key -> name.contains(key) }
            }
            val fallbackIndex = when (preset) {
                "male_deep", "female_sweet" -> 1
                "male_fun", "female_playful" -> 2
                "female_bold" -> 3
                else -> 0
            }
            engine.voice = matched ?: candidates[fallbackIndex.coerceAtMost(candidates.lastIndex)]
        } catch (e: Exception) {
            Log.w(TAG, "voice selection failed", e)
        }
    }

    private fun finish(turn: Int, spoken: Boolean) {
        if (turn != generation) return
        queue = emptyList()
        index = 0
        streamActive = false
        streamComplete = true
        streamBuffer.setLength(0)
        utteranceInFlight = false
        val done = onAllDone
        onAllDone = null
        done?.invoke()
    }

    /** Barge-in: nothing queued may speak. */
    fun stop() {
        generation++
        queue = emptyList()
        index = 0
        streamActive = false
        streamComplete = true
        streamBuffer.setLength(0)
        utteranceInFlight = false
        onAllDone = null
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
    }

    private fun stopQueueOnly() {
        generation++
        queue = emptyList()
        index = 0
        streamActive = false
        streamComplete = true
        streamBuffer.setLength(0)
        utteranceInFlight = false
        onAllDone = null
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        stop()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        ready = false
    }

    companion object {
        private const val TAG = "NexaTts"
        private const val MAX_CHUNK = 160

        internal fun profileForPreset(presetValue: String): Pair<Float, Float> =
            when (presetValue.lowercase(Locale.US)) {
                "male_classic" -> 0.82f to 0.98f
                "male_deep" -> 0.66f to 0.90f
                "male_fun" -> 0.96f to 1.12f
                "female_classic" -> 1.08f to 1.00f
                "female_sweet" -> 1.20f to 0.94f
                "female_playful" -> 1.16f to 1.12f
                "female_bold" -> 1.02f to 1.08f
                else -> 1.0f to 1.0f
            }

        fun localeOf(lang: String): Locale {
            if (lang.isBlank()) return Locale.getDefault()
            val parts = lang.replace('_', '-').split('-')
            return if (parts.size >= 2) Locale(parts[0], parts[1]) else Locale(parts[0])
        }

        /** Splits on English and Indic sentence enders, then bounds very long sentences. */
        fun chunk(text: String): List<String> {
            val clean = text.replace("\r", " ").replace("\n", " ")
                .replace(Regex("\\s+"), " ").trim()
            if (clean.isEmpty()) return emptyList()
            val sentences = ArrayList<String>()
            val current = StringBuilder()
            for (i in clean.indices) {
                val c = clean[i]
                current.append(c)
                val end = c == '.' || c == '!' || c == '?' || c == '\u0964' || c == '\u0965'
                if (!end) continue
                if (c == '.' && i + 1 < clean.length && clean[i + 1] != ' ') continue
                val sentence = current.toString().trim()
                if (sentence.isNotEmpty()) sentences.add(sentence)
                current.setLength(0)
            }
            val tail = current.toString().trim()
            if (tail.isNotEmpty()) sentences.add(tail)

            val bounded = ArrayList<String>()
            for (sentence in sentences) {
                if (sentence.length <= MAX_CHUNK) {
                    bounded.add(sentence)
                    continue
                }
                var start = 0
                while (start < sentence.length) {
                    var end = minOf(sentence.length, start + MAX_CHUNK)
                    if (end < sentence.length) {
                        val space = sentence.lastIndexOf(' ', end)
                        if (space > start + 40) end = space
                    }
                    val piece = sentence.substring(start, end).trim()
                    if (piece.isNotEmpty()) bounded.add(piece)
                    start = end
                }
            }
            return bounded
        }
    }
}
