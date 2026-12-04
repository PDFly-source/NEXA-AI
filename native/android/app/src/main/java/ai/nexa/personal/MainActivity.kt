package ai.nexa.personal

import android.os.Bundle
import com.getcapacitor.BridgeActivity
import ai.nexa.personal.nativebridge.NexaNativePlugin

class MainActivity : BridgeActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        registerPlugin(NexaNativePlugin::class.java)
        super.onCreate(savedInstanceState)
    }
}
