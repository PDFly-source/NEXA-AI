package ai.nexa.personal.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Single source of truth for the seven Gemini voices shown in Profile and used by Live. */
internal fun geminiVoiceNameForPreset(preset: String, gender: String): String = when (preset.lowercase()) {
    // Keep this mapping byte-for-byte aligned with NexaLiveSession.voiceName().
    // Exact voice IDs declared by NEXA – Profile & Memory.html.
    "male_classic" -> "Puck"
    "male_deep" -> "Charon"
    "male_fun" -> "Fenrir"
    "female_classic" -> "Kore"
    "female_sweet" -> "Aoede"
    "female_playful" -> "Leda"
    "female_bold" -> "Zephyr"
    else -> if (gender.equals("male", true)) "Puck" else "Kore"
}

/**
 * Uses the same Gemini prebuilt voice IDs as NEXA Live, so the Profile preview is not
 * a local Android TTS voice pretending to be the selected character.
 *
 * Call from Dispatchers.IO. API errors are returned to the UI; never silently fall back
 * to a different-sounding device voice.
 */
object NexaGeminiTtsPreview {
    private const val MODEL = "gemini-2.5-flash-preview-tts"
    private val lock = Any()
    @Volatile private var activeTrack: AudioTrack? = null
    @Volatile private var activeConnection: HttpURLConnection? = null

    fun speak(apiKey: String, text: String, voiceName: String): String {
        if (apiKey.isBlank()) return "Add and save your Google AI Studio API key before previewing voices."
        stop()
        val connection = (URL("https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent").openConnection() as HttpURLConnection)
        synchronized(lock) { activeConnection = connection }
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 45_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("x-goog-api-key", apiKey)
            val request = JSONObject()
                .put("contents", org.json.JSONArray().put(
                    JSONObject().put("role", "user").put("parts",
                        org.json.JSONArray().put(JSONObject().put("text", text)))
                ))
                .put("generationConfig", JSONObject()
                    .put("responseModalities", org.json.JSONArray().put("AUDIO"))
                    .put("speechConfig", JSONObject().put("voiceConfig",
                        JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voiceName)))))
            connection.outputStream.use { it.write(request.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull()
                return "Voice preview failed ($code): " + (detail?.takeIf { it.isNotBlank() } ?: "Check API key and Gemini TTS access.")
            }
            val root = JSONObject(body)
            val parts = root.optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")
            var encoded = ""
            var mime = ""
            if (parts != null) for (i in 0 until parts.length()) {
                val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                encoded = inline.optString("data")
                mime = inline.optString("mimeType")
                if (encoded.isNotBlank()) break
            }
            if (encoded.isBlank()) return "Gemini TTS returned no audio. Check whether this model is enabled for your API key."
            val bytes = Base64.decode(encoded, Base64.DEFAULT)
            val wav = parseWav(bytes)
            if (wav == null) return "Unsupported preview audio format: $mime"
            playPcm(wav.pcm, wav.sampleRate, wav.channels)
            return "Preview played · $voiceName"
        } catch (e: Exception) {
            return "Voice preview error: " + (e.message ?: e.javaClass.simpleName)
        } finally {
            connection.disconnect()
            synchronized(lock) {
                if (activeConnection === connection) activeConnection = null
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            runCatching { activeTrack?.pause() }
            runCatching { activeTrack?.flush() }
            runCatching { activeTrack?.stop() }
            runCatching { activeTrack?.release() }
            activeTrack = null
            runCatching { activeConnection?.disconnect() }
            activeConnection = null
        }
    }

    private data class Wav(val pcm: ByteArray, val sampleRate: Int, val channels: Int)

    private fun parseWav(bytes: ByteArray): Wav? {
        // Gemini generateContent TTS returns raw little-endian PCM (audio/pcm), not a WAV
        // container. Google documents 24 kHz, mono, 16-bit PCM for this response.
        if (bytes.size >= 4 && String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") {
            return if (bytes.isNotEmpty() && bytes.size % 2 == 0) Wav(bytes, 24_000, 1) else null
        }
        if (bytes.size < 44 || String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        fun u16(i: Int) = (bytes[i].toInt() and 0xff) or ((bytes[i + 1].toInt() and 0xff) shl 8)
        fun u32(i: Int) = (bytes[i].toInt() and 0xff) or ((bytes[i + 1].toInt() and 0xff) shl 8) or
            ((bytes[i + 2].toInt() and 0xff) shl 16) or ((bytes[i + 3].toInt() and 0xff) shl 24)
        var offset = 12
        var rate = 24_000
        var channels = 1
        var bits = 16
        var dataOffset = -1
        var dataLength = 0
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = u32(offset + 4).coerceAtLeast(0)
            val start = offset + 8
            if (start + size > bytes.size) break
            when (id) {
                "fmt " -> if (size >= 16) {
                    channels = u16(start + 2)
                    rate = u32(start + 4)
                    bits = u16(start + 14)
                }
                "data" -> {
                    dataOffset = start
                    dataLength = size
                    break
                }
            }
            offset = start + size + (size and 1)
        }
        if (dataOffset < 0 || bits != 16 || (channels != 1 && channels != 2) || rate <= 0) return null
        return Wav(bytes.copyOfRange(dataOffset, dataOffset + dataLength), rate, channels)
    }

    private fun playPcm(pcm: ByteArray, sampleRate: Int, channels: Int) {
        val channelMask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate).setChannelMask(channelMask).build()
        val minBuffer = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(8192, minBuffer.takeIf { it > 0 } ?: 8192))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        synchronized(lock) { activeTrack = track }
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            stop()
            throw IllegalStateException("Android audio output could not initialize")
        }
        // Streaming mode must start before writing; otherwise a long preview can block
        // forever once the small stream buffer fills.
        track.play()
        var offset = 0
        while (offset < pcm.size && !Thread.currentThread().isInterrupted) {
            val written = track.write(pcm, offset, pcm.size - offset)
            if (written <= 0) {
                stop()
                throw IllegalStateException("Android audio output rejected the preview ($written)")
            }
            offset += written
        }
        if (offset < pcm.size) {
            stop()
            throw InterruptedException("Voice preview was stopped")
        }
        val frames = pcm.size / (2 * channels)
        while (track.playbackHeadPosition < frames && !Thread.currentThread().isInterrupted) {
            Thread.sleep(35)
        }
        if (Thread.currentThread().isInterrupted) {
            stop()
            throw InterruptedException("Voice preview was stopped")
        }
        synchronized(lock) {
            if (activeTrack === track) {
                runCatching { track.stop() }
                runCatching { track.release() }
                activeTrack = null
            }
        }
    }
}
