package ai.nexa.personal.memory.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

/** Call only after a local embedding model is installed and the owner enables semantic indexing. */
object MemoryVectorWorkScheduler {
    private const val UNIQUE_WORK = "nexa-memory-vector-index"

    fun schedule(context: Context) {
        val request = OneTimeWorkRequestBuilder<MemoryVectorIndexWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                    .build()
            )
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(UNIQUE_WORK, ExistingWorkPolicy.KEEP, request)
    }
}
