package ai.nexa.personal.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import ai.nexa.personal.NexaApp
import ai.nexa.personal.R
import ai.nexa.personal.ai.NexaAiClient
import ai.nexa.personal.ai.NexaLiveSession
import ai.nexa.personal.ai.NexaRouter
import ai.nexa.personal.ai.NexaTools
import ai.nexa.personal.ai.NexaCommunicationGate
import ai.nexa.personal.audio.NexaAudio
import ai.nexa.personal.audio.NexaAudioRoute
import ai.nexa.personal.audio.NexaPlayback
import ai.nexa.personal.audio.NexaTts
import ai.nexa.personal.audio.NexaVad
import ai.nexa.personal.audio.NexaVoiceModelStore
import ai.nexa.personal.audio.NexaWhisperOfflineSession
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaMessage
import ai.nexa.personal.core.NexaPerms
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaState
import ai.nexa.personal.memory.room.RoomBackedNexaMemory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The single owner of the microphone and of the session state machine.
 *
 * PASSIVE_WAKE -> WAKE_DETECTED -> HANDOFF_150MS -> ACTIVE_LISTENING ->
 * THINKING_OR_EXECUTING -> SPEAKING_WITH_BARGE_IN -> FOLLOWUP_4S -> TEARDOWN_TO_WAKE
 *
 * Exactly one stage holds the mic at a time: a verified wake/KWS listener while passive, the
 * recogniser while listening, and a fresh AEC-protected capture while NEXA speaks so the owner
 * can talk over it. Nothing here needs the app to be open.
 */
class NexaWakeService : Service(), NexaBubble.Host {

    private val main = Handler(Looper.getMainLooper())
    private var callSession: NexaCallSession? = null
    private var tts: NexaTts? = null
    private var wakeAudio: NexaAudio? = null
    private val kwsLifecycle = NexaKwsLifecycleStateMachine()
    private val kwsExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "nexa-kws-lifecycle").apply { isDaemon = true }
    }
    @Volatile private var kwsRemoteMessenger: android.os.Messenger? = null
    @Volatile private var kwsRemoteBound = false
    @Volatile private var pendingKwsModelDir: String = ""
    @Volatile private var pendingKwsGen: Long = -1L
    private var whisperSession: NexaWhisperOfflineSession? = null
    private var whisperAudio: NexaAudio? = null
    private var whisperGeneration = 0L
    private var whisperTranscriptRouted = false
    private var bargeAudio: NexaAudio? = null
    private var recognizer: SpeechRecognizer? = null
    private var live: NexaLiveSession? = null
    private var pendingPrimarySpeech: String? = null
    private var playback: NexaPlayback? = null
    private var audioRoute: NexaAudioRoute? = null
    private var liveAudio: NexaAudio? = null
    private var liveFrames = 0
    private val vad = NexaVad()

    private var state: NexaState = NexaState.PASSIVE_WAKE
    private var muted = false
    private var paused = false
    private var passiveRunning = false
    private val bargeGate = NexaBargeInGate()
    private val liveBargeGate = NexaBargeInGate()
    private var speechStartedAt = 0L
    private var startedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NexaPrefs.init(this)
        callSession = NexaCallSession(this)
        paused = BubblePauseState.initial(NexaPrefs.bubblePaused)
        ai.nexa.personal.audio.NexaMainVoice.prepare(this)
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        // A sticky foreground service must re-enter foreground promptly even when paused.
        ensureForeground()
        if (!BubblePauseState.allowsMicrophoneAction(paused) && action != ACTION_TOGGLE_PAUSE && action != ACTION_STOP && action != ACTION_SPEAK) {
            NexaBus.setStatus("Paused — microphone off")
            refreshNotification()
            return START_STICKY
        }
        when (action) {
            ACTION_STOP -> {
                teardown("stop")
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_HANGUP -> {
                teardown("hang up")
                return START_STICKY
            }
            ACTION_TOGGLE_MUTE -> toggleMute()
            ACTION_TOGGLE_PAUSE -> togglePause()
            ACTION_TALK -> beginSession(fromWake = false)
            ACTION_TEXT -> {
                val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
                if (text.isNotBlank()) handleTyped(text)
            }
            ACTION_SPEAK -> {
                val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
                val lang = intent.getStringExtra(EXTRA_LANGUAGE).orEmpty().ifBlank { NexaPrefs.language }
                if (text.isNotBlank()) {
                    // Vision & reminder announcements must use NEXA's primary voice in the configured language.
                    speakWithPrimaryVoice(text, lang)
                }
            }
            ACTION_RESTART_PASSIVE -> {
                stopPassive()
                if (!paused && NexaPrefs.heyNexa) startPassive()
            }
            else -> {
                if (paused) {
                    NexaBus.setStatus("Paused — microphone off")
                    if (NexaPrefs.bubbleOnHey && NexaPerms.overlay(this)) NexaBubble.show(this, this)
                } else if (NexaPrefs.heyNexa) startPassive() else NexaBus.setStatus("Tap the mic to start")
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopPassive()
        runCatching { kwsExecutor.shutdownNow() }
        teardown("destroy", preservePause = true)
        tts?.shutdown()
        tts = null
        running = false
        super.onDestroy()
    }

    // ------------------------------------------------------------------ foreground

    private fun ensureForeground() {
        try {
            val notification = passiveNotification()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_WAKE, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_WAKE, notification)
            }
        } catch (e: Exception) {
            Log.w(TAG, "foreground claim failed", e)
        }
    }

    private fun passiveNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 21,
            Intent(this, ai.nexa.personal.ui.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val talk = PendingIntent.getService(
            this, 22,
            Intent(this, NexaWakeService::class.java).setAction(ACTION_TALK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val listening = NexaPrefs.heyNexa && passiveRunning
        return NotificationCompat.Builder(this, NexaApp.CHANNEL_WAKE)
            .setContentTitle("NEXA is ready")
            .setContentText(if (listening) "Listening for \"Hey NEXA\"" else "Tap Talk or the mic to start")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .addAction(0, "Talk", talk)
            .build()
    }

    private fun refreshNotification() {
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
            manager.notify(NOTIF_WAKE, passiveNotification())
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------------ passive wake

    private val kwsReplyMessenger = android.os.Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: android.os.Message) {
            val gen = msg.data.getLong(NexaKwsRemoteService.KEY_GENERATION, -1L)
            if (gen != kwsLifecycle.currentGeneration()) return
            when (msg.what) {
                NexaKwsRemoteService.MSG_INITIALIZED -> {
                    if (!NexaPrefs.heyNexa || paused) {
                        stopPassive()
                        return
                    }
                    val useVoiceRec = NexaPrefs.wakeAudioSource == "voice_recognition"
                    val audioSource = if (useVoiceRec) MediaRecorder.AudioSource.VOICE_RECOGNITION else MediaRecorder.AudioSource.MIC
                    val sourceLabel = if (useVoiceRec) "VOICE_REC" else "MIC"
                    NexaBus.updateKwsTelemetry {
                        NexaBus.NexaKwsTelemetry(audioSourceLabel = sourceLabel)
                    }
                    val audio = NexaAudio(
                        onRms = { level ->
                            if (state == NexaState.PASSIVE_WAKE) NexaBus.setAmplitude(level)
                            NexaBus.updateKwsTelemetry { cur ->
                                cur.copy(
                                    lastRms = level,
                                    peakRms = maxOf(cur.peakRms, level)
                                )
                            }
                        },
                        onPcm = { frame, read ->
                            if (gen == kwsLifecycle.currentGeneration()) {
                                val target = kwsRemoteMessenger
                                if (target != null && read > 0) {
                                    NexaBus.updateKwsTelemetry { cur -> cur.copy(micFrames = cur.micFrames + 1L) }
                                    val copy = frame.copyOf(read)
                                    val pcmMsg = android.os.Message.obtain(null, NexaKwsRemoteService.MSG_PCM).apply {
                                        data = android.os.Bundle().apply {
                                            putLong(NexaKwsRemoteService.KEY_GENERATION, gen)
                                            putShortArray(NexaKwsRemoteService.KEY_PCM, copy)
                                            putInt(NexaKwsRemoteService.KEY_READ, read)
                                        }
                                    }
                                    runCatching { target.send(pcmMsg) }
                                }
                            }
                        },
                        source = audioSource,
                        frameSamples = 1600
                    )
                    if (!audio.start()) {
                        kwsLifecycle.markError(gen, "MIC_ERROR", "Microphone unavailable for Hey NEXA")
                        NexaBus.setKwsDiagnostics(kwsLifecycle.diagnostics())
                        passiveRunning = false
                        NexaBus.setWakeRunning(false)
                        NexaBus.setStatus("Microphone unavailable for Hey NEXA")
                        refreshNotification()
                        sendRemoteStop(gen)
                        return
                    }
                    wakeAudio = audio
                    kwsLifecycle.markListening(gen)
                    NexaBus.setKwsDiagnostics(kwsLifecycle.diagnostics())
                    passiveRunning = true
                    NexaBus.setWakeRunning(true)
                    NexaBus.setStatus("Hey NEXA is listening offline")
                    refreshNotification()
                }
                NexaKwsRemoteService.MSG_STATS -> {
                    val frames = msg.data.getLong(NexaKwsRemoteService.KEY_FRAMES, 0L)
                    val decodes = msg.data.getLong(NexaKwsRemoteService.KEY_DECODES, 0L)
                    val kw = msg.data.getString(NexaKwsRemoteService.KEY_KEYWORD).orEmpty()
                    NexaBus.updateKwsTelemetry { cur ->
                        cur.copy(
                            remoteFrames = frames,
                            decodeCount = decodes,
                            lastKeyword = kw.ifBlank { cur.lastKeyword }
                        )
                    }
                }
                NexaKwsRemoteService.MSG_WAKE -> {
                    NexaBus.updateKwsTelemetry { cur -> cur.copy(lastDetectionAtMs = System.currentTimeMillis()) }
                    if (kwsLifecycle.currentState() == NexaKwsLifecycleState.LISTENING) {
                        onWakeDetected()
                    }
                }
                NexaKwsRemoteService.MSG_FAILED -> {
                    val cat = msg.data.getString(NexaKwsRemoteService.KEY_CATEGORY, "NATIVE_INIT_ERROR")
                    val err = msg.data.getString(NexaKwsRemoteService.KEY_ERROR, "KWS initialization failed")
                    wakeAudio?.stop()
                    wakeAudio = null
                    passiveRunning = false
                    kwsLifecycle.markError(gen, cat, err, isNativeCrash = false)
                    NexaBus.setKwsDiagnostics(kwsLifecycle.diagnostics())
                    NexaBus.setWakeRunning(false)
                    NexaBus.setStatus("Hey NEXA error: $err")
                    refreshNotification()
                }
            }
        }
    })

    private val kwsConnection = object : android.content.ServiceConnection {
        override fun onServiceConnected(name: android.content.ComponentName?, service: android.os.IBinder?) {
            kwsRemoteMessenger = android.os.Messenger(service)
            val gen = pendingKwsGen
            val dir = pendingKwsModelDir
            if (gen > 0L && gen == kwsLifecycle.currentGeneration() && dir.isNotBlank()) {
                sendRemoteInit(dir, NexaPrefs.wakeSensitivity, gen)
            }
        }

        override fun onServiceDisconnected(name: android.content.ComponentName?) {
            handleRemoteKwsProcessDied("Native KWS process (:kws) disconnected unexpectedly.")
        }

        override fun onBindingDied(name: android.content.ComponentName?) {
            handleRemoteKwsProcessDied("Native KWS process (:kws) binding died.")
        }
    }

    private fun handleRemoteKwsProcessDied(reason: String) {
        main.post {
            val st = kwsLifecycle.currentState()
            if (st == NexaKwsLifecycleState.INITIALIZING || st == NexaKwsLifecycleState.LISTENING) {
                wakeAudio?.stop()
                wakeAudio = null
                kwsRemoteMessenger = null
                kwsRemoteBound = false
                passiveRunning = false
                val traceStage = runCatching {
                    java.io.File(filesDir, "kws_last_trace.txt").takeIf { it.isFile }?.readText(Charsets.UTF_8)?.trim()
                }.getOrNull().orEmpty()
                val exitSummary = if (Build.VERSION.SDK_INT >= 30) {
                    runCatching {
                        val am = getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                        val info = am?.getHistoricalProcessExitReasons(packageName, 0, 8)
                            ?.firstOrNull { it.processName.endsWith(":kws") }
                        if (info != null) "exitReason=${info.reason}, status=${info.status}, desc=${info.description.orEmpty().take(80)}"
                        else ""
                    }.getOrNull().orEmpty()
                } else ""
                val diagSuffix = listOfNotNull(
                    traceStage.takeIf { it.isNotBlank() }?.let { "stage=$it" },
                    exitSummary.takeIf { it.isNotBlank() }
                ).joinToString(" | ")
                val fullDetail = if (diagSuffix.isNotBlank()) {
                    "$reason [$diagSuffix] Main app remains safe. Tap Retry."
                } else {
                    "$reason Main app remains safe. Tap Retry."
                }
                kwsLifecycle.markError(
                    kwsLifecycle.currentGeneration(),
                    category = "NATIVE_PROCESS_CRASH",
                    detail = fullDetail,
                    isNativeCrash = true
                )
                NexaBus.setKwsDiagnostics(kwsLifecycle.diagnostics())
                NexaBus.setWakeRunning(false)
                NexaBus.setStatus("Hey NEXA stopped: native engine error (app safe). Tap Retry.")
                refreshNotification()
            }
        }
    }

    private fun sendRemoteInit(modelDir: String, sensitivity: String, gen: Long) {
        val target = kwsRemoteMessenger ?: return
        val m = android.os.Message.obtain(null, NexaKwsRemoteService.MSG_INIT).apply {
            replyTo = kwsReplyMessenger
            data = android.os.Bundle().apply {
                putString(NexaKwsRemoteService.KEY_MODEL_DIR, modelDir)
                putString(NexaKwsRemoteService.KEY_SENSITIVITY, sensitivity)
                putLong(NexaKwsRemoteService.KEY_GENERATION, gen)
            }
        }
        val sent = runCatching { target.send(m) }.isSuccess
        if (!sent) {
            handleRemoteKwsProcessDied("Could not send init command to :kws process.")
        }
    }

    private fun sendRemoteStop(gen: Long) {
        val target = kwsRemoteMessenger ?: return
        val m = android.os.Message.obtain(null, NexaKwsRemoteService.MSG_STOP, gen.toInt(), 0)
        runCatching { target.send(m) }
    }

    /**
     * Passive wake runs offline Sherpa-ONNX Zipformer KWS in the :kws process when a verified
     * model is installed, and fails closed otherwise. Duplicate Start calls are idempotent.
     */
    private fun startPassive(isRetry: Boolean = false) {
        if (!NexaPrefs.heyNexa) {
            stopPassive()
            NexaBus.setStatus("Hey NEXA is off")
            refreshNotification()
            return
        }
        if (!NexaPerms.mic(this)) {
            stopPassive()
            val gen = kwsLifecycle.beginStart(isRetry = false)
            if (gen > 0L) {
                kwsLifecycle.markError(gen, "PERMISSION_REQUIRED", "Microphone permission needed for Hey NEXA")
                NexaBus.setKwsDiagnostics(kwsLifecycle.diagnostics())
            }
            NexaBus.setStatus("Microphone permission needed for Hey NEXA")
            refreshNotification()
            return
        }
        val gen = kwsLifecycle.beginStart(isRetry = isRetry)
        if (gen < 0L) {
            // Already VALIDATING, INITIALIZING, or LISTENING -> idempotent.
            return
        }
        NexaBus.setKwsDiagnostics(kwsLifecycle.diagnostics())
        NexaBus.setStatus("Verifying Hey NEXA wake model…")
        refreshNotification()

        kwsExecutor.execute {
            if (gen != kwsLifecycle.currentGeneration()) return@execute
            val verif = ai.nexa.personal.audio.NexaKwsModelStore(this).verifyModelDirStrict()
            if (!verif.ok || verif.directory == null) {
                main.post {
                    if (gen != kwsLifecycle.currentGeneration()) return@post
                    passiveRunning = false
                    kwsLifecycle.markError(gen, verif.errorCategory, verif.reason)
                    NexaBus.setKwsDiagnostics(kwsLifecycle.diagnostics())
                    NexaBus.setWakeRunning(false)
                    val uiMsg = if (verif.errorCategory == "MISSING_PACK") {
                        "Hey NEXA wake-word engine is not installed; tap the mic to talk"
                    } else {
                        "Hey NEXA model error: ${verif.reason}"
                    }
                    NexaBus.setStatus(uiMsg)
                    refreshNotification()
                }
                return@execute
            }

            main.post {
                if (gen != kwsLifecycle.currentGeneration()) return@post
                if (!kwsLifecycle.markModelValidated(gen)) return@post
                NexaBus.setKwsDiagnostics(kwsLifecycle.diagnostics())
                NexaBus.setStatus("Initializing Hey NEXA native engine…")
                refreshNotification()

                pendingKwsGen = gen
                pendingKwsModelDir = verif.directory.absolutePath
                val remote = kwsRemoteMessenger
                if (kwsRemoteBound && remote != null) {
                    sendRemoteInit(pendingKwsModelDir, NexaPrefs.wakeSensitivity, gen)
                } else {
                    val intent = Intent(this, NexaKwsRemoteService::class.java)
                    val bound = runCatching {
                        bindService(intent, kwsConnection, Context.BIND_AUTO_CREATE)
                    }.getOrDefault(false)
                    kwsRemoteBound = bound
                    if (!bound) {
                        kwsLifecycle.markError(gen, "BIND_FAILED", "Could not start isolated :kws wake process")
                        NexaBus.setKwsDiagnostics(kwsLifecycle.diagnostics())
                        NexaBus.setWakeRunning(false)
                        NexaBus.setStatus("Hey NEXA could not bind wake process")
                        refreshNotification()
                    }
                }
            }
        }
    }

    private fun stopPassive() {
        val gen = kwsLifecycle.markStopped()
        pendingKwsGen = -1L
        pendingKwsModelDir = ""
        wakeAudio?.stop()
        wakeAudio = null
        sendRemoteStop(gen)
        if (kwsRemoteBound) {
            runCatching { unbindService(kwsConnection) }
            kwsRemoteBound = false
            kwsRemoteMessenger = null
        }
        passiveRunning = false
        NexaBus.setWakeRunning(false)
        NexaBus.setKwsDiagnostics(kwsLifecycle.diagnostics())
    }

    private fun onWakeDetected() {
        if (NexaBus.kwsTestActive.value) {
            NexaBus.recordKwsTestDetected()
            chime()
            ai.nexa.personal.audio.NexaMainVoice.speak(
                this,
                ai.nexa.personal.ai.NexaEmotionEngine.naturalWakeOpening(
                    language = ai.nexa.personal.core.NexaPrefs.language,
                    variantSeed = (System.currentTimeMillis() / 1000L).toInt()
                )
            )
            return
        }
        if (state != NexaState.PASSIVE_WAKE) return
        setState(NexaState.WAKE_DETECTED)
        // The wake engine must let go of the microphone before the recogniser takes it.
        stopPassive()
        chime()
        setState(NexaState.HANDOFF_150MS)
        main.postDelayed({ beginSession(fromWake = true) }, HANDOFF_GAP_MS)
    }

    private fun chime() {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 35)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 120)
            main.postDelayed({ try { tone.release() } catch (_: Exception) {} }, 400)
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------------ session

    private fun beginSession(fromWake: Boolean) {
        if (!NexaPerms.mic(this)) {
            NexaBus.setStatus("Microphone permission needed")
            teardown("no mic")
            return
        }
        stopPassive()
        requestVoiceFocus()
        startedAt = System.currentTimeMillis()
        callSession?.begin()
        if (NexaPrefs.bubbleOnHey) {
            if (NexaPerms.overlay(this)) {
                if (!NexaBubble.show(this, this)) {
                    NexaBus.setStatus("NEXA bubble could not attach. Recheck Display over other apps permission and battery restrictions.")
                }
            } else {
                NexaBus.setStatus("Allow Display over other apps to show the NEXA bubble")
            }
        }
        NexaBus.setMuted(muted)
        startListening()
    }

    /**
     * Camera Explain/Speak is deliberately pinned to the same Gemini Live speech-to-speech
     * voice used by the primary NEXA call. It must never invoke the local Android TTS fallback.
     */
    private fun speakWithPrimaryVoice(text: String, language: String = NexaPrefs.language) {
        if (!NexaBus.sessionActive) {
            callSession?.begin()
            startedAt = System.currentTimeMillis()
        }
        if (live?.isReady == true) {
            NexaBus.add(NexaMessage("owner", text))
            persistMemoryTurn("owner", text)
            live?.sendText("Read the following text aloud verbatim in $language using your primary NEXA voice. Do not translate into English, summarize, explain, or add any words. Text: ${text}")
            setState(NexaState.THINKING_OR_EXECUTING)
            NexaBus.setStatus("NEXA is speaking with primary voice")
            return
        }
        pendingPrimarySpeech = text
        if (!startLive()) {
            pendingPrimarySpeech = null
            speakAnswer(text, language)
        } else {
            NexaBus.setStatus("Connecting primary NEXA voice…")
        }
    }

    private fun handleTyped(text: String) {
        if (!NexaBus.sessionActive) {
            callSession?.begin()
            startedAt = System.currentTimeMillis()
        }
        if (live?.isReady == true) {
            /* The live socket answers straight from the typed text, so this branch is the only
               place that appends the owner turn on that path. */
            NexaBus.add(NexaMessage("owner", text))
            persistMemoryTurn("owner", text)
            live?.sendText(text)
            setState(NexaState.THINKING_OR_EXECUTING)
            NexaBus.setStatus("Working on it")
            return
        }
        /* v1.0.7 added the owner message here AND again inside handleCommand(), which is why every
           typed message appeared twice ("hi", "hi"). handleCommand() is the single funnel now. */
        handleCommand(text, speak = !NexaPrefs.silentTypeMode, typed = true)
    }

    /** Live speech-to-speech first; the recogniser is the silent fallback. */
    private fun startListening() {
        // A pending confirmation must use the explicit recogniser path; never let the
        // general Live model reinterpret "yes/no" as a new unrelated tool request.
        if (NexaCommunicationGate.peek() != null) {
            startRecogniser()
            return
        }
        if (startLive()) return
        startRecogniser()
    }

    @SuppressLint("MissingPermission")
    private fun startRecogniser() {
        ensureAudioRoute()
        if (muted) {
            setState(NexaState.ACTIVE_LISTENING)
            NexaBus.setStatus("Muted")
            return
        }
        stopRecognizer()
        if (startWhisperListening()) return
        if (NexaPrefs.offlineSpeechOnly) {
            teardown("offline speech model unavailable")
            NexaBus.setStatus("Offline speech model is not installed. Download a verified voice pack or turn off Offline-only mode.")
            return
        }
        startSystemRecogniser()
    }

    /**
     * Use the verified, app-private Whisper GGML file before Android's speech service.
     * NexaAudio remains the only microphone owner; its 16 kHz mono PCM16 frames are
     * copied/segmented by NexaWhisperOfflineSession and never captured a second time.
     */
    @SuppressLint("MissingPermission")
    private fun startWhisperListening(): Boolean {
        val generation = ++whisperGeneration
        whisperTranscriptRouted = false
        // Never trust a filename-only model: the store rechecks the persisted pinned
        // manifest, exact byte count, and SHA-256 before native inference is allowed.
        val modelFile = try {
            NexaVoiceModelStore(this).verifiedInstalledModel()
        } catch (error: Exception) {
            Log.w(TAG, "offline model verification failed", error)
            null
        } ?: return false
        if (!modelFile.canRead()) return false

        setState(NexaState.ACTIVE_LISTENING)
        NexaBus.setStatus("Loading offline Whisper model")
        Thread({
            val session = NexaWhisperOfflineSession(
                modelFile = modelFile,
                language = "auto",
                onTranscript = { transcript ->
                    main.post {
                        if (generation == whisperGeneration && !whisperTranscriptRouted &&
                            state == NexaState.ACTIVE_LISTENING && transcript.isNotBlank()
                        ) {
                            whisperTranscriptRouted = true
                            stopWhisperListening()
                            handleCommand(transcript.trim(), speak = true, typed = false)
                        }
                    }
                },
                onError = { error ->
                    main.post {
                        if (generation == whisperGeneration && state == NexaState.ACTIVE_LISTENING) {
                            Log.w(TAG, "offline Whisper inference failed", error)
                            stopWhisperListening()
                            if (NexaPrefs.offlineSpeechOnly) {
                                teardown("offline speech inference failed")
                                NexaBus.setStatus("Offline speech failed. Check the verified model pack and try again.")
                            } else {
                                NexaBus.setStatus("Offline speech failed; switching to system speech")
                                startSystemRecogniser()
                            }
                        }
                    }
                }
            )
            try {
                session.start()
                main.post {
                    if (generation != whisperGeneration || state != NexaState.ACTIVE_LISTENING || muted) {
                        session.close()
                        return@post
                    }
                    val mic = NexaAudio(
                        onRms = { level ->
                            if (state == NexaState.ACTIVE_LISTENING) {
                                NexaBus.setAmplitude(level)
                                NexaBubble.update(state, level, muted)
                            }
                        },
                        onPcm = { frame, read -> session.acceptPcmFrame(frame, read) },
                        source = android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        frameSamples = LIVE_FRAME_SAMPLES
                    )
                    if (!mic.start()) {
                        session.close()
                        if (NexaPrefs.offlineSpeechOnly) {
                            teardown("offline microphone unavailable")
                            NexaBus.setStatus("Offline microphone unavailable. Check microphone permission and retry.")
                        } else {
                            NexaBus.setStatus("Offline microphone unavailable; trying system speech")
                            startSystemRecogniser()
                        }
                    } else {
                        whisperSession = session
                        whisperAudio = mic
                        NexaBus.setStatus("Listening offline (Whisper)")
                        main.removeCallbacks(listenWatchdog)
                        main.postDelayed(listenWatchdog, LISTEN_TIMEOUT_MS)
                    }
                }
            } catch (error: Throwable) {
                session.close()
                main.post {
                    if (generation == whisperGeneration && state == NexaState.ACTIVE_LISTENING) {
                        Log.w(TAG, "offline Whisper model could not load", error)
                        if (NexaPrefs.offlineSpeechOnly) {
                            teardown("offline model load failed")
                            NexaBus.setStatus("Offline model could not load. Check the verified voice pack and retry.")
                        } else {
                            NexaBus.setStatus("Offline model unavailable; trying system speech")
                            startSystemRecogniser()
                        }
                    }
                }
            }
        }, "nexa-whisper-start").start()
        return true
    }

    private fun stopWhisperListening() {
        whisperGeneration++
        whisperAudio?.stop()
        whisperAudio = null
        whisperSession?.close()
        whisperSession = null
    }

    @SuppressLint("MissingPermission")
    private fun startSystemRecogniser() {
        val onDeviceAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            try { SpeechRecognizer.isOnDeviceRecognitionAvailable(this) } catch (_: Exception) { false }
        NexaBus.setStatus(if (onDeviceAvailable) "Listening on-device" else "Listening (system speech service)")
        val engine = try {
            if (onDeviceAvailable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            } else {
                SpeechRecognizer.createSpeechRecognizer(this)
            }
        } catch (e: Exception) {
            Log.w(TAG, "recogniser unavailable", e)
            NexaBus.setStatus("Speech recognition unavailable")
            teardown("no recogniser")
            return
        }
        recognizer = engine
        engine.setRecognitionListener(listener)
        val activeLang = if (NexaPrefs.language in NexaPrefs.enabledLanguages) {
            NexaPrefs.language
        } else {
            NexaPrefs.enabledLanguages.firstOrNull() ?: "en-IN"
        }
        val silenceMs = NexaPrefs.silenceTimeoutMs
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, activeLang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, activeLang)
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // Do not force the Android fallback recogniser into offline mode: some devices
            // expose an on-device engine but have no downloaded language pack. Live API remains
            // the preferred call-style path; this fallback may use the system speech service.
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        try {
            engine.startListening(intent)
        } catch (e: Exception) {
            Log.w(TAG, "startListening failed", e)
            teardown("listen failed")
            return
        }
        main.postDelayed(listenWatchdog, LISTEN_TIMEOUT_MS)
    }

    private fun stopRecognizer() {
        main.removeCallbacks(listenWatchdog)
        stopWhisperListening()
        val engine = recognizer ?: return
        recognizer = null
        try {
            engine.cancel()
        } catch (_: Exception) {
        }
        try {
            engine.destroy()
        } catch (_: Exception) {
        }
    }

    private val listenWatchdog = Runnable {
        if (state == NexaState.ACTIVE_LISTENING) {
            NexaBus.setStatus("Nothing heard")
            teardown("listen timeout")
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: android.os.Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {
            val level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            NexaBus.setAmplitude(level)
            NexaBubble.update(state, level, muted)
        }

        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            if (state == NexaState.FOLLOWUP_4S) {
                closeSession()
                return
            }
            if (state != NexaState.ACTIVE_LISTENING) return
            stopRecognizer()
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    NexaBus.setStatus("Didn't catch that — tap mic or try again")
                    teardown("no speech")
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    NexaBus.setStatus("Microphone permission needed")
                    teardown("no permission")
                }
                else -> {
                    NexaBus.setStatus("Could not hear that")
                    teardown("recogniser error $error")
                }
            }
        }

        override fun onPartialResults(partialResults: android.os.Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull().orEmpty()
            if (text.isNotBlank() && ai.nexa.personal.audio.NexaSpeechFilter.evaluate(text, null, NexaPrefs.enabledLanguages).accepted) {
                NexaBus.setStatus(text)
            }
        }

        override fun onResults(results: android.os.Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.trim().orEmpty()
            val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
            val confidence = scores?.firstOrNull()
            val decision = ai.nexa.personal.audio.NexaSpeechFilter.evaluate(text, confidence, NexaPrefs.enabledLanguages)
            if (!decision.accepted) {
                if (state == NexaState.FOLLOWUP_4S) {
                    closeSession()
                } else {
                    NexaBus.setStatus("Didn't catch that clearly — please repeat.")
                    stopRecognizer()
                    startSystemRecogniser()
                }
                return
            }
            handleCommand(text, speak = true, typed = false)
        }

        override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
    }

    private fun handleCommand(text: String, speak: Boolean, typed: Boolean) {
        // A pending consequential action owns the next transcript. Never route that
        // transcript to the general assistant/model, even if it is ambiguous.
        val pendingConfirmation = NexaCommunicationGate.peek()
        if (pendingConfirmation != null) {
            main.removeCallbacks(listenWatchdog)
            stopRecognizer()
            NexaBus.add(NexaMessage("owner", text))
            persistMemoryTurn("owner", text)
            setState(NexaState.THINKING_OR_EXECUTING)
            NexaBus.setExecuting(true)
            Thread({
                val (decision, action) = NexaCommunicationGate.decide(text)
                val result = when (decision) {
                    NexaCommunicationGate.Decision.CONFIRMED -> {
                        if (action == null) "Confirmation expired. No action taken."
                        else NexaTools.executeConfirmedCommunication(this, action)
                    }
                    NexaCommunicationGate.Decision.CANCELLED -> "Okay, cancelled. No message sent and no call placed."
                    NexaCommunicationGate.Decision.EXPIRED -> "Confirmation expired. No action taken. Ask me again if you still want it."
                    NexaCommunicationGate.Decision.REJECTED -> "I did not hear a clear yes or no. No action taken. Please ask again."
                    NexaCommunicationGate.Decision.NO_PENDING -> "There is no pending action. Nothing was done."
                }
                main.post {
                    NexaBus.setExecuting(false)
                    finishTurn(result, speak, typed)
                }
            }, "nexa-confirmation").start()
            return
        }
        main.removeCallbacks(listenWatchdog)
        stopRecognizer()
        NexaBus.add(NexaMessage("owner", text))
        persistMemoryTurn("owner", text)
        setState(NexaState.THINKING_OR_EXECUTING)
        NexaBus.setExecuting(true)
        NexaBus.setStatus("Working on it")
        Thread({
            val local = try {
                NexaRouter.route(this, text)
            } catch (e: Exception) {
                Log.w(TAG, "router failed", e)
                null
            }
            val streamed = StringBuilder()
            val answer = local ?: try {
                NexaAiClient.ask(this, text, NexaPrefs.language) { token ->
                    streamed.append(token)
                    val partial = streamed.toString()
                    main.post { NexaBus.setStatus(partial) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "ai failed", e)
                null
            }
            val finalAnswer = answer?.takeIf { it.isNotBlank() } ?: missingAnswer()
            main.post {
                NexaBus.setExecuting(false)
                finishTurn(finalAnswer, speak, typed)
            }
        }, "nexa-turn").start()
    }

    private fun missingAnswer(): String {
        // Report the selected brain's actual configuration. Local GGUF and Ollama must
        // never send owners to Gemini settings when their own runtime is the failing path.
        if (NexaPrefs.localModelEnabled) {
            val why = NexaAiClient.lastError
            return if (why.isNullOrBlank()) {
                "Local Brain is enabled, but no usable GGUF model is selected. Open Profile and import a compatible model."
            } else {
                "Local Brain could not answer: $why"
            }
        }
        if (NexaPrefs.ollamaEnabled) {
            val why = NexaAiClient.lastError
            return if (why.isNullOrBlank()) {
                "Ollama is selected but unavailable. Check the Ollama host and selected model."
            } else {
                "Ollama could not answer: $why"
            }
        }
        if (NexaPrefs.geminiKey.isBlank()) {
            return "No cloud AI key is configured. Add an optional AI provider in Profile, or enable Local Brain with a GGUF model."
        }
        /* Show the real cause instead of blaming the owner's connection. */
        val why = NexaAiClient.lastError
        return if (why.isNullOrBlank()) "Abhi jawab nahi mila. Check the network and try again."
        else "Abhi jawab nahi mila: $why"
    }

    /** Persist conversation turns to encrypted Room without blocking the audio/UI thread. */
    private fun persistMemoryTurn(role: String, body: String) {
        if (body.isBlank()) return
        memoryPersistenceScope.launch {
            try {
                RoomBackedNexaMemory(applicationContext).addTurn(role, body)
            } catch (error: Exception) {
                Log.w(TAG, "Encrypted Room memory write failed; live conversation remains available", error)
            }
        }
    }

    private fun finishTurn(answer: String, speak: Boolean, typed: Boolean) {
        NexaBus.add(NexaMessage("nexa", answer))
        persistMemoryTurn("nexa", answer)
        NexaBus.setStatus(answer)
        if (!speak) {
            if (typed) teardown("typed") else scheduleFollowup()
            return
        }
        speakAnswer(answer)
    }

    private fun speakAnswer(answer: String, language: String = NexaPrefs.language) {
        setState(NexaState.SPEAKING_WITH_BARGE_IN)
        speechStartedAt = System.currentTimeMillis()
        startBargeMonitor()
        ai.nexa.personal.audio.NexaMainVoice.speak(this, answer, language, NexaPrefs.voiceGender) {
            main.post {
                stopBargeMonitor()
                scheduleFollowup()
            }
        }
    }

    /** Barge-in: the owner talking over NEXA stops the answer and starts a new turn. */
    private fun startBargeMonitor() {
        stopBargeMonitor()
        bargeGate.reset()
        // Use the communication capture path while TTS is playing. VOICE_RECOGNITION
        // does not consistently enable the device AEC path on Android/OEM builds, so
        // the phone speaker can be mistaken for the owner's voice and repeatedly cut
        // NEXA off. Keep this capture short-frame and AEC/NS-enabled.
        ensureAudioRoute()
        val audio = NexaAudio(
            onRms = { level ->
                if (state != NexaState.SPEAKING_WITH_BARGE_IN) {
                    bargeGate.reset()
                    return@NexaAudio
                }
                val elapsed = System.currentTimeMillis() - speechStartedAt
                if (bargeGate.accept(level, elapsed)) {
                    main.post {
                        if (state == NexaState.SPEAKING_WITH_BARGE_IN) {
                            stopBargeMonitor()
                            ai.nexa.personal.audio.NexaMainVoice.stop(this)
                            startListening()
                        }
                    }
                }
            },
            source = android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            frameSamples = LIVE_FRAME_SAMPLES
        )
        if (audio.start()) {
            bargeAudio = audio
        } else {
            NexaBus.setStatus("Voice playback active; hands-free interruption unavailable on this audio route")
        }
    }

    private fun stopBargeMonitor() {
        bargeAudio?.stop()
        bargeAudio = null
    }

    private fun scheduleFollowup() {
        setState(NexaState.FOLLOWUP_4S)
        NexaBus.setStatus("Listening")
        startListening()
        main.postDelayed(followupTimeout, NexaPrefs.silenceTimeoutMs)
    }

    private var voiceFocusRequest: android.media.AudioFocusRequest? = null

    private fun requestVoiceFocus() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAcceptsDelayedFocusGain(false)
                    .build()
                voiceFocusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            }
        } catch (_: Exception) {
        }
    }

    private fun abandonVoiceFocus() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                voiceFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                voiceFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
        }
    }

    private val followupTimeout = Runnable {
        if (state == NexaState.FOLLOWUP_4S) closeSession()
    }

    private fun closeSession() {
        if (state == NexaState.TEARDOWN_TO_WAKE || state == NexaState.PASSIVE_WAKE) return
        chime()
        teardown("closed")
    }

    private fun teardown(why: String, preservePause: Boolean = false) {
        abandonVoiceFocus()
        if (!preservePause) {
            paused = false
            NexaPrefs.bubblePaused = false
        }
        NexaCommunicationGate.clear()
        setState(NexaState.TEARDOWN_TO_WAKE)
        main.removeCallbacksAndMessages(null)
        stopRecognizer()
        stopBargeMonitor()
        stopLive()
        audioRoute?.stop()
        audioRoute = null
        try {
            ai.nexa.personal.audio.NexaMainVoice.stop(this)
        } catch (_: Exception) {
        }
        callSession?.end()
        NexaBubble.hide()
        muted = false
        NexaBus.setMuted(false)
        NexaBus.setAmplitude(0f)
        setState(NexaState.PASSIVE_WAKE)
        if (preservePause && paused) {
            NexaBus.setStatus("Paused — microphone off")
            refreshNotification()
        } else {
            NexaBus.setStatus(if (NexaPrefs.heyNexa) "Listening for \"Hey NEXA\"" else "Tap the mic to start")
            if (NexaPrefs.heyNexa) startPassive() else refreshNotification()
        }
        Log.i(TAG, "session ended: $why")
    }

    private fun setState(next: NexaState) {
        state = next
        NexaBus.setState(next)
        if (next != NexaState.PASSIVE_WAKE && next != NexaState.TEARDOWN_TO_WAKE) {
            callSession?.update(next, muted)
        }
        NexaBubble.update(next, NexaBus.amplitude.value, muted)
    }

    private fun togglePause() {
        if (!paused) {
            paused = BubblePauseState.next(paused)
            NexaPrefs.bubblePaused = paused
            main.removeCallbacksAndMessages(null)
            stopRecognizer()
            stopBargeMonitor()
            stopLive()
            stopPassive()
            audioRoute?.stop()
            audioRoute = null
            try { ai.nexa.personal.audio.NexaMainVoice.stop(this) } catch (_: Exception) {}
            callSession?.end()
            muted = false
            NexaBus.setMuted(false)
            NexaBus.setAmplitude(0f)
            setState(NexaState.TEARDOWN_TO_WAKE)
            NexaBus.setStatus("Paused — microphone off")
            refreshNotification()
        } else {
            paused = BubblePauseState.next(paused)
            NexaPrefs.bubblePaused = paused
            if (NexaPrefs.heyNexa) {
                setState(NexaState.PASSIVE_WAKE)
                startPassive()
            } else {
                setState(NexaState.ACTIVE_LISTENING)
                NexaBus.setStatus("Resumed — listening")
                refreshNotification()
                beginSession(fromWake = false)
            }
        }
    }

    private fun toggleMute() {
        if (paused) return
        muted = !muted
        NexaBus.setMuted(muted)
        if (muted) {
            NexaCommunicationGate.clear()
            stopRecognizer()
            stopBargeMonitor()
            stopLiveMic()
            ai.nexa.personal.audio.NexaMainVoice.stop(this)
            setState(NexaState.ACTIVE_LISTENING)
            NexaBus.setStatus("Muted")
        } else {
            if (state == NexaState.SPEAKING_WITH_BARGE_IN) return
            if (live != null) startLiveMic() else startListening()
        }
    }

    /** Acquire communication focus and let Android select a connected headset route. */
    private fun ensureAudioRoute() {
        if (audioRoute != null) return
        val route = NexaAudioRoute(this)
        if (route.start()) {
            audioRoute = route
        } else {
            NexaBus.setStatus("Audio focus unavailable; using current Android audio route")
        }
    }

    // ------------------------------------------------------------------ live speech-to-speech

    /**
     * Opens the Gemini Live duplex session. Returns false when there is no key or no output
     * device, so the caller can drop to the offline recogniser without telling the owner
     * about a developer error.
     */
    private fun startLive(): Boolean {
        ensureAudioRoute()
        if (live?.isReady == true) {
            startLiveMic()
            return true
        }
        if (NexaPrefs.geminiKey.isBlank()) return false
        val out = NexaPlayback { level -> NexaBus.setAmplitude(level) }
        if (!out.start()) return false
        playback = out
        setState(NexaState.ACTIVE_LISTENING)
        NexaBus.setStatus("Connecting")
        val session = NexaLiveSession(this, liveCallbacks)
        live = session
        if (!session.connect()) {
            stopLive()
            return false
        }
        main.postDelayed(liveWatchdog, LIVE_SETUP_TIMEOUT_MS)
        return true
    }

    private val liveWatchdog = Runnable {
        if (live?.isReady != true) {
            Log.w(TAG, "live setup timed out, using the offline voice path")
            stopLive()
            startRecogniser()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLiveMic() {
        if (muted) {
            NexaBus.setStatus("Muted")
            return
        }
        // Do not emit audioStreamEnd before the first microphone frame. This is the
        // initial path after setupComplete; ending an empty stream here can consume the turn.
        liveAudio?.let { stopLiveMic() }
        liveFrames = 0
        liveBargeGate.reset()
        vad.reset()
        val mic = NexaAudio(
            onRms = { level ->
                NexaBus.setAmplitude(level)
                if (state == NexaState.SPEAKING_WITH_BARGE_IN) {
                    // Local barge-in: the server also sends interrupted, but the mic must stop
                    // the speaker the instant the owner talks over NEXA.
                    val elapsed = System.currentTimeMillis() - speechStartedAt
                    if (liveBargeGate.accept(level, elapsed)) {
                        main.post {
                            playback?.flushNow()
                            setState(NexaState.ACTIVE_LISTENING)
                            NexaBus.setStatus("Listening")
                        }
                    }
                } else if (vad.speech(level)) {
                    // Real speech above the room's own noise floor, not a passing fan.
                    if (state == NexaState.FOLLOWUP_4S) cancelLiveFollowup()
                }
            },
            onPcm = { buffer, read -> live?.sendAudio(buffer, read) },
            source = android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            frameSamples = LIVE_FRAME_SAMPLES
        )
        if (!mic.start()) {
            Log.w(TAG, "live microphone could not start; switching to system speech recogniser")
            NexaBus.setStatus("Microphone unavailable for live voice; trying speech fallback")
            stopLiveMic()
            stopLive()
            startRecogniser()
            return
        }
        liveAudio = mic
        setState(NexaState.ACTIVE_LISTENING)
        NexaBus.setStatus("Listening")
    }

    private fun stopLiveMic() {
        // Stop the producer first so no more PCM frames race the end-of-stream marker.
        liveAudio?.stop()
        liveAudio = null
        live?.endAudioStream()
    }

    private fun stopLive() {
        main.removeCallbacks(liveWatchdog)
        cancelLiveFollowup()
        stopLiveMic()
        try {
            live?.close()
        } catch (_: Exception) {
        }
        live = null
        playback?.stop()
        playback = null
    }

    private fun cancelLiveFollowup() {
        main.removeCallbacks(liveFollowup)
    }

    private val liveFollowup = Runnable {
        if (state == NexaState.FOLLOWUP_4S || state == NexaState.ACTIVE_LISTENING) {
            NexaBus.setStatus("Call ended after inactivity")
            closeSession()
        }
    }

    private val liveCallbacks = object : NexaLiveSession.Callbacks {
        override fun onReady() {
            main.removeCallbacks(liveWatchdog)
            startLiveMic()
            pendingPrimarySpeech?.let { text ->
                pendingPrimarySpeech = null
                NexaBus.add(NexaMessage("owner", text))
                persistMemoryTurn("owner", text)
                live?.sendText("Read the following text aloud verbatim in your primary NEXA voice. Do not summarize, translate, explain, or add any words. Text: ${text}")
                setState(NexaState.THINKING_OR_EXECUTING)
                NexaBus.setStatus("NEXA is speaking with primary voice")
            }
        }

        override fun onAudio(pcm: ByteArray) {
            if (state != NexaState.SPEAKING_WITH_BARGE_IN) {
                setState(NexaState.SPEAKING_WITH_BARGE_IN)
                NexaBus.setStatus("Speaking")
            }
            playback?.write(pcm)
        }

        override fun onInputText(text: String) {
            NexaBus.add(NexaMessage("owner", text))
            persistMemoryTurn("owner", text)
            cancelLiveFollowup()
        }

        override fun onOutputText(text: String) {
            NexaBus.setStatus(text)
        }

        override fun onToolCall(id: String, name: String, args: JSONObject) {
            setState(NexaState.THINKING_OR_EXECUTING)
            NexaBus.setExecuting(true)
            NexaBus.setStatus("Working on it")
            Thread({
                val result = try {
                    val sig = "live:$id:$name:${args.toString()}"
                    if (ai.nexa.personal.core.NexaUnifiedCapabilityRegistry.isDuplicateCommand(sig)) {
                        "Already executed."
                    } else {
                        NexaTools.execute(this@NexaWakeService, name, args)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "tool failed", e)
                    "That did not work on this phone."
                }
                main.post {
                    NexaBus.setExecuting(false)
                    if (name == NexaTools.SEND_WHATSAPP || name == NexaTools.CALL_CONTACT) {
                        // Switch out of duplex Live mode: the next utterance must be captured
                        // by the confirmation gate, not interpreted as a fresh model request.
                        stopLive()
                        speakAnswer(result)
                    } else {
                        live?.sendToolResponse(id, name, result)
                        setState(NexaState.ACTIVE_LISTENING)
                        NexaBus.setStatus("Listening")
                    }
                }
            }, "nexa-live-tool").start()
        }

        override fun onTurnComplete() {
            NexaBus.setExecuting(false)
            if (state != NexaState.TEARDOWN_TO_WAKE) {
                setState(NexaState.FOLLOWUP_4S)
                NexaBus.setStatus("Listening")
            }
            cancelLiveFollowup()
            main.postDelayed(liveFollowup, LIVE_FOLLOWUP_MS)
        }

        override fun onInterrupted() {
            playback?.flushNow()
            if (state == NexaState.SPEAKING_WITH_BARGE_IN) {
                setState(NexaState.ACTIVE_LISTENING)
                NexaBus.setStatus("Listening")
            }
        }

        override fun onClosed(reason: String) {
            Log.i(TAG, "live closed: $reason")
            NexaBus.setStatus("Live voice unavailable; switching to speech fallback")
            stopLive()
            if (state != NexaState.TEARDOWN_TO_WAKE && state != NexaState.PASSIVE_WAKE) {
                // Silent fallback: the offline recogniser keeps the session alive.
                startRecogniser()
            }
        }
    }

    // ------------------------------------------------------------------ bubble host

    override fun onBubblePause() = togglePause()

    override fun onBubbleMute() = toggleMute()

    override fun onBubbleStop() {
        teardown("bubble stop")
    }

    override fun onBubbleOpen() {
        NexaBubble.hide()
        try {
            startActivity(
                Intent(this, ai.nexa.personal.ui.MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        } catch (e: Exception) {
            Log.w(TAG, "open failed", e)
        }
    }

    companion object {
        private val memoryPersistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private const val TAG = "NexaWakeService"

        const val ACTION_START = "ai.nexa.action.START"
        const val ACTION_STOP = "ai.nexa.action.STOP"
        const val ACTION_RESTART_PASSIVE = "ai.nexa.action.RESTART_PASSIVE"
        const val ACTION_TALK = "ai.nexa.action.TALK"
        const val ACTION_TEXT = "ai.nexa.action.TEXT"
        const val ACTION_SPEAK = "ai.nexa.action.SPEAK"
        const val ACTION_TOGGLE_MUTE = "ai.nexa.action.TOGGLE_MUTE"
        const val ACTION_TOGGLE_PAUSE = "ai.nexa.action.TOGGLE_PAUSE"
        const val ACTION_HANGUP = "ai.nexa.action.HANGUP"
        const val EXTRA_TEXT = "extra_text"
        const val EXTRA_LANGUAGE = "extra_language"

        const val NOTIF_WAKE = 4101
        const val NOTIF_CALL = 4102

        /** The gap that lets the wake engine release the mic before capture restarts. */
        const val HANDOFF_GAP_MS = 150L
        const val FOLLOWUP_MS = 4000L
        private const val LISTEN_TIMEOUT_MS = 12000L
        // Conservative barge-in gate: 20 ms frames, sustained owner speech required.
        // A short loud speaker echo or transient must not cut off NEXA's own response.
        private const val BARGE_GRACE_MS = 900L
        private const val BARGE_RMS = 0.65f
        private const val BARGE_FRAMES = 12
        private const val LIVE_SETUP_TIMEOUT_MS = 12000L
        /** Keep a call-style duplex session open between short pauses in natural conversation. */
        private const val LIVE_FOLLOWUP_MS = 30000L
        /** 20 ms at 16 kHz: small enough that a turn feels continuous. */
        private const val LIVE_FRAME_SAMPLES = 320

        @Volatile var running: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, NexaWakeService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun restartPassive(context: Context) {
            val intent = Intent(context, NexaWakeService::class.java).setAction(ACTION_RESTART_PASSIVE)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            if (!running) return
            runCatching {
                context.startService(Intent(context, NexaWakeService::class.java).setAction(ACTION_STOP))
            }
        }

        fun talk(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, NexaWakeService::class.java).setAction(ACTION_TALK)
            )
        }

        fun sendText(context: Context, text: String) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, NexaWakeService::class.java)
                    .setAction(ACTION_TEXT)
                    .putExtra(EXTRA_TEXT, text)
            )
        }

        /** Speak camera/vision output through the single NEXA service voice instance. */
        fun speakText(context: Context, text: String, language: String = "en-IN") {
            if (text.isBlank()) return
            ContextCompat.startForegroundService(
                context,
                Intent(context, NexaWakeService::class.java)
                    .setAction(ACTION_SPEAK)
                    .putExtra(EXTRA_TEXT, text)
                    .putExtra(EXTRA_LANGUAGE, language)
            )
        }

        fun toggleMute(context: Context) {
            context.startService(
                Intent(context, NexaWakeService::class.java).setAction(ACTION_TOGGLE_MUTE)
            )
        }

        fun hangUp(context: Context) {
            context.startService(
                Intent(context, NexaWakeService::class.java).setAction(ACTION_HANGUP)
            )
        }
    }
}
