package ai.nexa.personal.memory.vector

import android.content.Context
import io.objectbox.Box
import io.objectbox.BoxStore
import io.objectbox.query.Query

/** ObjectBox owns only the rebuildable HNSW index, never canonical memory text. */
object MemoryVectorStore {
    const val EMBEDDING_DIMENSIONS = 384

    @Volatile private var store: BoxStore? = null

    fun init(context: Context) {
        if (store != null) return
        synchronized(this) {
            if (store == null) {
                store = MyObjectBox.builder()
                    .androidContext(context.applicationContext)
                    .name("nexa-memory-vectors")
                    .build()
            }
        }
    }

    private fun box(): Box<MemoryVectorEntity> =
        (store ?: error("MemoryVectorStore.init() must run first"))
            .boxFor(MemoryVectorEntity::class.java)

    fun put(sourceKey: String, modelId: String, sourceUpdatedAt: Long, vector: FloatArray): Long {
        require(sourceKey.isNotBlank())
        require(modelId.isNotBlank())
        require(vector.size == EMBEDDING_DIMENSIONS) {
            "Expected $EMBEDDING_DIMENSIONS dimensions, got ${vector.size}"
        }
        require(vector.all { it.isFinite() }) { "Embedding contains non-finite values" }
        val target = box()
        val existing = target.query(MemoryVectorEntity_.sourceKey.equal(sourceKey)).build().use { it.findFirst() }
        val entity = existing ?: MemoryVectorEntity()
        entity.sourceKey = sourceKey
        entity.modelId = modelId
        entity.embedding = vector.copyOf()
        entity.updatedAt = sourceUpdatedAt
        return target.put(entity)
    }

    fun hasCurrentVector(sourceKey: String, modelId: String, sourceUpdatedAt: Long): Boolean =
        box().query(MemoryVectorEntity_.sourceKey.equal(sourceKey)).build().use { query ->
            query.find().any { it.modelId == modelId && it.updatedAt == sourceUpdatedAt && it.embedding?.size == EMBEDDING_DIMENSIONS }
        }

    fun nearest(vector: FloatArray, modelId: String, limit: Int = 8): List<Pair<String, Double>> {
        require(vector.size == EMBEDDING_DIMENSIONS)
        require(vector.all { it.isFinite() })
        val query: Query<MemoryVectorEntity> = box()
            .query(MemoryVectorEntity_.embedding.nearestNeighbors(vector, limit.coerceIn(1, 50)))
            .build()
        return query.use { q ->
            q.findWithScores()
                .filter { result -> result.get().modelId == modelId }
                .map { result -> result.get().sourceKey to result.score }
        }
    }

    fun remove(sourceKey: String): Boolean {
        val target = box()
        val existing = target.query(MemoryVectorEntity_.sourceKey.equal(sourceKey)).build().use { it.findFirst() }
            ?: return false
        target.remove(existing)
        return true
    }

    /** Remove vectors whose canonical Room documents no longer exist. */
    fun removeStaleVectors(activeSourceKeys: Set<String>, activeModelId: String): Int {
        require(activeModelId.isNotBlank())
        val target = box()
        val stale = target.all.filter {
            it.sourceKey !in activeSourceKeys || it.modelId != activeModelId
        }
        if (stale.isEmpty()) return 0
        target.remove(stale)
        return stale.size
    }

    /** Clear only the rebuildable vector index; canonical Room memory is managed separately. */
    fun clear() {
        box().removeAll()
    }
}

/** A real model adapter must be installed before vectors can be generated. No fake vectors. */
interface MemoryEmbeddingProvider {
    val modelId: String
    val dimensions: Int
    suspend fun embed(text: String): FloatArray
}

object MemoryEmbeddingRegistry {
    @Volatile var provider: MemoryEmbeddingProvider? = null
        private set

    fun install(candidate: MemoryEmbeddingProvider) {
        require(candidate.modelId.isNotBlank())
        require(candidate.dimensions == MemoryVectorStore.EMBEDDING_DIMENSIONS)
        provider = candidate
    }
}
