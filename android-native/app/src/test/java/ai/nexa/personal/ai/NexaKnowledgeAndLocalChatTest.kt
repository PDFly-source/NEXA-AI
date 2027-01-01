package ai.nexa.personal.ai

import ai.nexa.personal.core.NexaAvatarCatalog
import ai.nexa.personal.plugins.NexaPluginRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaKnowledgeAndLocalChatTest {

    @Test
    fun manifestMatchesLivePluginAndAvatarRegistries() {
        val m = NexaKnowledgeRegistry.buildManifest()
        assertEquals(NexaPluginRegistry.allPlugins.size, m.pluginCount)
        assertEquals(56, m.pluginCount)
        assertEquals(NexaAvatarCatalog.ALL_AVATARS.size, m.avatarCount)
        assertEquals(34, m.avatarCount)
        assertEquals(6, m.glassPresetCount)
        assertEquals("Created and developed by Prasanta (PKD)", m.creatorAttribution)
        assertTrue(m.features.size >= 18)
    }

    @Test
    fun multilingualSelfKnowledgeAnswersCoverAssameseHindiEnglish() {
        val creator = NexaKnowledgeRegistry.answerSelfKnowledgeQuery("who created you?")
        assertNotNull(creator)
        assertTrue(creator!!.contains("PKD"))

        val pluginsAs = NexaKnowledgeRegistry.answerSelfKnowledgeQuery("NEXA, tumar plugins kiman ase?")
        assertNotNull(pluginsAs)
        assertTrue(pluginsAs!!.contains("56"))

        val avatarsAll = NexaKnowledgeRegistry.answerSelfKnowledgeQuery("Tell me all 34 avatar names")
        assertNotNull(avatarsAll)
        assertTrue(avatarsAll!!.contains("Aria"))
        assertTrue(avatarsAll.contains("Victor"))
        assertTrue(avatarsAll.contains("Crystal"))
        assertTrue(avatarsAll.contains("Emerald"))

        val profileAs = NexaKnowledgeRegistry.answerSelfKnowledgeQuery("Profile & Memory kot pam?")
        assertNotNull(profileAs)
        assertTrue(profileAs!!.contains("Profile & Memory"))

        val localVsOnline = NexaKnowledgeRegistry.answerSelfKnowledgeQuery("What is the difference between local and online?")
        assertNotNull(localVsOnline)
        assertTrue(localVsOnline!!.contains("strictly local-only", ignoreCase = true))
    }

    @Test
    fun promptManagerExposesAll12ModulesAndComposesDeterministically() {
        assertEquals(12, NexaPromptManager.MODULE_KEYS.size)
        val composed = NexaPromptManager.composePrompt(taskModuleKey = "text_to_nexa_prompt")
        assertTrue(composed.contains("PKD"))
        assertTrue(composed.contains("NOT end-to-end encryption"))
        assertTrue(composed.contains("Type to NEXA runs strictly locally"))
        assertTrue(composed.contains("Plugins (56)"))
        assertTrue(composed.contains("Avatars (34)"))
    }

    @Test
    fun localChatEngineBlocksOnlineToolsAndRunsLocalActionsWithoutApi() {
        val blockedWeb = NexaLocalChatEngine.processPureLocal("Web search Kotlin", localOnlyMode = true)
        assertTrue(blockedWeb.blockedOnline)
        assertEquals(LocalToolClassification.ONLINE, blockedWeb.classification)

        val blockedWeather = NexaLocalChatEngine.processPureLocal("Weather today", localOnlyMode = true)
        assertTrue(blockedWeather.blockedOnline)

        val blockedNews = NexaLocalChatEngine.processPureLocal("Latest news", localOnlyMode = true)
        assertTrue(blockedNews.blockedOnline)

        val math = NexaLocalChatEngine.processPureLocal("25 * 4", localOnlyMode = true)
        assertFalse(math.blockedOnline)
        assertTrue(math.text.contains("100"))

        val tr = NexaLocalChatEngine.processPureLocal("Translate hello", localOnlyMode = true)
        assertFalse(tr.blockedOnline)
        assertTrue(tr.text.contains("নমস্কাৰ") || tr.text.contains("Nomoskar"))

        val summary = NexaLocalChatEngine.processPureLocal(
            "Summarize: First sentence is important. Second sentence adds detail. Third sentence is extra.",
            localOnlyMode = true
        )
        assertFalse(summary.blockedOnline)
        assertTrue(summary.text.contains("First sentence is important."))
        assertTrue(summary.text.contains("Second sentence adds detail."))

        val knowledge = NexaLocalChatEngine.processPureLocal("How many plugins do you have?", localOnlyMode = true)
        assertFalse(knowledge.blockedOnline)
        assertTrue(knowledge.text.contains("56"))
    }
}
