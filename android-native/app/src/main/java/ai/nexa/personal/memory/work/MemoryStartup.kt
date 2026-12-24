package ai.nexa.personal.memory.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Migrate legacy data into encrypted Room first. Semantic indexing then downloads and
 * verifies the pinned ONNX/tokenizer assets and creates the rebuildable vector index.
 */
object MemoryStartup {
    private const val UNIQUE_CHAIN = "nexa-memory-bootstrap-v2"

    fun schedule(context: Context) {
        val app = context.applicationContext
        val migration = OneTimeWorkRequestBuilder<LegacyMemoryMigrationWorker>()
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        val indexing = OneTimeWorkRequestBuilder<MemoryVectorIndexWorker>()
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(app)
            .beginUniqueWork(UNIQUE_CHAIN, ExistingWorkPolicy.KEEP, migration)
            .then(indexing)
            .enqueue()
    }
}
