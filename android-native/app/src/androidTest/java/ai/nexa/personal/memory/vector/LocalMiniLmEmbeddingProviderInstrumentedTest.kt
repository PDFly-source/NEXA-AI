package ai.nexa.personal.memory.vector

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.IBinder
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * Calls a debug-only service in the target app process so ONNX Runtime is loaded
 * from the app APK classloader, not the separate instrumentation APK classloader.
 */
@RunWith(AndroidJUnit4::class)
class LocalMiniLmEmbeddingProviderInstrumentedTest {
    @Test
    fun pinnedMiniLmProducesNormalized384DimensionalSemanticEmbeddings() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val connected = CountDownLatch(1)
        val completed = CountDownLatch(1)
        var service: Messenger? = null
        var response = Bundle()
        val callback = Messenger(Handler(Looper.getMainLooper()) { message ->
            response = Bundle(message.data)
            completed.countDown()
            true
        })
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = Messenger(binder)
                connected.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
            }
        }
        val intent = Intent().setClassName(
            context.packageName,
            "ai.nexa.personal.memory.vector.MiniLmEmbeddingTestService"
        )
        assertTrue("MiniLM app-process service must bind", context.bindService(intent, connection, Context.BIND_AUTO_CREATE))
        try {
            assertTrue("MiniLM app-process service bind timed out", connected.await(20, TimeUnit.SECONDS))
            val request = Message.obtain(null, MiniLmEmbeddingTestService.REQUEST).apply {
                data = Bundle().apply {
                    putStringArray("texts", arrayOf(
                        "Android is a mobile operating system.",
                        "A smartphone runs mobile applications.",
                        "I cooked pasta for dinner."
                    ))
                }
                replyTo = callback
            }
            service!!.send(request)
            assertTrue("MiniLM inference timed out", completed.await(8, TimeUnit.MINUTES))
            assertTrue("MiniLM inference failed: ${response.getString("error")}", response.getBoolean("ok"))
            assertEquals(LocalMiniLmEmbeddingProvider.MODEL_ID, response.getString("model_id"))
            assertEquals(384, response.getInt("dimensions"))
            val vectors = (0..2).map { index ->
                requireNotNull(response.getFloatArray("vector_$index"))
            }
            vectors.forEach { vector ->
                assertEquals(384, vector.size)
                assertTrue("Embedding must be finite", vector.all { it.isFinite() })
                val norm = sqrt(vector.sumOf { it.toDouble() * it.toDouble() })
                assertTrue("Embedding must be L2-normalized: $norm", kotlin.math.abs(norm - 1.0) < 0.002)
            }
            assertTrue(
                "Semantically related sentences should rank above unrelated text",
                cosine(vectors[0], vectors[1]) > cosine(vectors[0], vectors[2])
            )
        } finally {
            context.unbindService(connection)
        }
    }

    private fun cosine(left: FloatArray, right: FloatArray): Double =
        left.indices.sumOf { left[it].toDouble() * right[it].toDouble() }
}
