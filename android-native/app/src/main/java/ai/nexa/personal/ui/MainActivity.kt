package ai.nexa.personal.ui

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.service.NexaWakeService

/**
 * A pure Compose activity: no WebView, no JavaScript bridge, no polling. The whole session
 * lives in the wake service and reaches this screen through NexaBus.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        NexaPrefs.init(this)
        handleNotificationDeepLink(intent)
        // The service is the session; the activity is only a window onto it.
        try {
            NexaWakeService.start(this)
        } catch (_: Exception) {
        }
        setContent {
            NexaTheme {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NexaBackground)
                ) {
                    NexaApp()
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationDeepLink(intent)
    }

    private fun handleNotificationDeepLink(intent: android.content.Intent?) {
        val link = intent?.getStringExtra(ai.nexa.personal.service.NexaNotificationCenter.EXTRA_DEEP_LINK)
            ?: intent?.getStringExtra("nexa_deep_link")
        if (!link.isNullOrBlank()) {
            ai.nexa.personal.core.NexaBus.requestDeepLink(link)
        }
    }
}
