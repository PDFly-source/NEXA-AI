package ai.nexa.personal.core

import ai.nexa.personal.auth.AccountProfileSnapshot
import ai.nexa.personal.auth.NexaAccountMergePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for NEXA ONE v1.1.6 built-in AI avatar catalog,
 * safe default fallback, and account-scoped merge/isolation guarantees.
 */
class NexaAvatarCatalogTest {

    @Test
    fun catalogHasExactlyTenUniqueSelectableAndOneSeparateDefault() {
        assertEquals("nexa_default", NexaAvatarCatalog.DEFAULT_AVATAR_ID)
        assertTrue(NexaAvatarCatalog.DEFAULT_AVATAR.isDefault)
        assertEquals(10, NexaAvatarCatalog.SELECTABLE_AVATARS.size)
        assertEquals(11, NexaAvatarCatalog.ALL_AVATARS.size)

        val uniqueIds = NexaAvatarCatalog.ALL_AVATARS.map { it.id }.toSet()
        assertEquals(11, uniqueIds.size)
        assertFalse(NexaAvatarCatalog.SELECTABLE_AVATARS.any { it.id == NexaAvatarCatalog.DEFAULT_AVATAR_ID })
        assertFalse(NexaAvatarCatalog.SELECTABLE_AVATARS.any { it.isDefault })

        val expectedIds = setOf(
            "nexa_classic", "nexa_aurora", "nexa_nova", "nexa_cyber", "nexa_crystal",
            "nexa_quantum", "nexa_phoenix", "nexa_shadow", "nexa_royal", "nexa_infinity"
        )
        assertEquals(expectedIds, NexaAvatarCatalog.SELECTABLE_AVATARS.map { it.id }.toSet())
    }

    @Test
    fun unknownCorruptedBlankAndLegacyCustomIdsSafelyFallbackToDefault() {
        val badInputs = listOf(
            null, "", "   ", "unknown_avatar", "../../etc/passwd",
            "content://media/external/images/42", "file:///data/user/0/avatar.jpg",
            "custom_dp_v1", "nexa_fake"
        )
        badInputs.forEach { raw ->
            assertFalse("Expected invalid for '$raw'", NexaAvatarCatalog.isValidId(raw))
            assertEquals(NexaAvatarCatalog.DEFAULT_AVATAR_ID, NexaAvatarCatalog.resolveOrDefault(raw).id)
        }
        assertEquals("nexa_aurora", NexaAvatarCatalog.resolveOrDefault("  NEXA_AURORA  ").id)
        assertTrue(NexaAvatarCatalog.isSelectableId("nexa_royal"))
        assertFalse(NexaAvatarCatalog.isSelectableId("nexa_default"))
    }

    @Test
    fun mergePolicyPreservesValidAvatarOnEmptyOrCorruptRemoteAndEnforcesUidIsolation() {
        val local = AccountProfileSnapshot(
            uid = "uid-a",
            firstName = "Aarav",
            selectedAvatarId = "nexa_aurora",
            syncVersion = 2,
            updatedAtMs = 1000L
        )
        // Newer remote with blank or corrupted avatar ID must NOT erase valid local selection.
        val emptyRemote = AccountProfileSnapshot(
            uid = "uid-a",
            selectedAvatarId = "",
            syncVersion = 5,
            updatedAtMs = 5000L
        )
        assertEquals("nexa_aurora", NexaAccountMergePolicy.merge(local, emptyRemote).selectedAvatarId)
        assertEquals("Aarav", NexaAccountMergePolicy.merge(local, emptyRemote).firstName)

        val corruptRemote = emptyRemote.copy(selectedAvatarId = "corrupt_id_999")
        assertEquals("nexa_aurora", NexaAccountMergePolicy.merge(local, corruptRemote).selectedAvatarId)

        // Newer remote with valid avatar ID updates cleanly.
        val validRemote = emptyRemote.copy(selectedAvatarId = "nexa_royal")
        assertEquals("nexa_royal", NexaAccountMergePolicy.merge(local, validRemote).selectedAvatarId)

        // Cross-account merge MUST throw.
        val otherAccount = validRemote.copy(uid = "uid-b")
        assertTrue(runCatching { NexaAccountMergePolicy.merge(local, otherAccount) }.isFailure)
    }
}
