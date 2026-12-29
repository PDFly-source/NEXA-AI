package ai.nexa.personal.audio

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import ai.nexa.personal.core.NexaPrefs

enum class NexaCueType {
    BOOT,
    WAKE,
    LISTENING,
    SUCCESS,
    ERROR,
    TASK_COMPLETE
}

/**
 * Subtle, optional audio cues and haptic feedback for NEXA ONE Living Core.
 * Reuses a single ToneGenerator instance to avoid native AudioTrack handle leaks.
 */
object NexaSoundFeedback {
    private val lock = Any()
    private var sharedToneGen: ToneGenerator? = null

    private fun getOrCreateToneGenerator(): ToneGenerator? = synchronized(lock) {
        if (sharedToneGen == null) {
            sharedToneGen = runCatching {
                ToneGenerator(AudioManager.STREAM_NOTIFICATION, 18)
            }.getOrNull()
        }
        sharedToneGen
    }

    fun release() {
        synchronized(lock) {
            runCatching { sharedToneGen?.release() }
            sharedToneGen = null
        }
    }

    fun playCue(context: Context, cue: NexaCueType) {
        if (NexaPrefs.soundEffectsEnabled) {
            runCatching {
                val tone = when (cue) {
                    NexaCueType.BOOT -> ToneGenerator.TONE_PROP_ACK
                    NexaCueType.WAKE -> ToneGenerator.TONE_PROP_BEEP
                    NexaCueType.LISTENING -> ToneGenerator.TONE_PROP_BEEP2
                    NexaCueType.SUCCESS -> ToneGenerator.TONE_PROP_ACK
                    NexaCueType.TASK_COMPLETE -> ToneGenerator.TONE_PROP_PROMPT
                    NexaCueType.ERROR -> ToneGenerator.TONE_PROP_NACK
                }
                val durationMs = when (cue) {
                    NexaCueType.BOOT -> 70
                    NexaCueType.SUCCESS, NexaCueType.TASK_COMPLETE -> 90
                    NexaCueType.ERROR -> 140
                    else -> 65
                }
                getOrCreateToneGenerator()?.startTone(tone, durationMs)
            }
        }
        if (NexaPrefs.hapticsEnabled) {
            vibrateCue(context, cue)
        }
    }

    private fun vibrateCue(context: Context, cue: NexaCueType) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vibrator.hasVibrator()) return
            val ms = when (cue) {
                NexaCueType.BOOT -> 18L
                NexaCueType.WAKE, NexaCueType.LISTENING -> 24L
                NexaCueType.SUCCESS, NexaCueType.TASK_COMPLETE -> 35L
                NexaCueType.ERROR -> 65L
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(ms)
            }
        }
    }
}
