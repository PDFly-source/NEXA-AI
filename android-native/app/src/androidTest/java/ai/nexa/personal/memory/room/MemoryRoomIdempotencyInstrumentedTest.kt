package ai.nexa.personal.memory.room

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MemoryRoomIdempotencyInstrumentedTest {
    @Test
    fun repeatedUpsertForSameSourceKeyDoesNotDuplicateCanonicalDocumentOrFtsRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue("Encrypted Room must open before writing memory", MemoryRoomDatabase.verifyEncryptedOpen(context))
        val dao = MemoryRoomDatabase.get(context).memoryDao()
        val sourceKey = "idempotency-${UUID.randomUUID()}"

        try {
            val before = dao.documentCount()
            repeat(3) { version ->
                dao.upsertSearchableDocument(
                    MemoryDocumentEntity(
                        sourceKey = sourceKey,
                        kind = "test",
                        title = "IdempotencyRevision$version",
                        body = "Same logical memory updated revision $version",
                        updatedAt = (version + 1).toLong()
                    )
                )
            }

            assertEquals(
                "Retries must update one canonical document rather than duplicate it",
                before + 1,
                dao.documentCount()
            )
            val finalRows = dao.searchFts("IdempotencyRevision2", 20)
            assertEquals("Exactly one FTS row should represent the final revision", 1, finalRows.count { it.title == "IdempotencyRevision2" })
            assertTrue(
                "Older FTS terms must be absent after an idempotent retry",
                dao.searchFts("IdempotencyRevision0", 20).none { it.title == "IdempotencyRevision0" }
            )
        } finally {
            // The test database is isolated to the instrumented app; remove the test source
            // by replacing its searchable row with an empty body to avoid cross-run pollution.
            dao.upsertSearchableDocument(
                MemoryDocumentEntity(
                    sourceKey = sourceKey,
                    kind = "test",
                    title = "Cleanup",
                    body = "",
                    updatedAt = Long.MAX_VALUE
                )
            )
        }
    }
}
