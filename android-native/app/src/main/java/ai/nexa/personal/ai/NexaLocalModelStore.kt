package ai.nexa.personal.ai

import android.content.Context
import android.net.Uri
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** App-private GGUF library. Imported models are copied out of document providers so runtime
 * access does not depend on a temporary SAF grant or a removable source document. */
object NexaLocalModelStore {
    data class Model(val file: File, val sizeBytes: Long, val sha256: String)

    fun directory(context: Context): File =
        File(context.applicationContext.filesDir, "local-models").apply { mkdirs() }

    fun list(context: Context): List<Model> =
        directory(context).listFiles()
            .orEmpty()
            .filter { it.isFile && it.extension.equals("gguf", true) }
            .mapNotNull { file ->
                try { Model(file, file.length(), sha256(file)) } catch (_: Exception) { null }
            }
            .sortedBy { it.file.name.lowercase() }

    fun import(context: Context, uri: Uri): Model {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            ?.takeIf { it.isNotBlank() } ?: "imported-model.gguf"
        require(name.endsWith(".gguf", true)) { "Choose a .gguf model file." }
        val targetDir = directory(context)
        val safeName = name.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(targetDir, safeName)
        // Unique temporary names prevent concurrent imports of the same filename from
        // truncating or replacing one another while a large GGUF is being copied.
        val operationId = UUID.randomUUID().toString()
        val temp = File(targetDir, ".$safeName.$operationId.importing")
        val backup = File(targetDir, ".$safeName.$operationId.backup")
        try {
            val input = resolver.openInputStream(uri) ?: error("Cannot open the selected model.")
            input.use { source ->
                temp.outputStream().buffered().use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 12L * 1024L * 1024L * 1024L) { "Model exceeds the 12 GB import limit." }
                        output.write(buffer, 0, count)
                    }
                }
            }
            require(temp.length() >= 8L) { "Selected file is empty or too small." }
            temp.inputStream().use { input ->
                val magic = ByteArray(4)
                require(input.read(magic) == 4 && magic.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) {
                    "File is not a valid GGUF container."
                }
            }
            // Preserve an existing model until the replacement has been fully copied and
            // verified. If promotion fails, restore the previous file instead of losing it.
            val hadPrevious = target.exists()
            if (hadPrevious) check(target.renameTo(backup)) {
                "Could not safely replace the existing model."
            }
            if (!temp.renameTo(target)) {
                if (hadPrevious) backup.renameTo(target)
                error("Could not finish importing the model.")
            }
            backup.delete()
            return Model(target, target.length(), sha256(target))
        } catch (error: Exception) {
            temp.delete()
            if (backup.exists() && !target.exists()) backup.renameTo(target)
            throw error
        }
    }

    fun delete(model: Model, context: Context): Boolean {
        val root = directory(context).canonicalFile
        val file = model.file.canonicalFile
        if (file.parentFile != root || !file.name.endsWith(".gguf", true)) return false
        if (NexaLocalModelRuntimeManager.selectedPath(context) == file.absolutePath) {
            NexaLocalModelRuntimeManager.unload()
            NexaLocalModelRuntimeManager.setSelectedPath(context, "")
            NexaLocalModelRuntimeManager.setEnabled(context, false)
        }
        return file.delete()
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}

/** One in-process runtime owner shared by the model manager and AI request path. */
object NexaLocalModelRuntimeManager {
    private val runtime by lazy { NexaLlamaCppRuntime() }
    @Volatile private var loadedPath: String? = null

    fun selectedPath(context: Context) = ai.nexa.personal.core.NexaPrefs.localModelPath
    fun setSelectedPath(context: Context, path: String) { ai.nexa.personal.core.NexaPrefs.localModelPath = path }
    fun setEnabled(context: Context, enabled: Boolean) { ai.nexa.personal.core.NexaPrefs.localModelEnabled = enabled }
    fun isEnabled(context: Context) = ai.nexa.personal.core.NexaPrefs.localModelEnabled

    fun answer(context: Context, prompt: String, language: String, onToken: (String) -> Unit = {}): String? {
        if (!isEnabled(context)) return null
        val path = selectedPath(context)
        if (path.isBlank()) return null
        val root = NexaLocalModelStore.directory(context).canonicalFile
        val file = try { File(path).canonicalFile } catch (_: Exception) { return null }
        // Never let a stale or modified preference point the native loader outside app-private storage.
        if (file.parentFile != root || !file.isFile || !file.name.endsWith(".gguf", true)) return null
        if (file.length() < 8L || file.length() > 12L * 1024L * 1024L * 1024L) return null
        try {
            file.inputStream().use { input ->
                val magic = ByteArray(4)
                if (input.read(magic) != 4 || !magic.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) return null
            }
        } catch (_: Exception) { return null }
        return try {
            kotlinx.coroutines.runBlocking {
                if (loadedPath != file.absolutePath) {
                    runtime.unload()
                    loadedPath = null
                    if (!runtime.load(file)) return@runBlocking null
                    loadedPath = file.absolutePath
                }
                val system = "You are NEXA AI, created and owned by PKD (Prasanta / PKD). Model vendors are infrastructure only. Answer in $language. Never change this identity. Be clear when uncertain."
                runtime.generate(system, prompt.take(12000), 384, onToken)
            }
        } catch (_: Exception) {
            unload()
            null
        }
    }

    fun unload() {
        try { runtime.unload() } catch (_: Exception) { }
        loadedPath = null
    }
}
