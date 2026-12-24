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

        val dao = MemoryRoomDatabase.get(context).memoryDao()
        val persistedTurn = dao.turnByRoleAndBody("owner", "$marker turn")
        assertTrue("Turn row was not persisted; count=" + dao.turnCount() + ", recent=" + dao.recentTurns(400).takeLast(8).map { it.role to it.body }, persistedTurn != null)
        assertEquals("local encrypted fact", memory.fact("$marker-fact"))
        assertTrue(memory.learnedPreferences().any { it.first == "$marker-pref".lowercase() })
        memory.rememberAlias("$marker-alias", "contact target")
        assertEquals("contact target", memory.aliasFor("$marker-alias"))

        val indexed = MemoryRoomDatabase.get(context).memoryDao()
            .searchFts("offline", 50)
        assertTrue("Room-backed preference must be searchable through FTS",
            indexed.any { it.title == "$marker-pref".lowercase() })

        // Exercise CRUD and ensure canonical rows and FTS projections stay in sync.
        assertTrue(memory.updateFact("$marker-fact", "updated encrypted fact"))
        assertEquals("updated encrypted fact", memory.fact("$marker-fact"))
        assertTrue(memory.updateLearnedPreference("$marker-pref", "offline only"))
        assertTrue(memory.deleteFact("$marker-fact"))
        assertFalse(memory.deleteFact("$marker-fact"))
        assertTrue(memory.deleteLearnedPreference("$marker-pref"))
        assertTrue(memory.deleteAlias("$marker-alias"))
        assertFalse(memory.deleteAlias("$marker-alias"))

        // The test turn deliberately contains the shared marker; verify it before
        // deleting it, then assert the marker is completely absent from the FTS index.
        val turn = dao.turnByRoleAndBody("owner", "$marker turn")
        assertTrue("Test turn should still exist before isolated cleanup", turn != null)
        assertTrue(
            "Test cleanup must delete only its own turn and FTS projection",
            dao.deleteTurnWithDocument(requireNotNull(turn).id, "room-turn:owner:" + requireNotNull(turn).id)
        )
        assertFalse(memory.recentTurns().any { it.second == "$marker turn" })
        val stale = dao.searchFts(marker, 20)
        assertTrue("Deleted canonical rows must not remain in FTS", stale.isEmpty())
    }

    private fun String.encodeTestKey() =
        toByteArray(Charsets.UTF_8).joinToString("") { byte -> "%02x".format(byte) }
}
