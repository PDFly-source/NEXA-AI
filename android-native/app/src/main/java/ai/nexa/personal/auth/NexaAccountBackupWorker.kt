package ai.nexa.personal.auth

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import ai.nexa.personal.core.NexaPrefs
import java.util.concurrent.TimeUnit

/**
 * Durable background WorkManager workers for automatic account backup and restore.
 *
 * - Survives Activity destruction, process death, and offline -> online transitions.
 * - Uses NetworkType.CONNECTED constraint and exponential backoff.
 * - Never uploads plaintext private memory or API keys; never fabricates sync success.
 */
class NexaAccountBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        NexaPrefs.init(applicationContext)
        val mode = inputData.getString(KEY_MODE) ?: MODE_SYNC
        val res = if (mode == MODE_RESTORE) {
            NexaCloudAccountSync.restoreFromCloud(applicationContext, forceOnSignIn = false)
        } else {
            NexaCloudAccountSync.syncNow(applicationContext)
        }
        return when (res) {
            is SyncResult.Success -> Result.success()
            is SyncResult.OfflineOrDisabled -> Result.success()
            is SyncResult.Error -> {
                if (runAttemptCount < MAX_RETRIES && res.message.contains("401").not() && res.message.contains("mismatch").not()) {
                    Result.retry()
                } else {
                    Result.failure()
                }
            }
        }
    }

    companion object {
        private const val WORK_SYNC = "nexa_auto_account_sync"
        private const val WORK_RESTORE = "nexa_auto_account_restore"
        private const val KEY_MODE = "mode"
        private const val MODE_SYNC = "sync"
        private const val MODE_RESTORE = "restore"
        private const val MAX_RETRIES = 4

        fun enqueueSync(context: Context) {
            runCatching {
                val req = OneTimeWorkRequestBuilder<NexaAccountBackupWorker>()
                    .setInputData(workDataOf(KEY_MODE to MODE_SYNC))
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build()
                    )
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(WORK_SYNC, ExistingWorkPolicy.REPLACE, req)
            }
        }

        fun enqueueRestore(context: Context) {
            runCatching {
                val req = OneTimeWorkRequestBuilder<NexaAccountBackupWorker>()
                    .setInputData(workDataOf(KEY_MODE to MODE_RESTORE))
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build()
                    )
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(WORK_RESTORE, ExistingWorkPolicy.KEEP, req)
            }
        }
    }
}
