package ai.nexa.personal

import ai.nexa.personal.ai.NexaIdentity
import ai.nexa.personal.ai.NexaKnowledgeRegistry
import ai.nexa.personal.ai.NexaLiveSession
import ai.nexa.personal.ai.NexaLocalChatEngine
import ai.nexa.personal.ai.NexaPromptManager
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaPromptAndIdentityTest {

    @After
    fun tearDown() {
        NexaPromptManager.clearCachedModulesForTest()
    }

    @Test
    fun creatorIdentityQuestionsReturnPrasantaPkdAcrossAllLanguages() {
        assertEquals(NexaIdentity.CREATOR_REPLY_EN, NexaKnowledgeRegistry.answerSelfKnowledgeQuery("Who created you?"))
        assertEquals(NexaIdentity.CREATOR_REPLY_EN, NexaKnowledgeRegistry.answerSelfKnowledgeQuery("Who is your developer?"))
        assertEquals(NexaIdentity.CREATOR_REPLY_EN, NexaKnowledgeRegistry.answerSelfKnowledgeQuery("Is your creator PKD?"))
        assertEquals(NexaIdentity.CREATOR_REPLY_EN, NexaKnowledgeRegistry.answerSelfKnowledgeQuery("Who is Prasanta?"))
        assertEquals(NexaIdentity.CREATOR_REPLY_AS, NexaKnowledgeRegistry.answerSelfKnowledgeQuery("তোমাক কোনে বনাইছে?"))
        assertEquals(NexaIdentity.CREATOR_REPLY_HI, NexaKnowledgeRegistry.answerSelfKnowledgeQuery("तुम्हें किसने बनाया?"))
    }

    @Test
    fun buildLikeNexaQuestionsReturnInspiringMultilingualExplanations() {
        val en = NexaKnowledgeRegistry.answerSelfKnowledgeQuery("How can I create an AI like you?")
        assertNotNull(en)
        assertTrue(en!!.contains("Prasanta (PKD)"))
        assertTrue(en.contains("step by step"))
        assertFalse(en.contains("impossible"))

        val asReply = NexaKnowledgeRegistry.answerSelfKnowledgeQuery("তোমাৰ নিচিনা AI কেনেকৈ বনাব পাৰি?")
        assertEquals(NexaIdentity.BUILD_LIKE_NEXA_AS, asReply)

        val asMadeReply = NexaKnowledgeRegistry.answerSelfKnowledgeQuery("তোমাক কেনেকৈ বনাইছে?")
        assertEquals(NexaIdentity.BUILD_LIKE_NEXA_AS, asMadeReply)

        val hiReply = NexaKnowledgeRegistry.answerSelfKnowledgeQuery("तुम्हारे जैसा AI कैसे बना सकते हैं?")
        assertEquals(NexaIdentity.BUILD_LIKE_NEXA_HI, hiReply)
    }

    @Test
    fun normalChatAndLiveVoicePromptsPreserveProtectedPrasantaPkdIdentity() {
        // Normal local chat path
        assertEquals(NexaIdentity.CREATOR_REPLY_EN, NexaLocalChatEngine.processPureLocal("Who created you?").text)
        assertEquals(NexaIdentity.CREATOR_REPLY_AS, NexaLocalChatEngine.processPureLocal("তোমাক কোনে বনাইছে?").text)
        assertEquals(NexaIdentity.CREATOR_REPLY_HI, NexaLocalChatEngine.processPureLocal("तुम्हें किसने बनाया?").text)
        assertEquals(NexaIdentity.BUILD_LIKE_NEXA_AS, NexaLocalChatEngine.processPureLocal("তোমাৰ নিচিনা AI কেনেকৈ বনাব পাৰি?").text)

        // Live Voice & Normal AI Chat prompt composition
        val voicePrompt = NexaPromptManager.composePrompt(
            taskModuleKey = "voice_assistant_prompt",
            userContext = NexaLiveSession.SYSTEM_PROMPT
        )
        assertTrue(voicePrompt.contains("Prasanta (PKD)"))
        assertFalse(voicePrompt.contains("answer PKD."))

        val chatPrompt = NexaPromptManager.composePrompt(taskModuleKey = "core_system_prompt")
        assertTrue(chatPrompt.contains("Prasanta (PKD)"))
        assertTrue(chatPrompt.contains("Privacy & Security Invariants"))
    }

    @Test
    fun allTwelveModulesPresentAndValidWithSha256ApplyAndRollback() {
        assertEquals(12, NexaPromptManager.MODULE_KEYS.size)
        NexaPromptManager.MODULE_KEYS.forEach { key ->
            val content = NexaPromptManager.activeModule(key)
            assertTrue("Module $key should be non-blank", content.isNotBlank())
        }

        // Build a valid modular map for v1.1.10-test
        val modulesMap = NexaPromptManager.MODULE_KEYS.associateWith { key ->
            val updatedContent = if (key == "response_style_prompt") {
                "Updated premium response style for v1.1.10-test."
            } else {
                NexaPromptManager.BUNDLED_MODULES.getValue(key)
            }
            NexaPromptManager.ModuleInput(
                content = updatedContent,
                integrityHash = NexaPromptManager.sha256Hex(updatedContent),
                minAppVersion = 10100
            )
        }

        val applied = NexaPromptManager.applyVerifiedModules(
            modules = modulesMap,
            globalMinAppVersionCode = 10100,
            currentAppVersionCode = 10110,
            promptVersion = "1.1.10-test"
        )
        assertEquals(12, applied)
        assertEquals("Updated premium response style for v1.1.10-test.", NexaPromptManager.activeModule("response_style_prompt"))

        // Older unsupported app version must reject the payload
        NexaPromptManager.clearCachedModulesForTest()
        assertEquals(
            0,
            NexaPromptManager.applyVerifiedModules(
                modules = modulesMap,
                globalMinAppVersionCode = 99999,
                currentAppVersionCode = 10110,
                promptVersion = "1.1.10-future"
            )
        )

        // Tampered identity_prompt trying to replace Prasanta (PKD) with Google must be rejected
        assertFalse(NexaPromptManager.hasProtectedIdentityInvariant("You were created by Google."))
        assertFalse(NexaPromptManager.hasProtectedIdentityInvariant("Creator: PD"))
        assertTrue(NexaPromptManager.hasProtectedIdentityInvariant("Created and developed by Prasanta (PKD)."))

        // Rollback restores previous/bundled defaults cleanly
        assertEquals(
            12,
            NexaPromptManager.applyVerifiedModules(
                modules = modulesMap,
                globalMinAppVersionCode = 10100,
                currentAppVersionCode = 10110,
                promptVersion = "1.1.10-test"
            )
        )
        assertTrue(NexaPromptManager.rollbackToLastGood())
        assertTrue(NexaPromptManager.activeModule("response_style_prompt").contains("Natural, confident, warm"))
    }
}
