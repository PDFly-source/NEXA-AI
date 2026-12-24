package ai.nexa.personal.memory.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

/** Schedules encrypted local semantic indexing; model download is a one-time setup operation. */
object MemoryStartup {
    private const val UNIQUE_INDEX_WORK = "nexa-memory-semantic-index-v1"

    fun schedule(context: Context) {
        val request = OneTimeWorkRequestBuilder<MemoryVectorIndexWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            UNIQUE_INDEX_WORK,
            ExistingWorkPolicy.KEEP,
            request
        )
    }
}
