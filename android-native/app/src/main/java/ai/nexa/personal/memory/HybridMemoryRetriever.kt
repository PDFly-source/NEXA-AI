package ai.nexa.personal.memory

import ai.nexa.personal.memory.room.MemoryDocumentEntity
import ai.nexa.personal.memory.room.MemoryRoomDatabase
import ai.nexa.personal.memory.room.MemorySearchQuery
import ai.nexa.personal.memory.vector.MemoryEmbeddingRegistry
import ai.nexa.personal.memory.vector.MemoryVectorStore
import kotlinx.coroutines.CancellationException

/**
 * Hybrid lexical + semantic retrieval. Room is always canonical; ObjectBox only contributes
 * source keys. If no local embedder is installed (or it fails), lexical retrieval still works.
 */
class HybridMemoryRetriever(context: android.content.Context) {
    private val dao = MemoryRoomDatabase.get(context.applicationContext).memoryDao()

    suspend fun search(query: String, limit: Int = DEFAULT_LIMIT): List<HybridMemoryHit> {
        val safeLimit = limit.coerceIn(1, MAX_LIMIT)
        val expression = MemorySearchQuery.toFts5Expression(query) ?: return emptyList()

        val lexicalRows = dao.searchFts(expression, safeLimit * CANDIDATE_MULTIPLIER)
        val lexicalIds = lexicalRows.map { it.rowId }.distinct()
        val lexicalDocuments = if (lexicalIds.isEmpty()) emptyList() else dao.documentsByIds(lexicalIds)
        val lexicalById = lexicalDocuments.associateBy { it.id }
        val lexicalKeys = lexicalRows.mapNotNull { lexicalById[it.rowId]?.sourceKey }.distinct()

        var semanticKeys: List<String> = emptyList()
        val provider = MemoryEmbeddingRegistry.provider
        if (provider != null && provider.dimensions == MemoryVectorStore.EMBEDDING_DIMENSIONS) {
            try {
                val queryVector = provider.embed(query)
                if (queryVector.size == provider.dimensions && queryVector.all { it.isFinite() }) {
                    semanticKeys = MemoryVectorStore.nearest(
                        queryVector,
                        provider.modelId,
                        safeLimit * CANDIDATE_MULTIPLIER
                    ).map { it.first }.distinct()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Local semantic retrieval is optional; never block lexical recall.
            }
        }

        val allKeys = (lexicalKeys + semanticKeys).distinct()
        if (allKeys.isEmpty()) return emptyList()
        val documents = dao.documentsBySourceKeys(allKeys).associateBy { it.sourceKey }

        return HybridMemoryRanking.merge(lexicalKeys, semanticKeys)
            .mapNotNull { ranked ->
                documents[ranked.sourceKey]?.let { document ->
                    HybridMemoryHit(
                        document = document,
                        score = ranked.score,
                        lexicalRank = ranked.lexicalRank,
                        semanticRank = ranked.semanticRank
                    )
                }
            }
            .sortedWith(compareByDescending<HybridMemoryHit> { it.score }
                .thenByDescending { it.document.updatedAt })
            .take(safeLimit)
    }

    companion object {
        private const val DEFAULT_LIMIT = 8
        private const val MAX_LIMIT = 50
        private const val CANDIDATE_MULTIPLIER = 3
    }
}

data class HybridMemoryHit(
    val document: MemoryDocumentEntity,
    val score: Double,
    val lexicalRank: Int?,
    val semanticRank: Int?
)

/** Reciprocal-rank fusion avoids mixing incomparable BM25 and cosine-distance scales. */
internal object HybridMemoryRanking {
    private const val RRF_K = 60.0

    data class RankedKey(
        val sourceKey: String,
        val score: Double,
        val lexicalRank: Int?,
        val semanticRank: Int?
    )

    fun merge(lexicalKeys: List<String>, semanticKeys: List<String>): List<RankedKey> {
        val lexicalRanks = lexicalKeys.distinct().mapIndexed { index, key -> key to index + 1 }.toMap()
        val semanticRanks = semanticKeys.distinct().mapIndexed { index, key -> key to index + 1 }.toMap()
        return (lexicalRanks.keys + semanticRanks.keys).distinct().map { key ->
            val lexicalRank = lexicalRanks[key]
            val semanticRank = semanticRanks[key]
            val score = (lexicalRank?.let { 1.0 / (RRF_K + it) } ?: 0.0) +
                (semanticRank?.let { 1.0 / (RRF_K + it) } ?: 0.0)
            RankedKey(key, score, lexicalRank, semanticRank)
        }.sortedWith(compareByDescending<RankedKey> { it.score }
            .thenBy { it.lexicalRank ?: Int.MAX_VALUE }
            .thenBy { it.semanticRank ?: Int.MAX_VALUE }
            .thenBy { it.sourceKey })
    }
}
