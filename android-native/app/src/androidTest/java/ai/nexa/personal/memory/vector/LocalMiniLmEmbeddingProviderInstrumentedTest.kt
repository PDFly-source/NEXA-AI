package ai.nexa.personal.memory.vector

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.sqrt

/**
 * Downloads the immutable, SHA-verified Apache-2.0 model assets on first run.
 * Subsequent invocations exercise the same fully offline cached inference path.
 */
@RunWith(AndroidJUnit4::class)
class LocalMiniLmEmbeddingProviderInstrumentedTest {
    @Test
    fun pinnedMiniLmProducesNormalized384DimensionalSemanticEmbeddings() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val provider = LocalMiniLmEmbeddingProvider.getOrLoad(context)

        assertEquals(LocalMiniLmEmbeddingProvider.MODEL_ID, provider.modelId)
        assertEquals(384, provider.dimensions)

        val android = provider.embed("Android is a mobile operating system.")
        val phone = provider.embed("A smartphone runs mobile applications.")
        val pasta = provider.embed("I cooked pasta for dinner.")

        assertEquals(384, android.size)
        assertEquals(384, phone.size)
        assertEquals(384, pasta.size)
        listOf(android, phone, pasta).forEach { vector ->
            assertTrue("Embedding must be finite", vector.all { it.isFinite() })
            val norm = sqrt(vector.sumOf { it.toDouble() * it.toDouble() })
            assertTrue("Embedding must be L2-normalized: $norm", kotlin.math.abs(norm - 1.0) < 0.002)
        }
        assertTrue("Semantically related sentences should rank above unrelated text",
            cosine(android, phone) > cosine(android, pasta))
    }

    private fun cosine(left: FloatArray, right: FloatArray): Double =
        left.indices.sumOf { left[it].toDouble() * right[it].toDouble() }
}
