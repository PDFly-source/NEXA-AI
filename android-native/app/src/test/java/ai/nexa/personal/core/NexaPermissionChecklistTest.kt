package ai.nexa.personal.core

import org.junit.Assert.assertEquals
import org.junit.Test

class NexaPermissionChecklistTest {
    @Test fun selfTestMatchesAllThirteenHtmlPermissionRowsInOrder() {
        val expected = listOf(
            "Display over other apps",
            "Accessibility",
            "Microphone",
            "Notifications",
            "Battery unrestricted",
            "Notification access",
            "Phone",
            "Call log",
            "Contacts",
            "SMS",
            "Camera",
            "Alarms & reminders",
            "Do Not Disturb access"
        )
        assertEquals(expected, NexaPerms.items().map { it.label })
        assertEquals(13, NexaPerms.items().map { it.id }.distinct().size)
    }
}
