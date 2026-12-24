package ai.nexa.personal.memory.vector

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MemoryVectorStoreInstrumentedTest {
    @Test
    fun timestampReplacementMarksOldVectorStaleAndBlankDocumentCleanupCanRemoveIt() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        MemoryVectorStore.init(context)
        val sourceKey = "vector-instrumented-${UUID.randomUUID()}"
        val modelId = "test-384d-v1"
        val vector = FloatArray(MemoryVectorStore.EMBEDDING_DIMENSIONS) { index ->
            (index + 1).toFloat() / MemoryVectorStore.EMBEDDING_DIMENSIONS
        }

        try {
            MemoryVectorStore.put(sourceKey, modelId, 100L, vector)
            assertTrue(
                "A vector with the canonical document timestamp must be current",
                MemoryVectorStore.hasCurrentVector(sourceKey, modelId, 100L)
            )
            assertFalse(
                "A changed Room updatedAt must invalidate the previous vector",
                MemoryVectorStore.hasCurrentVector(sourceKey, modelId, 200L)
            )

            MemoryVectorStore.put(sourceKey, modelId, 200L, vector)
            assertTrue(
                "Replacing the embedding must advance its source timestamp",
                MemoryVectorStore.hasCurrentVector(sourceKey, modelId, 200L)
            )
            assertFalse(
                "The old timestamp must no longer be considered current",
                MemoryVectorStore.hasCurrentVector(sourceKey, modelId, 100L)
            )
        } finally {
            MemoryVectorStore.remove(sourceKey)
        }

        assertFalse(
            "Removing a cleared canonical document must remove its semantic vector",
            MemoryVectorStore.hasCurrentVector(sourceKey, modelId, 200L)
        )
    }

    @Test
    fun rejectsWrongDimensionAndNonFiniteVectors() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        MemoryVectorStore.init(context)
        val key = "invalid-vector-${UUID.randomUUID()}"

        try {
            try {
                MemoryVectorStore.put(
                    key,
                    "test-model",
                    1L,
                    FloatArray(MemoryVectorStore.EMBEDDING_DIMENSIONS - 1)
                )
                throw AssertionError("Wrong-dimension vectors must be rejected")
            } catch (_: IllegalArgumentException) {
                // Expected validation failure.
            }

            val invalid = FloatArray(MemoryVectorStore.EMBEDDING_DIMENSIONS)
            invalid[17] = Float.NaN
            try {
                MemoryVectorStore.put(key, "test-model", 1L, invalid)
                throw AssertionError("Non-finite vectors must be rejected")
            } catch (_: IllegalArgumentException) {
                // Expected validation failure.
            }
        } finally {
            MemoryVectorStore.remove(key)
        }
    }
}
