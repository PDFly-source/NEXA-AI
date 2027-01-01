package ai.nexa.personal

import ai.nexa.personal.ai.NexaEmotionEngine
import ai.nexa.personal.ai.NexaEmotionPriority
import ai.nexa.personal.ai.NexaLocalChatEngine
import ai.nexa.personal.ai.NexaPromptManager
import ai.nexa.personal.audio.NexaSpeechDelivery
import ai.nexa.personal.audio.NexaSpeechMood
import ai.nexa.personal.audio.NexaSpeechStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NexaVoice2AndBrandingTest {

    @Test
    fun `robotic default phrases are detected and stripped`() {
        assertTrue(NexaEmotionEngine.isRoboticDefault("May I help you?"))
        assertTrue(NexaEmotionEngine.isRoboticDefault("How may I assist you today?"))
        assertFalse(NexaEmotionEngine.isRoboticDefault("Kowa, ki hol?"))

        val cleaned = NexaEmotionEngine.stripRoboticPhrases("Sure, I set your alarm for 7 AM.", "en-IN", 0)
        assertFalse(cleaned.startsWith("Sure", ignoreCase = true))
        assertTrue(cleaned.contains("alarm", ignoreCase = true))

        val replaced = NexaEmotionEngine.stripRoboticPhrases("May I help you?", "as-IN", 0)
        assertFalse(replaced.contains("May I help you", ignoreCase = true))
        assertTrue(replaced.isNotBlank())
    }

    @Test
    fun `natural wake openings are non-robotic in Assamese Hindi and English`() {
        val asOpening = NexaEmotionEngine.naturalWakeOpening("as-IN", 0)
        val hiOpening = NexaEmotionEngine.naturalWakeOpening("hi-IN", 0)
        val enOpening = NexaEmotionEngine.naturalWakeOpening("en-IN", 0)

        listOf(asOpening, hiOpening, enOpening).forEach { opening ->
            assertTrue(opening.isNotBlank())
            assertFalse(NexaEmotionEngine.isRoboticDefault(opening))
        }
    }

    @Test
    fun `eight tier emotion priority resolves context and prevents lower tier overrides`() {
        assertEquals(
            NexaEmotionPriority.HAPPINESS_CELEBRATION,
            NexaEmotionEngine.detectEmotion("NEXA, moi exam pass korilu!")
        )
        assertEquals(
            NexaEmotionPriority.HUMOUR_LAUGHTER,
            NexaEmotionEngine.detectEmotion("Hahaha that joke was so funny")
        )
        assertEquals(
            NexaEmotionPriority.SADNESS_EMPATHY,
            NexaEmotionEngine.detectEmotion("Aji bohut dukh lagise, I feel lonely")
        )
        assertEquals(
            NexaEmotionPriority.PLAYFUL_FLIRTY,
            NexaEmotionEngine.detectEmotion("NEXA, tumi muk bhal pua ne?")
        )
        // Serious context MUST override playful/flirty cues
        assertEquals(
            NexaEmotionPriority.SERIOUS_SENSITIVE,
            NexaEmotionEngine.detectEmotion("My bank OTP was stolen, miss you NEXA")
        )
        // Emergency MUST override everything including humour/playful
        assertEquals(
            NexaEmotionPriority.EMERGENCY_SAFETY,
            NexaEmotionEngine.detectEmotion("Emergency accident help me haha")
        )
    }

    @Test
    fun `companion replies work in Assamese Hindi and English without robotic defaults`() {
        val asPass = NexaEmotionEngine.buildCompanionReply("NEXA, moi exam pass korilu!", "as-IN")
        assertNotNull(asPass)
        assertTrue(asPass!!.contains("Congratulations", ignoreCase = true) || asPass.contains("parila", ignoreCase = true))

        val missYou = NexaEmotionEngine.buildCompanionReply("Miss you NEXA", "as-IN")
        assertNotNull(missYou)
        assertFalse(NexaEmotionEngine.isRoboticDefault(missYou))

        val serious = NexaEmotionEngine.buildCompanionReply("Bank fraud OTP issue", "en-IN")
        assertNotNull(serious)
        assertFalse(serious!!.contains("haha", ignoreCase = true))

        val localPass = NexaLocalChatEngine.processPureLocal("NEXA, moi exam pass korilu!", preferredLang = "as-IN")
        assertTrue(localPass.ok)
        assertEquals("Companion • Local", localPass.sourceTag)
    }

    @Test
    fun `speech style resolves distinct prosody for serious warm and playful moods`() {
        val serious = NexaSpeechStyle.resolve("My bank OTP was hacked.", NexaSpeechDelivery.CALL_STYLE, "en-IN")
        val joyful = NexaSpeechStyle.resolve("Congratulations! Exam pass korilu!", NexaSpeechDelivery.CALL_STYLE, "as-IN")
        val playful = NexaSpeechStyle.resolve("Miss you NEXA", NexaSpeechDelivery.CALL_STYLE, "as-IN")

        assertEquals(NexaSpeechMood.CALM_SERIOUS, serious.mood)
        assertEquals(NexaSpeechMood.JOYFUL, joyful.mood)
        assertEquals(NexaSpeechMood.PLAYFUL, playful.mood)
        assertTrue(joyful.pitch > serious.pitch)
    }

    @Test
    fun `bundled prompt modules enforce Voice 2_0 and Prasanta PKD identity`() {
        val voicePrompt = NexaPromptManager.BUNDLED_MODULES["voice_assistant_prompt"].orEmpty()
        val stylePrompt = NexaPromptManager.BUNDLED_MODULES["response_style_prompt"].orEmpty()
        val identityPrompt = NexaPromptManager.BUNDLED_MODULES["identity_prompt"].orEmpty()

        assertTrue(voicePrompt.contains("Voice 2.0"))
        assertTrue(voicePrompt.contains("8-tier Emotion Priority"))
        assertTrue(stylePrompt.contains("May I help you?"))
        assertTrue(identityPrompt.contains("Prasanta (PKD)"))
    }

    @Test
    fun `new official NEXA logo assets and adaptive launcher XMLs exist`() {
        val resRoot = listOf(
            File("src/main/res"),
            File("app/src/main/res"),
            File("android-native/app/src/main/res")
        ).firstOrNull { it.exists() }
        assertNotNull("Expected Android res directory", resRoot)
        val res = resRoot!!

        val requiredPaths = listOf(
            "mipmap-mdpi/ic_launcher.png",
            "mipmap-hdpi/ic_launcher.png",
            "mipmap-xhdpi/ic_launcher.png",
            "mipmap-xxhdpi/ic_launcher.png",
            "mipmap-xxxhdpi/ic_launcher.png",
            "mipmap-anydpi-v26/ic_launcher.xml",
            "mipmap-anydpi-v26/ic_launcher_round.xml",
            "drawable/ic_launcher_background.xml",
            "drawable-nodpi/ic_launcher_foreground.png",
            "drawable-nodpi/nexa_brand_logo.png",
            "drawable-nodpi/nexa_core_orb.webp"
        )
        requiredPaths.forEach { rel ->
            val file = File(res, rel)
            assertTrue("Missing branding asset: ${file.path}", file.exists() && file.length() > 0L)
        }
    }
}
