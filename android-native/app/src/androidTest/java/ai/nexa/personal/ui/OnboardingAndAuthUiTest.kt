package ai.nexa.personal.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnboardingAndAuthUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun allThreeOnboardingScreensRenderAndNavigateWithNextAndBack() {
        composeRule.setContent {
            OnboardingScreen(
                accent = Color(0xFF22D3EE),
                secondaryAccent = Color(0xFF8B5CF6),
                initialStep = 0,
                onFinished = {}
            )
        }

        // Screen 1: Welcome
        composeRule.onNodeWithText("Your private AI assistant").assertIsDisplayed()
        composeRule.onNodeWithText("Next").performClick()

        // Screen 2: Features
        composeRule.onNodeWithText("What NEXA ONE can do").assertIsDisplayed()
        composeRule.onNodeWithText("Local Brain & Encrypted Memory").assertIsDisplayed()
        composeRule.onNodeWithText("Next").performClick()

        // Screen 3: Permissions & Setup
        composeRule.onNodeWithText("Permissions & Setup").assertIsDisplayed()
        composeRule.onNodeWithText("Microphone (Required for Voice)").assertIsDisplayed()
        composeRule.onNodeWithText("Camera (Required for Vision & OCR)").assertIsDisplayed()

        // Back navigation to Screen 2
        composeRule.onNodeWithText("‹ Back").performClick()
        composeRule.onNodeWithText("What NEXA ONE can do").assertIsDisplayed()

        // Forward to Screen 3 and Get Started -> Auth
        composeRule.onNodeWithText("Next").performClick()
        composeRule.onNodeWithText("Get Started").performClick()
        composeRule.onNodeWithText("Sign in to NEXA ONE").assertIsDisplayed()
        composeRule.onNodeWithText("Continue with Google").assertIsDisplayed()
        composeRule.onNodeWithText("Continue with Email").assertIsDisplayed()
    }
}
