package ai.nexa.personal.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaAccountVaultTest {

    @Test
    fun hashUidIsDeterministicNonRawAndDistinctPerAccount() {
        val a1 = NexaAccountVault.hashUid("google-sub-account-A")
        val a2 = NexaAccountVault.hashUid("google-sub-account-A")
        val b = NexaAccountVault.hashUid("google-sub-account-B")

        assertEquals(a1, a2)
        assertNotEquals(a1, b)
        assertEquals(32, a1.length)
        assertTrue(!a1.contains("account-A"))
        assertTrue(!b.contains("account-B"))
    }

    @Test
    fun mergePreservesValidLocalDataWhenRemoteIsEmptyOrDefaults() {
        val local = AccountProfileSnapshot(
            uid = "sub-A",
            firstName = "Aarav",
            lastName = "Sharma",
            language = "hi-IN",
            voiceGender = "male",
            voicePreset = "male_deep",
            themeId = "aurora",
            memoryText = "Lives in Guwahati",
            pluginStatesJson = """{"weather":{"enabled":true}}""",
            todosJson = """[{"id":"t1","title":"Buy milk"}]""",
            notesJson = """[{"id":"n1","text":"Project note"}]""",
            expensesJson = """[{"id":"e1","amount":250}]""",
            shoppingJson = """[{"item":"Rice"}]""",
            learningJson = """[{"topic":"Kotlin"}]""",
            smartRules = listOf("Morning brief|08:00|brief"),
            syncVersion = 2,
            updatedAtMs = 2000L
        )
        val emptyRemote = AccountProfileSnapshot(
            uid = "sub-A",
            firstName = "",
            lastName = "",
            language = "",
            voiceGender = "",
            voicePreset = "",
            themeId = "",
            memoryText = "",
            pluginStatesJson = "{}",
            todosJson = "[]",
            notesJson = "[]",
            expensesJson = "[]",
            shoppingJson = "[]",
            learningJson = "[]",
            smartRules = emptyList(),
            syncVersion = 5, // even higher version must NOT wipe local with empty defaults
            updatedAtMs = 9999L
        )

        val merged = NexaAccountMergePolicy.merge(local, emptyRemote)
        assertEquals("Aarav", merged.firstName)
        assertEquals("Sharma", merged.lastName)
        assertEquals("hi-IN", merged.language)
        assertEquals("male", merged.voiceGender)
        assertEquals("male_deep", merged.voicePreset)
        assertEquals("aurora", merged.themeId)
        assertEquals("Lives in Guwahati", merged.memoryText)
        assertEquals(local.pluginStatesJson, merged.pluginStatesJson)
        assertEquals(local.todosJson, merged.todosJson)
        assertEquals(local.notesJson, merged.notesJson)
        assertEquals(local.expensesJson, merged.expensesJson)
        assertEquals(local.shoppingJson, merged.shoppingJson)
        assertEquals(local.learningJson, merged.learningJson)
        assertEquals(local.smartRules, merged.smartRules)
        assertEquals(5, merged.syncVersion)
        assertEquals(9999L, merged.updatedAtMs)
    }

    @Test
    fun mergePrefersNewerRemoteWhenNonEmpty() {
        val local = AccountProfileSnapshot(
            uid = "sub-A",
            firstName = "Old",
            memoryText = "Old memory",
            todosJson = """[{"id":"t1","title":"Old"}]""",
            syncVersion = 1,
            updatedAtMs = 100L
        )
        val remote = AccountProfileSnapshot(
            uid = "sub-A",
            firstName = "New",
            memoryText = "Updated memory",
            todosJson = """[{"id":"t2","title":"New"}]""",
            syncVersion = 3,
            updatedAtMs = 500L
        )

        val merged = NexaAccountMergePolicy.merge(local, remote)
        assertEquals("New", merged.firstName)
        assertEquals("Updated memory", merged.memoryText)
        assertEquals("""[{"id":"t2","title":"New"}]""", merged.todosJson)
        assertEquals(3, merged.syncVersion)
    }

    @Test(expected = IllegalArgumentException::class)
    fun mergeRejectsCrossAccountData() {
        val a = AccountProfileSnapshot(uid = "sub-A", firstName = "Alice")
        val b = AccountProfileSnapshot(uid = "sub-B", firstName = "Bob")
        NexaAccountMergePolicy.merge(a, b)
    }
}
