package ai.nexa.personal.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnboardingFlowLogicTest {
    @Test
    fun threeOnboardingScreensAdvanceAndNavigateBackInOrder() {
        assertEquals(OnboardingFlowLogic.STEP_FEATURES, OnboardingFlowLogic.nextStep(OnboardingFlowLogic.STEP_WELCOME))
        assertEquals(OnboardingFlowLogic.STEP_PERMISSIONS, OnboardingFlowLogic.nextStep(OnboardingFlowLogic.STEP_FEATURES))
        assertEquals(OnboardingFlowLogic.STEP_AUTH, OnboardingFlowLogic.nextStep(OnboardingFlowLogic.STEP_PERMISSIONS))
        assertEquals(OnboardingFlowLogic.STEP_AUTH, OnboardingFlowLogic.nextStep(OnboardingFlowLogic.STEP_AUTH))

        assertEquals(OnboardingFlowLogic.STEP_PERMISSIONS, OnboardingFlowLogic.previousStep(OnboardingFlowLogic.STEP_AUTH))
        assertEquals(OnboardingFlowLogic.STEP_FEATURES, OnboardingFlowLogic.previousStep(OnboardingFlowLogic.STEP_PERMISSIONS))
        assertEquals(OnboardingFlowLogic.STEP_WELCOME, OnboardingFlowLogic.previousStep(OnboardingFlowLogic.STEP_FEATURES))
        assertEquals(OnboardingFlowLogic.STEP_WELCOME, OnboardingFlowLogic.previousStep(OnboardingFlowLogic.STEP_WELCOME))
    }

    @Test
    fun permissionsStepRoutesToAuthOnlyWhenFirebaseReadyAndSignedOut() {
        assertEquals(
            OnboardingFlowLogic.STEP_AUTH,
            OnboardingFlowLogic.resolveAfterPermissions(firebaseReady = true, isSignedIn = false)
        )
        assertNull(OnboardingFlowLogic.resolveAfterPermissions(firebaseReady = true, isSignedIn = true))
        assertNull(OnboardingFlowLogic.resolveAfterPermissions(firebaseReady = false, isSignedIn = false))
    }
}
