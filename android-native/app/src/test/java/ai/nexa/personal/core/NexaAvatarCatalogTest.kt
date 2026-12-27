package ai.nexa.personal.core

import ai.nexa.personal.auth.AccountProfileSnapshot
import ai.nexa.personal.auth.NexaAccountMergePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for NEXA ONE 3D Glassmorphism Avatar Studio (34 unique characters),
 * 6 glass tint presets, filters, safe default fallback (#25 Victor), and merge isolation.
 */
class NexaAvatarCatalogTest {

    @Test
    fun catalogHasExactlyThirtyFourUniqueCharactersWithVictorAsDefault() {
        assertEquals("studio_25_victor", NexaAvatarCatalog.DEFAULT_AVATAR_ID)
        assertEquals(25, NexaAvatarCatalog.DEFAULT_AVATAR.number)
        assertEquals("Victor", NexaAvatarCatalog.DEFAULT_AVATAR.displayName)
        assertEquals(34, NexaAvatarCatalog.ALL_AVATARS.size)
        assertEquals(34, NexaAvatarCatalog.ALL_AVATARS.map { it.id }.toSet().size)
        assertEquals((1..34).toList(), NexaAvatarCatalog.ALL_AVATARS.map { it.number })
    }

    @Test
    fun filtersAndGlassPresetsMatchStudioCatalog() {
        assertEquals(34, NexaAvatarCatalog.filterBy("all").size)
        val females = NexaAvatarCatalog.filterBy("Female")
        val males = NexaAvatarCatalog.filterBy("Male")
        assertTrue(females.isNotEmpty() && males.isNotEmpty())
        assertEquals(34, females.size + males.size)
        assertTrue(NexaAvatarCatalog.filterBy("Glasses").all { it.hasGlasses })
        assertTrue(NexaAvatarCatalog.filterBy("Headwear").all { it.hasHeadwear })

        assertEquals(6, NexaAvatarCatalog.GLASS_PRESETS.size)
        assertEquals("auto", NexaAvatarCatalog.resolveGlassPreset("invalid_preset").id)
        assertEquals("cyber", NexaAvatarCatalog.resolveGlassPreset("  CYBER ").id)
        assertTrue(NexaAvatarCatalog.isValidGlassPreset("emerald"))
        assertFalse(NexaAvatarCatalog.isValidGlassPreset("nope"))
    }

    @Test
    fun unknownOldAndCorruptIdsSafelyFallbackToVictorDefault() {
        val badInputs = listOf(
            null, "", "   ", "nexa_default", "nexa_aurora", "nexa_royal",
            "../../etc/passwd", "content://media/external/images/42", "corrupt_id_999"
        )
        badInputs.forEach { raw ->
            assertFalse("Expected invalid for '$raw'", NexaAvatarCatalog.isValidId(raw))
            assertEquals(NexaAvatarCatalog.DEFAULT_AVATAR_ID, NexaAvatarCatalog.resolveOrDefault(raw).id)
        }
        assertEquals("studio_01_aria", NexaAvatarCatalog.resolveOrDefault("  STUDIO_01_ARIA ").id)
        assertEquals("studio_34_vex", NexaAvatarCatalog.resolveOrDefault("studio_34_vex").id)
    }

    @Test
    fun mergePolicyPreservesValidAvatarOnEmptyOrCorruptRemoteAndEnforcesUidIsolation() {
        val local = AccountProfileSnapshot(
            uid = "uid-a",
            firstName = "Aarav",
            selectedAvatarId = "studio_01_aria",
            syncVersion = 2,
            updatedAtMs = 1000L
        )
        val emptyRemote = AccountProfileSnapshot(
            uid = "uid-a",
            selectedAvatarId = "",
            syncVersion = 5,
            updatedAtMs = 5000L
        )
        assertEquals("studio_01_aria", NexaAccountMergePolicy.merge(local, emptyRemote).selectedAvatarId)
        assertEquals("Aarav", NexaAccountMergePolicy.merge(local, emptyRemote).firstName)

        val corruptRemote = emptyRemote.copy(selectedAvatarId = "corrupt_id_999")
        assertEquals("studio_01_aria", NexaAccountMergePolicy.merge(local, corruptRemote).selectedAvatarId)

        val validRemote = emptyRemote.copy(selectedAvatarId = "studio_34_vex")
        assertEquals("studio_34_vex", NexaAccountMergePolicy.merge(local, validRemote).selectedAvatarId)

        val otherAccount = validRemote.copy(uid = "uid-b")
        assertTrue(runCatching { NexaAccountMergePolicy.merge(local, otherAccount) }.isFailure)
    }
}
