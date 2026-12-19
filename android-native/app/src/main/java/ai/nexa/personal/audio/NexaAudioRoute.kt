package ai.nexa.personal.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioAttributes
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import ai.nexa.personal.core.NexaPrefs

/**
 * Routes NEXA's duplex voice session through Android's communication route.
 * A connected wired/USB/Bluetooth headset is preferred automatically; Android/OEM
 * call policy remains authoritative and may refuse microphone access during cellular calls.
 */
class NexaAudioRoute(context: Context) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private var started = false
    private var previousMode = AudioManager.MODE_NORMAL
    private var focusRequest: AudioFocusRequest? = null
    private var callbackRegistered = false

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            applyHeadsetRoute()
        }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            applyHeadsetRoute()
        }
    }

    fun start(): Boolean {
        if (started) return true
        previousMode = manager.mode
        // Never take over Android telephony's active call audio mode.
        if (previousMode == AudioManager.MODE_IN_CALL || previousMode == AudioManager.MODE_IN_COMMUNICATION) return false
        manager.mode = AudioManager.MODE_IN_COMMUNICATION
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener { }
                .setAcceptsDelayedFocusGain(false)
                .build()
            focusRequest = request
            manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        if (!granted) {
            manager.mode = previousMode
            return false
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                manager.registerAudioDeviceCallback(deviceCallback, handler)
                callbackRegistered = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "audio device callback unavailable", e)
        }
        started = true
        applyHeadsetRoute()
        return true
    }

    private fun applyHeadsetRoute() {
        if (!started || !NexaPrefs.headsetAutoRoute) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = manager.availableCommunicationDevices
                val preferredTypes = listOf(
                    AudioDeviceInfo.TYPE_BLE_HEADSET,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_USB_DEVICE
                )
                val headset = preferredTypes.firstNotNullOfOrNull { type ->
                    devices.firstOrNull { it.type == type }
                }
                if (headset != null) {
                    manager.setCommunicationDevice(headset)
                } else {
                    manager.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                val bluetooth = manager.isBluetoothScoAvailableOffCall
                if (bluetooth) {
                    @Suppress("DEPRECATION")
                    manager.startBluetoothSco()
                    @Suppress("DEPRECATION")
                    manager.isBluetoothScoOn = true
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "headset route permission/policy blocked", e)
        } catch (e: Exception) {
            Log.w(TAG, "headset route selection failed", e)
        }
    }

    fun stop() {
        if (!started) return
        started = false
        try {
            if (callbackRegistered) manager.unregisterAudioDeviceCallback(deviceCallback)
        } catch (_: Exception) { }
        callbackRegistered = false
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) manager.clearCommunicationDevice()
            else {
                @Suppress("DEPRECATION")
                manager.stopBluetoothSco()
                @Suppress("DEPRECATION")
                manager.isBluetoothScoOn = false
            }
        } catch (_: Exception) { }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) focusRequest?.let { manager.abandonAudioFocusRequest(it) }
            else {
                @Suppress("DEPRECATION")
                manager.abandonAudioFocus(null)
            }
        } catch (_: Exception) { }
        focusRequest = null
        manager.mode = previousMode
    }

    companion object {
        private const val TAG = "NexaAudioRoute"
    }
}
