package ai.nexa.personal.memory.vector

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import kotlinx.coroutines.runBlocking

/** Debug-only bridge: execute ONNX inference in the target app process, not the test APK. */
class MiniLmEmbeddingTestService : Service() {
    private val messenger by lazy {
        Messenger(Handler(Looper.getMainLooper()) { message ->
            val replyTo = message.replyTo
            val texts = message.data.getStringArray("texts").orEmpty()
            Thread {
                val response = Bundle()
                try {
                    require(texts.size == 3) { "Expected exactly three semantic test inputs" }
                    val provider = LocalMiniLmEmbeddingProvider.getOrLoad(applicationContext)
                    val vectors = runBlocking { texts.map { provider.embed(it) } }
                    response.putBoolean("ok", true)
                    response.putString("model_id", provider.modelId)
                    response.putInt("dimensions", provider.dimensions)
                    vectors.forEachIndexed { index, vector ->
                        response.putFloatArray("vector_$index", vector)
                    }
                } catch (failure: Throwable) {
                    response.putBoolean("ok", false)
                    response.putString("error", (failure.message ?: failure.javaClass.simpleName).take(500))
                }
                runCatching {
                    replyTo?.send(Message.obtain(null, RESULT).apply { data = response })
                }
            }.start()
            true
        })
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    companion object {
        const val REQUEST = 1
        const val RESULT = 2
    }
}
