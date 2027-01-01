package ai.nexa.personal.core

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Everything the owner chose, in one encrypted file: the Gemini key, voice gender, orb colour,
 * language and the OS-bound toggles. A device that refuses the encrypted file falls back to a
 * plain preferences file rather than losing the app.
 */
object NexaPrefs {
    private const val TAG = "NexaPrefs"
    private const val FILE = "nexa_secure"

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile var secureStorageAvailable: Boolean = false
        private set

    fun init(ctx: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val app = ctx.applicationContext
            prefs = try {
                val master = MasterKey.Builder(app)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    app,
                    FILE,
                    master,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                ).also { secureStorageAvailable = true }
            } catch (e: Exception) {
                // Keep non-sensitive UI preferences available, but never persist secrets or
                // memory content to this fallback file. Sensitive getters fail closed below.
                secureStorageAvailable = false
                Log.w(TAG, "encrypted store unavailable; sensitive persistence disabled", e)
                app.getSharedPreferences("${FILE}_plain", Context.MODE_PRIVATE)
            }
        }
    }

    private fun p(): SharedPreferences =
        prefs ?: throw IllegalStateException("NexaPrefs.init was never called")

    /** A key the owner chose not to persist: lives only as long as the process. */
    @Volatile var sessionKey: String = ""

    var geminiKey: String
        get() = (if (secureStorageAvailable) p().getString("gemini_key", "").orEmpty() else "")
            .ifBlank { sessionKey }
        set(value) {
            val normalized = value.trim()
            if (secureStorageAvailable) p().edit().putString("gemini_key", normalized).apply()
            else sessionKey = normalized
        }

    /** In-process GGUF model selection; Local mode never sends inference over the network. */
    var localModelEnabled: Boolean
        get() = p().getBoolean("local_model_enabled", false)
        set(value) = p().edit().putBoolean("local_model_enabled", value).apply()

    var localModelPath: String
        get() = p().getString("local_model_path", "").orEmpty()
        set(value) = p().edit().putString("local_model_path", value).apply()

    /** Ollama-compatible local server. Keep local mode opt-in and never cloud-fallback silently. */
    var ollamaEnabled: Boolean
        get() = p().getBoolean("ollama_enabled", false)
        set(value) = p().edit().putBoolean("ollama_enabled", value).apply()

    var ollamaBaseUrl: String
        get() = p().getString("ollama_base_url", "http://127.0.0.1:11434").orEmpty()
        set(value) = p().edit().putString("ollama_base_url", value.trim().trimEnd('/')).apply()

    var ollamaModel: String
        get() = p().getString("ollama_model", "qwen2.5:3b").orEmpty()
        set(value) = p().edit().putString("ollama_model", value.trim()).apply()

    var voiceGender: String
        get() = p().getString("voice_gender", "female").orEmpty()
        set(value) = p().edit().putString("voice_gender", value).apply()

    /** Stable owner-selected TTS voice preset; gracefully falls back when the device lacks it. */
    var voicePreset: String
        get() = when (p().getString("voice_preset", "female_classic").orEmpty()) {
            "male_1" -> "male_classic"
            "male_2" -> "male_deep"
            "male_3" -> "male_fun"
            "female_1" -> "female_classic"
            "female_2" -> "female_sweet"
            "female_3" -> "female_playful"
            "female_4" -> "female_bold"
            else -> p().getString("voice_preset", "female_classic").orEmpty()
        }
        set(value) = p().edit().putString("voice_preset", value).apply()

    /** Automatically prefer connected Bluetooth, wired or USB headsets for NEXA voice. */
    var headsetAutoRoute: Boolean
        get() = p().getBoolean("headset_auto_route", true)
        set(value) = p().edit().putBoolean("headset_auto_route", value).apply()

    /** When enabled, voice input never falls back to a network-capable speech service. */
    var offlineSpeechOnly: Boolean
        get() = p().getBoolean("offline_speech_only", false)
        set(value) = p().edit().putBoolean("offline_speech_only", value).apply()

    var language: String
        get() = p().getString("language", "en-IN").orEmpty()
        set(value) = p().edit().putString("language", value).apply()

    var enabledLanguages: Set<String>
        get() {
            val raw = p().getString("enabled_languages", "en-IN,hi-IN,as-IN").orEmpty()
            val parsed = raw.split(",").map { it.trim() }.filter { it in SUPPORTED_LANGUAGES }.toSet()
            return parsed.ifEmpty { setOf("en-IN") }
        }
        set(value) {
            val safe = value.filter { it in SUPPORTED_LANGUAGES }.toSet().ifEmpty { setOf("en-IN") }
            p().edit().putString("enabled_languages", safe.joinToString(",")).apply()
            if (language !in safe) language = safe.first()
        }

    var silenceTimeoutMs: Long
        get() = p().getLong("silence_timeout_ms", 3500L).coerceIn(1500L, 10_000L)
        set(value) = p().edit().putLong("silence_timeout_ms", value.coerceIn(1500L, 10_000L)).apply()

    var themeId: String
        get() = p().getString("theme_id", "cosmic").orEmpty().ifBlank { "cosmic" }
        set(value) = p().edit().putString("theme_id", value.ifBlank { "cosmic" }).apply()

    var orbColor: Long
        get() = p().getLong("orb_color", 0xFF22D3EEL)
        set(value) = p().edit().putLong("orb_color", value).apply()

    var orbSecondaryColor: Long
        get() = p().getLong("orb_secondary_color", 0xFF8B5CF6L)
        set(value) = p().edit().putLong("orb_secondary_color", value).apply()

    var orbAutoCycle: Boolean
        get() = p().getBoolean("orb_auto_cycle", false)
        set(value) = p().edit().putBoolean("orb_auto_cycle", value).apply()

    var heyNexa: Boolean
        get() = p().getBoolean("hey_nexa", false)
        set(value) = p().edit().putBoolean("hey_nexa", value).apply()

    var bubbleOnHey: Boolean
        get() = p().getBoolean("bubble_on_hey", true)
        set(value) = p().edit().putBoolean("bubble_on_hey", value).apply()

    /** Owner-requested pause survives service recreation; it never implies microphone access. */
    var bubblePaused: Boolean
        get() = p().getBoolean("bubble_paused", false)
        set(value) = p().edit().putBoolean("bubble_paused", value).apply()

    var screenReading: Boolean
        get() = p().getBoolean("screen_reading", false)
        set(value) = p().edit().putBoolean("screen_reading", value).apply()

    var screenControl: Boolean
        get() = p().getBoolean("screen_control", false)
        set(value) = p().edit().putBoolean("screen_control", value).apply()

    var callAssistant: Boolean
        get() = p().getBoolean("call_assistant", false)
        set(value) = p().edit().putBoolean("call_assistant", value).apply()

    var silentTypeMode: Boolean
        get() = p().getBoolean("silent_type_mode", false)
        set(value) = p().edit().putBoolean("silent_type_mode", value).apply()

    var wakeModelReady: Boolean
        get() = p().getBoolean("wake_model_ready", false)
        set(value) = p().edit().putBoolean("wake_model_ready", value).apply()


    var userName: String
        get() = p().getString("user_name", "").orEmpty()
        set(value) = p().edit().putString("user_name", value.trim()).apply()

    /** Optional Rox-style remote config: a JSON URL with systemPrompt / liveModel / restModel. */
    var remoteConfigUrl: String
        get() = p().getString("remote_config_url", "").orEmpty()
        set(value) = p().edit().putString("remote_config_url", value.trim()).apply()

    /** Optional Live model override from the remote config. */
    var remoteLiveModel: String
        get() = p().getString("remote_live_model", "").orEmpty()
        set(value) = p().edit().putString("remote_live_model", value.trim()).apply()

    /** Cached system prompt from the remote config, empty when none was fetched. */
    var remotePrompt: String
        get() = p().getString("remote_prompt", "").orEmpty()
        set(value) = p().edit().putString("remote_prompt", value).apply()

    /** User-authored memory is never read from or written to the plaintext fallback. */
    var memoryText: String
        get() = if (secureStorageAvailable) p().getString("memory_text", "").orEmpty() else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("memory_text", value).apply() }

    /** Reminder bodies can be personal; persist them only in the encrypted preferences store. */
    var reminderList: List<String>
        get() = if (secureStorageAvailable) (p().getString("reminders", "") ?: "").split("\n").filter { it.isNotBlank() } else emptyList()
        set(value) { if (secureStorageAvailable) p().edit().putString("reminders", value.joinToString("\n")).apply() }

    var reminderSchedules: List<String>
        get() = if (secureStorageAvailable) (p().getString("reminder_schedules", "") ?: "").split("\n").filter { it.isNotBlank() } else emptyList()
        set(value) { if (secureStorageAvailable) p().edit().putString("reminder_schedules", value.joinToString("\n")).apply() }

    var routineList: List<String>
        get() = (p().getString("routines", "") ?: "").split("\n").filter { it.isNotBlank() }
        set(value) = p().edit().putString("routines", value.joinToString("\n")).apply()


    var firstName: String
        get() = p().getString("first_name", "").orEmpty()
        set(value) = p().edit().putString("first_name", value.trim()).apply()
    var lastName: String
        get() = p().getString("last_name", "").orEmpty()
        set(value) = p().edit().putString("last_name", value.trim()).apply()
    var profilePhotoUri: String
        get() = p().getString("profile_photo_uri", "").orEmpty()
        set(value) = p().edit().putString("profile_photo_uri", value).apply()
    var showWhatNexaHeard: Boolean
        get() = p().getBoolean("show_what_nexa_heard", true)
        set(value) = p().edit().putBoolean("show_what_nexa_heard", value).apply()
    var notificationReading: Boolean
        get() = p().getBoolean("notification_reading", false)
        set(value) = p().edit().putBoolean("notification_reading", value).apply()
    var bubbleAutoCloseMinutes: Int
        get() = p().getInt("bubble_auto_close_minutes", 0)
        set(value) = p().edit().putInt("bubble_auto_close_minutes", value.coerceIn(0, 120)).apply()
    var wakeSensitivity: String
        get() = p().getString("wake_sensitivity", "normal").orEmpty().ifBlank { "normal" }
        set(value) {
            val clean = if (value in setOf("low", "normal", "high")) value else "normal"
            p().edit().putString("wake_sensitivity", clean).apply()
        }
    var wakeAudioSource: String
        get() = p().getString("wake_audio_source", "mic").orEmpty().ifBlank { "mic" }
        set(value) {
            val clean = if (value == "voice_recognition") "voice_recognition" else "mic"
            p().edit().putString("wake_audio_source", clean).apply()
        }
    var continuousLearningEnabled: Boolean
        get() = p().getBoolean("continuous_learning_enabled", true)
        set(value) = p().edit().putBoolean("continuous_learning_enabled", value).apply()
    var smartRuleList: List<String>
        get() = (p().getString("smart_rule_list", "") ?: "").split("\n").filter { it.isNotBlank() }
        set(value) = p().edit().putString("smart_rule_list", value.joinToString("\n")).apply()
    var smartRuleHistory: List<String>
        get() = (p().getString("smart_rule_history", "") ?: "").split("\n").filter { it.isNotBlank() }.takeLast(100)
        set(value) = p().edit().putString("smart_rule_history", value.takeLast(100).joinToString("\n")).apply()
    var smartRuleFiredList: List<String>
        get() = (p().getString("smart_rule_fired_list", "") ?: "").split("\n").filter { it.isNotBlank() }
        set(value) = p().edit().putString("smart_rule_fired_list", value.takeLast(100).joinToString("\n")).apply()

    var onboardingCompleted: Boolean
        get() = p().getBoolean("onboarding_completed", false)
        set(value) = p().edit().putBoolean("onboarding_completed", value).apply()

    var onboardingVersion: Int
        get() = p().getInt("onboarding_version", 0)
        set(value) = p().edit().putInt("onboarding_version", value).apply()

    var onboardingStep: Int
        get() = p().getInt("onboarding_step", 0).coerceIn(0, 4)
        set(value) = p().edit().putInt("onboarding_step", value.coerceIn(0, 4)).apply()

    fun shouldShowOnboarding(): Boolean =
        !onboardingCompleted || onboardingVersion < CURRENT_ONBOARDING_VERSION

    fun markOnboardingCompleted() {
        p().edit()
            .putBoolean("onboarding_completed", true)
            .putInt("onboarding_version", CURRENT_ONBOARDING_VERSION)
            .putInt("onboarding_step", 0)
            .apply()
    }

    var authEmail: String
        get() = p().getString("auth_email", "").orEmpty()
        set(value) = p().edit().putString("auth_email", value.trim()).apply()

    var cloudSyncEnabled: Boolean
        get() = p().getBoolean("cloud_sync_enabled", false)
        set(value) = p().edit().putBoolean("cloud_sync_enabled", value).apply()

    var lastCloudSyncAt: Long
        get() = p().getLong("last_cloud_sync_at", 0L)
        set(value) = p().edit().putLong("last_cloud_sync_at", value).apply()

    // Camera Vision
    var visionHistoryConsent: Boolean
        get() = p().getBoolean("vision_history_consent", false)
        set(value) = p().edit().putBoolean("vision_history_consent", value).apply()

    var visionHistoryJson: String
        get() = p().getString("vision_history_json", "") ?: ""
        set(value) = p().edit().putString("vision_history_json", value).apply()

    // Alarms & Reminders
    var alarmRecordsJson: String
        get() = p().getString("alarm_records_json", "") ?: ""
        set(value) = p().edit().putString("alarm_records_json", value).apply()

    var speakRemindersAloud: Boolean
        get() = p().getBoolean("speak_reminders_aloud", true)
        set(value) = p().edit().putBoolean("speak_reminders_aloud", value).apply()

    // Firebase Cloud Messaging
    var fcmToken: String
        get() = p().getString("fcm_token", "") ?: ""
        set(value) = p().edit().putString("fcm_token", value).apply()

    var notificationHistoryJson: String
        get() = p().getString("notification_history_json", "") ?: ""
        set(value) = p().edit().putString("notification_history_json", value).apply()

    var notificationCategoryPrefsJson: String
        get() = p().getString("notification_category_prefs_json", "") ?: ""
        set(value) = p().edit().putString("notification_category_prefs_json", value).apply()

    // Automation Engine
    var automationWorkflowsJson: String
        get() = p().getString("automation_workflows_json", "") ?: ""
        set(value) = p().edit().putString("automation_workflows_json", value).apply()

    var automationHistoryJson: String
        get() = p().getString("automation_history_json", "") ?: ""
        set(value) = p().edit().putString("automation_history_json", value).apply()

    // Self-hosted OTA Update
    var otaManifestUrl: String
        get() = p().getString("ota_manifest_url", DEFAULT_OTA_MANIFEST_URL) ?: DEFAULT_OTA_MANIFEST_URL
        set(value) = p().edit().putString("ota_manifest_url", value.trim()).apply()

    var otaSkippedVersionCode: Int
        get() = p().getInt("ota_skipped_version_code", 0)
        set(value) = p().edit().putInt("ota_skipped_version_code", value).apply()

    // Account isolation owner key & QA report persistence
    var lastAuthenticatedUid: String
        get() = p().getString("last_authenticated_uid", "") ?: ""
        set(value) = p().edit().putString("last_authenticated_uid", value.trim()).apply()

    var qaReportsJson: String
        get() = p().getString("qa_reports_json", "") ?: ""
        set(value) = p().edit().putString("qa_reports_json", value).apply()

    // v1.1.5 Plugin Control Center & Local Plugin Stores
    var pluginStatesJson: String
        get() = p().getString("plugin_states_json", "") ?: ""
        set(value) = p().edit().putString("plugin_states_json", value).apply()

    var localNotesJson: String
        get() = if (secureStorageAvailable) p().getString("local_notes_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("local_notes_json", value).apply() }

    var localTodosJson: String
        get() = if (secureStorageAvailable) p().getString("local_todos_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("local_todos_json", value).apply() }

    var localExpensesJson: String
        get() = if (secureStorageAvailable) p().getString("local_expenses_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("local_expenses_json", value).apply() }

    var localShoppingJson: String
        get() = if (secureStorageAvailable) p().getString("local_shopping_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("local_shopping_json", value).apply() }

    var funJokeIndex: Int
        get() = p().getInt("fun_joke_index", 0)
        set(value) = p().edit().putInt("fun_joke_index", value.coerceAtLeast(0)).apply()

    var quizIndex: Int
        get() = p().getInt("quiz_index", 0)
        set(value) = p().edit().putInt("quiz_index", value.coerceAtLeast(0)).apply()

    var learningHistoryJson: String
        get() = p().getString("learning_history_json", "") ?: ""
        set(value) = p().edit().putString("learning_history_json", value).apply()

    var lastPickedDocumentSummary: String
        get() = p().getString("last_picked_doc_summary", "") ?: ""
        set(value) = p().edit().putString("last_picked_doc_summary", value.take(600)).apply()

    // v1.1.5 Cloudflare Account Sync & Recoverable Encryption Metadata (NEVER stores passphrase itself)
    var cloudSyncStatus: String
        get() = p().getString("cloud_sync_status", "Saved locally") ?: "Saved locally"
        set(value) = p().edit().putString("cloud_sync_status", value).apply()

    var cloudSyncVersion: Int
        get() = p().getInt("cloud_sync_version", 0)
        set(value) = p().edit().putInt("cloud_sync_version", value).apply()

    var cloudPendingChanges: Int
        get() = p().getInt("cloud_pending_changes", 0)
        set(value) = p().edit().putInt("cloud_pending_changes", value.coerceAtLeast(0)).apply()

    var recoverySaltB64: String
        get() = p().getString("recovery_salt_b64", "") ?: ""
        set(value) = p().edit().putString("recovery_salt_b64", value).apply()

    var recoveryVerifierB64: String
        get() = p().getString("recovery_verifier_b64", "") ?: ""
        set(value) = p().edit().putString("recovery_verifier_b64", value).apply()

    var recoveryIvB64: String
        get() = p().getString("recovery_iv_b64", "") ?: ""
        set(value) = p().edit().putString("recovery_iv_b64", value).apply()

    var cloudApiKeysMetaJson: String
        get() = if (secureStorageAvailable) p().getString("cloud_api_keys_meta_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("cloud_api_keys_meta_json", value).apply() }

    var activeAvatarId: String
        get() = p().getString("active_avatar_id", "") ?: ""
        set(value) = p().edit().putString("active_avatar_id", value).apply()

    var activeAvatarSha256: String
        get() = p().getString("active_avatar_sha256", "") ?: ""
        set(value) = p().edit().putString("active_avatar_sha256", value).apply()

    var activeAvatarLocalHash: String
        get() = p().getString("active_avatar_local_hash", "") ?: ""
        set(value) = p().edit().putString("active_avatar_local_hash", value).apply()

    // Stable built-in AI avatar ID (v1.1.6); blank resolves safely to NexaAvatarCatalog.DEFAULT_AVATAR_ID.
    var selectedAvatarId: String
        get() = p().getString("selected_avatar_id", "") ?: ""
        set(value) = p().edit().putString("selected_avatar_id", value.trim().lowercase()).apply()

    var avatarSyncState: String
        get() = p().getString("avatar_sync_state", "Saved locally") ?: "Saved locally"
        set(value) = p().edit().putString("avatar_sync_state", value).apply()

    var avatarGlassPreset: String
        get() = p().getString("avatar_glass_preset", "auto") ?: "auto"
        set(value) = p().edit().putString("avatar_glass_preset", value.trim().lowercase().ifBlank { "auto" }).apply()

    var cloudDirtyCategoriesJson: String
        get() = p().getString("cloud_dirty_categories_json", "") ?: ""
        set(value) = p().edit().putString("cloud_dirty_categories_json", value).apply()

    var cloudManifestJson: String
        get() = p().getString("cloud_manifest_json", "") ?: ""
        set(value) = p().edit().putString("cloud_manifest_json", value).apply()

    var cloudLastRestoreAt: Long
        get() = p().getLong("cloud_last_restore_at", 0L)
        set(value) = p().edit().putLong("cloud_last_restore_at", value).apply()

    var cloudLastRestoredUid: String
        get() = p().getString("cloud_last_restored_uid", "") ?: ""
        set(value) = p().edit().putString("cloud_last_restored_uid", value).apply()

    // Per-account session DEK (AES-256) strictly stored in EncryptedSharedPreferences; wiped on sign-out/switch.
    var accountDekB64: String
        get() = if (secureStorageAvailable) p().getString("account_dek_b64", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("account_dek_b64", value).apply() }

    var accountDekUid: String
        get() = p().getString("account_dek_uid", "") ?: ""
        set(value) = p().edit().putString("account_dek_uid", value).apply()

    var accountDekVersion: Int
        get() = p().getInt("account_dek_version", 0)
        set(value) = p().edit().putInt("account_dek_version", value).apply()

    var cloudDeletedMemoriesJson: String
        get() = if (secureStorageAvailable) p().getString("cloud_deleted_memories_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("cloud_deleted_memories_json", value).apply() }

    var cloudDeletedApiKeysJson: String
        get() = if (secureStorageAvailable) p().getString("cloud_deleted_api_keys_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("cloud_deleted_api_keys_json", value).apply() }

    var legacyMigrationPending: Boolean
        get() = p().getBoolean("legacy_migration_pending", false)
        set(value) = p().edit().putBoolean("legacy_migration_pending", value).apply()

    var soundEffectsEnabled: Boolean
        get() = p().getBoolean("sound_effects_enabled", true)
        set(value) = p().edit().putBoolean("sound_effects_enabled", value).apply()

    var hapticsEnabled: Boolean
        get() = p().getBoolean("haptics_enabled", true)
        set(value) = p().edit().putBoolean("haptics_enabled", value).apply()

    var reducedMotionEnabled: Boolean
        get() = p().getBoolean("reduced_motion_enabled", false)
        set(value) = p().edit().putBoolean("reduced_motion_enabled", value).apply()

    var missionsJson: String
        get() = if (secureStorageAvailable) p().getString("nexa_missions_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("nexa_missions_json", value).apply() }

    var expensesJson: String
        get() = if (secureStorageAvailable) p().getString("nexa_expenses_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("nexa_expenses_json", value).apply() }

    var learnedCorrectionsJson: String
        get() = if (secureStorageAvailable) p().getString("nexa_learned_corrections_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("nexa_learned_corrections_json", value).apply() }

    var visionMemoriesJson: String
        get() = if (secureStorageAvailable) p().getString("nexa_vision_memories_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("nexa_vision_memories_json", value).apply() }

    var blockedNumbersJson: String
        get() = if (secureStorageAvailable) p().getString("nexa_blocked_numbers_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("nexa_blocked_numbers_json", value).apply() }

    var recentNotificationsJson: String
        get() = if (secureStorageAvailable) p().getString("nexa_recent_notifications_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("nexa_recent_notifications_json", value).apply() }

    var teachableMacrosJson: String
        get() = if (secureStorageAvailable) p().getString("nexa_teachable_macros_json", "") ?: "" else ""
        set(value) { if (secureStorageAvailable) p().edit().putString("nexa_teachable_macros_json", value).apply() }

    var handGestureEnabled: Boolean
        get() = p().getBoolean("nexa_hand_gesture_enabled", false)
        set(value) = p().edit().putBoolean("nexa_hand_gesture_enabled", value).apply()

    // Per-UID encrypted local account vault helpers (keyed by SHA-256 of verified UID).
    fun getVaultJson(hashedUidKey: String): String =
        if (secureStorageAvailable) p().getString("acct_vault_$hashedUidKey", "") ?: "" else ""

    fun putVaultJson(hashedUidKey: String, json: String) {
        if (secureStorageAvailable) {
            p().edit().putString("acct_vault_$hashedUidKey", json).apply()
        }
    }

    fun removeVaultJson(hashedUidKey: String) {
        p().edit().remove("acct_vault_$hashedUidKey").apply()
    }

    fun clearKey() {
        sessionKey = ""
        p().edit().remove("gemini_key").apply()
    }

    const val DEFAULT_OTA_MANIFEST_URL = "https://raw.githubusercontent.com/PDFly-source/NEXA-AI/feat/sqlcipher-room3-keystore-20261224/ota/manifest.json"
    const val CURRENT_ONBOARDING_VERSION = 3
    val SUPPORTED_LANGUAGES = setOf("en-IN", "hi-IN", "as-IN")
}
