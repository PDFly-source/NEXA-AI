package ai.nexa.personal.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
        super.onCreate(savedInstanceState)
        NexaPrefs.init(this)
        // Remove any Gemini API key persisted by legacy releases; the gateway owns provider credentials now.
        NexaPrefs.clearKey()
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
}
