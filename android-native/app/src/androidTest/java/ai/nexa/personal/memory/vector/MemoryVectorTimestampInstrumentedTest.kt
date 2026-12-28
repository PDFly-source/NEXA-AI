package ai.nexa.personal.memory.vector

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MemoryVectorTimestampInstrumentedTest {
    @Test
    fun newerDocumentTimestampReplacesOldVectorForSameSourceKey() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        MemoryVectorStore.init(context)
        val sourceKey = "vector-timestamp-${UUID.randomUUID()}"
        val first = FloatArray(MemoryVectorStore.EMBEDDING_DIMENSIONS) { index ->
            if (index == 0) 1f else 0f
        }
        val second = FloatArray(MemoryVectorStore.EMBEDDING_DIMENSIONS) { index ->
            if (index == 1) 1f else 0f
        }

        try {
            MemoryVectorStore.put(sourceKey, "offline-384-v1", 100L, first)
            assertTrue(
                "The vector should be current for the source timestamp used to create it",
                MemoryVectorStore.hasCurrentVector(sourceKey, "offline-384-v1", 100L)
            )

            MemoryVectorStore.put(sourceKey, "offline-384-v1", 200L, second)
            assertFalse(
                "An older timestamp must become stale after a source update",
                MemoryVectorStore.hasCurrentVector(sourceKey, "offline-384-v1", 100L)
            )
            assertTrue(
                "The replacement vector must be current for the updated source timestamp",
                MemoryVectorStore.hasCurrentVector(sourceKey, "offline-384-v1", 200L)
            )
        } finally {
            MemoryVectorStore.remove(sourceKey)
        }
    }

    @Test
    fun modelRevisionReplacesVectorAndCleanupRemovesIt() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        MemoryVectorStore.init(context)
        val sourceKey = "vector-model-revision-${UUID.randomUUID()}"
        val vector = FloatArray(MemoryVectorStore.EMBEDDING_DIMENSIONS) { index ->
            if (index == 7) 1f else 0f
        }

        try {
            MemoryVectorStore.put(sourceKey, "offline-384-v1", 300L, vector)
            assertTrue(MemoryVectorStore.hasCurrentVector(sourceKey, "offline-384-v1", 300L))

            MemoryVectorStore.put(sourceKey, "offline-384-v2", 300L, vector)
            assertFalse(
                "A vector from a previous model revision must not be treated as current",
                MemoryVectorStore.hasCurrentVector(sourceKey, "offline-384-v1", 300L)
            )
            assertTrue(MemoryVectorStore.hasCurrentVector(sourceKey, "offline-384-v2", 300L))

            assertTrue("Stale vector cleanup should remove the source entry", MemoryVectorStore.remove(sourceKey))
            assertFalse(MemoryVectorStore.hasCurrentVector(sourceKey, "offline-384-v2", 300L))
            assertFalse("Removing an absent source should be idempotent", MemoryVectorStore.remove(sourceKey))
        } finally {
            MemoryVectorStore.remove(sourceKey)
        }
    }
}
