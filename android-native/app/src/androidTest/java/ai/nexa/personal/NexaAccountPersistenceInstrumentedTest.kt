package ai.nexa.personal

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.nexa.personal.auth.NexaAccountVault
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.memory.room.RoomBackedNexaMemory
import ai.nexa.personal.plugins.NexaPluginStateStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies the owner-reported Test A (Account A -> Sign out -> Account B isolated ->
 * Sign out -> Account A restores ALL saved data) directly against NexaPrefs, SQLCipher/Room,
 * plugin state store, workspace collections, and automation rules.
 */
@RunWith(AndroidJUnit4::class)
class NexaAccountPersistenceInstrumentedTest {

    private val uidA = "test-google-sub-account-A-v115"
    private val uidB = "test-google-sub-account-B-v115"

    @Before
    fun setup() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        NexaPrefs.init(ctx)
        NexaAccountVault.deleteAccountSnapshot(uidA)
        NexaAccountVault.deleteAccountSnapshot(uidB)
    }

    @After
    fun cleanup() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        NexaAccountVault.wipeActiveWorkingState(ctx, cancelAlarms = false)
        NexaAccountVault.deleteAccountSnapshot(uidA)
        NexaAccountVault.deleteAccountSnapshot(uidB)
    }

    @Test
    fun accountSwitchAtoBtoAPreservesAllAccountADataAndIsolatesB() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val roomMem = RoomBackedNexaMemory(ctx)

        // Ensure clean start
        NexaAccountVault.wipeActiveWorkingState(ctx, cancelAlarms = false)

        // 1. Account A saves profile, memory, Room fact, plugins, workspace items, automation rules
        NexaPrefs.lastAuthenticatedUid = uidA
        NexaPrefs.firstName = "Aarav"
        NexaPrefs.lastName = "Verma"
        NexaPrefs.userName = "Aarav Verma"
        NexaPrefs.language = "hi-IN"
        NexaPrefs.memoryText = "Account A secret memory: lives in Guwahati"
        roomMem.rememberFact("home_city", "Guwahati")
        NexaPluginStateStore.setEnabled("weather", true)
        NexaPluginStateStore.setEnabled("calculator", true)
        NexaPrefs.localTodosJson = """[{"id":"todo-a1","title":"Account A Task","done":false}]"""
        NexaPrefs.localNotesJson = """[{"id":"note-a1","text":"Account A Private Note"}]"""
        NexaPrefs.localExpensesJson = """[{"id":"exp-a1","amount":500,"category":"food"}]"""
        NexaPrefs.localShoppingJson = """[{"item":"Assam Tea","qty":"1"}]"""
        NexaPrefs.learningHistoryJson = """[{"topic":"Jetpack Compose","score":95}]"""
        NexaPrefs.smartRuleList = listOf("Morning A|08:00|brief")

        // 2. Account A signs out -> snapshot saved, active working state wiped
        NexaAccountVault.saveAccountSnapshot(uidA, ctx)
        NexaAccountVault.wipeActiveWorkingState(ctx, cancelAlarms = false)

        assertEquals("", NexaPrefs.firstName)
        assertEquals("", NexaPrefs.memoryText)
        assertEquals("", NexaPrefs.localTodosJson)
        assertEquals("", NexaPrefs.localNotesJson)
        assertEquals("", NexaPrefs.pluginStatesJson)
        assertTrue(NexaPrefs.smartRuleList.isEmpty())
        assertTrue(roomMem.factsList().isEmpty())

        // 3. Account B signs in -> sees ZERO Account A data
        NexaAccountVault.switchActiveAccount("", uidB, ctx)
        assertEquals("", NexaPrefs.firstName)
        assertEquals("", NexaPrefs.memoryText)
        assertFalse(NexaPluginStateStore.loadAll()["weather"]?.enabled == true)
        assertEquals("", NexaPrefs.localTodosJson)
        assertTrue(roomMem.factsList().isEmpty())

        // Save Account B's distinct data
        NexaPrefs.firstName = "Bhavna"
        NexaPrefs.memoryText = "Account B memory: prefers English"
        roomMem.rememberFact("home_city", "Mumbai")
        NexaPluginStateStore.setEnabled("currency", true)
        NexaPrefs.localTodosJson = """[{"id":"todo-b1","title":"Account B Task","done":false}]"""
        NexaPrefs.smartRuleList = listOf("Evening B|20:00|summary")

        // 4. Switch from Account B back to Account A
        NexaAccountVault.switchActiveAccount(uidB, uidA, ctx)

        // Verify ALL Account A data is restored intact
        assertEquals("Aarav", NexaPrefs.firstName)
        assertEquals("Verma", NexaPrefs.lastName)
        assertEquals("hi-IN", NexaPrefs.language)
        assertEquals("Account A secret memory: lives in Guwahati", NexaPrefs.memoryText)
        assertTrue(NexaPluginStateStore.loadAll()["weather"]?.enabled == true)
        assertTrue(NexaPluginStateStore.loadAll()["calculator"]?.enabled == true)
        assertFalse(NexaPluginStateStore.loadAll()["currency"]?.enabled == true)
        assertTrue(NexaPrefs.localTodosJson.contains("Account A Task"))
        assertFalse(NexaPrefs.localTodosJson.contains("Account B Task"))
        assertTrue(NexaPrefs.localNotesJson.contains("Account A Private Note"))
        assertTrue(NexaPrefs.localExpensesJson.contains("500"))
        assertTrue(NexaPrefs.localShoppingJson.contains("Assam Tea"))
        assertTrue(NexaPrefs.learningHistoryJson.contains("Jetpack Compose"))
        assertEquals(listOf("Morning A|08:00|brief"), NexaPrefs.smartRuleList)
        assertTrue(roomMem.factsList().any { it.first == "home_city" && it.second == "Guwahati" })

        // 5. Switch back to Account B -> verify B retained only its own data
        NexaAccountVault.switchActiveAccount(uidA, uidB, ctx)
        assertEquals("Bhavna", NexaPrefs.firstName)
        assertEquals("Account B memory: prefers English", NexaPrefs.memoryText)
        assertTrue(NexaPluginStateStore.loadAll()["currency"]?.enabled == true)
        assertFalse(NexaPluginStateStore.loadAll()["weather"]?.enabled == true)
        assertTrue(NexaPrefs.localTodosJson.contains("Account B Task"))
        assertFalse(NexaPrefs.localTodosJson.contains("Account A Task"))
        assertEquals(listOf("Evening B|20:00|summary"), NexaPrefs.smartRuleList)
        assertTrue(roomMem.factsList().any { it.first == "home_city" && it.second == "Mumbai" })
    }
}
