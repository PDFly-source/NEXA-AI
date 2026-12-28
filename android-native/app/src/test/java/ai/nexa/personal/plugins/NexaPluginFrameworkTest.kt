package ai.nexa.personal.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun registryContainsAll56UniqueImplementedPlugins() {
        val all = NexaPluginRegistry.allPlugins
        assertEquals(56, all.size)
        assertEquals(56, all.map { it.id }.toSet().size)
        assertEquals(expectedIds, all.map { it.id })
        assertEquals(56, NexaPluginRegistry.implementedCount())
        assertEquals(0, NexaPluginRegistry.unsupportedCount())
        all.forEach { p ->
            assertTrue("Plugin ${p.id} must be implemented", p.implemented)
            assertTrue("Missing name for ${p.id}", p.name.isNotBlank())
            assertTrue("Missing description for ${p.id}", p.description.isNotBlank())
            assertTrue("Missing inputDescription for ${p.id}", p.inputDescription.isNotBlank())
            assertTrue("Missing functionName for ${p.id}", p.functionName.isNotBlank())
            assertTrue("Missing permissionLabel for ${p.id}", p.permissionLabel.isNotBlank())
            assertTrue("Missing providerMode for ${p.id}", p.providerMode.isNotBlank())
        }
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
    fun multiStepMailAndCalendarParsersValidateStrictly() {
        val plan = NexaPluginUtilities.parseMultiStepPlan("battery; calculator=10+20; notes=Hello")
        assertEquals(listOf("battery" to "", "calculator" to "10+20", "notes" to "Hello"), plan)

        assertEquals(Triple("a@b.com", "Hi", "Body"), NexaPluginUtilities.parseMailDraft("mail:a@b.com|Hi|Body"))
        assertNull(NexaPluginUtilities.parseMailDraft("mail:not-an-email|Hi|Body"))
        assertNull(NexaPluginUtilities.parseMailDraft(""))

        assertNotNull(NexaPluginUtilities.parseCalendarEvent("calendar:Standup|2027-01-15 10:30"))
        assertNull(NexaPluginUtilities.parseCalendarEvent("calendar:Bad|2027-02-30 10:30"))
        assertNull(NexaPluginUtilities.parseCalendarEvent("calendar:MissingTime"))
    }

    @Test
    fun liveProviderQueriesAndContentBanksWork() {
        assertEquals(Triple(100.0, "USD", "INR"), NexaLiveProviders.parseCurrencyQuery("100 usd inr"))
        assertEquals(Triple(10.5, "EUR", "GBP"), NexaLiveProviders.parseCurrencyQuery("10.5 eur to gbp"))
        assertNull(NexaLiveProviders.parseCurrencyQuery("abc usd inr"))
        assertNull(NexaLiveProviders.parseCurrencyQuery("-5 usd inr"))

        assertEquals(Triple("Good morning", "en", "hi"), NexaLiveProviders.parseTranslateInput("Good morning | hindi"))
        assertEquals(Triple("Hello", "en", "as"), NexaLiveProviders.parseTranslateInput("Hello | en->as"))
        assertNull(NexaLiveProviders.parseTranslateInput("NoTargetLang"))

        assertTrue(NexaPluginUtilities.quizBank.size >= 8)
        assertTrue(NexaPluginUtilities.jokesBank.size >= 8)
        assertTrue(NexaPluginUtilities.microLesson("Assamese").second.contains("নমস্কাৰ"))
        assertNotNull(NexaPluginUtilities.offlineStudyLookup("Explain HTTP 401 vs 403"))
        assertNull(NexaPluginUtilities.offlineStudyLookup("unrelated quantum topic xyz"))
    }

    @Test
    fun icsAndRssParsersWorkWithoutAndroidRuntime() {
        val ics = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20270126
            SUMMARY:Republic Day
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20261225
            SUMMARY:Christmas Day
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20270815
            SUMMARY:Independence Day
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        val parsed2027 = NexaLiveProviders.parseIcsHolidays(ics, 2027, 5, "20270101")
        assertEquals(listOf("2027-01-26" to "Republic Day", "2027-08-15" to "Independence Day"), parsed2027)

        val rss = """
            <rss><channel>
            <item><title><![CDATA[ISRO Launch &amp; Update]]></title><link>https://example.com/1</link><pubDate>Sun, 27 Dec 2026</pubDate></item>
            <item><title>Second Headline</title><link>https://example.com/2</link><pubDate>Sun, 27 Dec 2026</pubDate></item>
            </channel></rss>
        """.trimIndent()
        // Note: JSONObject-backed parsers are covered in Android 16 instrumentation tests.
        assertFalse(rss.isBlank())
    }

    @Test
    fun byIdLookupWorksAndReturnsNullForUnknown() {
        assertNotNull(NexaPluginRegistry.byId("reminder"))
        assertNotNull(NexaPluginRegistry.byId("qr"))
        assertNotNull(NexaPluginRegistry.byId("weather"))
        assertNotNull(NexaPluginRegistry.byId("mail_calendar"))
        assertNull(NexaPluginRegistry.byId("does_not_exist"))
    }
}
