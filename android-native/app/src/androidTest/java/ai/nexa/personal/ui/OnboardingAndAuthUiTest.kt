package ai.nexa.personal.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnboardingAndAuthUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun allFiveHtmlScreensRenderAndNavigateWithNextAndBack() {
        composeRule.setContent {
            OnboardingScreen(
                accent = Color(0xFF22D3EE),
                secondaryAccent = Color(0xFF8B5CF6),
                initialStep = 0,
                onFinished = {}
            )
        }

        // Screen 1: Meet NEXA
        composeRule.onNodeWithText("Meet NEXA").assertIsDisplayed()
        composeRule.onNodeWithText("Next").performClick()

        // Screen 2: What NEXA can do
        composeRule.onNodeWithText("What NEXA can do").assertIsDisplayed()
        composeRule.onNodeWithText("Local Brain & Encrypted Memory").assertIsDisplayed()
        composeRule.onNodeWithText("Next").performClick()

        // Screen 3: Privacy & Safety
        composeRule.onNodeWithText("Privacy & Safety").assertIsDisplayed()
        composeRule.onNodeWithText("Next").performClick()

        // Screen 4: Permissions & Setup
        composeRule.onNodeWithText("Permissions & Setup").assertIsDisplayed()
        composeRule.onNodeWithText("Microphone").assertIsDisplayed()
        composeRule.onNodeWithText("Camera").assertIsDisplayed()

        // Back navigation to Screen 3 & Screen 2
        composeRule.onNodeWithText("‹ Back").performClick()
        composeRule.onNodeWithText("Privacy & Safety").assertIsDisplayed()
        composeRule.onNodeWithText("‹ Back").performClick()
        composeRule.onNodeWithText("What NEXA can do").assertIsDisplayed()

        // Forward to Screen 4 and Get Started -> Screen 5 Sign in to NEXA ONE
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Get Started").performClick()
        composeRule.onNodeWithText("Sign in to NEXA ONE").assertIsDisplayed()
        composeRule.onNodeWithText("Continue with Google").assertIsDisplayed()
        composeRule.onNodeWithText("Continue with Email").assertIsDisplayed()

        // Back to setup from Auth
        composeRule.onNodeWithText("‹ Back to setup").performClick()
        composeRule.onNodeWithText("Permissions & Setup").assertIsDisplayed()
    }

    @Test
    fun onboardingSupportsHorizontalSwipeLeftAndSwipeRight() {
        composeRule.setContent {
            OnboardingScreen(
                accent = Color(0xFF22D3EE),
                secondaryAccent = Color(0xFF8B5CF6),
                initialStep = 0,
                onFinished = {}
            )
        }

        // Screen 1 -> swipeLeft -> Screen 2
        composeRule.onNodeWithText("Meet NEXA").assertIsDisplayed()
        composeRule.onRoot().performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("What NEXA can do").assertIsDisplayed()

        // Screen 2 -> swipeLeft -> Screen 3
        composeRule.onRoot().performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Privacy & Safety").assertIsDisplayed()

        // Screen 3 -> swipeLeft -> Screen 4
        composeRule.onRoot().performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Permissions & Setup").assertIsDisplayed()

        // Screen 4 -> swipeRight -> Screen 3 -> Screen 2 -> Screen 1
        composeRule.onRoot().performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Privacy & Safety").assertIsDisplayed()

        composeRule.onRoot().performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("What NEXA can do").assertIsDisplayed()

        composeRule.onRoot().performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Meet NEXA").assertIsDisplayed()
    }

    @Test
    fun settingsSignOutRedirectsToSignInScreenNotLocalAccount() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        ai.nexa.personal.core.NexaPrefs.init(context)
        ai.nexa.personal.auth.NexaAuthManager.setTestAuthState(
            ai.nexa.personal.auth.NexaAuthState(
                isSignedIn = true,
                provider = ai.nexa.personal.auth.AuthProviderKind.GOOGLE,
                uid = "test-uid-google",
                email = "xbooom9@gmail.com",
                displayName = "Test User"
            )
        )

        var showSettings by androidx.compose.runtime.mutableStateOf(true)
        var showSignIn by androidx.compose.runtime.mutableStateOf(false)
        val signInReached = java.util.concurrent.atomic.AtomicBoolean(false)

        composeRule.setContent {
            if (showSignIn) {
                OnboardingScreen(
                    accent = Color(0xFF22D3EE),
                    secondaryAccent = Color(0xFF8B5CF6),
                    initialStep = OnboardingFlowLogic.STEP_AUTH,
                    onFinished = {}
                )
            } else if (showSettings) {
                ProfileSettingsScreen(
                    onBack = { showSettings = false },
                    onClose = { showSettings = false },
                    onRunAgain = {},
                    onFeedback = {},
                    onSavedMemory = {},
                    onReminders = {},
                    onSignIn = {
                        showSettings = false
                        showSignIn = true
                        signInReached.set(true)
                    },
                    onSignOutSuccess = {
                        showSettings = false
                        showSignIn = true
                        signInReached.set(true)
                    }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("xbooom9@gmail.com").assertIsDisplayed()
        composeRule.onNodeWithText("↪ Sign out").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { signInReached.get() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Sign in to NEXA ONE").assertIsDisplayed()
        composeRule.onNodeWithText("Continue with Google").assertIsDisplayed()
        composeRule.onNodeWithText("Continue with Email").assertIsDisplayed()
        composeRule.onNodeWithText("Local account").assertDoesNotExist()
    }
}
