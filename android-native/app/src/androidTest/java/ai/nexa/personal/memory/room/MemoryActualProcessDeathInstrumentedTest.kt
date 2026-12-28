package ai.nexa.personal.memory.room

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class MemoryActualProcessDeathInstrumentedTest {
    @Test
    fun encryptedRoomDatabaseReopensAfterDedicatedProcessIsKilled() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val markerId = System.currentTimeMillis()
        val marker = "actual-process-death-${UUID.randomUUID()}"
        val serviceIntent = Intent(context, MemoryProcessRecoveryTestService::class.java)
        context.startService(serviceIntent)
        val first = bind(context)
        try {
            val write = request(first, MemoryProcessRecoveryTestService.WRITE, markerId, marker)
            assertTrue("First process must persist encrypted row: ${write.error}", write.ok)
            val oldPid = first.pid
            unbind(context, first)

            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val targetProcess = manager.runningAppProcesses.orEmpty()
                .firstOrNull { it.processName == "${context.packageName}:memory_recovery_test" }
                ?: error("Dedicated database process was not running")
            assertEqualsPid(oldPid, targetProcess.pid)
            Process.killProcess(targetProcess.pid)

            val deadline = System.currentTimeMillis() + 8_000
            while (System.currentTimeMillis() < deadline &&
                manager.runningAppProcesses.orEmpty().any { it.pid == oldPid }) {
                Thread.sleep(100)
            }
            assertTrue("Old database process must be terminated", manager.runningAppProcesses.orEmpty().none { it.pid == oldPid })

            val second = bind(context)
            try {
                assertNotEquals("OS must start a fresh process", oldPid, second.pid)
                val verify = request(second, MemoryProcessRecoveryTestService.VERIFY, markerId, marker)
                assertTrue("Fresh process must decrypt and read the committed row: ${verify.error}", verify.ok)
            } finally {
                unbind(context, second)
            }
        } finally {
            runCatching { first.connection?.let { context.unbindService(it) } }
            runCatching { context.stopService(serviceIntent) }
        }
    }

    private data class Bound(val messenger: Messenger, val pid: Int, val connection: ServiceConnection? = null)

    private fun bind(context: Context): Bound {
        val connected = CountDownLatch(1)
        val reference = AtomicReference<Messenger>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                reference.set(Messenger(service))
                connected.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        val intent = Intent(context, MemoryProcessRecoveryTestService::class.java)
        check(context.bindService(intent, connection, Context.BIND_AUTO_CREATE))
        check(connected.await(8, TimeUnit.SECONDS)) { "Database helper process did not bind" }
        val messenger = reference.get()
        val latch = CountDownLatch(1)
        val pidRef = AtomicReference<Int>()
        val reply = Messenger(android.os.Handler(android.os.Looper.getMainLooper()) { message ->
            pidRef.set(message.data.getInt("pid"))
            latch.countDown()
            true
        })
        messenger.send(Message.obtain(null, MemoryProcessRecoveryTestService.PING).apply {
            replyTo = reply
            data = Bundle().apply {
                putLong("turn_id", -1L)
                putString("marker", "")
                putString("operation", "ping")
            }
        })
        check(latch.await(8, TimeUnit.SECONDS))
        return Bound(messenger, pidRef.get(), connection)
    }

    private data class RequestResult(val ok: Boolean, val error: String)

    private fun request(bound: Bound, what: Int, id: Long, marker: String): RequestResult {
        val latch = CountDownLatch(1)
        val ok = AtomicReference(false)
        val error = AtomicReference("Timed out waiting for database process response")
        val reply = Messenger(android.os.Handler(android.os.Looper.getMainLooper()) { message ->
            ok.set(message.data.getBoolean("ok"))
            error.set(message.data.getString("error").orEmpty())
            latch.countDown()
            true
        })
        bound.messenger.send(Message.obtain(null, what).apply {
            replyTo = reply
            data = Bundle().apply {
                putLong("turn_id", id)
                putString("marker", marker)
                putString("operation", if (what == MemoryProcessRecoveryTestService.WRITE) "write" else "verify")
            }
        })
        val completed = latch.await(if (what == MemoryProcessRecoveryTestService.WRITE) 30 else 8, TimeUnit.SECONDS)
        return RequestResult(completed && ok.get(), error.get())
    }

    private fun unbind(context: Context, bound: Bound) {
        bound.connection?.let { runCatching { context.unbindService(it) } }
    }

    private fun assertEqualsPid(expected: Int, actual: Int) {
        check(expected == actual) { "Bound helper PID $expected did not match ActivityManager PID $actual" }
    }
}
