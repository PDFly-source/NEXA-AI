package ai.nexa.personal.memory.vector

import io.objectbox.annotation.Entity
import io.objectbox.annotation.HnswIndex
import io.objectbox.annotation.Id
import io.objectbox.annotation.Index
import io.objectbox.annotation.VectorDistanceType

/**
 * Rebuildable semantic index only. Room remains the source of truth for memory text and metadata.
 * Dimension 384 is the contract for the future bundled/local MiniLM-compatible embedder.
 */
@Entity
class MemoryVectorEntity(
    @Id var id: Long = 0,
    @Index var sourceKey: String = "",
    var modelId: String = "",
    @HnswIndex(dimensions = 384, distanceType = VectorDistanceType.COSINE)
    var embedding: FloatArray? = null,
    var updatedAt: Long = 0
)
