package ai.nexa.personal.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class NexaThemeCatalogTest {
    @Test
    fun catalogHasAll23ThemesWithCosmicDefault() {
        assertEquals(23, NexaColorThemes.all.size)
        assertEquals("cosmic", NexaColorThemes.default.id)
        assertEquals("Cosmic Cyan & Violet", NexaColorThemes.default.name)
        assertEquals(0xFF22D3EEL, NexaColorThemes.default.primaryHex)
        assertEquals(0xFF8B5CF6L, NexaColorThemes.default.secondaryHex)
        assertEquals(23, NexaColorThemes.all.map { it.id }.distinct().size)
        assertEquals(23, NexaColorThemes.all.map { it.name }.distinct().size)
    }

    @Test
    fun autoCycleIntervalIs8SecondsAndWrapsCleanly() {
        assertEquals(8_000L, NexaColorThemes.AUTO_CYCLE_INTERVAL_MS)
        val last = NexaColorThemes.all.last()
        assertEquals("electric_blue", last.id)
        assertEquals("Electric Blue", last.name)
        assertEquals(NexaColorThemes.default.id, NexaColorThemes.nextAfter(last.id).id)
    }

    @Test
    fun lightThemesUseDarkForegroundForReadableContrast() {
        val platinum = NexaColorThemes.byId("platinum_white")
        assertEquals("Platinum White", platinum.name)
        assertEquals(NexaGlassTokens.ScreenBg, nexaOnAccentColor(platinum.primaryColor))

        val cosmic = NexaColorThemes.byId("cosmic")
        assertNotEquals(NexaGlassTokens.ScreenBg, nexaOnAccentColor(cosmic.secondaryColor))
    }
}
