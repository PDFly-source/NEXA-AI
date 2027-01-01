package ai.nexa.personal.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import ai.nexa.personal.core.NexaPrefs
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Single centralized NEXA Main Voice coordinator (Priority B).
 *
 * Ensures every NEXA-generated spoken output (chat, call/number confirmation, caller
 * announcements, Hey NEXA responses, reminders/alarms, calendar, vision, battery alerts,
 * routines, and Mission Studio tools) uses the exact same voice engine, style, preset,
 * language, and audio-focus lifecycle — preventing duplicate or mismatched second voices.
 */
object NexaMainVoice {

    @Volatile
    private var sharedTts: NexaTts? = null

    @Volatile
    private var focusRequest: AudioFocusRequest? = null

    private val pendingQueue = CopyOnWriteArrayList<Triple<String, String, (() -> Unit)?>>()

    @Synchronized
    private fun engine(context: Context): NexaTts {
        val existing = sharedTts
        if (existing != null) return existing
        return NexaTts(context.applicationContext).also {
            it.prepare()
            sharedTts = it
        }
    }

    fun prepare(context: Context) {
        engine(context)
    }

    val isSpeaking: Boolean
        get() = sharedTts?.isSpeaking == true

    fun currentVoiceSignature(
        language: String = NexaPrefs.language,
        gender: String = NexaPrefs.voiceGender,
        preset: String = NexaPrefs.voicePreset
    ): String = "${language.ifBlank { "en-IN" }}:${gender.ifBlank { "female" }}:${preset.ifBlank { "female_classic" }}"

    fun lastVoiceNotice(): String = sharedTts?.lastVoiceNotice().orEmpty()

    @Volatile private var lastSpokenNormalized: String = ""
    @Volatile private var lastSpokenAtMs: Long = 0L

    fun speak(
        context: Context,
        text: String,
        language: String = NexaPrefs.language,
        gender: String = NexaPrefs.voiceGender,
        queueIfBusy: Boolean = false,
        onDone: (() -> Unit)? = null
    ) {
        val rawClean = text.trim()
        if (rawClean.isBlank()) {
            onDone?.invoke()
            return
        }
        val clean = ai.nexa.personal.ai.NexaEmotionEngine.stripRoboticPhrases(rawClean, language)
        val now = System.currentTimeMillis()
        val norm = clean.lowercase(java.util.Locale.US)
        if (norm == lastSpokenNormalized && (now - lastSpokenAtMs) < 1200L) {
            onDone?.invoke()
            return
        }
        lastSpokenNormalized = norm
        lastSpokenAtMs = now
        val appCtx = context.applicationContext
        val tts = engine(appCtx)
        if (queueIfBusy && tts.isSpeaking) {
            if (pendingQueue.size < 4 && pendingQueue.none { it.first.equals(clean, ignoreCase = true) }) {
                pendingQueue.add(Triple(clean, language, onDone))
            }
            return
        }
        requestTransientFocus(appCtx)
        tts.speak(clean, language, gender) {
            abandonFocus(appCtx)
            onDone?.invoke()
            val next = pendingQueue.firstOrNull()
            if (next != null) {
                pendingQueue.remove(next)
                speak(appCtx, next.first, next.second, NexaPrefs.voiceGender, queueIfBusy = false, onDone = next.third)
            }
        }
    }

    fun stop(context: Context? = null) {
        pendingQueue.clear()
        sharedTts?.stop()
        if (context != null) abandonFocus(context.applicationContext)
    }

    fun shutdown(context: Context? = null) {
        pendingQueue.clear()
        sharedTts?.shutdown()
        sharedTts = null
        if (context != null) abandonFocus(context.applicationContext)
    }

    private fun requestTransientFocus(context: Context) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .build()
                    .also { focusRequest = it }
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            }
        }
    }

    private fun abandonFocus(context: Context) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
    }
}
