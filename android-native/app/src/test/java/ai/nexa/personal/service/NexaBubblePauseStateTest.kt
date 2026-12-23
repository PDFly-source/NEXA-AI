package ai.nexa.personal.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure state contract for the Bubble's owner-requested pause flag. */
class NexaBubblePauseStateTest {
    @Test fun defaultsToNotPaused() {
        assertFalse(BubblePauseState.initial(false))
    }

    @Test fun restoresPersistedPauseAfterServiceRecreation() {
        assertTrue(BubblePauseState.initial(true))
    }

    @Test fun pauseAndResumeAreOppositeTransitions() {
        assertTrue(BubblePauseState.next(false))
        assertFalse(BubblePauseState.next(true))
    }

    @Test fun pausedServiceRejectsMicrophoneActions() {
        assertFalse(BubblePauseState.allowsMicrophoneAction(paused = true))
        assertTrue(BubblePauseState.allowsMicrophoneAction(paused = false))
    }
}
