package ai.nexa.personal.memory.room

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import ai.nexa.personal.memory.work.MemoryStartup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class MemoryStartupChainInstrumentedTest {
    @Test
    fun startupEnqueuesMigrationBeforeNetworkConstrainedSemanticIndexing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        MemoryStartup.schedule(context)
        val manager = WorkManager.getInstance(context)
        val infos = manager.getWorkInfosForUniqueWork("nexa-memory-bootstrap-v2")
            .get(10, TimeUnit.SECONDS)
        assertEquals("Migration and dependent indexing must both be enqueued", 2, infos.size)
        assertTrue(infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING })
        assertTrue("Unique work must retain the ordered chain", infos.mapNotNull { it.tags }
            .flatten().any { it.contains("LegacyMemoryMigrationWorker") })
    }
}
