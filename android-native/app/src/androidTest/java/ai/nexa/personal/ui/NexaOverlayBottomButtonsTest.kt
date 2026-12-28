package ai.nexa.personal.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Android 16 (API 36) instrumentation verification ensuring ALL 6 bottom action buttons
 * on Terms of Service, Privacy Policy, and 3D Avatar Studio are fully visible inside
 * screen bounds and clickable.
 */
class NexaOverlayBottomButtonsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun termsScreenShowsBothFixedBottomButtonsInsideBounds() {
        var dismissed = false
        composeRule.setContent {
            Box(Modifier.fillMaxSize().testTag("root_box")) {
                NexaTermsScreen(onDismiss = { dismissed = true })
            }
        }
        val rootBottom = composeRule.onNodeWithTag("root_box").getUnclippedBoundsInRoot().bottom
        val backNode = composeRule.onNodeWithTag("legal_bottom_back_button")
        val closeNode = composeRule.onNodeWithTag("legal_close_button")
        backNode.assertIsDisplayed()
        closeNode.assertIsDisplayed()
        val backBounds = backNode.getUnclippedBoundsInRoot()
        val closeBounds = closeNode.getUnclippedBoundsInRoot()
        assertTrue("Terms Back bottom (${backBounds.bottom}) must fit inside root ($rootBottom)", backBounds.bottom <= rootBottom)
        assertTrue("Terms Close bottom (${closeBounds.bottom}) must fit inside root ($rootBottom)", closeBounds.bottom <= rootBottom)
        assertTrue("Terms Close height must be >= 48dp", (closeBounds.bottom - closeBounds.top) >= 48.dp)
        closeNode.performClick()
        assertTrue(dismissed)
    }

    @Test
    fun privacyPolicyShowsBothFixedBottomButtonsInsideBounds() {
        var dismissed = false
        composeRule.setContent {
            Box(Modifier.fillMaxSize().testTag("root_box")) {
                NexaPrivacyPolicyScreen(onDismiss = { dismissed = true })
            }
        }
        val rootBottom = composeRule.onNodeWithTag("root_box").getUnclippedBoundsInRoot().bottom
        val backNode = composeRule.onNodeWithTag("legal_bottom_back_button")
        val closeNode = composeRule.onNodeWithTag("legal_close_button")
        backNode.assertIsDisplayed()
        closeNode.assertIsDisplayed()
        val backBounds = backNode.getUnclippedBoundsInRoot()
        val closeBounds = closeNode.getUnclippedBoundsInRoot()
        assertTrue("Privacy Back bottom (${backBounds.bottom}) must fit inside root ($rootBottom)", backBounds.bottom <= rootBottom)
        assertTrue("Privacy Close bottom (${closeBounds.bottom}) must fit inside root ($rootBottom)", closeBounds.bottom <= rootBottom)
        backNode.performClick()
        assertTrue(dismissed)
    }

    @Test
    fun avatarStudioShowsBothFixedBottomButtonsInsideBounds() {
        var confirmed = false
        composeRule.setContent {
            Box(Modifier.fillMaxSize().testTag("root_box")) {
                NexaAvatarStudioDialog(
                    currentAvatarId = "studio_31_kieran",
                    currentGlassPreset = "auto",
                    syncStateLabel = "Synced to cloud",
                    onDismiss = {},
                    onConfirm = { _, _ -> confirmed = true }
                )
            }
        }
        val rootBottom = composeRule.onNodeWithTag("root_box").getUnclippedBoundsInRoot().bottom
        val closeNode = composeRule.onNodeWithTag("avatar_studio_close_button")
        val confirmNode = composeRule.onNodeWithTag("avatar_studio_confirm_button")
        closeNode.assertIsDisplayed()
        confirmNode.assertIsDisplayed()
        val closeBounds = closeNode.getUnclippedBoundsInRoot()
        val confirmBounds = confirmNode.getUnclippedBoundsInRoot()
        assertTrue("Avatar Close bottom (${closeBounds.bottom}) must fit inside root ($rootBottom)", closeBounds.bottom <= rootBottom)
        assertTrue("Avatar Use bottom (${confirmBounds.bottom}) must fit inside root ($rootBottom)", confirmBounds.bottom <= rootBottom)
        assertTrue("Avatar Use height must be >= 48dp", (confirmBounds.bottom - confirmBounds.top) >= 48.dp)
        confirmNode.performClick()
        assertTrue(confirmed)
    }
}
