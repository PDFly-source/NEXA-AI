package ai.nexa.personal

import ai.nexa.personal.ai.NexaRouter
import ai.nexa.personal.core.NexaState
import ai.nexa.personal.power.MissionStatus
import ai.nexa.personal.power.NexaCalendarEvent
import ai.nexa.personal.power.NexaMission
import ai.nexa.personal.power.NexaWeatherSnapshot
import ai.nexa.personal.service.NexaNotificationListener
import ai.nexa.personal.service.NexaScheduleKind
import ai.nexa.personal.service.NexaScheduledItem
import ai.nexa.personal.ui.BriefingPageKind
import ai.nexa.personal.ui.NexaCommandCenterLogic
import ai.nexa.personal.ui.NexaOrbLivingState
import ai.nexa.personal.ui.QuickActionPillId
import ai.nexa.personal.ui.mapNexaStateToLivingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaLivingCommandCenterTest {

    @Test
    fun livingGreetingSupportsAssameseHindiEnglishAndLowBattery() {
        val asMorning = NexaCommandCenterLogic.buildLivingGreeting("as", 8, batteryPct = 85)
        assertEquals("সুপ্ৰভাত", asMorning.headline)

        val hiEvening = NexaCommandCenterLogic.buildLivingGreeting("hi", 18, batteryPct = 60)
        assertEquals("शुभ संध्या", hiEvening.headline)

        val enLowBat = NexaCommandCenterLogic.buildLivingGreeting("en", 10, batteryPct = 12, isCharging = false)
        assertEquals("Good morning", enLowBat.headline)
        assertTrue(enLowBat.contextLine.contains("12%"))
    }

    @Test
    fun briefingPagesNeverFabricateDataWhenStoresEmpty() {
        val pages = NexaCommandCenterLogic.buildBriefingPagesFromData(
            weather = null,
            nextReminder = null,
            nextCalendarEvent = null,
            calendarGranted = false,
            activeMission = null,
            memoryCount = 0,
            latestMemoryPreview = null,
            routinesCount = 18,
            batteryPct = -1,
            isCharging = false
        )
        assertEquals(5, pages.size)
        val nextEvent = pages.first { it.kind == BriefingPageKind.NEXT_EVENT }
        assertFalse(nextEvent.isRealData)
        assertTrue(nextEvent.headline.contains("permission", ignoreCase = true))

        val memory = pages.first { it.kind == BriefingPageKind.MEMORY }
        assertFalse(memory.isRealData)
        assertTrue(memory.headline.contains("No saved memories"))
    }

    @Test
    fun briefingPagesUseRealWeatherEventMissionAndMemory() {
        val weather = NexaWeatherSnapshot(
            city = "Guwahati",
            temperatureC = 24.0,
            condition = "Clear",
            windKmh = 8.0,
            humidityPct = 60,
            tomorrowRainProbPct = 20,
            updatedAtMillis = 1_700_000_000_000L,
            isCached = true,
            feelsLikeC = 25.0,
            weatherCode = 0,
            todayRainProbPct = 10,
            sunrise = "06:00",
            sunset = "17:00"
        )
        val mission = NexaMission(
            id = "m1",
            goal = "Prepare morning brief",
            steps = listOf("Check weather", "Check reminders"),
            completedSteps = 1,
            status = MissionStatus.ACTIVE
        )
        val pages = NexaCommandCenterLogic.buildBriefingPagesFromData(
            weather = weather,
            nextReminder = null,
            nextCalendarEvent = NexaCalendarEvent(1L, 1L, "Work", "user@example.com", true, "Standup", 1000L, 2000L),
            calendarGranted = true,
            activeMission = mission,
            memoryCount = 2,
            latestMemoryPreview = "tea: ginger tea",
            routinesCount = 18,
            batteryPct = 78,
            isCharging = false
        )
        val briefing = pages.first { it.kind == BriefingPageKind.BRIEFING }
        assertTrue(briefing.isRealData)
        assertTrue(briefing.headline.contains("Guwahati"))
        assertEquals("Offline cache", briefing.badge)

        val event = pages.first { it.kind == BriefingPageKind.NEXT_EVENT }
        assertTrue(event.isRealData)
        assertEquals("Standup", event.headline)

        val missionCard = pages.first { it.kind == BriefingPageKind.MISSION }
        assertTrue(missionCard.isRealData)
        assertTrue(missionCard.detail.contains("1/2"))
    }

    @Test
    fun suggestionChipsAreCappedAtThreeAndContextAware() {
        val morning = NexaCommandCenterLogic.buildContextSuggestionChips(8, 80, false)
        assertEquals(3, morning.size)
        assertTrue(morning.any { it.label.contains("Ajir news") })

        val night = NexaCommandCenterLogic.buildContextSuggestionChips(22, 70, false)
        assertEquals(3, night.size)
        assertTrue(night.any { it.label.contains("Good night") })

        val lowBat = NexaCommandCenterLogic.buildContextSuggestionChips(14, 15, false)
        assertEquals(3, lowBat.size)
        assertTrue(lowBat.any { it.label.contains("Battery saver") })
    }

    @Test
    fun quickActionPillsSupportFivePillsAndPersistentReorder() {
        val defaults = NexaCommandCenterLogic.defaultQuickActionOrder()
        assertEquals(5, defaults.size)
        val reordered = NexaCommandCenterLogic.moveQuickActionPill(defaults, 3, 0)
        assertEquals(QuickActionPillId.TOOLS, reordered[0])
        val serialized = NexaCommandCenterLogic.serializeQuickActionOrder(reordered)
        val parsed = NexaCommandCenterLogic.parseQuickActionOrder(serialized)
        assertEquals(reordered, parsed)
    }

    @Test
    fun heyNexaStatusIsTruthfulAcrossAllStates() {
        val noMic = NexaCommandCenterLogic.evaluateHeyNexaStatus(
            micGranted = false, wakeRunning = true, heyNexaEnabled = true, wakeModelReady = true, batteryRestricted = false
        )
        assertFalse(noMic.isListening)
        assertTrue(noMic.isWarning)

        val listening = NexaCommandCenterLogic.evaluateHeyNexaStatus(
            micGranted = true, wakeRunning = true, heyNexaEnabled = true, wakeModelReady = true, batteryRestricted = false
        )
        assertTrue(listening.isListening)
        assertEquals("Hey NEXA listening", listening.label)

        val off = NexaCommandCenterLogic.evaluateHeyNexaStatus(
            micGranted = true, wakeRunning = false, heyNexaEnabled = false, wakeModelReady = true, batteryRestricted = false
        )
        assertFalse(off.isListening)
        assertEquals("Hey NEXA off · Tap to turn on", off.label)

        val restricted = NexaCommandCenterLogic.evaluateHeyNexaStatus(
            micGranted = true, wakeRunning = false, heyNexaEnabled = true, wakeModelReady = true, batteryRestricted = true
        )
        assertTrue(restricted.isWarning)
        assertTrue(restricted.label.contains("Background restricted"))
    }

    @Test
    fun dayTimelineOrdersRemindersEventsAndNowMarker() {
        val rem = NexaScheduledItem("r1", NexaScheduleKind.REMINDER, "Medicine", 9, 0, 1_000L)
        val ev = NexaCalendarEvent(1L, 1L, "Personal", "a@b.c", false, "Doctor", 3_000L, 4_000L)
        val tl = NexaCommandCenterLogic.buildDayTimelineFromData(listOf(rem), listOf(ev), nowMillis = 2_000L)
        assertEquals(3, tl.size)
        assertEquals("Medicine", tl[0].title)
        assertTrue(tl[1].isNowMarker)
        assertEquals("Doctor", tl[2].title)
    }

    @Test
    fun orbMapsAllLivingStatesIncludingAlertAndOnline() {
        assertEquals(NexaOrbLivingState.ALERT, mapNexaStateToLivingState(NexaState.PASSIVE_WAKE, isAlert = true))
        assertEquals(NexaOrbLivingState.ONLINE, mapNexaStateToLivingState(NexaState.PASSIVE_WAKE, isOnline = true))
        assertEquals(NexaOrbLivingState.OFFLINE, mapNexaStateToLivingState(NexaState.PASSIVE_WAKE, isOffline = true))
    }

    @Test
    fun multilingualHomeVoiceCommandsClassifyDeterministically() {
        assertEquals("weather", NexaRouter.classifyHomeCommandIntent("NEXA, ajir weather kowa"))
        assertEquals("day_plan", NexaRouter.classifyHomeCommandIntent("Mor dinor plan kowa"))
        assertEquals("alarm_or_reminder", NexaRouter.classifyHomeCommandIntent("Kali 7 tat alarm laga"))
        assertEquals("hey_nexa_on", NexaRouter.classifyHomeCommandIntent("Hey NEXA on kora"))
        assertEquals("open_vision", NexaRouter.classifyHomeCommandIntent("Vision khula"))
        assertEquals("open_type", NexaRouter.classifyHomeCommandIntent("Type korim"))
        assertEquals("google_search", NexaRouter.classifyHomeCommandIntent("Aaj ka news kya hai, Google pe search kar do"))
        assertEquals("day_plan", NexaRouter.classifyHomeCommandIntent("Mera aaj ka plan batao"))
        assertEquals("battery_status", NexaRouter.classifyHomeCommandIntent("Battery kitni hai?"))
        assertEquals("calendar_or_reminder", NexaRouter.classifyHomeCommandIntent("What's my next reminder?"))
        assertEquals("routine", NexaRouter.classifyHomeCommandIntent("Start good night routine"))
        assertEquals("blocked_calls", NexaRouter.classifyHomeCommandIntent("Show today's blocked calls"))
    }

    @Test
    fun guardianOtpMaskingHidesSensitiveCodes() {
        val masked = NexaNotificationListener.maskSensitiveOtp("Your OTP is 482910 for login")
        assertFalse(masked.contains("482910"))
    }

    @Test
    fun greetingUsesReminderAndBatteryWithoutWeatherDuplication() {
        val greeting = NexaCommandCenterLogic.buildLivingGreeting(
            languageCode = "en",
            hour24 = 17,
            batteryPct = 56,
            isCharging = false,
            activeRemindersCount = 2
        )
        assertEquals("Good evening", greeting.headline)
        assertEquals("2 reminders today · Battery 56%", greeting.contextLine)
    }

    @Test
    fun suggestionCardHasSingleOfferAndMatchingButton() {
        val pages = NexaCommandCenterLogic.buildBriefingPagesFromData(
            weather = null,
            nextReminder = null,
            nextCalendarEvent = null,
            calendarGranted = true,
            activeMission = null,
            memoryCount = 0,
            latestMemoryPreview = null,
            routinesCount = 18,
            batteryPct = 56,
            isCharging = false
        )
        val suggestion = pages.first { it.kind == BriefingPageKind.SUGGESTION }
        assertEquals("Try Live Vision", suggestion.headline)
        assertEquals("Open Vision", suggestion.actionLabel)
        assertEquals("open_vision", suggestion.actionCommand)
        assertEquals("", suggestion.badge)
    }

    @Test
    fun weatherEmojiRespectsTimeOfDay() {
        assertEquals("☀️", ai.nexa.personal.power.NexaWeatherEngine.weatherCodeToEmoji(0, 12))
        assertEquals("🌆", ai.nexa.personal.power.NexaWeatherEngine.weatherCodeToEmoji(0, 17))
        assertEquals("🌙", ai.nexa.personal.power.NexaWeatherEngine.weatherCodeToEmoji(0, 22))
    }

    @Test
    fun nonDuplicateProactiveCardsExcludeBriefingSummary() {
        val pages = NexaCommandCenterLogic.buildBriefingPagesFromData(
            weather = null,
            nextReminder = null,
            nextCalendarEvent = null,
            calendarGranted = true,
            activeMission = null,
            memoryCount = 0,
            latestMemoryPreview = null,
            routinesCount = 18,
            batteryPct = 47,
            isCharging = false
        ).filter { it.kind != BriefingPageKind.BRIEFING }
        assertEquals(4, pages.size)
        assertFalse(pages.any { it.kind == BriefingPageKind.BRIEFING })
    }

    @Test
    fun homeCarouselPagesRotateCleanlyWithoutPermissionErrors() {
        val pages = NexaCommandCenterLogic.buildHomeCarouselPages(
            weather = null,
            nextReminder = null,
            nextCalendarEvent = null,
            activeMission = null,
            routinesCount = 18,
            batteryPct = 40,
            isCharging = false
        )
        assertEquals(5, pages.size)
        assertFalse(pages.any { it.headline.contains("permission", ignoreCase = true) })
        assertEquals("No upcoming reminders", pages[0].headline)
    }

    @Test
    fun waveformModesAndBarHeightsCoverAllNineStates() {
        assertEquals(
            NexaCommandCenterLogic.NexaWaveformMode.MUTED,
            NexaCommandCenterLogic.resolveWaveformMode(NexaState.ACTIVE_LISTENING, muted = true, isError = false, isSuccess = false, isCharging = false)
        )
        assertEquals(
            NexaCommandCenterLogic.NexaWaveformMode.ERROR,
            NexaCommandCenterLogic.resolveWaveformMode(NexaState.PASSIVE_WAKE, muted = false, isError = true, isSuccess = false, isCharging = false)
        )
        assertEquals(
            NexaCommandCenterLogic.NexaWaveformMode.SUCCESS,
            NexaCommandCenterLogic.resolveWaveformMode(NexaState.PASSIVE_WAKE, muted = false, isError = false, isSuccess = true, isCharging = false)
        )
        assertEquals(
            NexaCommandCenterLogic.NexaWaveformMode.WAKE_PULSE,
            NexaCommandCenterLogic.resolveWaveformMode(NexaState.WAKE_DETECTED, muted = false, isError = false, isSuccess = false, isCharging = false)
        )
        assertEquals(
            NexaCommandCenterLogic.NexaWaveformMode.LISTENING,
            NexaCommandCenterLogic.resolveWaveformMode(NexaState.ACTIVE_LISTENING, muted = false, isError = false, isSuccess = false, isCharging = false)
        )
        assertEquals(
            NexaCommandCenterLogic.NexaWaveformMode.THINKING,
            NexaCommandCenterLogic.resolveWaveformMode(NexaState.THINKING_OR_EXECUTING, muted = false, isError = false, isSuccess = false, isCharging = false)
        )
        assertEquals(
            NexaCommandCenterLogic.NexaWaveformMode.SPEAKING,
            NexaCommandCenterLogic.resolveWaveformMode(NexaState.SPEAKING_WITH_BARGE_IN, muted = false, isError = false, isSuccess = false, isCharging = false)
        )
        assertEquals(
            NexaCommandCenterLogic.NexaWaveformMode.CHARGING_IDLE,
            NexaCommandCenterLogic.resolveWaveformMode(NexaState.PASSIVE_WAKE, muted = false, isError = false, isSuccess = false, isCharging = true)
        )
        assertEquals(
            NexaCommandCenterLogic.NexaWaveformMode.IDLE_BREATHING,
            NexaCommandCenterLogic.resolveWaveformMode(NexaState.PASSIVE_WAKE, muted = false, isError = false, isSuccess = false, isCharging = false)
        )

        val mutedH = NexaCommandCenterLogic.computeWaveformBarFactor(
            NexaCommandCenterLogic.NexaWaveformMode.MUTED, 24, 48, 1.2f, 0.9f, reducedMotion = false
        )
        assertEquals(0.14f, mutedH, 0.001f)

        val quietListen = NexaCommandCenterLogic.computeWaveformBarFactor(
            NexaCommandCenterLogic.NexaWaveformMode.LISTENING, 24, 48, 1.2f, 0.05f, reducedMotion = false
        )
        val loudListen = NexaCommandCenterLogic.computeWaveformBarFactor(
            NexaCommandCenterLogic.NexaWaveformMode.LISTENING, 24, 48, 1.2f, 0.95f, reducedMotion = false
        )
        assertTrue(loudListen > quietListen)

        val reducedA = NexaCommandCenterLogic.computeWaveformBarFactor(
            NexaCommandCenterLogic.NexaWaveformMode.IDLE_BREATHING, 24, 48, 0.3f, 0f, reducedMotion = true
        )
        val reducedB = NexaCommandCenterLogic.computeWaveformBarFactor(
            NexaCommandCenterLogic.NexaWaveformMode.IDLE_BREATHING, 24, 48, 2.7f, 0f, reducedMotion = true
        )
        assertEquals(reducedA, reducedB, 0.0001f)
    }
}
