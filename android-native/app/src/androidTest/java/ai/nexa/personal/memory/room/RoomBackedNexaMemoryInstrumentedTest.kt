package ai.nexa.personal.memory.room

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
        val marker = "RoomFacade-${System.currentTimeMillis()}"

        memory.addTurn("owner", "$marker turn")
        memory.rememberFact("$marker-fact", "local encrypted fact")
        memory.rememberPreference("$marker-pref", "offline first")

        assertTrue(memory.recentTurns().any { it.second == "$marker turn" })
        assertEquals("local encrypted fact", memory.fact("$marker-fact"))
        assertTrue(memory.learnedPreferences().any { it.first == "$marker-pref" })

        val indexed = MemoryRoomDatabase.get(context).memoryDao()
            .searchFts("offline", 50)
        assertTrue("Room-backed preference must be searchable through FTS",
            indexed.any { it.title == "$marker-pref" })

        // Remove only this test's rows so the app's existing memory is untouched.
        val dao = MemoryRoomDatabase.get(context).memoryDao()
        dao.deleteSearchableDocument("room-fact:" + "$marker-fact".encodeTestKey())
        dao.deleteSearchableDocument("room-preference:" + "$marker-pref".encodeTestKey())
    }

    private fun String.encodeTestKey() =
        toByteArray(Charsets.UTF_8).joinToString("") { byte -> "%02x".format(byte) }
}
