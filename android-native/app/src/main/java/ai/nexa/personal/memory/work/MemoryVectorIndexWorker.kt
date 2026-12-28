package ai.nexa.personal.memory.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import ai.nexa.personal.memory.room.MemoryRoomDatabase
import ai.nexa.personal.memory.vector.MemoryEmbeddingRegistry
import ai.nexa.personal.memory.vector.MemoryVectorStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Indexes canonical Room documents with an explicitly installed on-device embedding provider. */
class MemoryVectorIndexWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val provider = try {
            MemoryEmbeddingRegistry.provider ?: ai.nexa.personal.memory.vector.LocalMiniLmEmbeddingProvider.getOrLoad(applicationContext)
        } catch (error: Exception) {
            Log.e(TAG, "Pinned local MiniLM model could not be prepared", error)
            return@withContext Result.retry()
        }
        if (provider.dimensions != MemoryVectorStore.EMBEDDING_DIMENSIONS) {
            return@withContext Result.failure(workDataOf("reason" to "Embedding dimensions mismatch"))
        }

        try {
            MemoryVectorStore.init(applicationContext)
            val dao = MemoryRoomDatabase.get(applicationContext).memoryDao()
            var afterId = 0L
            var indexed = 0
            val activeSourceKeys = linkedSetOf<String>()
            var completedFullPass = false
            while (!isStopped) {
                val batch = dao.documentsAfter(afterId, BATCH_SIZE)
                if (batch.isEmpty()) {
                    completedFullPass = true
                    break
                }
                for (document in batch) {
                    if (isStopped) break
                    afterId = document.id
                    activeSourceKeys += document.sourceKey
                    if (document.body.isBlank()) {
                        // A cleared canonical document must not retain an old semantic vector.
                        MemoryVectorStore.remove(document.sourceKey)
                        continue
                    }
                    if (MemoryVectorStore.hasCurrentVector(
                            document.sourceKey,
                            provider.modelId,
                            document.updatedAt
                        )
                    ) continue
                    val embedding = provider.embed("${document.title}\n${document.body}")
                    require(embedding.size == provider.dimensions && embedding.all { it.isFinite() }) {
                        "Local embedding provider returned an invalid vector"
                    }
                    MemoryVectorStore.put(document.sourceKey, provider.modelId, document.updatedAt, embedding)
                    indexed++
                }
            }
            if (isStopped || !completedFullPass) return@withContext Result.retry()
            val removed = MemoryVectorStore.removeStaleVectors(activeSourceKeys, provider.modelId)
            Result.success(workDataOf("indexed" to indexed, "removedStale" to removed, "modelId" to provider.modelId))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e(TAG, "Vector indexing failed", error)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "NexaMemoryVectorIndex"
        private const val BATCH_SIZE = 64
    }
}
