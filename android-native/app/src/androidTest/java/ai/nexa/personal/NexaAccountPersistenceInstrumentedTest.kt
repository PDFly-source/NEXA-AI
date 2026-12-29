package ai.nexa.personal

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.nexa.personal.auth.NexaAccountVault
import ai.nexa.personal.auth.NexaCloudCrypto
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.memory.room.RoomBackedNexaMemory
import ai.nexa.personal.plugins.NexaPluginStateStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Full-category Android 16 persistence regression suite:
 * - Test A: Account A saves every category -> sign out -> Account B sees zero A data ->
 *           Account B saves own data -> switch back to A restores ALL A data (zero loss).
 * - Test E: Recovery passphrase encryption/decryption round-trip + wrong passphrase rejected
 *           without corrupting ciphertext.
 */
@RunWith(AndroidJUnit4::class)
class NexaAccountPersistenceInstrumentedTest {

    private val uidA = "test-google-sub-account-A-v115"
    private val uidB = "test-google-sub-account-B-v115"

    @Before
    fun setup() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        NexaPrefs.init(ctx)
        NexaAccountVault.deleteAccountSnapshot(uidA)
        NexaAccountVault.deleteAccountSnapshot(uidB)
    }

    @After
    fun cleanup(): Unit = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        NexaAccountVault.wipeActiveWorkingState(ctx, cancelAlarms = false)
        NexaAccountVault.deleteAccountSnapshot(uidA)
        NexaAccountVault.deleteAccountSnapshot(uidB)
    }

    @Test
    fun accountSwitchAtoBtoAPreservesAllCategoriesAndIsolatesB(): Unit = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val roomMem = RoomBackedNexaMemory(ctx)

        NexaAccountVault.wipeActiveWorkingState(ctx, cancelAlarms = false)

        // Create a real local avatar file with file:// URI
        val avDir = File(ctx.filesDir, "profile").apply { mkdirs() }
        val avFile = File(avDir, "test_avatar_a.bin").apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3, 4, 5, 6, 7, 8, 9)) }
        val avUri = android.net.Uri.fromFile(avFile).toString()

        // 1. Account A saves EVERY category
        NexaPrefs.lastAuthenticatedUid = uidA
        NexaPrefs.firstName = "Aarav"
        NexaPrefs.lastName = "Verma"
        NexaPrefs.userName = "Aarav Verma"
        NexaPrefs.profilePhotoUri = avUri
        NexaPrefs.activeAvatarId = "av-a-1"
        NexaPrefs.activeAvatarSha256 = "abc123"
        NexaPrefs.language = "hi-IN"
        NexaPrefs.voiceGender = "male"
        NexaPrefs.voicePreset = "male_deep"
        NexaPrefs.themeId = "aurora"
        NexaPrefs.orbColor = 0xFF10B981L
        NexaPrefs.ollamaBaseUrl = "http://127.0.0.1:11434"
        NexaPrefs.ollamaModel = "qwen2.5:7b"
        NexaPrefs.ollamaEnabled = true
        NexaPrefs.memoryText = "Account A secret memory: lives in Guwahati"
        roomMem.rememberFact("home_city", "Guwahati")
        NexaPluginStateStore.setEnabled("weather", true)
        NexaPluginStateStore.setEnabled("calculator", true)
        NexaPrefs.localTodosJson = """[{"id":"todo-a1","title":"Account A Task","done":false}]"""
        NexaPrefs.localNotesJson = """[{"id":"note-a1","text":"Account A Private Note"}]"""
        NexaPrefs.localExpensesJson = """[{"id":"exp-a1","amount":500,"category":"food"}]"""
        NexaPrefs.localShoppingJson = """[{"item":"Assam Tea","qty":"1"}]"""
        NexaPrefs.learningHistoryJson = """[{"topic":"Jetpack Compose","score":95}]"""
        NexaPrefs.smartRuleList = listOf("Morning A|08:00|brief")
        NexaPrefs.automationWorkflowsJson = """[{"id":"wf-a1","name":"Battery Saver"}]"""
        NexaPrefs.reminderList = listOf("Legacy A Reminder")
        NexaPrefs.routineList = listOf("Morning A|say hi")
        NexaPrefs.notificationCategoryPrefsJson = """{"reminders":true}"""

        // 2. Account A signs out -> snapshot saved, active working state wiped
        NexaAccountVault.saveAccountSnapshot(uidA, ctx)
        NexaAccountVault.wipeActiveWorkingState(ctx, cancelAlarms = false)

        assertEquals("", NexaPrefs.firstName)
        assertEquals("", NexaPrefs.userName)
        assertEquals("", NexaPrefs.profilePhotoUri)
        assertEquals("", NexaPrefs.memoryText)
        assertEquals("", NexaPrefs.geminiKey)
        assertEquals("", NexaPrefs.localTodosJson)
        assertEquals("", NexaPrefs.localNotesJson)
        assertEquals("", NexaPrefs.automationWorkflowsJson)
        assertEquals("", NexaPrefs.pluginStatesJson)
        assertTrue(NexaPrefs.reminderList.isEmpty())
        assertTrue(NexaPrefs.routineList.isEmpty())
        assertTrue(NexaPrefs.smartRuleList.isEmpty())
        assertTrue(roomMem.factsList().isEmpty())

        // 3. Account B signs in -> sees ZERO Account A data
        NexaAccountVault.switchActiveAccount("", uidB, ctx)
        assertEquals("", NexaPrefs.firstName)
        assertEquals("", NexaPrefs.memoryText)
        assertFalse(NexaPluginStateStore.loadAll()["weather"]?.enabled == true)
        assertEquals("", NexaPrefs.localTodosJson)
        assertTrue(roomMem.factsList().isEmpty())

        // Save Account B's distinct data
        NexaPrefs.firstName = "Bhavna"
        NexaPrefs.memoryText = "Account B memory: prefers English"
        roomMem.rememberFact("home_city", "Mumbai")
        NexaPluginStateStore.setEnabled("currency", true)
        NexaPrefs.localTodosJson = """[{"id":"todo-b1","title":"Account B Task","done":false}]"""
        NexaPrefs.smartRuleList = listOf("Evening B|20:00|summary")

        // 4. Switch from Account B back to Account A
        NexaAccountVault.switchActiveAccount(uidB, uidA, ctx)

        // Verify ALL Account A categories restored intact
        assertEquals("Aarav", NexaPrefs.firstName)
        assertEquals("Verma", NexaPrefs.lastName)
        assertEquals("Aarav Verma", NexaPrefs.userName)
        assertTrue(NexaPrefs.profilePhotoUri.startsWith("file://"))
        assertEquals("av-a-1", NexaPrefs.activeAvatarId)
        assertEquals("hi-IN", NexaPrefs.language)
        assertEquals("male_deep", NexaPrefs.voicePreset)
        assertEquals("aurora", NexaPrefs.themeId)
        assertEquals(0xFF10B981L, NexaPrefs.orbColor)
        assertTrue(NexaPrefs.ollamaEnabled)
        assertEquals("qwen2.5:7b", NexaPrefs.ollamaModel)
        assertEquals("Account A secret memory: lives in Guwahati", NexaPrefs.memoryText)
        assertTrue(NexaPluginStateStore.loadAll()["weather"]?.enabled == true)
        assertTrue(NexaPluginStateStore.loadAll()["calculator"]?.enabled == true)
        assertFalse(NexaPluginStateStore.loadAll()["currency"]?.enabled == true)
        assertTrue(NexaPrefs.localTodosJson.contains("Account A Task"))
        assertFalse(NexaPrefs.localTodosJson.contains("Account B Task"))
        assertTrue(NexaPrefs.localNotesJson.contains("Account A Private Note"))
        assertTrue(NexaPrefs.localExpensesJson.contains("500"))
        assertTrue(NexaPrefs.localShoppingJson.contains("Assam Tea"))
        assertTrue(NexaPrefs.learningHistoryJson.contains("Jetpack Compose"))
        assertTrue(NexaPrefs.automationWorkflowsJson.contains("Battery Saver"))
        assertEquals(listOf("Legacy A Reminder"), NexaPrefs.reminderList)
        assertEquals(listOf("Morning A|say hi"), NexaPrefs.routineList)
        assertEquals("""{"reminders":true}""", NexaPrefs.notificationCategoryPrefsJson)
        assertEquals(listOf("Morning A|08:00|brief"), NexaPrefs.smartRuleList)
        assertTrue(roomMem.factsList().any { it.first == "home_city" && it.second == "Guwahati" })

        // 5. Switch back to Account B -> verify B retained only its own data
        NexaAccountVault.switchActiveAccount(uidA, uidB, ctx)
        assertEquals("Bhavna", NexaPrefs.firstName)
        assertEquals("Account B memory: prefers English", NexaPrefs.memoryText)
        assertTrue(NexaPluginStateStore.loadAll()["currency"]?.enabled == true)
        assertFalse(NexaPluginStateStore.loadAll()["weather"]?.enabled == true)
        assertTrue(NexaPrefs.localTodosJson.contains("Account B Task"))
        assertFalse(NexaPrefs.localTodosJson.contains("Account A Task"))
        assertEquals(listOf("Evening B|20:00|summary"), NexaPrefs.smartRuleList)
        assertTrue(roomMem.factsList().any { it.first == "home_city" && it.second == "Mumbai" })

        avFile.delete()
    }

    @Test
    fun recoveryPassphraseEncryptsMemoryAndApiKeyAndRejectsWrongPassphrase() {
        val bundle = NexaCloudCrypto.createRecoveryBundle("StrongPassphrase#115")
        assertTrue(NexaCloudCrypto.verifyRecoveryPassphrase("StrongPassphrase#115", bundle))
        assertFalse(NexaCloudCrypto.verifyRecoveryPassphrase("WrongPassphrase", bundle))

        val key = NexaCloudCrypto.deriveKey("StrongPassphrase#115", bundle.saltB64)
        val secretApiKey = "test-api-key-1234567890"
        val secretMemory = "Private memory note survives clear data"
        val envKey = NexaCloudCrypto.encrypt(key, secretApiKey)
        val envMem = NexaCloudCrypto.encrypt(key, secretMemory)

        assertNotEquals(secretApiKey, envKey.ciphertextB64)
        assertNotEquals(secretMemory, envMem.ciphertextB64)

        // Wrong passphrase must fail decryption cleanly without mutating ciphertext
        val wrongKey = NexaCloudCrypto.deriveKey("WrongPassphrase", bundle.saltB64)
        assertTrue(runCatching { NexaCloudCrypto.decrypt(wrongKey, envKey) }.isFailure)

        // Right passphrase restores exact plaintext after simulated reinstall
        assertEquals(secretApiKey, NexaCloudCrypto.decrypt(key, envKey))
        assertEquals(secretMemory, NexaCloudCrypto.decrypt(key, envMem))
    }

    @Test
    fun envelopeDekAutoRestoresTenFactsAndApiKeyAndIsolatesAccounts(): Unit = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val roomMem = RoomBackedNexaMemory(ctx)
        NexaAccountVault.wipeActiveWorkingState(ctx, cancelAlarms = false)

        // Account A receives a per-account random DEK and encrypts 10 memory facts + Gemini API key
        val dekA = NexaCloudCrypto.generateRandomDek()
        val dekAB64 = NexaCloudCrypto.dekToB64(dekA)
        val fakeApiKey = "unit-test-gemini-placeholder-9999"

        NexaPrefs.lastAuthenticatedUid = uidA
        NexaPrefs.accountDekUid = uidA
        NexaPrefs.accountDekB64 = dekAB64
        NexaPrefs.accountDekVersion = 1
        NexaPrefs.geminiKey = fakeApiKey
        val factPairs = (1..10).map { idx -> "fact_$idx" to "Guwahati memory value #$idx" }
        val encryptedFacts = factPairs.map { (k, v) ->
            roomMem.rememberFact(k, v)
            k to NexaCloudCrypto.encryptEnvelopeV2(dekA, """{"title":"$k","body":"$v"}""", uidA)
        }
        val encryptedKey = NexaCloudCrypto.encryptEnvelopeV2(dekA, fakeApiKey, uidA)

        // Record deletion tombstones and legacy migration flag
        ai.nexa.personal.auth.NexaCloudAccountSync.recordMemoryDeleted(ctx, "obsolete_fact")
        ai.nexa.personal.auth.NexaCloudAccountSync.recordApiKeyCleared(ctx, "openai")
        NexaPrefs.legacyMigrationPending = true
        assertTrue(NexaPrefs.cloudDeletedMemoriesJson.contains("fact:obsolete_fact"))
        assertTrue(NexaPrefs.cloudDeletedApiKeysJson.contains("openai"))

        // Sign out / clear active working state (simulates Clear Data before DEK re-fetch)
        NexaAccountVault.wipeActiveWorkingState(ctx, cancelAlarms = false)
        assertEquals("", NexaPrefs.accountDekB64)
        assertEquals("", NexaPrefs.accountDekUid)
        assertEquals(0, NexaPrefs.accountDekVersion)
        assertEquals("", NexaPrefs.geminiKey)
        assertEquals("", NexaPrefs.cloudDeletedMemoriesJson)
        assertEquals("", NexaPrefs.cloudDeletedApiKeysJson)
        assertFalse(NexaPrefs.legacyMigrationPending)
        assertTrue(roomMem.factsList().isEmpty())

        // Cross-account isolation: Account B's DEK cannot decrypt Account A's ciphertext (and A's DEK cannot decrypt with uidB AAD)
        val dekB = NexaCloudCrypto.generateRandomDek()
        assertTrue(runCatching { NexaCloudCrypto.decryptEnvelopeV2(dekB, encryptedKey, uidB) }.isFailure)
        assertTrue(runCatching { NexaCloudCrypto.decryptEnvelopeV2(dekA, encryptedKey, uidB) }.isFailure)

        // Re-login Account A: re-hydrated DEK restores all 10 memory facts + API key with zero passphrase!
        val restoredDekA = NexaCloudCrypto.dekFromB64(dekAB64)
        assertEquals(fakeApiKey, NexaCloudCrypto.decryptEnvelopeV2(restoredDekA, encryptedKey, uidA))
        encryptedFacts.forEach { (expectedKey, env) ->
            val plain = NexaCloudCrypto.decryptEnvelopeV2(restoredDekA, env, uidA)
            val obj = org.json.JSONObject(plain)
            assertEquals(expectedKey, obj.optString("title"))
            roomMem.rememberFact(obj.optString("title"), obj.optString("body"))
        }
        val restoredFacts = roomMem.factsList()
        assertEquals(10, restoredFacts.size)
        assertTrue(restoredFacts.any { it.first == "fact_10" && it.second == "Guwahati memory value #10" })

        // Corrupted ciphertext must fail cleanly without losing restored local data
        val flipped = if (encryptedKey.ciphertextB64.first() == 'A') 'B' else 'A'
        val corruptEnv = encryptedKey.copy(ciphertextB64 = flipped + encryptedKey.ciphertextB64.drop(1))
        assertTrue(runCatching { NexaCloudCrypto.decryptEnvelopeV2(restoredDekA, corruptEnv, uidA) }.isFailure)
        assertEquals(10, roomMem.factsList().size)
    }

    @Test
    fun legacyPassphraseMigratesToEnvelopeV2WithoutLoss(): Unit = runBlocking {
        val pass = "OldManualPass#115"
        val bundle = NexaCloudCrypto.createRecoveryBundle(pass)
        val legacyKey = NexaCloudCrypto.deriveKey(pass, bundle.saltB64)
        val legacySecret = "legacy-secret-memory-persisted"
        val legacyEnv = NexaCloudCrypto.encrypt(legacyKey, legacySecret, NexaCloudCrypto.ALGO_LEGACY_PASSPHRASE)

        val dek = NexaCloudCrypto.generateRandomDek()
        val plain = NexaCloudCrypto.decrypt(legacyKey, legacyEnv)
        val v2Env = NexaCloudCrypto.encryptEnvelopeV2(dek, plain, uidA)

        assertEquals(NexaCloudCrypto.ALGO_ENVELOPE_V2, v2Env.algo)
        assertEquals(legacySecret, NexaCloudCrypto.decryptEnvelopeV2(dek, v2Env, uidA))
        // Legacy ciphertext stays readable if migration hasn't completed
        assertEquals(legacySecret, NexaCloudCrypto.decrypt(legacyKey, legacyEnv))
    }

    @Test
    fun builtInAiAvatarsResolveAllDrawablesIsolateAccountsAndHandleLegacyOrCorruptIds(): Unit = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        NexaAccountVault.wipeActiveWorkingState(ctx, cancelAlarms = false)

        // Fresh state defaults cleanly to #25 Victor.
        assertEquals("", NexaPrefs.selectedAvatarId)
        assertEquals(
            ai.nexa.personal.core.NexaAvatarCatalog.DEFAULT_AVATAR_ID,
            ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(NexaPrefs.selectedAvatarId).id
        )
        assertEquals(34, ai.nexa.personal.core.NexaAvatarCatalog.ALL_AVATARS.size)

        // All 34 studio characters map to real bundled WebP drawable resources.
        ai.nexa.personal.core.NexaAvatarCatalog.ALL_AVATARS.forEach { spec ->
            val resId = ai.nexa.personal.core.NexaAvatarDrawables.resFor(spec.id)
            assertTrue("Missing drawable for ${spec.id}", resId != 0)
            val chosen = ai.nexa.personal.auth.NexaCloudAccountSync.selectAvatar(ctx, spec.id, "cyber")
            assertEquals(spec.id, chosen.id)
            assertEquals(spec.id, NexaPrefs.selectedAvatarId)
            assertEquals("cyber", NexaPrefs.avatarGlassPreset)
        }

        // Account A selects Aria (#01) + aurora glass; Account B selects Vex (#34) + emerald glass -> zero leakage.
        NexaAccountVault.wipeActiveWorkingState(ctx, cancelAlarms = false)
        NexaPrefs.lastAuthenticatedUid = uidA
        NexaPrefs.firstName = "Aarav"
        ai.nexa.personal.auth.NexaCloudAccountSync.selectAvatar(ctx, "studio_01_aria", "aurora")
        NexaAccountVault.saveAccountSnapshot(uidA, ctx)

        NexaAccountVault.switchActiveAccount(uidA, uidB, ctx)
        assertEquals("", NexaPrefs.selectedAvatarId)
        assertEquals("auto", NexaPrefs.avatarGlassPreset)
        NexaPrefs.firstName = "Bhavna"
        ai.nexa.personal.auth.NexaCloudAccountSync.selectAvatar(ctx, "studio_34_vex", "emerald")
        NexaAccountVault.saveAccountSnapshot(uidB, ctx)

        // Switch back to A -> restores Aria + aurora + Aarav
        NexaAccountVault.switchActiveAccount(uidB, uidA, ctx)
        assertEquals("studio_01_aria", NexaPrefs.selectedAvatarId)
        assertEquals("aurora", NexaPrefs.avatarGlassPreset)
        assertEquals("Aarav", NexaPrefs.firstName)

        // Switch back to B -> restores Vex + emerald + Bhavna
        NexaAccountVault.switchActiveAccount(uidA, uidB, ctx)
        assertEquals("studio_34_vex", NexaPrefs.selectedAvatarId)
        assertEquals("emerald", NexaPrefs.avatarGlassPreset)
        assertEquals("Bhavna", NexaPrefs.firstName)

        // Legacy custom DP / old ID / corrupted ID safely falls back to #25 Victor without wiping profile name.
        NexaPrefs.profilePhotoUri = "file:///legacy/custom_avatar.jpg"
        NexaPrefs.selectedAvatarId = "corrupted_unknown_avatar_id"
        NexaPrefs.avatarGlassPreset = "unknown_tint"
        NexaAccountVault.saveAccountSnapshot(uidB, ctx)
        NexaAccountVault.restoreAccountSnapshot(uidB, ctx)
        assertEquals(ai.nexa.personal.core.NexaAvatarCatalog.DEFAULT_AVATAR_ID, NexaPrefs.selectedAvatarId)
        assertEquals("auto", NexaPrefs.avatarGlassPreset)
        assertEquals("Bhavna", NexaPrefs.firstName)
    }
}
