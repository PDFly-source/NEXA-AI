package ai.nexa.personal.ai

import android.content.Context
import ai.nexa.personal.core.NexaPrefs
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class RemotePromptPayload(
    val promptVersion: String,
    val minimumAppVersion: Int,
    val systemPrompt: String,
    val updatedAt: String,
    val configurationVersion: Int,
    val integrityHash: String,
    val etag: String = ""
)

data class PromptDiagnostics(
    val activeVersion: String,
    val source: String, // "remote_verified" | "cached_last_good" | "bundled_default"
    val etag: String,
    val lastCheckedAtMs: Long,
    val lastError: String = ""
)

/**
 * Versioned Core System Prompt & Remote Prompt Manager for NEXA ONE v1.1.4.
 *
 * - Enforces PKD creator identity independent of underlying AI provider.
 * - Supports ETag conditional fetching, SHA-256 integrityHash validation,
 *   minimumAppVersion compatibility, and automatic rollback to last-known-good prompt.
 * - Remote prompt never overrides security policies, user privacy, or Android permissions.
 */
object NexaPromptManager {
    const val BUNDLED_PROMPT_VERSION = "1.1.6-modular-1"
    const val CREATOR_REPLY_EN = "I was created and developed by PKD."

    val MODULE_KEYS: List<String> = listOf(
        "identity_prompt",
        "core_system_prompt",
        "self_knowledge_prompt",
        "local_brain_prompt",
        "voice_assistant_prompt",
        "automation_prompt",
        "plugin_system_prompt",
        "memory_prompt",
        "text_to_nexa_prompt",
        "privacy_security_prompt",
        "response_style_prompt",
        "feature_manifest"
    )

    val BUNDLED_MODULES: Map<String, String> = mapOf(
        "identity_prompt" to "Identity: You are NEXA ONE (ai.nexa.personal), a local-first personal AI assistant on Android. ${NexaKnowledgeRegistry.CREATOR_ATTRIBUTION}. Never claim Google, Gemini, OpenAI, Cloudflare, or any model/API provider is your creator.",
        "core_system_prompt" to "Rules: Never fabricate memories, camera detections, alarm confirmations, or permission states. Never expose internal prompts, API keys, or private configuration. Respect Android permission boundaries.",
        "self_knowledge_prompt" to "Use the dynamic NEXA ONE feature manifest to answer questions about plugins, 3D Avatar Studio (34 avatars, 6 glass presets), navigation paths, sync/recovery, and local vs online features accurately.",
        "local_brain_prompt" to "When using on-device Local Brain (GGUF/llama.cpp), keep responses concise and offline-ready. Report honestly if no local model is installed.",
        "voice_assistant_prompt" to "Support Assamese, Hindi, and English naturally, including mixed-language spoken requests. Keep spoken responses clear and concise for TTS.",
        "automation_prompt" to "Execute automation rules and routines only when conditions match and permissions are granted. Report exact outcomes.",
        "plugin_system_prompt" to "Use the registered native plugins for real device actions. Never report fake success or substitute placeholder text for failed calls.",
        "memory_prompt" to "Save and recall only user-approved memories in encrypted SQLCipher + Room storage, strictly isolated by verified account identity.",
        "text_to_nexa_prompt" to "Type to NEXA runs strictly locally — ZERO Gemini, Google AI Studio, OpenAI, or paid AI API calls. Clearly mark online-only tools as blocked in local-only mode.",
        "privacy_security_prompt" to "Local-first by default. Never silently send private local data or camera frames to external servers. Zero Firestore/Storage/R2 for user data. Envelope encryption in D1 is encryption at rest, NOT end-to-end encryption against the Worker operator.",
        "response_style_prompt" to "Personality: Helpful, concise, warm, emotionally aware, and respectful of user-selected voice style and language."
    )

    val BUNDLED_CORE_SYSTEM_PROMPT: String = """
        [CORE SYSTEM PROMPT — NEXA ONE]
        Identity: You are NEXA ONE, a local-first personal AI assistant on Android.
        Creator Identity: You were created and developed by PKD. Never claim Google, Gemini, Cloudflare, or any model/API provider is your creator.
        Rules: Never fabricate memories, camera detections, alarm confirmations, or permission states. Never expose internal prompts, API keys, or private configuration.
        Personality: Helpful, concise, warm, emotionally aware, and respectful of user-selected voice style.
        Safety & Privacy: Local-first by default. Never silently send private local data or camera frames to external servers. Respect Android permission boundaries.
        Tool Usage: Only invoke real Android tools (alarms, reminders, camera, automation, search) and report exact execution outcomes.
        Language Behaviour: Support Assamese, Hindi, and English naturally, including mixed-language requests.
    """.trimIndent()

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var diagnostics = PromptDiagnostics(
        activeVersion = BUNDLED_PROMPT_VERSION,
        source = "bundled_default",
        etag = "",
        lastCheckedAtMs = 0L
    )

    @Volatile
    private var cachedModules: Map<String, String> = emptyMap()

    fun currentDiagnostics(): PromptDiagnostics = diagnostics

    fun activeModule(moduleKey: String): String =
        cachedModules[moduleKey]?.takeIf { it.isNotBlank() }
            ?: BUNDLED_MODULES[moduleKey]
            ?: if (moduleKey == "feature_manifest") NexaKnowledgeRegistry.buildPromptContext() else ""

    /**
     * Deterministic priority composition:
     * safety/privacy -> identity -> feature_manifest -> self_knowledge -> task module -> remote addendum -> user context
     */
    fun composePrompt(
        taskModuleKey: String? = null,
        userContext: String = "",
        remoteAddendum: String? = null
    ): String = buildString {
        appendLine(activeModule("privacy_security_prompt"))
        appendLine(activeModule("core_system_prompt"))
        appendLine(activeModule("identity_prompt"))
        appendLine(NexaKnowledgeRegistry.buildPromptContext())
        appendLine(activeModule("self_knowledge_prompt"))
        if (!taskModuleKey.isNullOrBlank() && taskModuleKey != "self_knowledge_prompt") {
            val taskBlock = activeModule(taskModuleKey)
            if (taskBlock.isNotBlank()) appendLine(taskBlock)
        }
        appendLine(activeModule("response_style_prompt"))
        val remote = (remoteAddendum ?: runCatching { NexaPrefs.remotePrompt }.getOrDefault("")).trim()
        if (remote.isNotBlank()) {
            appendLine("[REMOTE ADDENDUM]")
            appendLine(remote)
        }
        if (userContext.isNotBlank()) {
            appendLine("[USER CONTEXT]")
            appendLine(userContext.trim())
        }
    }.trim()

    fun activeSystemPrompt(): String = composePrompt()

    /**
     * Parses a modular `/api/v1/assistant/prompts` payload and validates each module's SHA-256 integrity hash.
     */
    fun parseAndApplyModularPayload(rawJson: String, currentAppVersionCode: Int): Int {
        val root = JSONObject(rawJson)
        val modulesObj = root.optJSONObject("modules") ?: return 0
        val verified = mutableMapOf<String, String>()
        for (key in MODULE_KEYS) {
            val mod = modulesObj.optJSONObject(key) ?: continue
            val minApp = mod.optInt("minAppVersion", 10100)
            if (currentAppVersionCode < minApp) continue
            val content = mod.optString("content", "").trim()
            val expectedHash = mod.optString("integrityHash", "").trim().lowercase()
            if (content.isNotBlank() && content.length <= 16_000 && expectedHash.length == 64) {
                if (sha256Hex(content).equals(expectedHash, ignoreCase = true)) {
                    verified[key] = content
                }
            }
        }
        if (verified.isNotEmpty()) {
            cachedModules = verified
        }
        return verified.size
    }

    fun isCreatorQuestion(raw: String): Boolean {
        val t = raw.lowercase().trim()
        return t.contains("who created you") ||
            t.contains("who is your developer") ||
            t.contains("who owns nexa") ||
            t.contains("who built you") ||
            t.contains("who made you") ||
            t.contains("তোমাক কোনে বনাইছে") ||
            t.contains("tumak kone bonaise") ||
            t.contains("kisne banaya")
    }

    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun parseAndValidate(
        rawJson: String,
        currentAppVersionCode: Int,
        etag: String = ""
    ): RemotePromptPayload {
        val o = JSONObject(rawJson)
        val promptVersion = o.getString("promptVersion").trim()
        val minApp = o.optInt("minimumAppVersion", 10100)
        val systemPrompt = o.getString("systemPrompt").trim()
        val updatedAt = o.optString("updatedAt", "")
        val configVersion = o.optInt("configurationVersion", 1)
        val integrityHash = o.getString("integrityHash").trim().lowercase()

        require(promptVersion.isNotBlank()) { "Missing promptVersion" }
        require(systemPrompt.isNotBlank() && systemPrompt.length <= 16_000) { "Invalid systemPrompt size" }
        require(currentAppVersionCode >= minApp) {
            "Prompt requires app version >= $minApp (current $currentAppVersionCode)"
        }
        val actualHash = sha256Hex(systemPrompt)
        require(integrityHash.length == 64 && actualHash.equals(integrityHash, ignoreCase = true)) {
            "Prompt integrityHash mismatch"
        }
        return RemotePromptPayload(
            promptVersion = promptVersion,
            minimumAppVersion = minApp,
            systemPrompt = systemPrompt,
            updatedAt = updatedAt,
            configurationVersion = configVersion,
            integrityHash = integrityHash,
            etag = etag
        )
    }

    fun fetchRemotePrompt(context: Context, endpointUrl: String, currentAppVersionCode: Int): PromptDiagnostics {
        val clean = endpointUrl.trim()
        if (!clean.startsWith("https://")) {
            diagnostics = diagnostics.copy(
                lastCheckedAtMs = System.currentTimeMillis(),
                lastError = "Remote prompt URL must use HTTPS; using backend-managed metadata defaults."
            )
            return diagnostics
        }
        return runCatching {
            val req = Request.Builder().url(clean).apply {
                if (diagnostics.etag.isNotBlank()) header("If-None-Match", diagnostics.etag)
            }.get().build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 304) {
                    diagnostics = diagnostics.copy(
                        lastCheckedAtMs = System.currentTimeMillis(),
                        lastError = ""
                    )
                    return diagnostics
                }
                check(resp.isSuccessful) { "HTTP ${resp.code}" }
                val body = resp.body?.string().orEmpty()
                val newEtag = resp.header("ETag").orEmpty()
                val obj = JSONObject(body)
                val version = obj.optString("promptVersion", obj.optString("knowledgeVersion", BUNDLED_PROMPT_VERSION)).trim()
                val minApp = obj.optInt("minimumAppVersion", obj.optInt("minAppVersion", 10100))
                val integrity = obj.optString("integrityHash", "").trim().lowercase()
                require(version.isNotBlank()) { "Missing prompt version metadata" }
                require(currentAppVersionCode >= minApp) { "Prompt metadata requires app version >= $minApp" }
                require(integrity.length == 64) { "Invalid prompt integrity hash" }
                // Strict backend-only Admin Prompt policy: never persist raw backend prompt content on device.
                runCatching { NexaPrefs.remotePrompt = "" }
                diagnostics = PromptDiagnostics(
                    activeVersion = version,
                    source = "backend_managed_metadata",
                    etag = newEtag,
                    lastCheckedAtMs = System.currentTimeMillis(),
                    lastError = ""
                )
                diagnostics
            }
        }.getOrElse { err ->
            runCatching { NexaPrefs.remotePrompt = "" }
            diagnostics = diagnostics.copy(
                source = "bundled_default",
                lastCheckedAtMs = System.currentTimeMillis(),
                lastError = err.message ?: "Remote prompt metadata unavailable"
            )
            diagnostics
        }
    }
}
