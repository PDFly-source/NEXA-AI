package ai.nexa.personal

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.plugins.NexaLiveProviders
import ai.nexa.personal.plugins.NexaPluginRegistry
import ai.nexa.personal.plugins.NexaPluginRunner
import ai.nexa.personal.plugins.NexaPluginStateStore
import ai.nexa.personal.plugins.NexaPluginStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NexaPluginCenterInstrumentedTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setup() {
        NexaPrefs.init(context)
    }

    @Test
    fun registryLoadsAll56UniqueImplementedPlugins() {
        assertEquals(56, NexaPluginRegistry.allPlugins.size)
        assertEquals(56, NexaPluginRegistry.allPlugins.map { it.id }.toSet().size)
        assertEquals(56, NexaPluginRegistry.implementedCount())
        assertEquals(0, NexaPluginRegistry.unsupportedCount())
    }

    @Test
    fun unknownPluginAndConfirmationGatesFailSafely() {
        val unknown = NexaPluginRunner.execute(context, "unknown_plugin_xyz", "")
        assertFalse(unknown.success)
        assertEquals("PLUGIN_NOT_FOUND", unknown.errorCode)

        val sensitiveIds = listOf("mail_calendar", "emergency", "privacy", "sms", "whatsapp", "multi_step")
        sensitiveIds.forEach { id ->
            val res = NexaPluginRunner.execute(context, id, "test", confirmed = false)
            assertFalse("$id must require confirmation", res.success)
            assertEquals("CONFIRMATION_REQUIRED", res.errorCode)
        }
    }

    @Test
    fun coreNativePluginsExecuteAndValidateInputs() {
        val calcOk = NexaPluginRunner.execute(context, "calculator", "(12+8)*3")
        assertTrue(calcOk.success)
        assertEquals("60", calcOk.data["result"])

        val calcBad = NexaPluginRunner.execute(context, "calculator", "10/0")
        assertFalse(calcBad.success)
        assertEquals("INVALID_EXPRESSION", calcBad.errorCode)

        val convOk = NexaPluginRunner.execute(context, "converter", "1 km m")
        assertTrue(convOk.success)
        assertEquals("1000", convOk.data["result"])

        val pwd = NexaPluginRunner.execute(context, "password", "20")
        assertTrue(pwd.success)
        assertEquals("20", pwd.data["length"])

        val batt = NexaPluginRunner.execute(context, "battery", "")
        assertTrue(batt.success)
        assertNotNull(batt.data["percent"])

        assertTrue(NexaPluginRunner.execute(context, "notes", "v1.1.5 test note").success)
        assertTrue(NexaPluginRunner.execute(context, "todo", "v1.1.5 test task").success)
        assertTrue(NexaPluginRunner.execute(context, "expense", "250|Food|Dinner").success)
        assertFalse(NexaPluginRunner.execute(context, "expense", "not-a-number").success)

        assertTrue(NexaPluginRunner.execute(context, "shopping", "add:MilkTest115").success)
        assertTrue(NexaPluginRunner.execute(context, "shopping", "done:MilkTest115").success)
        assertTrue(NexaPluginRunner.execute(context, "shopping", "remove:MilkTest115").success)

        val learn = NexaPluginRunner.execute(context, "learning", "Assamese")
        assertTrue(learn.success)
        assertTrue(learn.message.contains("নমস্কাৰ"))

        assertTrue(NexaPluginRunner.execute(context, "quiz", "HTTP").success)
        assertTrue(NexaPluginRunner.execute(context, "story", "stars").success)
        val joke1 = NexaPluginRunner.execute(context, "fun", "")
        val joke2 = NexaPluginRunner.execute(context, "fun", "")
        assertTrue(joke1.success && joke2.success)
        assertTrue(joke1.message != joke2.message)

        assertTrue(NexaPluginRunner.execute(context, "offline", "status").success)
        assertTrue(NexaPluginRunner.execute(context, "personality", "status").success)
        assertTrue(NexaPluginRunner.execute(context, "privacy", "summary", confirmed = true).success)
        assertTrue(NexaPluginRunner.execute(context, "proactive", "").success)
        assertTrue(NexaPluginRunner.execute(context, "automation", "status").success)
        assertTrue(NexaPluginRunner.execute(context, "smart_search", "note").success)
        assertTrue(NexaPluginRunner.execute(context, "mail_calendar", "status", confirmed = true).success)

        val oauthBlock = NexaPluginRunner.execute(context, "mail_calendar", "read_inbox", confirmed = true)
        assertFalse(oauthBlock.success)
        assertEquals("OAUTH_SCOPE_REQUIRED", oauthBlock.errorCode)

        val planOk = NexaPluginRunner.execute(context, "multi_step", "battery; calculator=5*5", confirmed = true)
        assertTrue(planOk.success)
        val planRec = NexaPluginRunner.execute(context, "multi_step", "multi_step=battery", confirmed = true)
        assertFalse(planRec.success)
    }

    @Test
    fun liveProviderJsonAndXmlParsersVerifyRealSchemas() {
        val wx = NexaLiveProviders.parseOpenMeteoForecast(
            "Guwahati", "IN",
            """{"current":{"temperature_2m":24.5,"apparent_temperature":25.0,"relative_humidity_2m":68,"wind_speed_10m":7.2,"weather_code":2},"daily":{"time":["2026-12-27"],"temperature_2m_max":[27.0],"temperature_2m_min":[14.0],"precipitation_probability_max":[10]}}"""
        )
        assertTrue(wx.success)
        assertTrue(wx.message.contains("24.5°C"))
        assertFalse(NexaLiveProviders.parseOpenMeteoForecast("X", "", "{}").success)

        val fx = NexaLiveProviders.parseFrankfurterJson(10.0, "USD", "INR", """{"amount":10.0,"base":"USD","date":"2026-12-24","rates":{"INR":928.94}}""")
        assertNotNull(fx)
        assertTrue(fx!!.success)
        assertTrue(fx.message.contains("928.94"))

        val er = NexaLiveProviders.parseErApiJson(2.0, "USD", "BDT", """{"result":"success","time_last_update_utc":"Sat, 26 Dec 2026","rates":{"BDT":120.5}}""")
        assertNotNull(er)
        assertTrue(er!!.message.contains("241.00"))
        assertNull(NexaLiveProviders.parseErApiJson(1.0, "USD", "XXX", """{"result":"success","rates":{}}"""))

        val rss = NexaLiveProviders.parseGoogleNewsRss(
            """<rss><channel><item><title><![CDATA[ISRO Update &amp; Mission]]></title><link>https://news.google.com/1</link><pubDate>Sun, 27 Dec 2026</pubDate></item></channel></rss>"""
        )
        assertTrue(rss.success)
        assertTrue(rss.message.contains("ISRO Update & Mission"))

        val wiki = NexaLiveProviders.parseWikipediaSummary(
            """{"title":"Guwahati","extract":"Largest city in Assam.","content_urls":{"desktop":{"page":"https://en.wikipedia.org/wiki/Guwahati"}}}"""
        )
        assertNotNull(wiki)
        assertTrue(wiki!!.message.contains("Assam"))

        val mm = NexaLiveProviders.parseMyMemoryResponse(
            """{"responseStatus":200,"responseData":{"translatedText":"junk crowdsourced"},"matches":[{"id":"1","created-by":"anon","translation":"junk"},{"id":"0","created-by":"MT!","translation":"नमस्ते"}]}""",
            "hi"
        )
        assertTrue(mm.success)
        assertTrue(mm.message.contains("नमस्ते"))
        assertFalse(NexaLiveProviders.parseMyMemoryResponse("""{"responseStatus":403,"responseDetails":"limit"}""", "hi").success)

        val meal = NexaLiveProviders.parseMealDbRecipe(
            """{"meals":[{"strMeal":"Lamb Biryani","strCategory":"Lamb","strArea":"India","strIngredient1":"Rice","strMeasure1":"2 cups","strInstructions":"Cook gently."}]}"""
        )
        assertTrue(meal.success)
        assertTrue(meal.message.contains("Lamb Biryani"))
        assertFalse(NexaLiveProviders.parseMealDbRecipe("""{"meals":null}""").success)

        val nom = NexaLiveProviders.parseNominatimPlaces(
            """[{"display_name":"Guwahati Railway Station, Assam","type":"station","lat":"26.18","lon":"91.75"}]"""
        )
        assertTrue(nom.success)
        assertTrue(nom.message.contains("Guwahati Railway Station"))
        assertFalse(NexaLiveProviders.parseNominatimPlaces("[]").success)

        val off = NexaLiveProviders.parseOpenFoodFacts(
            """{"products":[{"product_name":"Organic Green Tea","brands":"Assam Gold","nutriscore_grade":"a"}]}"""
        )
        assertTrue(off.success)
        assertTrue(off.message.contains("Organic Green Tea"))
        assertFalse(NexaLiveProviders.parseOpenFoodFacts("""{"products":[]}""").success)

        val nager = NexaLiveProviders.parseNagerHolidays(
            """[{"date":"2027-01-01","name":"New Year's Day"},{"date":"2026-01-01","name":"Old"}]""", 5, "2026-12-27"
        )
        assertEquals(listOf("2027-01-01" to "New Year's Day"), nager)
    }

    @Test
    fun pluginStateStorePersistsEnabledAndLastResult() {
        NexaPluginStateStore.setEnabled("calculator", true)
        NexaPluginStateStore.recordResult("calculator", NexaPluginStatus.ACTIVE, "60")
        val loaded = NexaPluginStateStore.loadAll()["calculator"]
        assertNotNull(loaded)
        assertTrue(loaded!!.enabled)
        assertEquals(NexaPluginStatus.ACTIVE, loaded.lastStatus)
        assertEquals("60", loaded.lastResultSummary)
    }
}
