package ai.nexa.personal.core

import androidx.annotation.DrawableRes
import ai.nexa.personal.R

/**
 * Pure-JVM metadata for a single character in the 3D Glassmorphism Avatar Studio (34 unique characters).
 */
data class NexaAvatarSpec(
    val id: String,
    val number: Int,
    val displayName: String,
    val gender: String,
    val vibe: String,
    val hair: String,
    val outfit: String,
    val tags: List<String>,
    val hasGlasses: Boolean,
    val hasHeadwear: Boolean,
    val accent1Hex: Long,
    val accent2Hex: Long,
    val isDefault: Boolean = false
) {
    val accentHex: Long get() = accent1Hex
    val tagline: String get() = "$vibe · $gender"
}

data class NexaGlassPreset(
    val id: String,
    val label: String,
    val c1Hex: Long?,
    val c2Hex: Long?,
    val alpha1: Float,
    val alpha2: Float
)

/**
 * Canonical catalog for NEXA ONE 3D Glassmorphism Avatar Studio (34 built-in offline characters).
 *
 * - Bundled offline in res/drawable-nodpi/nexa_studio_XX_name.webp (500.9 KiB total).
 * - Syncs stable string IDs (`selectedAvatarId`, `avatarGlassPreset`) in Cloudflare D1
 *   `account_state.preferences_json` — zero image binaries stored in D1.
 * - Default character is #25 Victor (`studio_25_victor`), matching the studio HTML default.
 */
object NexaAvatarCatalog {
    const val DEFAULT_AVATAR_ID = "studio_25_victor"
    const val DEFAULT_GLASS_PRESET = "auto"

    val GLASS_PRESETS: List<NexaGlassPreset> = listOf(
        NexaGlassPreset("auto", "Auto", null, null, 0.46f, 0.30f),
        NexaGlassPreset("crystal", "Crystal", 0xFFE2E8F0L, 0xFF94A3B8L, 0.34f, 0.18f),
        NexaGlassPreset("aurora", "Aurora", 0xFF8B5CF6L, 0xFFEC4899L, 0.52f, 0.36f),
        NexaGlassPreset("cyber", "Cyber", 0xFF06B6D4L, 0xFF3B82F6L, 0.50f, 0.36f),
        NexaGlassPreset("sunset", "Sunset", 0xFFF97316L, 0xFFEC4899L, 0.50f, 0.34f),
        NexaGlassPreset("emerald", "Emerald", 0xFF10B981L, 0xFF0EA5E9L, 0.50f, 0.34f)
    )

    val ALL_AVATARS: List<NexaAvatarSpec> = listOf(
        NexaAvatarSpec("studio_01_aria", 1, "Aria", "Female", "Streetwear", "High Messy Bun & Purple Scrunchie", "Purple-Pink Zip Hoodie", listOf("Bun", "Hoodie"), false, false, 0xFF9333EAL, 0xFFEC4899L, false),
        NexaAvatarSpec("studio_02_luna", 2, "Luna", "Female", "Glam Pop", "Wavy Pastel Lilac Sweep", "Red Heart Shades & Black Turtleneck", listOf("Shades", "Lilac"), true, false, 0xFFA855F7L, 0xFFF43F5EL, false),
        NexaAvatarSpec("studio_03_chloe", 3, "Chloe", "Female", "Preppy", "Blonde High Ponytail", "Pink Bow Collared Top", listOf("Ponytail", "Preppy"), false, false, 0xFFF472B6L, 0xFFFBBF24L, false),
        NexaAvatarSpec("studio_04_nova", 4, "Nova", "Female", "Cyber Pop", "Spiky Electric Cyan Bob", "Blue Cyber Shades & Black Tank", listOf("Shades", "Cyber"), true, false, 0xFF06B6D4L, 0xFF3B82F6L, false),
        NexaAvatarSpec("studio_05_mina", 5, "Mina", "Female", "Cute Classic", "Silver-Grey Bob & White Bow", "Sky-Blue Collared Shirt", listOf("Bow", "Pastel"), false, true, 0xFF60A5FAL, 0xFF94A3B8L, false),
        NexaAvatarSpec("studio_06_jade", 6, "Jade", "Female", "Indie Fresh", "Emerald Green Layered Cut", "White Round Glasses & Green Sweater", listOf("Glasses", "Neon"), true, false, 0xFF22C55EL, 0xFF10B981L, false),
        NexaAvatarSpec("studio_07_kai", 7, "Kai", "Male", "Campus", "Glossy Black Curtain Part", "Purple & White Varsity Jacket", listOf("Curtain", "Varsity"), false, false, 0xFF7C3AEDL, 0xFF6366F1L, false),
        NexaAvatarSpec("studio_08_ryo", 8, "Ryo", "Male", "Sporty", "Slick Back & Purple Headband", "Crimson Drawstring Hoodie", listOf("Headband", "Hoodie"), false, true, 0xFFEF4444L, 0xFF8B5CF6L, false),
        NexaAvatarSpec("studio_09_leo", 9, "Leo", "Male", "Casual Cool", "Tousled Golden-Blonde Spikes", "Blue Denim Jacket & Yellow Shirt", listOf("Blonde", "Denim"), false, false, 0xFF3B82F6L, 0xFFF59E0BL, false),
        NexaAvatarSpec("studio_10_milo", 10, "Milo", "Male", "Urban Street", "Red & Yellow Knit Beanie", "Red-Yellow Track Jacket", listOf("Beanie", "Track"), false, true, 0xFFF97316L, 0xFFEF4444L, false),
        NexaAvatarSpec("studio_11_ethan", 11, "Ethan", "Male", "Executive", "Neat Side-Parted Black", "Black Formal Vest & White Shirt", listOf("Classic", "Formal"), false, false, 0xFF64748BL, 0xFFA855F7L, false),
        NexaAvatarSpec("studio_12_zane", 12, "Zane", "Male", "Skater", "Backwards Cap & Brown Bangs", "Warm Beige Streetwear Tee", listOf("Cap", "Street"), false, true, 0xFFD97706L, 0xFFF59E0BL, false),
        NexaAvatarSpec("studio_13_ruby", 13, "Ruby", "Female", "K-Pop Chic", "Bubblegum Pink Blunt Bob", "Gold Hoops & Violet Top", listOf("Pink Bob", "Hoops"), false, false, 0xFFEC4899L, 0xFF8B5CF6L, false),
        NexaAvatarSpec("studio_14_skye", 14, "Skye", "Female", "Indie Street", "Teal Hair & Matte Bucket Hat", "Oversized Glasses & Mustard Knit", listOf("Bucket Hat", "Glasses"), true, true, 0xFFEAB308L, 0xFF06B6D4L, false),
        NexaAvatarSpec("studio_15_iris", 15, "Iris", "Female", "Sporty Luxe", "Lavender & White Sport Visor", "Pastel Blue Tank & Pearl Necklace", listOf("Visor", "Athletic"), false, true, 0xFF818CF8L, 0xFF38BDF8L, false),
        NexaAvatarSpec("studio_16_hazel", 16, "Hazel", "Female", "Cozy Academic", "Chestnut Twin Space Buns", "Tortoiseshell Glasses & Sage Cardigan", listOf("Space Buns", "Glasses"), true, false, 0xFF4ADE80L, 0xFFA16207L, false),
        NexaAvatarSpec("studio_17_sora", 17, "Sora", "Female", "Music Lover", "Deep Burgundy Wavy Lob", "Gold Headphones & Coral Hoodie", listOf("Headphones", "Waves"), false, false, 0xFFFB7185L, 0xFFBE123CL, false),
        NexaAvatarSpec("studio_18_zara", 18, "Zara", "Female", "Bold Modern", "Curly Afro Puffs & Star Studs", "Bright Orange Puffer Vest", listOf("Afro Puffs", "Puffer"), false, false, 0xFFF97316L, 0xFFFBBF24L, false),
        NexaAvatarSpec("studio_19_finn", 19, "Finn", "Male", "Smart Casual", "Warm Ginger Swept Cut", "White Round Glasses & Sky Polo", listOf("Glasses", "Polo"), true, false, 0xFF38BDF8L, 0xFFFB923CL, false),
        NexaAvatarSpec("studio_20_devon", 20, "Devon", "Male", "Hip-Hop", "Ribbed Grey Knit Beanie", "Gold Chain & Charcoal Crewneck", listOf("Beanie", "Chain"), false, true, 0xFFF59E0BL, 0xFFEC4899L, false),
        NexaAvatarSpec("studio_21_ash", 21, "Ash", "Male", "Luxury Cool", "Wavy Platinum-Silver Part", "Sleek Shades & Teal Bomber Jacket", listOf("Shades", "Bomber"), true, false, 0xFF14B8A6L, 0xFF0EA5E9L, false),
        NexaAvatarSpec("studio_22_noah", 22, "Noah", "Male", "Chill Cozy", "Thick Dark Brown Curls", "Forest Green Hoodie", listOf("Curly", "Hoodie"), false, false, 0xFF10B981L, 0xFF059669L, false),
        NexaAvatarSpec("studio_23_liam", 23, "Liam", "Male", "Minimalist", "Short Neat Taper Fade", "Gold-Rimmed Glasses & Navy Turtleneck", listOf("Glasses", "Fade"), true, false, 0xFF6366F1L, 0xFF3B82F6L, false),
        NexaAvatarSpec("studio_24_cole", 24, "Cole", "Male", "Explorer", "Messy Copper & Emerald-Brim Cap", "Dark Olive Utility Jacket", listOf("Cap", "Utility"), false, true, 0xFF22C55EL, 0xFF84CC16L, false),
        NexaAvatarSpec("studio_25_victor", 25, "Victor", "Male", "Stealth Tech", "Forest-Green Hood & Silver Goggles", "Charcoal Techwear Jacket", listOf("Hood", "Goggles"), true, true, 0xFF10B981L, 0xFF64748BL, true),
        NexaAvatarSpec("studio_26_elena", 26, "Elena", "Female", "Neon Street", "Jet-Black Bob & Electric Blue Streaks", "White Cropped Bomber & Silver Hoops", listOf("Blue Streaks", "Bomber"), false, false, 0xFF3B82F6L, 0xFFE2E8F0L, false),
        NexaAvatarSpec("studio_27_rohan", 27, "Rohan", "Male", "Lo-Fi Beats", "Wavy Dark Brown Pompadour", "Matte Headphones & Mustard Hoodie", listOf("Headphones", "Hoodie"), false, false, 0xFFEAB308L, 0xFFD97706L, false),
        NexaAvatarSpec("studio_28_yuki", 28, "Yuki", "Female", "Kawaii Cozy", "Pastel Peach Braids & Cat Ears", "Lavender Cable-Knit Sweater", listOf("Cat Ears", "Braids"), false, true, 0xFFF472B6L, 0xFFA78BFAL, false),
        NexaAvatarSpec("studio_29_marcus", 29, "Marcus", "Male", "Urban Bold", "Short Dreadlocks & Gold Cuffs", "Crimson Puffer Jacket", listOf("Dreads", "Puffer"), false, false, 0xFFEF4444L, 0xFFF59E0BL, false),
        NexaAvatarSpec("studio_30_nia", 30, "Nia", "Female", "Editorial Chic", "Fiery Copper-Red Wavy Bob", "Gold Wire Glasses & Emerald Blazer", listOf("Glasses", "Blazer"), true, false, 0xFF10B981L, 0xFFF97316L, false),
        NexaAvatarSpec("studio_31_kieran", 31, "Kieran", "Male", "Cyberpunk", "Messy Silver-White Spikes", "High-Collar Black Cyber Tech Jacket", listOf("Silver", "Cyber"), false, false, 0xFF06B6D4L, 0xFF38BDF8L, false),
        NexaAvatarSpec("studio_32_aanya", 32, "Aanya", "Female", "Warm Classic", "Glossy Dark Brown & Gold Pin", "Terracotta Embroidered Top & Pearls", listOf("Classic", "Pearls"), false, false, 0xFFEA580CL, 0xFFFBBF24L, false),
        NexaAvatarSpec("studio_33_toby", 33, "Toby", "Male", "Retro Wave", "Blonde Curls & Cream Bucket Hat", "Teal & Coral Colorblock Windbreaker", listOf("Bucket Hat", "Retro"), false, true, 0xFF14B8A6L, 0xFFFB7185L, false),
        NexaAvatarSpec("studio_34_vex", 34, "Vex", "Female", "Rockstar", "Neon Magenta Asymmetrical Cut", "Star Shades & Studded Leather Jacket", listOf("Star Shades", "Biker"), true, false, 0xFFD946EFL, 0xFFEC4899L, false)
    )

    val SELECTABLE_AVATARS: List<NexaAvatarSpec> = ALL_AVATARS
    val DEFAULT_AVATAR: NexaAvatarSpec = ALL_AVATARS.first { it.id == DEFAULT_AVATAR_ID }
    private val byId: Map<String, NexaAvatarSpec> = ALL_AVATARS.associateBy { it.id }
    private val presetById: Map<String, NexaGlassPreset> = GLASS_PRESETS.associateBy { it.id }

    fun resolveOrDefault(rawId: String?): NexaAvatarSpec {
        val clean = rawId?.trim()?.lowercase().orEmpty()
        return byId[clean] ?: DEFAULT_AVATAR
    }

    fun resolveGlassPreset(rawId: String?): NexaGlassPreset {
        val clean = rawId?.trim()?.lowercase().orEmpty()
        return presetById[clean] ?: GLASS_PRESETS.first()
    }

    fun isValidId(rawId: String?): Boolean {
        val clean = rawId?.trim()?.lowercase().orEmpty()
        return clean in byId
    }

    fun isValidGlassPreset(rawId: String?): Boolean {
        val clean = rawId?.trim()?.lowercase().orEmpty()
        return clean in presetById
    }

    fun filterBy(filter: String): List<NexaAvatarSpec> = when (filter) {
        "Female" -> ALL_AVATARS.filter { it.gender == "Female" }
        "Male" -> ALL_AVATARS.filter { it.gender == "Male" }
        "Glasses" -> ALL_AVATARS.filter { it.hasGlasses }
        "Headwear" -> ALL_AVATARS.filter { it.hasHeadwear }
        else -> ALL_AVATARS
    }
}

/** Android drawable mapping kept separate so [NexaAvatarCatalog] stays pure-JVM testable. */
object NexaAvatarDrawables {
    @DrawableRes
    fun resFor(rawId: String?): Int = when (NexaAvatarCatalog.resolveOrDefault(rawId).id) {
        "studio_01_aria" -> R.drawable.nexa_studio_01_aria
        "studio_02_luna" -> R.drawable.nexa_studio_02_luna
        "studio_03_chloe" -> R.drawable.nexa_studio_03_chloe
        "studio_04_nova" -> R.drawable.nexa_studio_04_nova
        "studio_05_mina" -> R.drawable.nexa_studio_05_mina
        "studio_06_jade" -> R.drawable.nexa_studio_06_jade
        "studio_07_kai" -> R.drawable.nexa_studio_07_kai
        "studio_08_ryo" -> R.drawable.nexa_studio_08_ryo
        "studio_09_leo" -> R.drawable.nexa_studio_09_leo
        "studio_10_milo" -> R.drawable.nexa_studio_10_milo
        "studio_11_ethan" -> R.drawable.nexa_studio_11_ethan
        "studio_12_zane" -> R.drawable.nexa_studio_12_zane
        "studio_13_ruby" -> R.drawable.nexa_studio_13_ruby
        "studio_14_skye" -> R.drawable.nexa_studio_14_skye
        "studio_15_iris" -> R.drawable.nexa_studio_15_iris
        "studio_16_hazel" -> R.drawable.nexa_studio_16_hazel
        "studio_17_sora" -> R.drawable.nexa_studio_17_sora
        "studio_18_zara" -> R.drawable.nexa_studio_18_zara
        "studio_19_finn" -> R.drawable.nexa_studio_19_finn
        "studio_20_devon" -> R.drawable.nexa_studio_20_devon
        "studio_21_ash" -> R.drawable.nexa_studio_21_ash
        "studio_22_noah" -> R.drawable.nexa_studio_22_noah
        "studio_23_liam" -> R.drawable.nexa_studio_23_liam
        "studio_24_cole" -> R.drawable.nexa_studio_24_cole
        "studio_25_victor" -> R.drawable.nexa_studio_25_victor
        "studio_26_elena" -> R.drawable.nexa_studio_26_elena
        "studio_27_rohan" -> R.drawable.nexa_studio_27_rohan
        "studio_28_yuki" -> R.drawable.nexa_studio_28_yuki
        "studio_29_marcus" -> R.drawable.nexa_studio_29_marcus
        "studio_30_nia" -> R.drawable.nexa_studio_30_nia
        "studio_31_kieran" -> R.drawable.nexa_studio_31_kieran
        "studio_32_aanya" -> R.drawable.nexa_studio_32_aanya
        "studio_33_toby" -> R.drawable.nexa_studio_33_toby
        "studio_34_vex" -> R.drawable.nexa_studio_34_vex
        else -> R.drawable.nexa_studio_25_victor
    }
}
