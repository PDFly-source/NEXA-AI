package ai.nexa.personal.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class NexaGeminiVoiceMappingTest {
    @Test fun allSevenProfilePresetsMatchGeminiLiveVoices() {
        val expected = mapOf(
            "male_classic" to "Fenrir",
            "male_deep" to "Orus",
            "male_fun" to "Puck",
            "female_classic" to "Aoede",
            "female_sweet" to "Kore",
            "female_playful" to "Leda",
            "female_bold" to "Zephyr"
        )
        expected.forEach { (preset, voice) ->
            val gender = if (preset.startsWith("male_")) "male" else "female"
            assertEquals(preset, voice, geminiVoiceNameForPreset(preset, gender))
        }
    }

    @Test fun legacyUnknownPresetFallsBackByGender() {
        assertEquals("Fenrir", geminiVoiceNameForPreset("unknown", "male"))
        assertEquals("Aoede", geminiVoiceNameForPreset("unknown", "female"))
    }
}
