package ai.nexa.personal.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnboardingFlowLogicTest {
    @Test
    fun fiveOnboardingScreensAdvanceAndNavigateBackInOrder() {
        assertEquals(5, OnboardingFlowLogic.TOTAL_PAGES)
        assertEquals(0, OnboardingFlowLogic.STEP_WELCOME)
        assertEquals(1, OnboardingFlowLogic.STEP_FEATURES)
        assertEquals(2, OnboardingFlowLogic.STEP_PRIVACY)
        assertEquals(3, OnboardingFlowLogic.STEP_PERMISSIONS)
        assertEquals(4, OnboardingFlowLogic.STEP_AUTH)

        assertEquals(OnboardingFlowLogic.STEP_FEATURES, OnboardingFlowLogic.nextStep(OnboardingFlowLogic.STEP_WELCOME))
        assertEquals(OnboardingFlowLogic.STEP_PRIVACY, OnboardingFlowLogic.nextStep(OnboardingFlowLogic.STEP_FEATURES))
        assertEquals(OnboardingFlowLogic.STEP_PERMISSIONS, OnboardingFlowLogic.nextStep(OnboardingFlowLogic.STEP_PRIVACY))
        assertEquals(OnboardingFlowLogic.STEP_AUTH, OnboardingFlowLogic.nextStep(OnboardingFlowLogic.STEP_PERMISSIONS))
        assertEquals(OnboardingFlowLogic.STEP_AUTH, OnboardingFlowLogic.nextStep(OnboardingFlowLogic.STEP_AUTH))

        assertEquals(OnboardingFlowLogic.STEP_PERMISSIONS, OnboardingFlowLogic.previousStep(OnboardingFlowLogic.STEP_AUTH))
        assertEquals(OnboardingFlowLogic.STEP_PRIVACY, OnboardingFlowLogic.previousStep(OnboardingFlowLogic.STEP_PERMISSIONS))
        assertEquals(OnboardingFlowLogic.STEP_FEATURES, OnboardingFlowLogic.previousStep(OnboardingFlowLogic.STEP_PRIVACY))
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
