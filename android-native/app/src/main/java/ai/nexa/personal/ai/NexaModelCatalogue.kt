package ai.nexa.personal.ai

import android.app.ActivityManager
import android.content.Context

/**
 * The trusted model catalogue.
 *
 * Every entry is a published GGUF file whose byte size and SHA-256 come from the publisher's own
 * file metadata, never from model output or a user-editable field. Nothing here downloads by
 * itself: the owner taps Install, and the downloader verifies size, GGUF header and digest before
 * the file is allowed into NEXA storage.
 */
object NexaModelCatalogue {

    val models: List<NexaLocalModelDescriptor> = listOf(
        NexaLocalModelDescriptor(
            id = "qwen2.5-0.5b-instruct-q4_k_m",
            displayName = "Qwen2.5 0.5B Instruct · Q4_K_M",
            publisher = "Alibaba Qwen, GGUF by bartowski",
            license = "Apache-2.0",
            sourceUrl = "https://huggingface.co/bartowski/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/Qwen2.5-0.5B-Instruct-Q4_K_M.gguf",
            fileName = "Qwen2.5-0.5B-Instruct-Q4_K_M.gguf",
            expectedSizeBytes = 397_808_192L,
            sha256 = "6eb923e7d26e9cea28811e1a8e852009b21242fb157b26149d3b188f3a8c8653"
        ),
        NexaLocalModelDescriptor(
            id = "qwen2.5-1.5b-instruct-q4_k_m",
            displayName = "Qwen2.5 1.5B Instruct · Q4_K_M",
            publisher = "Alibaba Qwen, GGUF by bartowski",
            license = "Apache-2.0",
            sourceUrl = "https://huggingface.co/bartowski/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/Qwen2.5-1.5B-Instruct-Q4_K_M.gguf",
            fileName = "Qwen2.5-1.5B-Instruct-Q4_K_M.gguf",
            expectedSizeBytes = 986_048_768L,
            sha256 = "1adf0b11065d8ad2e8123ea110d1ec956dab4ab038eab665614adba04b6c3370"
        )
    )

    fun byId(id: String): NexaLocalModelDescriptor? = models.firstOrNull { it.id == id }

    /**
     * Picks the model the phone can actually hold. Total RAM is the honest signal: a 1.5B Q4 model
     * needs roughly 2 GB free, so anything under 6 GB of RAM starts on the 0.5B build.
     */
    fun recommended(context: Context): NexaLocalModelDescriptor {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        val totalGb = (info.totalMem / (1024.0 * 1024.0 * 1024.0))
        return if (totalGb >= 6.0) models[1] else models[0]
    }

    fun sizeLabel(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024) String.format("%.1f GB", mb / 1024.0) else String.format("%.0f MB", mb)
    }
}
