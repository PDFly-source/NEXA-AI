package ai.nexa.personal.memory.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

/** Explicit scheduler: migration is not launched automatically until the owner triggers it. */
object MemoryWorkScheduler {
    private const val LEGACY_COPY = "nexa-memory-legacy-copy"

    fun scheduleLegacyCopy(context: Context) {
        val request = OneTimeWorkRequestBuilder<LegacyMemoryMigrationWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                    .build()
            )
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(LEGACY_COPY, ExistingWorkPolicy.KEEP, request)
    }
}
