package ai.nexa.personal.core

import androidx.annotation.DrawableRes
import ai.nexa.personal.R

/**
 * Immutable metadata for one built-in NEXA AI assistant avatar.
 * Pure-JVM data class so catalog rules are testable without Android mocks.
 */
data class NexaAvatarSpec(
    val id: String,
    val displayName: String,
    val tagline: String,
    val accentHex: Long,
    val isDefault: Boolean = false
)

/**
 * Canonical catalog for NEXA ONE v1.1.6 built-in AI avatars.
 *
 * - 1 superior flagship default avatar (`nexa_default`, used automatically for new users
 *   and safe fallback for corrupted/unknown/legacy custom DP records).
 * - Exactly 10 unique selectable AI assistant avatars (`SELECTABLE_AVATARS`).
 * - Stable string IDs are synced inside Cloudflare D1 `account_state.preferences_json`
 *   (`selectedAvatarId`) — zero image binaries stored in D1.
 */
object NexaAvatarCatalog {
    const val DEFAULT_AVATAR_ID = "nexa_default"

    val DEFAULT_AVATAR = NexaAvatarSpec(
        id = DEFAULT_AVATAR_ID,
        displayName = "NEXA Signature",
        tagline = "Flagship luminous AI identity",
        accentHex = 0xFF38BDF8L,
        isDefault = true
    )

    val SELECTABLE_AVATARS: List<NexaAvatarSpec> = listOf(
        NexaAvatarSpec("nexa_classic", "NEXA Classic", "Silver porcelain clarity", 0xFF60A5FAL),
        NexaAvatarSpec("nexa_aurora", "NEXA Aurora", "Northern lights glass", 0xFF2DD4BFL),
        NexaAvatarSpec("nexa_nova", "NEXA Nova", "Cosmic gold stardust", 0xFFFBBF24L),
        NexaAvatarSpec("nexa_cyber", "NEXA Cyber", "Carbon cobalt visor", 0xFF3B82F6L),
        NexaAvatarSpec("nexa_crystal", "NEXA Crystal", "Prismatic quartz core", 0xFFC084FCL),
        NexaAvatarSpec("nexa_quantum", "NEXA Quantum", "Orbital photon matrix", 0xFF818CF8L),
        NexaAvatarSpec("nexa_phoenix", "NEXA Phoenix", "Radiant rose-gold fire", 0xFFFB7185L),
        NexaAvatarSpec("nexa_shadow", "NEXA Shadow", "Stealth obsidian edge", 0xFF34D399L),
        NexaAvatarSpec("nexa_royal", "NEXA Royal", "Sapphire & 24k gold", 0xFFEAB308L),
        NexaAvatarSpec("nexa_infinity", "NEXA Infinity", "Liquid chrome ribbon", 0xFF22D3EEL)
    )

    val ALL_AVATARS: List<NexaAvatarSpec> = listOf(DEFAULT_AVATAR) + SELECTABLE_AVATARS

    private val byId: Map<String, NexaAvatarSpec> = ALL_AVATARS.associateBy { it.id }

    /**
     * Resolves any stored or server-returned avatar ID strictly to a valid built-in avatar.
     * Blank, null, unknown, corrupted, or legacy custom-DP strings safely return [DEFAULT_AVATAR].
     */
    fun resolveOrDefault(rawId: String?): NexaAvatarSpec {
        val clean = rawId?.trim()?.lowercase().orEmpty()
        return byId[clean] ?: DEFAULT_AVATAR
    }

    fun isValidId(rawId: String?): Boolean {
        val clean = rawId?.trim()?.lowercase().orEmpty()
        return clean in byId
    }

    fun isSelectableId(rawId: String?): Boolean {
        val clean = rawId?.trim()?.lowercase().orEmpty()
        return SELECTABLE_AVATARS.any { it.id == clean }
    }
}

/** Android drawable mapping kept separate so [NexaAvatarCatalog] remains pure-JVM testable. */
object NexaAvatarDrawables {
    @DrawableRes
    fun resFor(rawId: String?): Int = when (NexaAvatarCatalog.resolveOrDefault(rawId).id) {
        "nexa_classic" -> R.drawable.nexa_avatar_classic
        "nexa_aurora" -> R.drawable.nexa_avatar_aurora
        "nexa_nova" -> R.drawable.nexa_avatar_nova
        "nexa_cyber" -> R.drawable.nexa_avatar_cyber
        "nexa_crystal" -> R.drawable.nexa_avatar_crystal
        "nexa_quantum" -> R.drawable.nexa_avatar_quantum
        "nexa_phoenix" -> R.drawable.nexa_avatar_phoenix
        "nexa_shadow" -> R.drawable.nexa_avatar_shadow
        "nexa_royal" -> R.drawable.nexa_avatar_royal
        "nexa_infinity" -> R.drawable.nexa_avatar_infinity
        else -> R.drawable.nexa_avatar_default
    }
}
