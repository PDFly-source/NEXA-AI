package ai.nexa.personal.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class NexaGeminiVoiceMappingTest {
    @Test fun allSevenProfilePresetsMatchGeminiLiveVoices() {
        val expected = mapOf(
            "male_classic" to "Puck",
            "male_deep" to "Charon",
            "male_fun" to "Fenrir",
            "female_classic" to "Kore",
            "female_sweet" to "Aoede",
            "female_playful" to "Leda",
            "female_bold" to "Zephyr"
        )
        expected.forEach { (preset, voice) ->
            val gender = if (preset.startsWith("male_")) "male" else "female"
            assertEquals(preset, voice, geminiVoiceNameForPreset(preset, gender))
        }
    }

    @Test fun legacyUnknownPresetFallsBackByGender() {
        assertEquals("Puck", geminiVoiceNameForPreset("unknown", "male"))
        assertEquals("Kore", geminiVoiceNameForPreset("unknown", "female"))
    }
}
