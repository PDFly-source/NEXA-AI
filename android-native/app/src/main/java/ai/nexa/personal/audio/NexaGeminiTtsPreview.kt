package ai.nexa.personal.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object NexaGeminiTtsPreview {
    private val client = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()
    @Volatile private var track: AudioTrack? = null

    fun speak(apiKey: String, text: String, voiceName: String): String {
        if (apiKey.isBlank()) return "Add a Gemini API key before voice preview."
        val allowed = setOf("Zephyr","Puck","Charon","Kore","Fenrir","Leda","Orus","Aoede","Callirrhoe","Autonoe","Enceladus","Iapetus","Umbriel","Algieba","Despina","Erinome","Algenib","Rasalgethi","Laomedeia","Achernar","Alnilam","Schedar","Gacrux","Pulcherrima","Achird","Zubenelgenubi","Vindemiatrix","Sadachbia","Sadaltager","Sulafat")
        val voice = voiceName.takeIf { it in allowed } ?: "Kore"
        val payload = JSONObject()
            .put("contents", org.json.JSONArray().put(JSONObject().put("parts", org.json.JSONArray().put(JSONObject().put("text", text)))))
            .put("generationConfig", JSONObject().put("responseModalities", org.json.JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)))))
        val req = Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-preview-tts:generateContent")
            .header("x-goog-api-key", apiKey).post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        return try {
            client.newCall(req).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) return "Gemini TTS HTTP ${response.code}; check API key/model access."
                val parts = JSONObject(body).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                var bytes: ByteArray? = null
                if (parts != null) for (i in 0 until parts.length()) {
                    val item = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                    if (item.optString("mimeType").contains("audio")) { bytes = Base64.decode(item.optString("data"), Base64.DEFAULT); break }
                }
                val pcm = bytes ?: return "Gemini returned no audio."
                stop()
                val rate = 24000
                val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                if (min <= 0) return "Unsupported audio output format."
                val player = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(maxOf(min, pcm.size)).setTransferMode(AudioTrack.MODE_STATIC).build()
                track = player
                player.write(pcm, 0, pcm.size); player.play()
                Thread.sleep((pcm.size * 1000L / (rate * 2L)).coerceAtMost(30000L) + 120L)
                player.stop(); player.release(); track = null
                "Gemini voice preview completed: $voice"
            }
        } catch (e: Exception) { stop(); "Gemini TTS preview failed: ${e.message?.take(100)}" }
    }
    fun stop() {
        runCatching { track?.pause(); track?.flush(); track?.stop(); track?.release() }
        track = null
    }
}

fun geminiVoiceNameForPreset(preset: String, gender: String): String = when (preset) {
    "male_classic" -> "Charon"
    "male_deep" -> "Fenrir"
    "male_fun" -> "Puck"
    "female_classic" -> "Kore"
    "female_sweet" -> "Aoede"
    "female_playful" -> "Zephyr"
    "female_bold" -> "Leda"
    else -> if (gender == "male") "Charon" else "Kore"
}
