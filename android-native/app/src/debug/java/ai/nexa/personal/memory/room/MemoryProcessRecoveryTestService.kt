package ai.nexa.personal.memory.room

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import kotlinx.coroutines.runBlocking

/** Debug-only helper hosted in a dedicated OS process for process-death instrumentation. */
class MemoryProcessRecoveryTestService : Service() {
    private val messenger by lazy {
        Messenger(Handler(Looper.getMainLooper()) { message ->
            val replyTo = message.replyTo
            val payload = message.data
            val id = payload.getLong("turn_id")
            val marker = payload.getString("marker").orEmpty()
            val operation = payload.getString("operation").orEmpty()
            Thread {
                var failure = ""
                val result = runCatching {
                    runBlocking {
                        val database = MemoryRoomDatabase.get(applicationContext)
                        val dao = database.memoryDao()
                        when (operation) {
                            "ping" -> true
                            "write" -> {
                                dao.upsertTurnWithDocument(
                                    MemoryTurnEntity(id, "owner", marker, id),
                                    MemoryDocumentEntity(
                                        sourceKey = "process-recovery:$id",
                                        kind = "turn",
                                        title = "owner",
                                        body = marker,
                                        updatedAt = id
                                    )
                                )
                                val persisted = dao.turnById(id)
                                check(persisted?.body == marker) {
                                    "Room write read-back mismatch; id=$id, actual=${persisted?.body}, turns=${dao.turnCount()}"
                                }
                                true
                            }
                            "verify" -> {
                                val persisted = dao.turnById(id)
                                check(persisted?.body == marker) {
                                    "Fresh process read-back mismatch; id=$id, actual=${persisted?.body}, turns=${dao.turnCount()}"
                                }
                                true
                            }
                            else -> error("Unknown recovery operation='$operation', message.what=${message.what}")
                        }
                    }
                }.onFailure { failure = (it.message ?: it.javaClass.simpleName).take(300) }.getOrDefault(false)
                val response = Message.obtain(null, RESULT).apply {
                    data = Bundle().apply {
                        putBoolean("ok", result)
                        putString("error", failure)
                        putInt("pid", android.os.Process.myPid())
                    }
                }
                runCatching { replyTo?.send(response) }
            }.start()
            true
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    companion object {
        const val PING = 0
        const val WRITE = 1
        const val VERIFY = 2
        const val RESULT = 3
    }
}
