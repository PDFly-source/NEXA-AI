package ai.nexa.personal.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaPluginFrameworkTest {

    private val expectedIds = listOf(
        "voice", "memory", "live_info", "app_control", "alarm", "reminder", "file_photo", "study",
        "screen_camera", "briefing", "automation", "mail_calendar", "offline", "expense", "learning", "personality",
        "emergency", "privacy", "proactive", "multi_step", "notifications", "voice_note", "smart_search", "shopping",
        "local_info", "health", "fun", "todo", "notes", "timer", "weather", "news",
        "translate", "calculator", "converter", "currency", "maps", "nearby", "music", "youtube",
        "camera", "gallery", "torch", "volume", "settings", "battery", "contacts", "sms",
        "whatsapp", "clipboard", "qr", "password", "recipe", "story", "quiz", "festival"
    )

    @Test
    fun registryContainsExact56UniquePluginsInSpecOrder() {
        val all = NexaPluginRegistry.allPlugins
        assertEquals(56, all.size)
        assertEquals(56, all.map { it.id }.toSet().size)
        assertEquals(expectedIds, all.map { it.id })
        all.forEach { p ->
            assertTrue("Missing name for ${p.id}", p.name.isNotBlank())
            assertTrue("Missing description for ${p.id}", p.description.isNotBlank())
            assertTrue("Missing inputDescription for ${p.id}", p.inputDescription.isNotBlank())
            assertTrue("Missing functionName for ${p.id}", p.functionName.isNotBlank())
            assertTrue("Missing permissionLabel for ${p.id}", p.permissionLabel.isNotBlank())
            if (!p.implemented) {
                assertTrue("Unimplemented plugin ${p.id} must explain why", p.unavailableReason.isNotBlank())
            }
        }
    }

    @Test
    fun implementedAndUnsupportedCountsAreHonest() {
        val impl = NexaPluginRegistry.implementedCount()
        val unsup = NexaPluginRegistry.unsupportedCount()
        assertEquals(56, impl + unsup)
        assertEquals(45, impl)
        assertEquals(11, unsup)
        val expectedUnsupported = setOf(
            "live_info", "mail_calendar", "shopping", "local_info", "weather",
            "news", "translate", "currency", "qr", "recipe", "festival"
        )
        assertEquals(expectedUnsupported, NexaPluginRegistry.allPlugins.filter { !it.implemented }.map { it.id }.toSet())
    }

    @Test
    fun calculatorEvaluatesPrecedenceAndRejectsInvalidOrDivZero() {
        assertEquals(14.0, NexaPluginUtilities.evaluateExpression("2+3*4")!!, 1e-9)
        assertEquals(20.0, NexaPluginUtilities.evaluateExpression("(2+3)*4")!!, 1e-9)
        assertEquals(6.0, NexaPluginUtilities.evaluateExpression("12÷2")!!, 1e-9)
        assertEquals(-5.5, NexaPluginUtilities.evaluateExpression("-2.5 - 3")!!, 1e-9)
        assertNull(NexaPluginUtilities.evaluateExpression("10/0"))
        assertNull(NexaPluginUtilities.evaluateExpression("2+abc"))
        assertNull(NexaPluginUtilities.evaluateExpression(""))
        assertNull(NexaPluginUtilities.evaluateExpression("(2+3"))
    }

    @Test
    fun unitConverterHandlesLengthMassTemperature() {
        assertEquals(1000.0, NexaPluginUtilities.convertUnit(1.0, "km", "m")!!, 1e-6)
        assertEquals(2.20462262, NexaPluginUtilities.convertUnit(1.0, "kg", "lb")!!, 1e-4)
        assertEquals(212.0, NexaPluginUtilities.convertUnit(100.0, "c", "f")!!, 1e-6)
        assertEquals(0.0, NexaPluginUtilities.convertUnit(32.0, "f", "c")!!, 1e-6)
        assertEquals(273.15, NexaPluginUtilities.convertUnit(0.0, "c", "k")!!, 1e-6)
        assertNull(NexaPluginUtilities.convertUnit(1.0, "km", "kg"))
    }

    @Test
    fun passwordGeneratorProducesBoundedSecureStrings() {
        val p1 = NexaPluginUtilities.generatePassword(20, includeSymbols = true)
        val p2 = NexaPluginUtilities.generatePassword(20, includeSymbols = true)
        assertEquals(20, p1.length)
        assertEquals(20, p2.length)
        assertTrue(p1 != p2)
        val minClamped = NexaPluginUtilities.generatePassword(2, includeSymbols = false)
        assertEquals(8, minClamped.length)
        assertTrue(minClamped.all { it.isLetterOrDigit() })
        val maxClamped = NexaPluginUtilities.generatePassword(200, includeSymbols = false)
        assertEquals(64, maxClamped.length)
    }

    @Test
    fun byIdLookupWorksAndReturnsNullForUnknown() {
        assertNotNull(NexaPluginRegistry.byId("reminder"))
        assertNotNull(NexaPluginRegistry.byId("calculator"))
        assertNull(NexaPluginRegistry.byId("does_not_exist"))
    }
}
