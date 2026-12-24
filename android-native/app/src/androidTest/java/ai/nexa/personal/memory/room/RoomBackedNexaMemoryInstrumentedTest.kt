package ai.nexa.personal.memory.room

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomBackedNexaMemoryInstrumentedTest {
    @Test
    fun roomFacadePersistsTurnsFactsPreferencesAndSearchIndex() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue("SQLCipher must be verified before Room memory use",
            MemoryRoomDatabase.verifyEncryptedOpen(context))
        val memory = RoomBackedNexaMemory(context)
        val marker = "RoomFacade${System.currentTimeMillis()}"

        memory.addTurn("owner", "$marker turn")
        memory.rememberFact("$marker-fact", "local encrypted fact")
        memory.rememberPreference("$marker-pref", "offline first")

        val recent = memory.recentTurns(200)
        assertTrue(
            "Turn was not persisted; recent turns = ${recent.map { it.second }}",
            recent.any { it.second == "$marker turn" }
        )
        assertEquals("local encrypted fact", memory.fact("$marker-fact"))
        assertTrue(memory.learnedPreferences().any { it.first == "$marker-pref" })
        memory.rememberAlias("$marker-alias", "contact target")
        assertEquals("contact target", memory.aliasFor("$marker-alias"))

        val indexed = MemoryRoomDatabase.get(context).memoryDao()
            .searchFts("offline", 50)
        assertTrue("Room-backed preference must be searchable through FTS",
            indexed.any { it.title == "$marker-pref" })

        // Exercise CRUD and ensure canonical rows and FTS projections stay in sync.
        assertTrue(memory.updateFact("$marker-fact", "updated encrypted fact"))
        assertEquals("updated encrypted fact", memory.fact("$marker-fact"))
        assertTrue(memory.updateLearnedPreference("$marker-pref", "offline only"))
        assertTrue(memory.deleteFact("$marker-fact"))
        assertFalse(memory.deleteFact("$marker-fact"))
        assertTrue(memory.deleteLearnedPreference("$marker-pref"))
        assertTrue(memory.deleteAlias("$marker-alias"))
        assertFalse(memory.deleteAlias("$marker-alias"))

        val dao = MemoryRoomDatabase.get(context).memoryDao()
        val stale = dao.searchFts(marker, 20)
        assertTrue("Deleted canonical rows must not remain in FTS", stale.isEmpty())
        val turn = dao.turnByRoleAndBody("owner", "$marker turn")
        assertTrue("Test turn should still exist before isolated cleanup", turn != null)
        assertTrue(
            "Test cleanup must delete only its own turn and FTS projection",
            dao.deleteTurnWithDocument(requireNotNull(turn).id, "room-turn:owner:" + requireNotNull(turn).id)
        )
        assertFalse(memory.recentTurns().any { it.second == "$marker turn" })
    }

    private fun String.encodeTestKey() =
        toByteArray(Charsets.UTF_8).joinToString("") { byte -> "%02x".format(byte) }
}
