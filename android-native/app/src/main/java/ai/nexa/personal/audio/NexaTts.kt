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
    private var lang = "en-IN"
    private var gender = "female"

    val isSpeaking: Boolean get() = queue.isNotEmpty()

    fun prepare() {
        if (tts != null) return
        tts = TextToSpeech(app) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                applyVoice(lang, gender)
            } else {
                main.post { finish(generation, false) }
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

    private fun speakNext(turn: Int) {
        if (turn != generation) return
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
            finish(turn, true)
            return
        }
        applyVoice(lang, gender)
        val line = queue[index]
        val prosody = NexaSpeechStyle.resolve(line, NexaSpeechDelivery.CALL_STYLE, lang)
        val (basePitch, baseRate) = presetProsody(NexaPrefs.voicePreset.lowercase(Locale.US), true)
        engine.setPitch((basePitch * prosody.pitch).coerceIn(0.75f, 1.25f))
        engine.setSpeechRate((baseRate * prosody.rate).coerceIn(0.82f, 1.15f))
        val id = "nexa-${turn}-${index}"
        index++
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                // Preserve a short natural breath between TTS chunks. Immediate
                // QUEUE_FLUSH on the next chunk can sound clipped on slower Android engines.
                main.postDelayed({ if (turn == generation) speakNext(turn) }, pauseAfter(line))
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                main.post { finish(turn, false) }
            }
        })
        if (engine.speak(line, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.ERROR) {
            finish(turn, false)
        }
    }

    fun lastVoiceNotice(): String = lastAvailabilityNote

    @Volatile private var lastAvailabilityNote: String = ""

    private fun applyVoice(lang: String, gender: String) {
        val engine = tts ?: return
        val locale = localeOf(lang)
        var result = engine.setLanguage(locale)
        if ((result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) && locale.country.isNotBlank()) {
            result = engine.setLanguage(Locale(locale.language))
        }
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            lastAvailabilityNote = "TTS voice data for ${locale.displayLanguage} is not installed on this device."
            engine.setLanguage(Locale.getDefault())
        }
        try {
            val wantFemale = gender != "male"
            val voices = engine.voices?.filter { it.locale.language == locale.language }
                ?.sortedBy { it.name.lowercase(Locale.US) } ?: return
            if (voices.isEmpty()) {
                lastAvailabilityNote = "No TTS voice installed for ${locale.displayLanguage}."
                return
            }
            val preset = NexaPrefs.voicePreset.lowercase(Locale.US)
            val genderMatches = voices.filter { voice ->
                val name = voice.name.lowercase(Locale.US)
                val features = voice.features?.map { it.lowercase(Locale.US) }.orEmpty()
                val explicitFemale = isFemaleVoice(name, features)
                val explicitMale = isMaleVoice(name, features)
                if (wantFemale) explicitFemale || !explicitMale else explicitMale
            }

            if (!wantFemale && genderMatches.isEmpty()) {
                // Device TTS engine has no labelled male voice; never pretend a female voice is male.
                lastAvailabilityNote = "No dedicated male ${locale.displayLanguage} voice installed on this phone; using pitch-adjusted voice."
            } else {
                lastAvailabilityNote = ""
            }

            val candidates = genderMatches.ifEmpty { voices }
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
            val (pitch, rate) = presetProsody(preset, wantFemale && genderMatches.isNotEmpty() || !wantFemale && genderMatches.isNotEmpty())
            engine.setPitch(pitch)
            engine.setSpeechRate(rate)
        } catch (e: Exception) {
            Log.w(TAG, "voice selection failed", e)
        }
    }

    private fun isFemaleVoice(name: String, features: List<String>): Boolean =
        name.contains("female") || name.contains("woman") || name.contains("fem") ||
            features.any { it == "female" || it.contains("gender=female") } ||
            GOOGLE_FEMALE_SUFFIXES.any { name.contains(it) }

    private fun isMaleVoice(name: String, features: List<String>): Boolean =
        !isFemaleVoice(name, features) && (
            name.contains("male") || name.contains("man") ||
                features.any { it == "male" || it.contains("gender=male") } ||
                GOOGLE_MALE_SUFFIXES.any { name.contains(it) }
            )

    private fun presetProsody(preset: String, hasNativeGenderVoice: Boolean): Pair<Float, Float> =
        when (preset) {
            "male_deep" -> (if (hasNativeGenderVoice) 0.78f else 0.70f) to 0.92f
            "male_classic" -> (if (hasNativeGenderVoice) 0.90f else 0.78f) to 0.98f
            "male_fun" -> (if (hasNativeGenderVoice) 0.98f else 0.86f) to 1.07f
            "female_sweet" -> 1.12f to 0.96f
            "female_playful" -> 1.16f to 1.06f
            "female_bold" -> 0.98f to 1.00f
            else -> 1.04f to 0.98f // female_classic
        }

    private fun finish(turn: Int, spoken: Boolean) {
        if (turn != generation) return
        queue = emptyList()
        index = 0
        val done = onAllDone
        onAllDone = null
        done?.invoke()
    }

    /** Barge-in: nothing queued may speak. */
    fun stop() {
        generation++
        queue = emptyList()
        index = 0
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
        private val GOOGLE_FEMALE_SUFFIXES = listOf("-ena-", "-enc-", "-hia-", "-hic-", "-sfg-", "-tpf-")
        private val GOOGLE_MALE_SUFFIXES = listOf("-end-", "-ene-", "-hid-", "-hie-", "-iom-", "-iol-", "-gbd-", "-tpd-")

        /** Conversational gap after a speech chunk; terminal punctuation gets a longer breath. */
        fun pauseAfter(chunk: String): Long {
            val last = chunk.trimEnd().lastOrNull() ?: return 70L
            return when (last) {
                '?', '!', '.', '\u0964', '\u0965' -> 230L
                ',', ';', ':' -> 100L
                else -> 70L
            }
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
                val end = c == '.' || c == '!' || c == '?' || c == ',' || c == '\u0964' || c == '\u0965'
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
