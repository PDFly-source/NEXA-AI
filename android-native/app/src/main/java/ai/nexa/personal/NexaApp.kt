package ai.nexa.personal

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import ai.nexa.personal.core.NexaPrefs

class NexaApp : Application() {

    override fun onCreate() {
        super.onCreate()
        NexaPrefs.init(this)
        installCrashGuard()
        createChannels()
        ai.nexa.personal.service.NexaNotificationCenter.ensureChannels(this)
        ai.nexa.personal.service.NexaAlarmEngine.ensureChannels(this)
        // Only the primary app process owns WorkManager scheduling. Debug instrumentation
        // starts an isolated SQLCipher helper process; initializing WorkManager there would
        // crash the helper before it can bind.
        if (isPrimaryProcess()) {
            ai.nexa.personal.memory.work.MemoryStartup.schedule(this)
            ai.nexa.personal.service.NexaNotificationCenter.refreshFcmToken()
        }
    }


    private fun isPrimaryProcess(): Boolean {
        val processName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            val manager = getSystemService(ACTIVITY_SERVICE) as? android.app.ActivityManager
            manager?.runningAppProcesses?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName
        }
        return processName == packageName
    }

    /** A background failure must never take the phone's assistant down with it. */
    private fun installCrashGuard() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            Log.e("NexaCrash", "uncaught on ${thread.name}", error)
            if (thread.name != "main") return@setDefaultUncaughtExceptionHandler
            previous?.uncaughtException(thread, error)
        }
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_WAKE,
                getString(R.string.channel_wake),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                enableVibration(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CALL,
                getString(R.string.channel_call),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setShowBadge(false)
                enableVibration(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
        )
    }

    companion object {
        const val CHANNEL_WAKE = "nexa_wake"
        const val CHANNEL_CALL = "nexa_call"
    }
}
