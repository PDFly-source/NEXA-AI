package ai.nexa.personal.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.ai.NexaRemoteConfig
import ai.nexa.personal.service.NexaWakeService

/**
 * A pure Compose activity: no WebView, no JavaScript bridge, no polling. The whole session
 * lives in the wake service and reaches this screen through NexaBus.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NexaPrefs.init(this)
        // Load NEXA server-owned prompt/model config without blocking first paint.
        Thread { NexaRemoteConfig.refreshGateway() }.start()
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
