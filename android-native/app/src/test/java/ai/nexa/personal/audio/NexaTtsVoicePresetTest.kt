package ai.nexa.personal.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class NexaTtsVoicePresetTest {
    @Test fun malePresetsHaveDistinctProfiles() {
        val classic = NexaTts.profileForPreset("male_classic")
        val deep = NexaTts.profileForPreset("male_deep")
        val funVoice = NexaTts.profileForPreset("male_fun")
        assertEquals(0.82f, classic.first)
        assertEquals(0.66f, deep.first)
        assertEquals(0.96f, funVoice.first)
        assertEquals(0.98f, classic.second)
        assertEquals(0.90f, deep.second)
        assertEquals(1.12f, funVoice.second)
    }

    @Test fun femalePresetsHaveDistinctProfiles() {
        val classic = NexaTts.profileForPreset("female_classic")
        val sweet = NexaTts.profileForPreset("female_sweet")
        val funVoice = NexaTts.profileForPreset("female_playful")
        val bold = NexaTts.profileForPreset("female_bold")
        assertEquals(1.08f, classic.first)
        assertEquals(1.20f, sweet.first)
        assertEquals(1.16f, funVoice.first)
        assertEquals(1.02f, bold.first)
        assertEquals(0.94f, sweet.second)
        assertEquals(1.12f, funVoice.second)
    }

    @Test fun unknownPresetUsesNeutralProfile() {
        assertEquals(1.0f to 1.0f, NexaTts.profileForPreset("unknown"))
    }
    @Test fun geminiPresetIdsMatchTheSevenProfileChoices() {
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
            assertEquals(voice, geminiVoiceNameForPreset(preset, if (preset.startsWith("male")) "male" else "female"))
        }
    }

    @Test fun unknownGeminiPresetUsesGenderFallback() {
        assertEquals("Fenrir", geminiVoiceNameForPreset("unknown", "male"))
        assertEquals("Kore", geminiVoiceNameForPreset("unknown", "female"))
    }

}
