package ai.nexa.personal.ai

import ai.nexa.personal.core.NexaAvatarCatalog
import ai.nexa.personal.plugins.NexaPluginRegistry

/**
 * Classification of a feature's execution environment.
 */
enum class FeatureMode {
    LOCAL,
    HYBRID,
    ONLINE,
    PERMISSION_DEPENDENT,
    MODEL_DEPENDENT
}

/**
 * Dynamic, versioned entry describing a real NEXA ONE feature, screen, or setting.
 * Add new modules here so self-knowledge answers, system prompts, and remote prompt
 * context automatically stay synchronized with the codebase.
 */
data class NexaFeatureEntry(
    val id: String,
    val displayName: String,
    val category: String,
    val description: String,
    val navigationPath: String,
    val mode: FeatureMode,
    val availability: String = "Available",
    val capabilityFlags: List<String> = emptyList(),
    val keywords: List<String> = emptyList()
)

data class NexaKnowledgeManifest(
    val schemaVersion: Int,
    val appVersion: String,
    val knowledgeVersion: String,
    val creatorAttribution: String,
    val packageId: String,
    val pluginCount: Int,
    val avatarCount: Int,
    val glassPresetCount: Int,
    val features: List<NexaFeatureEntry>
)

/**
 * Central A–Z Self-Knowledge Registry & Multilingual Retriever for NEXA ONE.
 *
 * - Dynamically pulls all 56 plugin definitions from [NexaPluginRegistry.allPlugins].
 * - Dynamically pulls all 34 avatars & 6 glass presets from [NexaAvatarCatalog].
 * - Covers identity, navigation routes, settings, Profile & Memory, Google login,
 *   account sync/recovery, encryption disclosures, BYO API keys, Local Brain,
 *   voice, reminders/alarms, automation, permissions, Terms/Privacy, local-only
 *   Text to NEXA, offline limitations, troubleshooting, and version history.
 * - Never exposes API keys, tokens, or secrets.
 */
object NexaKnowledgeRegistry {
    const val SCHEMA_VERSION = 1
    const val APP_VERSION = "1.1.10"
    const val KNOWLEDGE_VERSION = "2026.12.31-v1.1.10"
    const val PACKAGE_ID = "ai.nexa.personal"
    const val CREATOR_ATTRIBUTION = "Created and developed by Prasanta (PKD)"

    val avatarFilters: List<String> = listOf("All (34)", "Female", "Male", "Glasses", "Headwear")

    /**
     * Core feature catalogue covering all screens, navigation routes, settings, and capabilities.
     */
    val coreFeatures: List<NexaFeatureEntry> = listOf(
        NexaFeatureEntry(
            id = "identity_pkd",
            displayName = "NEXA ONE Identity",
            category = "Identity",
            description = "Native Android (Kotlin + Jetpack Compose) local-first personal AI assistant. $CREATOR_ATTRIBUTION. Zero WebView or JavaScript bridge.",
            navigationPath = "Home",
            mode = FeatureMode.LOCAL,
            keywords = listOf("who", "creator", "developer", "pkd", "made", "built", "identity", "kona", "kone", "kisne", "about")
        ),
        NexaFeatureEntry(
            id = "home_orb",
            displayName = "Voice Home & Breathing Orb",
            category = "Voice",
            description = "Interactive breathing NEXA orb with customizable orb colors, ambient glow, voice controls, quick actions, and live transcript.",
            navigationPath = "Home",
            mode = FeatureMode.LOCAL,
            keywords = listOf("home", "orb", "color", "colour", "theme", "glow")
        ),
        NexaFeatureEntry(
            id = "type_to_nexa",
            displayName = "Type to NEXA (Local Glass Chat)",
            category = "Chat",
            description = "Fully native glassmorphism chat screen tinted by your selected orb colors. Runs strictly locally — zero Gemini, OpenAI, or paid AI API calls. Includes 9 quick chips, animated waveform pill, TTS Listen, Copy, and the Add to NEXA attachment/tool sheet.",
            navigationPath = "Home → Type to NEXA",
            mode = FeatureMode.LOCAL,
            capabilityFlags = listOf("local_only", "tts", "ocr_if_installed", "local_llm_if_installed"),
            keywords = listOf("type to nexa", "text to nexa", "chat", "type mode", "local chat", "local ai", "quick chips")
        ),
        NexaFeatureEntry(
            id = "profile_memory",
            displayName = "Profile & Memory",
            category = "Profile",
            description = "Manage your display name, 3D Avatar Studio DP, personal facts, and encrypted SQLCipher + Room memories with search, edit, delete, and automatic Cloudflare account sync.",
            navigationPath = "Profile / Menu → Profile & Memory",
            mode = FeatureMode.HYBRID,
            keywords = listOf("profile", "memory", "memories", "fact", "name", "dp", "kot pam", "where is profile")
        ),
        NexaFeatureEntry(
            id = "avatar_studio",
            displayName = "3D Glassmorphism Avatar Studio",
            category = "Avatar",
            description = "34 unique built-in offline 3D character portraits with swipe carousel and grid view, interactive 3D tilt preview, filters (All, Female, Male, Glasses, Headwear), and 6 glass tint presets (Auto, Crystal, Aurora, Cyber, Sunset, Emerald). Syncs only stable IDs to your account.",
            navigationPath = "Profile & Memory → Tap Avatar DP",
            mode = FeatureMode.LOCAL,
            capabilityFlags = listOf("offline_assets", "id_only_cloud_sync"),
            keywords = listOf("avatar", "3d", "studio", "dp", "character", "glass", "preset", "filter", "photo")
        ),
        NexaFeatureEntry(
            id = "account_sync",
            displayName = "Cloudflare Account Sync & Recovery",
            category = "Sync",
            description = "Automatic Google/Email account backup and restore across sign-out, Clear Data, reinstall, and device switches using Cloudflare Workers + D1. Uses verified Firebase JWT 'sub' for strict per-account isolation and zero-manual-passphrase envelope encryption for memories and API keys. No Firebase Firestore, Storage, or R2.",
            navigationPath = "Menu → Cloudflare Account Sync",
            mode = FeatureMode.ONLINE,
            keywords = listOf("sync", "restore", "backup", "cloudflare", "d1", "recovery", "clear data", "reinstall", "account")
        ),
        NexaFeatureEntry(
            id = "google_auth",
            displayName = "Google Sign-In & Auth",
            category = "Account",
            description = "Firebase Authentication for Google Sign-In and email sign-in with strict per-UID isolation. Legal Terms of Service and Privacy Policy screens are linked directly beneath the Sign in to NEXA ONE button.",
            navigationPath = "Onboarding / Menu → Sign In",
            mode = FeatureMode.ONLINE,
            keywords = listOf("login", "sign in", "google", "auth", "logout", "sign out", "account switch")
        ),
        NexaFeatureEntry(
            id = "api_key_settings",
            displayName = "AI Provider & BYO API Key",
            category = "AI",
            description = "Optional user-supplied Google AI Studio (Gemini) API key or self-hosted Ollama server URL. Stored encrypted locally and backed up via AES-256-GCM envelope encryption. Never used by local-only Type to NEXA.",
            navigationPath = "Settings → AI & API Key",
            mode = FeatureMode.HYBRID,
            keywords = listOf("api key", "gemini", "google ai studio", "ollama", "provider", "key")
        ),
        NexaFeatureEntry(
            id = "local_brain",
            displayName = "Local Brain (On-Device GGUF)",
            category = "AI",
            description = "Optional on-device llama.cpp / GGUF runtime for offline inference when a local model file is imported/installed. Reports honestly if no model is installed.",
            navigationPath = "Settings → Local Brain",
            mode = FeatureMode.MODEL_DEPENDENT,
            keywords = listOf("local brain", "gguf", "llama", "offline ai", "local model", "offline llm")
        ),
        NexaFeatureEntry(
            id = "voice_settings",
            displayName = "Voice Assistant & Hey NEXA",
            category = "Voice",
            description = "Speech-to-text, text-to-speech voice selection, Assamese/Hindi/English language preferences, wake word (Hey NEXA), floating Bubble toggle, and offline Whisper/Sherpa status.",
            navigationPath = "Settings → Voice & Language",
            mode = FeatureMode.PERMISSION_DEPENDENT,
            capabilityFlags = listOf("MICROPHONE"),
            keywords = listOf("voice", "hey nexa", "wake", "bubble", "tts", "stt", "speech", "mic", "language", "assamese", "hindi")
        ),
        NexaFeatureEntry(
            id = "reminders_alarms",
            displayName = "Reminders & Alarms Engine",
            category = "Schedule",
            description = "Native AlarmManager engine with reminder name, date/time (12-hour AM/PM), repeat rules (Never, Daily, Weekly, Monthly, Yearly), styles (Banner, Alarm Reminder, No Reminder), IANA timezone support (default Asia/Kolkata), location notes, remarks, edit/pause/resume/snooze/delete, and immediate offline Test Reminder & Test Alarm buttons.",
            navigationPath = "Menu → Reminders & Alarms",
            mode = FeatureMode.LOCAL,
            capabilityFlags = listOf("POST_NOTIFICATIONS", "SCHEDULE_EXACT_ALARM"),
            keywords = listOf("reminder", "alarm", "schedule", "timer", "test alarm", "test reminder", "notification", "snooze", "repeat")
        ),
        NexaFeatureEntry(
            id = "automation_routines",
            displayName = "Automation & Routines",
            category = "Automation",
            description = "Trigger-action automation rules (battery, charging, schedule, manual) persisted in your account and evaluated natively on-device.",
            navigationPath = "Menu → Automation & Routines",
            mode = FeatureMode.LOCAL,
            keywords = listOf("automation", "routine", "routines", "rule", "trigger", "workflow")
        ),
        NexaFeatureEntry(
            id = "plugin_center",
            displayName = "Plugin Control Center",
            category = "Plugins",
            description = "Manage, test, enable/disable, and inspect live status for all ${NexaPluginRegistry.allPlugins.size} registered plugins across Core, Schedule, Productivity, Device, Audio, Vision, Automation, Education, Safety, and Online categories.",
            navigationPath = "Menu → Plugin Control Center",
            mode = FeatureMode.HYBRID,
            keywords = listOf("plugin", "plugins", "tool", "tools", "plugin center", "kiman", "how many plugins")
        ),
        NexaFeatureEntry(
            id = "permissions_center",
            displayName = "Permissions & System Integrations",
            category = "Security",
            description = "Runtime-only, user-consented permissions: Microphone, Notifications, Exact Alarms, Camera, Photo Picker/SAF (no broad storage permission), optional Location, Notification Listener, and Accessibility Service.",
            navigationPath = "Settings → Permissions & Integrations",
            mode = FeatureMode.PERMISSION_DEPENDENT,
            keywords = listOf("permission", "permissions", "mic", "camera", "accessibility", "notification listener", "exact alarm")
        ),
        NexaFeatureEntry(
            id = "privacy_security",
            displayName = "Privacy, Security & Encryption",
            category = "Security",
            description = "Local SQLCipher + Room database, EncryptedSharedPreferences where supported, AES-256-GCM cloud encryption at rest, Firebase RS256 JWT sub isolation, zero plaintext API keys or memories in D1. Note: Worker-managed envelope encryption is encryption at rest, NOT end-to-end encryption against the Worker operator.",
            navigationPath = "Settings → Privacy & Data / Legal",
            mode = FeatureMode.LOCAL,
            keywords = listOf("privacy", "security", "encryption", "sqlcipher", "e2ee", "end to end", "safe", "secure", "delete account")
        ),
        NexaFeatureEntry(
            id = "legal_screens",
            displayName = "Terms of Service & Privacy Policy",
            category = "Legal",
            description = "Full native in-app Terms of Service and Privacy Policy screens with fixed scrollable header and bottom Close & Return button.",
            navigationPath = "Sign In footer (Terms / Privacy Policy) or Settings → Legal",
            mode = FeatureMode.LOCAL,
            keywords = listOf("terms", "privacy policy", "legal", "tos", "policy")
        ),
        NexaFeatureEntry(
            id = "remote_prompts",
            displayName = "Modular Remote Prompt System",
            category = "AI",
            description = "12 versioned prompt modules fetched over HTTPS with ETag, SHA-256 integrity hash verification, minimum app version checks, offline cache fallback, and admin-only publish/rollback.",
            navigationPath = "Internal / Settings → Prompt Diagnostics",
            mode = FeatureMode.HYBRID,
            keywords = listOf("prompt", "remote prompt", "system prompt", "module", "manifest")
        ),
        NexaFeatureEntry(
            id = "offline_limits",
            displayName = "Offline Capabilities & Limitations",
            category = "Help",
            description = "Works offline: Voice UI, 34 avatars, reminders/alarms, test reminder/alarm, local memory, todos, notes, expenses, calculator, converter, local knowledge answers, phone controls (torch/volume/intents), and OCR/LLM only if local models are installed. Requires internet: live web search, weather, news, Google login, cloud sync, and optional BYO Gemini API.",
            navigationPath = "Home → Type to NEXA",
            mode = FeatureMode.LOCAL,
            keywords = listOf("offline", "internet", "limit", "limitation", "difference", "local vs online", "online")
        ),
        NexaFeatureEntry(
            id = "troubleshooting",
            displayName = "Troubleshooting & Common Fixes",
            category = "Help",
            description = "Reminders not ringing: allow Notifications + Exact Alarms and disable battery optimization. Clear Data missing items: sign in with the same Google account so Cloudflare sync restores automatically. Local OCR/AI unavailable: install the required local model or use offline tools.",
            navigationPath = "Settings → Help / Diagnostics",
            mode = FeatureMode.LOCAL,
            keywords = listOf("troubleshoot", "help", "fix", "error", "not working", "problem", "issue", "ringing")
        ),
        NexaFeatureEntry(
            id = "version_history",
            displayName = "Version History",
            category = "Release",
            description = "v1.1.10: Neural Plexus Living Orb, Glassmorphism UI across all screens, Unified Capability Registry (57 voice-reachable plugins + 30 Powers), Universal App Agent with payment stop gates, Call Shield spam blocking, persistent Notification Brain with OTP masking, and in-app Reminder/Alarm primary voice announcements. v1.1.6: 34-character Avatar Studio & local Type to NEXA.",
            navigationPath = "Settings → About NEXA ONE",
            mode = FeatureMode.LOCAL,
            keywords = listOf("version", "changelog", "history", "what's new", "update", "release", "1.1.10", "1.1.9", "1.1.6")
        )
    )

    fun buildManifest(): NexaKnowledgeManifest = NexaKnowledgeManifest(
        schemaVersion = SCHEMA_VERSION,
        appVersion = APP_VERSION,
        knowledgeVersion = KNOWLEDGE_VERSION,
        creatorAttribution = CREATOR_ATTRIBUTION,
        packageId = PACKAGE_ID,
        pluginCount = NexaPluginRegistry.allPlugins.size,
        avatarCount = NexaAvatarCatalog.ALL_AVATARS.size,
        glassPresetCount = NexaAvatarCatalog.GLASS_PRESETS.size,
        features = coreFeatures
    )

    /**
     * Compact, structured self-knowledge context block injected into system/remote prompts.
     */
    fun buildPromptContext(): String {
        val plugins = NexaPluginRegistry.allPlugins
        val avatars = NexaAvatarCatalog.ALL_AVATARS
        val presets = NexaAvatarCatalog.GLASS_PRESETS
        return buildString {
            appendLine("[NEXA ONE SELF-KNOWLEDGE MANIFEST v$KNOWLEDGE_VERSION | app $APP_VERSION]")
            appendLine("Identity: NEXA ONE ($PACKAGE_ID) · $CREATOR_ATTRIBUTION")
            appendLine("Architecture: Native Kotlin + Jetpack Compose, API 36, local-first, zero WebView/JS bridge.")
            appendLine("Plugins (${plugins.size}): " + plugins.joinToString(", ") { "${it.name} [${it.id}]" })
            appendLine("Avatars (${avatars.size}): " + avatars.joinToString(", ") { "#${it.number} ${it.displayName} (${it.id})" })
            appendLine("Avatar Filters: ${avatarFilters.joinToString(", ")}")
            appendLine("Avatar Glass Presets (${presets.size}): " + presets.joinToString(", ") { it.label })
            appendLine("Key Screens:")
            coreFeatures.forEach { f ->
                appendLine("- ${f.displayName} (${f.navigationPath}, ${f.mode.name}): ${f.description}")
            }
        }.trim()
    }

    /**
     * Multilingual (English / Assamese / Hindi) self-knowledge query detector & responder.
     * Returns null when the query is NOT about NEXA ONE itself.
     */
    fun answerSelfKnowledgeQuery(rawQuery: String, preferredLang: String = "en"): String? {
        val q = rawQuery.lowercase().trim()
        if (q.isEmpty()) return null

        val isAssamese = preferredLang.startsWith("as", ignoreCase = true) ||
            q.contains("tumar") || q.contains("kiman") || q.contains("kot pam") ||
            q.contains("ki ki ase") || q.contains("kone bonaise") || q.contains("তোমাক") || q.contains("তোমাৰ")
        val isHindi = preferredLang.startsWith("hi", ignoreCase = true) ||
            q.contains("tumhare") || q.contains("kitne") || q.contains("kaha") ||
            q.contains("kisne banaya") || q.contains("kaun") || q.contains("तुम") || q.contains("तुम्ह") || q.contains("कैसे")

        // 0. Phase 2: How to create an AI like NEXA / How were you made?
        if (NexaPromptManager.isBuildLikeNexaQuestion(q)) {
            return when {
                isAssamese -> NexaIdentity.BUILD_LIKE_NEXA_AS
                isHindi -> NexaIdentity.BUILD_LIKE_NEXA_HI
                else -> NexaIdentity.BUILD_LIKE_NEXA_EN
            }
        }

        // 1. Phase 1: Protected Creator / Developer identity (Prasanta / PKD)
        if (NexaPromptManager.isCreatorQuestion(q) || q.contains("pkd") || q.contains("prasanta") || q.contains("developer")) {
            return when {
                isAssamese -> NexaIdentity.CREATOR_REPLY_AS
                isHindi -> NexaIdentity.CREATOR_REPLY_HI
                else -> NexaIdentity.CREATOR_REPLY_EN
            }
        }

        // 2. Avatars / 3D Avatar Studio / Glass presets
        if (q.contains("avatar") || q.contains("3d avatar") || q.contains("glass preset") || q.contains("glass effect") || q.contains("dp")) {
            val avatars = NexaAvatarCatalog.ALL_AVATARS
            val presets = NexaAvatarCatalog.GLASS_PRESETS.joinToString(", ") { it.label }
            val askAllNames = q.contains("all") || q.contains("list") || q.contains("name") || q.contains("34") || q.contains("ki ki")
            val namesBlock = if (askAllNames) {
                "\n\nAll ${avatars.size} avatars:\n" + avatars.joinToString(", ") { "#${it.number} ${it.displayName}" }
            } else ""
            val defaultName = avatars.firstOrNull { it.id == NexaAvatarCatalog.DEFAULT_AVATAR_ID }?.displayName ?: "Victor"
            return when {
                isAssamese -> "3D Glassmorphism Avatar Studio-ত মুঠ ${avatars.size}টা অফলাইন চৰিত্ৰ আছে (ডিফল্ট: $defaultName)।\nফিল্টাৰ: ${avatarFilters.joinToString(", ")}।\n৬টা গ্লাছ প্ৰিছেট: $presets।\nতাত যাবলৈ: Profile & Memory → Avatar DP টেপ কৰক। আপোনাৰ নিৰ্বাচিত avatar ID স্বয়ংক্ৰিয়ভাৱে ক্লাউডত চিংক হয়।$namesBlock"
                isHindi -> "3D Glassmorphism Avatar Studio में कुल ${avatars.size} ऑफ़लाइन अवतार हैं (डिफ़ॉल्ट: $defaultName)।\nफ़िल्टर: ${avatarFilters.joinToString(", ")}।\n6 ग्लास प्रीसेट: $presets।\nकहाँ मिलेगा: Profile & Memory → Avatar DP पर टैप करें। आपकी पसंद का ID अपने आप क्लाउड में सिंक होता है।$namesBlock"
                else -> "3D Glassmorphism Avatar Studio includes ${avatars.size} built-in offline avatars (default: $defaultName), swipe carousel & grid views, and 3D tilt preview.\nFilters: ${avatarFilters.joinToString(", ")}.\n6 glass tint presets: $presets.\nNavigation: Profile & Memory → tap your Avatar DP.\nOnly the stable avatar ID and glass preset sync to your account.$namesBlock"
            }
        }

        // 3. Plugins count & names
        if (q.contains("plugin") || q.contains("plugins")) {
            val plugins = NexaPluginRegistry.allPlugins
            val summary = plugins.joinToString(", ") { it.name }
            return when {
                isAssamese -> "মোৰ মুঠ ${plugins.size}টা প্লেগইন (plugins) আছে:\n$summary।\nচাবলৈ যাওক: Menu → Plugin Control Center।"
                isHindi -> "मेरे पास कुल ${plugins.size} प्लगइन (plugins) हैं:\n$summary।\nदेखने के लिए: Menu → Plugin Control Center।"
                else -> "I currently have ${plugins.size} registered plugins in Plugin Control Center (Menu → Plugin Control Center):\n$summary."
            }
        }

        // 4. Profile & Memory location
        if (q.contains("profile") && (q.contains("memory") || q.contains("where") || q.contains("kot") || q.contains("kaha"))) {
            return when {
                isAssamese -> "Profile & Memory পাবলৈ: Home → Menu/Profile → Profile & Memory। ইয়াত নাম, 3D Avatar DP, আৰু SQLCipher-এনক্ৰিপ্টেড মেমৰি চাব, সম্পাদনা বা মচিব পাৰিব।"
                isHindi -> "Profile & Memory यहाँ मिलेगा: Home → Menu/Profile → Profile & Memory। यहाँ से नाम, 3D Avatar DP और SQLCipher-एन्क्रिप्टेड मेमोरी मैनेज कर सकते हैं।"
                else -> "Open Profile & Memory via: Home → Menu/Profile → Profile & Memory. You can edit your name, tap your DP to open the 3D Avatar Studio, and manage encrypted SQLCipher + Room memories."
            }
        }

        // 5. Type to NEXA / local vs online
        if (q.contains("type to nexa") || q.contains("text to nexa") || q.contains("local ai") || q.contains("local vs online") || (q.contains("local") && q.contains("online"))) {
            return "Type to NEXA (Home → Type to NEXA) is strictly local-only: it NEVER calls Gemini, Google AI Studio, OpenAI, or any paid API. It uses your local self-knowledge registry, Room/SQLCipher memory, native Reminders/Alarms, Routines, phone controls (torch, volume, brightness, intents), Android TTS/Speech, and optional on-device models (OCR/GGUF) when installed. Online-only features like Web search, Weather, News, Google login, and Cloudflare sync require internet and are labeled clearly."
        }

        // 6. Account Sync / Backup / Restore / Privacy / Encryption
        if (q.contains("sync") || q.contains("restore") || q.contains("backup") || q.contains("clear data") || q.contains("encrypt") || q.contains("privacy") || q.contains("terms")) {
            return "Cloudflare Account Sync (Menu → Cloudflare Account Sync) backs up your profile, avatar ID, plugins, reminders, workspace items, and AES-256-GCM encrypted memories & API keys to Cloudflare D1 isolated by verified Firebase JWT 'sub'. Clearing app data or reinstalling and signing back into the same Google account restores your data automatically. Disclosure: envelope encryption protects data at rest in D1, but is NOT end-to-end encryption against the Worker operator. Terms of Service and Privacy Policy are linked beneath Sign in to NEXA ONE."
        }

        // 7. Reminders / Alarms / Routines / Automation
        if (q.contains("reminder") || q.contains("alarm") || q.contains("routine") || q.contains("automation")) {
            return "Reminders & Alarms (Menu → Reminders & Alarms) use native Android AlarmManager with 12-hour AM/PM scheduling, Never/Daily/Weekly/Monthly/Yearly repeats, Banner / Alarm Reminder / No Reminder styles, IANA timezones (default Asia/Kolkata), remarks, snooze/pause/edit/delete, and offline Test Reminder & Test Alarm buttons. Automation rules live in Menu → Automation & Routines."
        }

        // 8. What can you do / general capabilities
        if (q.contains("what can you do") || q.contains("features") || q.contains("capabilities") || q.contains("help me know") || q.contains("about nexa") || q.contains("ki koribo para") || q.contains("kya kar sakte")) {
            return "I'm NEXA ONE v$APP_VERSION ($CREATOR_ATTRIBUTION). Key features:\n• Voice assistant & breathing orb\n• Local-only Type to NEXA glass chat with 9 quick chips & Add to NEXA tool sheet\n• ${NexaPluginRegistry.allPlugins.size} registered plugins (Menu → Plugin Control Center)\n• ${NexaAvatarCatalog.ALL_AVATARS.size}-character 3D Glassmorphism Avatar Studio with 6 glass presets\n• Native Reminders & Alarms engine + offline Test buttons\n• SQLCipher + Room encrypted Memory & Cloudflare D1 automatic account recovery\n• Automation & Routines, Voice/Language settings (English/Hindi/Assamese), and native Terms & Privacy screens."
        }

        // 9. Keyword match against registered features for navigation help ("where is ...")
        if (q.startsWith("where") || q.contains("where is") || q.contains("how do i") || q.contains("how can i") || q.contains("kot") || q.contains("kaha")) {
            val best = coreFeatures.firstOrNull { entry ->
                entry.keywords.any { kw -> kw.length >= 4 && q.contains(kw) }
            }
            if (best != null) {
                return "${best.displayName} — ${best.navigationPath}\n${best.description} (Mode: ${best.mode.name})"
            }
        }

        return null
    }
}
