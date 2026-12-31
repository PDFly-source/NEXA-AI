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
            latitude = 26.14,
            longitude = 91.73,
            temperatureC = 24.0,
            feelsLikeC = 25.0,
            condition = "Clear",
            weatherCode = 0,
            todayRainProbPct = 10,
            tomorrowRainProbPct = 20,
            humidityPct = 60,
            windKmh = 8.0,
            sunrise = "06:00",
            sunset = "17:00",
            updatedAtMillis = 1_700_000_000_000L,
            isCached = true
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
}
