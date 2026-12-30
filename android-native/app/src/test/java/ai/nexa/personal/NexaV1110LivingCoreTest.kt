package ai.nexa.personal

import ai.nexa.personal.ai.NexaTools
import ai.nexa.personal.core.NexaState
import ai.nexa.personal.core.NexaUnifiedCapabilityRegistry
import ai.nexa.personal.power.AssameseLanguageBridge
import ai.nexa.personal.power.MoneyGuardianEngine
import ai.nexa.personal.power.NexaDetectedLanguage
import ai.nexa.personal.power.NexaUniversalAppAgent
import ai.nexa.personal.service.NexaAlarmVoiceParser
import ai.nexa.personal.ui.NexaHomeTelemetry
import ai.nexa.personal.ui.NexaOrbLivingState
import ai.nexa.personal.ui.mapNexaStateToLivingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaV1110LivingCoreTest {

    @Test
    fun multilingualAlarmAndReminderNormalization_handlesAssameseHindiEnglish() {
        val en = NexaAlarmVoiceParser.parseClockTimeDetailed("Set alarm for 7 AM")
        assertNotNull(en)
        assertEquals(7, en!!.hour24)
        assertFalse(en.isAmbiguousAmPm)

        val hi = NexaAlarmVoiceParser.parseClockTimeDetailed("Kal subah 7 baje alarm lagao")
        assertNotNull(hi)
        assertEquals(7, hi!!.hour24)
        assertFalse(hi.isAmbiguousAmPm)

        val asRoman = NexaAlarmVoiceParser.parseClockTimeDetailed("Kali puwa 7 tat alarm logua")
        assertNotNull(asRoman)
        assertEquals(7, asRoman!!.hour24)
        assertFalse(asRoman.isAmbiguousAmPm)

        val asNight = NexaAlarmVoiceParser.parseClockTimeDetailed("আজি ৰাতি ৯ বজাত ফোন কৰিবলৈ মনত পেলাবা")
        assertNotNull(asNight)
        assertEquals(21, asNight!!.hour24)
        assertFalse(asNight.isAmbiguousAmPm)

        val asMorning = NexaAlarmVoiceParser.parseClockTimeDetailed("প্ৰতিদিনে পুৱা ৬ বজাত এলাৰ্ম দিবা")
        assertNotNull(asMorning)
        assertEquals(6, asMorning!!.hour24)
        assertFalse(asMorning.isAmbiguousAmPm)

        val asCancelNorm = NexaAlarmVoiceParser.normalizeMultilingual("৭ বজাৰ alarm cancel কৰা")
        assertTrue(asCancelNorm.contains("7"))
        assertTrue(asCancelNorm.contains("alarm"))
        assertTrue(asCancelNorm.contains("cancel"))

        val asRelHourNorm = NexaAlarmVoiceParser.normalizeMultilingual("এঘণ্টাৰ পিছত ঔষধ খাবলৈ মনত পেলাবা")
        assertTrue(asRelHourNorm.contains("1 hour"))
        assertTrue(asRelHourNorm.contains("after"))
        assertTrue(asRelHourNorm.contains("medicine"))

        val hiRelMinNorm = NexaAlarmVoiceParser.normalizeMultilingual("Ek minute baad mujhe test reminder dena")
        assertTrue(hiRelMinNorm.contains("1 minute after"))

        val repeatParsed = NexaAlarmVoiceParser.parseClockTimeDetailed("Repeat every day at 6 AM")
        assertNotNull(repeatParsed)
        assertEquals(6, repeatParsed!!.hour24)
        assertFalse(repeatParsed.isAmbiguousAmPm)
    }

    @Test
    fun clockParser_detectsAmPmAmbiguity_insteadOfGuessing() {
        val ambiguous = NexaAlarmVoiceParser.parseClockTimeDetailed("Set alarm for 7")
        assertNotNull(ambiguous)
        assertTrue(ambiguous!!.isAmbiguousAmPm)
    }

    @Test
    fun liveToolsSchema_includesReminderAndAlarmParity() {
        val names = NexaTools.names()
        assertTrue(names.contains(NexaTools.SET_ALARM))
        assertTrue(names.contains(NexaTools.CREATE_REMINDER))
        assertTrue(names.contains(NexaTools.LIST_REMINDERS))
        assertTrue(names.contains(NexaTools.CANCEL_ALARM))
        assertTrue(names.contains(NexaTools.SNOOZE_ALARM))
        assertTrue(names.contains(NexaTools.SET_TIMER))
        val cap = NexaUnifiedCapabilityRegistry.findByIdOrAlias("create_reminder")
        assertNotNull(cap)
        assertEquals("reminder_alarm_voice", cap!!.id)
    }

    @Test
    fun unifiedCapabilityRegistry_coversAll30PowersAndIdempotency() {
        val powers = NexaUnifiedCapabilityRegistry.capabilities.mapNotNull { it.powerNumber }.toSet()
        for (p in 1..30) {
            assertTrue("Missing Power $p", powers.contains(p))
        }

        val match = NexaUnifiedCapabilityRegistry.resolveIntent("Set alarm for 7 AM")
        assertEquals("reminder_alarm_voice", match.capability?.id)
        assertFalse(match.needsClarification)

        val lowConf = NexaUnifiedCapabilityRegistry.resolveIntent("   ")
        assertTrue(lowConf.needsClarification)

        NexaUnifiedCapabilityRegistry.clearDedupCacheForTest()
        assertFalse(NexaUnifiedCapabilityRegistry.isDuplicateCommand("cmd1:set_alarm:7am", 1000L))
        assertTrue(NexaUnifiedCapabilityRegistry.isDuplicateCommand("cmd1:set_alarm:7am", 2000L))
        assertFalse(NexaUnifiedCapabilityRegistry.isDuplicateCommand("cmd1:set_alarm:7am", 8000L))
    }

    @Test
    fun orbLivingStates_andGreetingMapping_areDeterministic() {
        assertEquals(NexaOrbLivingState.IDLE, mapNexaStateToLivingState(NexaState.PASSIVE_WAKE))
        assertEquals(NexaOrbLivingState.LISTENING, mapNexaStateToLivingState(NexaState.ACTIVE_LISTENING))
        assertEquals(NexaOrbLivingState.THINKING, mapNexaStateToLivingState(NexaState.THINKING_OR_EXECUTING))
        assertEquals(NexaOrbLivingState.SPEAKING, mapNexaStateToLivingState(NexaState.SPEAKING_WITH_BARGE_IN))
        assertEquals(NexaOrbLivingState.EXECUTING, mapNexaStateToLivingState(NexaState.PASSIVE_WAKE, executing = true))
        assertEquals(NexaOrbLivingState.OFFLINE, mapNexaStateToLivingState(NexaState.PASSIVE_WAKE, isOffline = true))
        assertEquals(NexaOrbLivingState.ERROR, mapNexaStateToLivingState(NexaState.PASSIVE_WAKE, isError = true))
        assertEquals(NexaOrbLivingState.SUCCESS, mapNexaStateToLivingState(NexaState.PASSIVE_WAKE, isSuccess = true))

        assertEquals("Good morning", NexaHomeTelemetry.greetingForHour(8))
        assertEquals("Good afternoon", NexaHomeTelemetry.greetingForHour(14))
        assertEquals("Good evening", NexaHomeTelemetry.greetingForHour(19))
        assertEquals("Good night", NexaHomeTelemetry.greetingForHour(23))
    }

    @Test
    fun power30AssameseBridge_andSafetyGates_workCorrectly() {
        assertEquals(NexaDetectedLanguage.ASSAMESE_SCRIPT, AssameseLanguageBridge.detectLanguage("এঘণ্টাৰ পিছত ঔষধ খাবলৈ মনত পেলাবা"))
        assertEquals(NexaDetectedLanguage.ROMAN_ASSAMESE, AssameseLanguageBridge.detectLanguage("Kali puwa 7 tat alarm logua"))
        assertEquals(NexaDetectedLanguage.HINGLISH, AssameseLanguageBridge.detectLanguage("Kal subah 7 baje alarm lagao"))
        assertEquals(NexaDetectedLanguage.ENGLISH, AssameseLanguageBridge.detectLanguage("Set alarm for 7 AM"))

        assertTrue(MoneyGuardianEngine.isSuspiciousLinkOrScam("Urgent KYC update share OTP now"))
        assertFalse(MoneyGuardianEngine.isSuspiciousLinkOrScam("Bought groceries for 250"))

        assertTrue(NexaUniversalAppAgent.findAdapter("zomato")!!.requiresPaymentStopGate)
        assertTrue(NexaUniversalAppAgent.findAdapter("flipkart")!!.requiresPaymentStopGate)
        assertTrue(NexaUniversalAppAgent.findAdapter("amazon")!!.requiresPaymentStopGate)
        assertEquals(9, NexaUniversalAppAgent.adapters.size)
    }

    @Test
    fun phase4ReminderAnnouncement_includesTitleTimeAndLanguage_andDeduplicates() {
        val item = ai.nexa.personal.service.NexaScheduledItem(
            id = "rem-1",
            kind = ai.nexa.personal.service.NexaScheduleKind.REMINDER,
            title = "Take medicine",
            hour = 9,
            minute = 0,
            triggerAtMillis = 1767000000000L
        )
        val en = ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.formatAnnouncement(item, "en-IN")
        assertTrue(en.contains("Take medicine"))
        assertTrue(en.contains("Your reminder."))
        assertTrue(en.contains("is scheduled for"))

        val asText = ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.formatAnnouncement(item, "as-IN")
        assertTrue(asText.contains("Take medicine"))
        assertTrue(asText.contains("তোমাৰ ৰিমাইণ্ডাৰ"))

        val hiText = ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.formatAnnouncement(item, "hi-IN")
        assertTrue(hiText.contains("Take medicine"))
        assertTrue(hiText.contains("आपका रिमाइंडर"))

        ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.clearDedupForTest()
        assertTrue(ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.shouldAnnounce("rem-1", 1000L, 5000L))
        assertFalse(ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.shouldAnnounce("rem-1", 1000L, 10000L))
        assertTrue(ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.shouldAnnounce("rem-1", 1000L, 25000L))
    }

    @Test
    fun phase5_upcomingReminderSelection_excludesPastDisabledCompletedCancelled_andPicksNearest() {
        val now = 1_000_000L
        val items = listOf(
            ai.nexa.personal.service.NexaScheduledItem(
                id = "past",
                kind = ai.nexa.personal.service.NexaScheduleKind.REMINDER,
                title = "Past",
                hour = 7,
                minute = 0,
                triggerAtMillis = now - 5_000L,
                enabled = true,
                status = ai.nexa.personal.service.NexaReminderStatus.ACTIVE
            ),
            ai.nexa.personal.service.NexaScheduledItem(
                id = "cancelled",
                kind = ai.nexa.personal.service.NexaScheduleKind.REMINDER,
                title = "Cancelled",
                hour = 8,
                minute = 0,
                triggerAtMillis = now + 10_000L,
                enabled = true,
                status = ai.nexa.personal.service.NexaReminderStatus.CANCELLED
            ),
            ai.nexa.personal.service.NexaScheduledItem(
                id = "disabled",
                kind = ai.nexa.personal.service.NexaScheduleKind.ALARM,
                title = "Disabled",
                hour = 8,
                minute = 5,
                triggerAtMillis = now + 15_000L,
                enabled = false,
                status = ai.nexa.personal.service.NexaReminderStatus.PAUSED
            ),
            ai.nexa.personal.service.NexaScheduledItem(
                id = "later",
                kind = ai.nexa.personal.service.NexaScheduleKind.REMINDER,
                title = "Later",
                hour = 10,
                minute = 0,
                triggerAtMillis = now + 90_000L,
                enabled = true,
                status = ai.nexa.personal.service.NexaReminderStatus.ACTIVE
            ),
            ai.nexa.personal.service.NexaScheduledItem(
                id = "nearest",
                kind = ai.nexa.personal.service.NexaScheduleKind.ALARM,
                title = "Wake up",
                hour = 9,
                minute = 0,
                triggerAtMillis = now + 30_000L,
                enabled = true,
                status = ai.nexa.personal.service.NexaReminderStatus.ACTIVE
            )
        )
        val picked = ai.nexa.personal.service.NexaAlarmStore.selectNextUpcoming(items, now)
        assertNotNull(picked)
        assertEquals("nearest", picked!!.id)
        assertEquals("Wake up", picked.title)

        assertEquals(null, ai.nexa.personal.service.NexaAlarmStore.selectNextUpcoming(emptyList(), now))
    }

    @Test
    fun phase5_taskOutcomeAndThemesAndBubbleControls_areConsistent() {
        ai.nexa.personal.core.NexaBus.reportTaskOutcome(true)
        assertEquals(ai.nexa.personal.core.NexaBus.NexaTaskOutcome.SUCCESS, ai.nexa.personal.core.NexaBus.taskOutcome.value)
        ai.nexa.personal.core.NexaBus.reportTaskOutcome(false)
        assertEquals(ai.nexa.personal.core.NexaBus.NexaTaskOutcome.FAILED, ai.nexa.personal.core.NexaBus.taskOutcome.value)
        ai.nexa.personal.core.NexaBus.clearTaskOutcome()
        assertEquals(ai.nexa.personal.core.NexaBus.NexaTaskOutcome.NONE, ai.nexa.personal.core.NexaBus.taskOutcome.value)

        // All 6 requested Appearance color families exist in NexaColorThemes
        val ids = ai.nexa.personal.ui.NexaColorThemes.all.map { it.id }.toSet()
        assertTrue(ids.contains("cosmic"))
        assertTrue(ids.contains("emerald_pulse"))
        assertTrue(ids.contains("royal_sapphire"))
        assertTrue(ids.contains("solar_flare"))
        assertTrue(ids.contains("rose_quartz"))
        assertTrue(ids.contains("champagne_luxe"))

        // Bubble 4 controls have distinct action IDs
        val actions = setOf(
            ai.nexa.personal.service.NexaBubble.ACTION_PAUSE,
            ai.nexa.personal.service.NexaBubble.ACTION_MUTE,
            ai.nexa.personal.service.NexaBubble.ACTION_STOP,
            ai.nexa.personal.service.NexaBubble.ACTION_OPEN
        )
        assertEquals(4, actions.size)
    }

    @Test
    fun stageAtoE_callShield_otpMask_57Plugins_appAgent_andEngines() {
        // Stale version fixed
        assertEquals("1.1.10", ai.nexa.personal.ai.NexaKnowledgeRegistry.APP_VERSION)

        // Call Shield
        assertEquals(ai.nexa.personal.service.CallShieldVerdict.ALLOW, ai.nexa.personal.service.NexaCallScreeningService.evaluateCall("112"))
        assertEquals(ai.nexa.personal.service.CallShieldVerdict.WARN_SILENCE, ai.nexa.personal.service.NexaCallScreeningService.evaluateCall("1401234567"))

        // Notification Brain OTP masking
        val masked = ai.nexa.personal.service.NexaNotificationListener.maskSensitiveOtp("Your OTP is 482910. Do not share.")
        assertFalse(masked.contains("482910"))

        // Unified Registry exposes 30 Powers + 57 plugins
        val allCaps = NexaUnifiedCapabilityRegistry.allCapabilities()
        assertTrue(allCaps.size >= 80)
        assertNotNull(NexaUnifiedCapabilityRegistry.findByIdOrAlias("local_info"))

        // Universal App Agent ranking & clarification
        val ranked = NexaUniversalAppAgent.rankBestValue(
            listOf(
                ai.nexa.personal.power.AppCommerceOption("Item A", "Shop A", 320.0, 40.0, 3.8),
                ai.nexa.personal.power.AppCommerceOption("Item B", "Shop B", 240.0, 20.0, 4.6)
            )
        )
        assertEquals("Item B", ranked.first().title)
        assertNotNull(NexaUniversalAppAgent.clarifyAmbiguousMatch("Drishyam", listOf("Drishyam (2013)", "Drishyam (2015)")))

        // Hand Gesture & Multi-step & Document Brain
        assertEquals("pause_session", ai.nexa.personal.power.HandGestureEngine.mapGestureToCommand(ai.nexa.personal.power.NexaHandGesture.OPEN_PALM))
        val steps = ai.nexa.personal.power.MultiStepPlannerEngine.splitSteps("Open YouTube and then play Assamese song")
        assertEquals(2, steps.size)

        ai.nexa.personal.power.DocumentBrainEngine.clearForTest()
        ai.nexa.personal.power.DocumentBrainEngine.indexDocument("d1", "NEXA Guide", "Assamese voice reminder and alarm setup")
        val hits = ai.nexa.personal.power.DocumentBrainEngine.search("Assamese alarm")
        assertEquals(1, hits.size)
        assertEquals("NEXA Guide", hits.first().title)

        // Hand Gesture 21-landmark classifier + cooldown
        val palm = ai.nexa.personal.power.HandGestureEngine.classifyLandmarks(
            wristY = 0.90f,
            thumbTipX = 0.20f, thumbTipY = 0.60f,
            indexTipX = 0.40f, indexTipY = 0.20f, indexPipY = 0.45f,
            middleTipY = 0.18f, middlePipY = 0.45f,
            ringTipY = 0.22f, ringPipY = 0.46f,
            pinkyTipY = 0.26f, pinkyPipY = 0.48f
        )
        assertEquals(ai.nexa.personal.power.NexaHandGesture.OPEN_PALM, palm)

        val pinch = ai.nexa.personal.power.HandGestureEngine.classifyLandmarks(
            wristY = 0.90f,
            thumbTipX = 0.41f, thumbTipY = 0.35f,
            indexTipX = 0.42f, indexTipY = 0.36f, indexPipY = 0.45f,
            middleTipY = 0.60f, middlePipY = 0.45f,
            ringTipY = 0.62f, ringPipY = 0.46f,
            pinkyTipY = 0.64f, pinkyPipY = 0.48f
        )
        assertEquals(ai.nexa.personal.power.NexaHandGesture.PINCH, pinch)

        ai.nexa.personal.power.HandGestureEngine.resetCooldownForTest()
        assertTrue(ai.nexa.personal.power.HandGestureEngine.shouldTriggerWithCooldown(10_000L))
        assertFalse(ai.nexa.personal.power.HandGestureEngine.shouldTriggerWithCooldown(10_500L))
        assertTrue(ai.nexa.personal.power.HandGestureEngine.shouldTriggerWithCooldown(12_000L))

        // Universal App Agent sensitive gate & screen commerce parser
        assertNotNull(NexaUniversalAppAgent.detectSensitiveGate("Total ₹340. Proceed to Pay now"))
        assertNotNull(NexaUniversalAppAgent.detectSensitiveGate("Please enter OTP to continue"))
        assertEquals(null, NexaUniversalAppAgent.detectSensitiveGate("Chicken Roll ₹180 4.5★ 25 mins"))
        val parsed = NexaUniversalAppAgent.parseCommerceOptionsFromScreen("Chicken Roll\n₹180\n4.5★")
        assertEquals(1, parsed.size)
        assertEquals(180.0, parsed.first().priceInr, 0.01)

        // Comma price + delivery fee + unrated (null instead of 4.0 guess)
        val parsedComma = NexaUniversalAppAgent.parseCommerceOptionsFromScreen("Royal Biryani\n₹1,299\nDelivery ₹40\nUnrated")
        assertEquals(1, parsedComma.size)
        assertEquals(1299.0, parsedComma.first().priceInr, 0.01)
        assertEquals(40.0, parsedComma.first().deliveryFeeInr, 0.01)
        assertEquals(1339.0, parsedComma.first().deliveredTotal, 0.01)
        assertEquals(null, parsedComma.first().rating)

        // Variant clarification & target screen readiness
        assertNotNull(NexaUniversalAppAgent.needsVariantClarification("flipkart", "men shirt"))
        assertEquals(null, NexaUniversalAppAgent.needsVariantClarification("flipkart", "black men shirt XL"))
        assertFalse(NexaUniversalAppAgent.isTargetScreenReady("ai.nexa.personal", "ai.nexa.personal", "Home"))
        assertTrue(NexaUniversalAppAgent.isTargetScreenReady("com.application.zomato", "ai.nexa.personal", "Chicken Roll ₹180", "com.application.zomato"))

        // Motion-based swipe (requires real delta, not static pose)
        ai.nexa.personal.power.HandGestureEngine.resetCooldownForTest()
        assertEquals(null, ai.nexa.personal.power.HandGestureEngine.detectMotionSwipe(0.30f, 1000L))
        assertEquals(null, ai.nexa.personal.power.HandGestureEngine.detectMotionSwipe(0.32f, 1200L))
        assertEquals(ai.nexa.personal.power.NexaHandGesture.SWIPE_NEXT, ai.nexa.personal.power.HandGestureEngine.detectMotionSwipe(0.50f, 1350L))
    }

    @Test
    fun googleSearchDeterministicRouteAssamese() {
        assertTrue(ai.nexa.personal.ai.NexaRouter.isGoogleSearchCommand("Google-t aji ki ki news aisi search kori diba"))
    }

    @Test
    fun googleSearchDeterministicRouteHindi() {
        assertTrue(ai.nexa.personal.ai.NexaRouter.isGoogleSearchCommand("Google me aaj ki news search karo"))
    }

    @Test
    fun googleSearchDeterministicRouteEnglish() {
        assertTrue(ai.nexa.personal.ai.NexaRouter.isGoogleSearchCommand("Search today's news on Google"))
    }

    @Test
    fun googleSearchExcludesGooglePayAndMaps() {
        assertFalse(ai.nexa.personal.ai.NexaRouter.isGoogleSearchCommand("Open Google Pay"))
        assertFalse(ai.nexa.personal.ai.NexaRouter.isGoogleSearchCommand("Search Guwahati on Google Maps"))
    }

    @Test
    fun googleSearchQueryExtractionAssameseNews() {
        val parsed = NexaUniversalAppAgent.extractGoogleSearchQuery("Google-t aji ki ki news aisi search kori diba")
        assertEquals("today news", parsed.query)
        assertTrue(parsed.isNews)
        assertTrue(parsed.searchUrl.contains("tbm=nws"))
        assertTrue(parsed.searchUrl.contains("today+news"))
    }

    @Test
    fun googleSearchQueryExtractionHindiNews() {
        val parsed = NexaUniversalAppAgent.extractGoogleSearchQuery("Google me aaj ki news search karo")
        assertEquals("today news", parsed.query)
        assertTrue(parsed.isNews)
        assertTrue(parsed.searchUrl.contains("tbm=nws"))
    }

    @Test
    fun googleSearchQueryExtractionEnglishAndNonNews() {
        val newsParsed = NexaUniversalAppAgent.extractGoogleSearchQuery("Search today's news on Google")
        assertEquals("today news", newsParsed.query)
        assertTrue(newsParsed.isNews)
        assertTrue(newsParsed.searchUrl.contains("tbm=nws"))

        val weatherParsed = NexaUniversalAppAgent.extractGoogleSearchQuery("Google-t Guwahati weather bisara")
        assertEquals("guwahati weather", weatherParsed.query)
        assertFalse(weatherParsed.isNews)
        assertFalse(weatherParsed.searchUrl.contains("tbm=nws"))
    }

    @Test
    fun googleSearchRouteTraceRecorded() {
        val trace = NexaUniversalAppAgent.recordRouteTrace(
            capability = "google_news_search",
            rawInput = "Google-t aji ki ki news aisi search kori diba",
            extractedQuery = "today news",
            isNews = true,
            targetUrl = "https://www.google.com/search?q=today+news&tbm=nws",
            launchedIntent = "android.intent.action.VIEW:com.google.android.googlequicksearchbox"
        )
        assertEquals("google_news_search", trace.capability)
        assertEquals("today news", trace.extractedQuery)
        assertEquals(trace, NexaUniversalAppAgent.lastRouteTrace)
    }

    @Test
    fun googleSearchFallbackPackagesOrdered() {
        assertEquals(
            listOf("com.google.android.googlequicksearchbox", "com.android.chrome"),
            NexaUniversalAppAgent.googleFallbackPackages
        )
    }

    @Test
    fun googleSearchForegroundVerification() {
        assertTrue(NexaUniversalAppAgent.isGoogleSearchForeground("com.google.android.googlequicksearchbox"))
        assertTrue(NexaUniversalAppAgent.isGoogleSearchForeground("com.android.chrome"))
        assertTrue(NexaUniversalAppAgent.isGoogleSearchForeground("com.sec.android.app.sbrowser"))
        assertFalse(NexaUniversalAppAgent.isGoogleSearchForeground("ai.nexa.personal"))
        assertFalse(NexaUniversalAppAgent.isGoogleSearchForeground(""))
        assertFalse(
            NexaUniversalAppAgent.isTargetScreenReady(
                activePkg = "ai.nexa.personal",
                selfPkg = "ai.nexa.personal",
                screenText = "Google news",
                expectedPkg = "com.google.android.googlequicksearchbox"
            )
        )
        assertTrue(
            NexaUniversalAppAgent.isTargetScreenReady(
                activePkg = "com.android.chrome",
                selfPkg = "ai.nexa.personal",
                screenText = "Top headlines from today's Google News search",
                expectedPkg = "com.google.android.googlequicksearchbox"
            )
        )
    }
}
