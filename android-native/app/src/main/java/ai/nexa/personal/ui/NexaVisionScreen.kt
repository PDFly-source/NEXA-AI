package ai.nexa.personal.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.content.ContentValues
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ai.nexa.personal.ai.MultimodalSessionManager
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.vision.CameraControlCommand
import ai.nexa.personal.vision.DetectedObjectBox
import ai.nexa.personal.vision.EfficientDetMediaPipeDetector
import ai.nexa.personal.vision.NexaCameraSessionCoordinator
import ai.nexa.personal.vision.NexaVisionModelStore
import ai.nexa.personal.vision.NexaVisionSession
import ai.nexa.personal.service.NexaWakeService
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private val CamBg = Color(0xFF07070D)
private val CamCyan = Color(0xFF22D3EE)
private val CamViolet = Color(0xFF8B5CF6)
private val CamEmerald = Color(0xFF34D399)
private val CamAmber = Color(0xFFF59E0B)
private val CamGlassTop = Color(0xCC10101E)
private val CamChipBg = Color(0x1AFFFFFF)
private val CamBorder = Color(0x2EFFFFFF)
private val CamCyanText = Color(0xFFCFFAFE)

@Composable
internal fun NexaVisionModal(initialMode: String = "auto", onClose: () -> Unit) {
    val context = LocalContext.current
    val accent = LocalNexaAccent.current
    val theme = LocalNexaTheme.current
    Box(Modifier.fillMaxSize()) {
        NexaBackdropGlow(
            primary = accent,
            secondary = theme.secondaryColor,
            lowEndDevice = isLowEndBlurDevice(context)
        )
        NexaNativeCamera(initialMode = initialMode, onClose = onClose)
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
internal fun NexaNativeCamera(initialMode: String = "auto", onClose: () -> Unit) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    val visionStore = remember(context) { NexaVisionModelStore(context) }
    var visionMode by remember(initialMode) { mutableStateOf(initialMode) } // "auto" | "yolo" | "ocr" | "qr" | "explain"
    var cameraEnabled by remember { mutableStateOf(true) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }

    var yoloReady by remember { mutableStateOf(visionStore.isObjectDetectorReady()) }
    var liveBoxes by remember { mutableStateOf<List<DetectedObjectBox>>(emptyList()) }
    var liveOcrText by remember { mutableStateOf("") }
    var liveBarcodes by remember { mutableStateOf<List<String>>(emptyList()) }
    var statusText by remember { mutableStateOf("") }
    var capturedPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var photoFromGallery by remember { mutableStateOf(false) }
    var photoBoxes by remember { mutableStateOf<List<DetectedObjectBox>>(emptyList()) }
    var historyConsent by remember { mutableStateOf(NexaPrefs.visionHistoryConsent) }
    var lastAutomaticNarration by remember { mutableStateOf("") }
    var automaticNarrationBusy by remember { mutableStateOf(false) }

    val coordState by NexaCameraSessionCoordinator.state.collectAsState()
    val pendingCameraCommand by NexaBus.cameraCommand.collectAsState()
    val pendingCoordCmd by NexaCameraSessionCoordinator.pendingCommand.collectAsState()

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val analyzing = remember { AtomicBoolean(false) }
    val lastAnalysisMs = remember { AtomicLong(0L) }
    val yoloDetector = remember(yoloReady, context) {
        if (yoloReady) {
            visionStore.verifiedFile(NexaVisionModelStore.EFFICIENTDET_LITE0_INT8)?.let { file ->
                runCatching { EfficientDetMediaPipeDetector(file, context) }.getOrNull()
            }
        } else null
    }
    val textRecognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val barcodeScanner = remember { BarcodeScanning.getClient() }
    val mlKitObjectDetector = remember {
        ObjectDetection.getClient(
            ObjectDetectorOptions.Builder()
                .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
                .enableMultipleObjects()
                .enableClassification()
                .build()
        )
    }

    fun captureCurrentFrame() {
        val ic = imageCaptureRef
        if (cameraEnabled && granted && ic != null) {
            ic.takePicture(
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val rotated = runCatching {
                            val raw = image.toBitmap()
                            val degrees = image.imageInfo.rotationDegrees
                            if (degrees == 0) raw else {
                                val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
                                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
                                    .also { if (it !== raw && !raw.isRecycled) raw.recycle() }
                            }
                        }.getOrNull()
                        image.close()
                        if (rotated == null) {
                            statusText = "Capture failed: could not decode the camera image."
                            return
                        }
                        statusText = "Saving photo to Gallery…"
                        scope.launch(Dispatchers.IO) {
                            var savedUri: android.net.Uri? = null
                            val name = "NEXA_${java.text.SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(java.util.Date())}.jpg"
                            try {
                                val values = ContentValues().apply {
                                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/NEXA")
                                        put(MediaStore.Images.Media.IS_PENDING, 1)
                                    }
                                }
                                savedUri = context.contentResolver.insert(
                                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
                                ) ?: error("Gallery did not create a media entry")
                                context.contentResolver.openOutputStream(savedUri!!, "w")?.use { output ->
                                    check(rotated.compress(Bitmap.CompressFormat.JPEG, 95, output)) {
                                        "JPEG encoding failed"
                                    }
                                    output.flush()
                                } ?: error("Could not open Gallery output")
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    context.contentResolver.update(
                                        savedUri!!,
                                        ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
                                        null,
                                        null
                                    )
                                }
                                // The saved JPEG is now safely in MediaStore. Release the
                                // temporary frame and immediately return the live CameraX preview.
                                rotated.recycle()
                                withContext(Dispatchers.Main) {
                                    capturedPhoto = null
                                    photoFromGallery = false
                                    photoBoxes = emptyList()
                                    NexaVisionSession.updateState { it.copy(frozen = false) }
                                    statusText = "Photo saved to Gallery · Pictures/NEXA"
                                }
                            } catch (error: Exception) {
                                savedUri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
                                rotated.recycle()
                                withContext(Dispatchers.Main) {
                                    statusText = "Photo not saved: ${error.localizedMessage ?: "Gallery error"}"
                                }
                            }
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        statusText = "Capture failed: ${exception.localizedMessage ?: "camera error"}"
                    }
                }
            )
        } else {
            val bmp = previewViewRef?.bitmap
            if (bmp != null) {
                capturedPhoto = bmp
                photoFromGallery = false
                photoBoxes = liveBoxes
                statusText = "Tap switch camera to go live again."
            } else {
                statusText = "Start the camera to capture."
            }
        }
    }

    suspend fun narrateCurrentViewAutomatically(isOpening: Boolean): String {
        val frame = MultimodalSessionManager.getFreshFrameOrNull()
        val reply = if (frame != null && frame.isNotEmpty()) {
            when (val result = withContext(Dispatchers.IO) {
                ai.nexa.personal.ai.GeminiVisionClient.analyzeFrame(
                    jpegBytes = frame,
                    question = if (isOpening) {
                        "You are NEXA, a natural friendly voice assistant. The camera has just opened. Briefly say the camera is ready, then proactively describe the actual visible scene and important objects in concise natural Hindi. Do not ask the user what they want to see. Do not invent details."
                    } else {
                        "You are NEXA, continuously observing the live camera. Describe only meaningful visible scene changes and important objects in concise natural Hindi. Speak naturally as a helpful companion. Do not ask what the user wants to see and do not invent details."
                    }
                )
            }) {
                is ai.nexa.personal.ai.GeminiVisionResult.Success -> result.text.trim()
                is ai.nexa.personal.ai.GeminiVisionResult.FallbackOffline ->
                    NexaVisionSession.describeCurrentSceneHindi()
            }
        } else {
            NexaVisionSession.describeCurrentSceneHindi()
        }
        return reply
    }

    fun explainSceneNow(speakOut: Boolean = false) {
        val freshJpeg = MultimodalSessionManager.getFreshFrameOrNull()
        if (freshJpeg != null && freshJpeg.isNotEmpty()) {
            statusText = "NEXA vision analyzing…"
            scope.launch(Dispatchers.IO) {
                val reply = when (
                    val res = ai.nexa.personal.ai.GeminiVisionClient.analyzeFrame(
                        jpegBytes = freshJpeg,
                        question = "इस कैमरा फ़्रेम में दिखाई दे रहे दृश्य, वस्तुओं, रंगों और पढ़े जा सकने वाले पाठ का संक्षिप्त, स्वाभाविक हिंदी (देवनागरी) में वर्णन करें। सीधे NEXA की तरह बातचीत करें; पहले सबसे महत्वपूर्ण बात बताएं, अनिश्चित चीज़ों का अनुमान न लगाएं।"
                    )
                ) {
                    is ai.nexa.personal.ai.GeminiVisionResult.Success -> res.text
                    is ai.nexa.personal.ai.GeminiVisionResult.FallbackOffline ->
                        NexaVisionSession.describeCurrentSceneHindi()
                }
                withContext(Dispatchers.Main) {
                    statusText = reply
                    if (speakOut) {
                        runCatching { NexaWakeService.speakText(context, reply, "hi-IN") }
                    }
                }
            }
        } else {
            val desc = NexaVisionSession.describeCurrentSceneHindi()
            statusText = desc
            if (speakOut) {
                runCatching { NexaWakeService.speakText(context, desc, "hi-IN") }
            }
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val bmp = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
                if (bmp != null) {
                    val boxes = yoloDetector?.let { det -> runCatching { det.detect(bmp) }.getOrNull() }.orEmpty()
                    withContext(Dispatchers.Main) {
                        capturedPhoto = bmp
                        photoFromGallery = true
                        photoBoxes = boxes
                        statusText = if (boxes.isNotEmpty()) {
                            "Photo selected · ${boxes.joinToString(", ") { "${it.label} ${(it.confidence * 100).toInt()}%" }}"
                        } else {
                            "Photo selected"
                        }
                        if (boxes.isNotEmpty()) NexaVisionSession.updateDetections(boxes, yoloDetector?.backendName)
                    }
                }
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        granted = isGranted
        NexaCameraSessionCoordinator.updatePermission(isGranted)
    }

    LaunchedEffect(Unit) {
        NexaVisionSession.loadHistory()
        NexaVisionSession.updateState { it.copy(cameraOpen = true, cameraEnabled = true, mode = initialMode) }
        if (!granted) permission.launch(android.Manifest.permission.CAMERA)
    }

    LaunchedEffect(cameraEnabled, granted) {
        NexaCameraSessionCoordinator.updatePermission(granted)
        if (cameraEnabled && granted) {
            // Opening CameraX is silent. Voice output is user-initiated only:
            // Explain scene and Speak both use this single NEXA TTS instance.
            MultimodalSessionManager.onCameraStarted(useFrontCamera)
        } else {
            MultimodalSessionManager.onCameraStopped()
            NexaCameraSessionCoordinator.markSessionStopped()
        }
    }

    // Automatic live narration: announce the first usable view, then speak only
    // when the observed scene meaningfully changes. No user prompt is required.
    LaunchedEffect(cameraEnabled, granted, capturedPhoto, useFrontCamera) {
        if (!cameraEnabled || !granted || capturedPhoto != null) return@LaunchedEffect
        automaticNarrationBusy = false
        var firstView = lastAutomaticNarration.isBlank()
        var lastSpokenAt = 0L
        while (cameraEnabled && granted && capturedPhoto == null) {
            val frameReady = withTimeoutOrNull(12_000L) {
                while (MultimodalSessionManager.getFreshFrameOrNull() == null) delay(250L)
                true
            } ?: false
            if (!frameReady) {
                delay(2_000L)
                continue
            }
            if (!automaticNarrationBusy) {
                automaticNarrationBusy = true
                try {
                    val narration = narrateCurrentViewAutomatically(firstView)
                    val normalized = narration.lowercase()
                        .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                    val changed = normalized.isNotBlank() &&
                        (lastAutomaticNarration.isBlank() ||
                         normalized != lastAutomaticNarration ||
                         System.currentTimeMillis() - lastSpokenAt >= 45_000L)
                    if (changed) {
                        statusText = narration
                        NexaWakeService.speakText(
                            context,
                            if (firstView) "Camera khul gaya. Main dekh rahi hoon. $narration" else narration,
                            "hi-IN"
                        )
                        lastAutomaticNarration = normalized
                        lastSpokenAt = System.currentTimeMillis()
                    }
                    firstView = false
                } finally {
                    automaticNarrationBusy = false
                }
            }
            // Keep observing at a battery-conscious cadence; repeated identical descriptions
            // are suppressed so NEXA does not continuously repeat the same sentence.
            delay(12_000L)
        }
    }

    // Consume voice camera commands from NexaBus
    LaunchedEffect(pendingCameraCommand) {
        val cmd = pendingCameraCommand ?: return@LaunchedEffect
        NexaBus.consumeCameraCommand()
        when (cmd) {
            NexaBus.CameraVoiceCommand.SWITCH_FRONT -> {
                capturedPhoto = null; photoFromGallery = false
                useFrontCamera = true; torchEnabled = false
                runCatching { boundCamera?.cameraControl?.enableTorch(false) }
                NexaVisionSession.updateState { it.copy(useFrontCamera = true, torchEnabled = false, frozen = false) }
            }
            NexaBus.CameraVoiceCommand.SWITCH_BACK -> {
                capturedPhoto = null; photoFromGallery = false
                useFrontCamera = false
                NexaVisionSession.updateState { it.copy(useFrontCamera = false, frozen = false) }
            }
            NexaBus.CameraVoiceCommand.TORCH_ON -> {
                if (hasFlash && !useFrontCamera && cameraEnabled) {
                    torchEnabled = true
                    runCatching { boundCamera?.cameraControl?.enableTorch(true) }
                    NexaCameraSessionCoordinator.validateFlash(true)
                    NexaVisionSession.updateState { it.copy(torchEnabled = true) }
                } else {
                    statusText = "Flash unavailable on current camera."
                }
            }
            NexaBus.CameraVoiceCommand.TORCH_OFF -> {
                torchEnabled = false
                runCatching { boundCamera?.cameraControl?.enableTorch(false) }
                NexaCameraSessionCoordinator.validateFlash(false)
                NexaVisionSession.updateState { it.copy(torchEnabled = false) }
            }
            NexaBus.CameraVoiceCommand.ZOOM_IN -> {
                val zs = boundCamera?.cameraInfo?.zoomState?.value
                if (zs != null) {
                    val target = (zs.zoomRatio * 1.5f).coerceIn(zs.minZoomRatio, zs.maxZoomRatio)
                    runCatching { boundCamera?.cameraControl?.setZoomRatio(target) }
                    statusText = "${"%.1f".format(target)}x · Exp ${coordState.exposureIndex}"
                }
            }
            NexaBus.CameraVoiceCommand.ZOOM_OUT -> {
                val zs = boundCamera?.cameraInfo?.zoomState?.value
                if (zs != null) {
                    val target = (zs.zoomRatio / 1.5f).coerceIn(zs.minZoomRatio, zs.maxZoomRatio)
                    runCatching { boundCamera?.cameraControl?.setZoomRatio(target) }
                    statusText = "${"%.1f".format(target)}x · Exp ${coordState.exposureIndex}"
                }
            }
            NexaBus.CameraVoiceCommand.CAPTURE -> captureCurrentFrame()
            NexaBus.CameraVoiceCommand.CLOSE -> onClose()
        }
    }

    // Consume structured coordinator commands from NexaToolRegistry
    LaunchedEffect(pendingCoordCmd) {
        val c = pendingCoordCmd ?: return@LaunchedEffect
        NexaCameraSessionCoordinator.consumeCommand()
        when (c) {
            is CameraControlCommand.Start -> { cameraEnabled = true; visionMode = c.mode; capturedPhoto = null }
            CameraControlCommand.Stop -> onClose()
            CameraControlCommand.SwitchFront -> {
                capturedPhoto = null; photoFromGallery = false
                useFrontCamera = true; torchEnabled = false
                runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            }
            CameraControlCommand.SwitchRear -> { capturedPhoto = null; photoFromGallery = false; useFrontCamera = false }
            is CameraControlCommand.SetFlash -> {
                if (hasFlash && !useFrontCamera && cameraEnabled) {
                    torchEnabled = c.enabled
                    runCatching { boundCamera?.cameraControl?.enableTorch(c.enabled) }
                }
            }
            CameraControlCommand.ToggleFlash -> {
                if (hasFlash && !useFrontCamera && cameraEnabled) {
                    val next = !torchEnabled
                    torchEnabled = next
                    runCatching { boundCamera?.cameraControl?.enableTorch(next) }
                }
            }
            is CameraControlCommand.SetZoom -> {
                val zs = boundCamera?.cameraInfo?.zoomState?.value
                if (zs != null) {
                    val clamped = c.ratio.coerceIn(zs.minZoomRatio, zs.maxZoomRatio)
                    runCatching { boundCamera?.cameraControl?.setZoomRatio(clamped) }
                    statusText = "${"%.1f".format(clamped)}x · Exp ${coordState.exposureIndex}"
                }
            }
            CameraControlCommand.ZoomIn -> {
                val zs = boundCamera?.cameraInfo?.zoomState?.value
                if (zs != null) {
                    val clamped = (zs.zoomRatio + 0.5f).coerceIn(zs.minZoomRatio, zs.maxZoomRatio)
                    runCatching { boundCamera?.cameraControl?.setZoomRatio(clamped) }
                    statusText = "${"%.1f".format(clamped)}x · Exp ${coordState.exposureIndex}"
                }
            }
            CameraControlCommand.ZoomOut -> {
                val zs = boundCamera?.cameraInfo?.zoomState?.value
                if (zs != null) {
                    val clamped = (zs.zoomRatio - 0.5f).coerceIn(zs.minZoomRatio, zs.maxZoomRatio)
                    runCatching { boundCamera?.cameraControl?.setZoomRatio(clamped) }
                    statusText = "${"%.1f".format(clamped)}x · Exp ${coordState.exposureIndex}"
                }
            }
            CameraControlCommand.FocusCenter -> {
                val pv = previewViewRef
                val cam = boundCamera
                if (pv != null && cam != null) {
                    val point = pv.meteringPointFactory.createPoint(pv.width / 2f, pv.height / 2f)
                    runCatching { cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build()) }
                    NexaCameraSessionCoordinator.updateFocusState("focused")
                    statusText = "Focusing…"
                }
            }
            is CameraControlCommand.SetExposure -> {
                val cam = boundCamera
                if (cam != null) {
                    val range = cam.cameraInfo.exposureState.exposureCompensationRange
                    val clamped = c.index.coerceIn(range.lower, range.upper)
                    runCatching { cam.cameraControl.setExposureCompensationIndex(clamped) }
                    statusText = "${"%.1f".format(coordState.zoomRatio)}x · Exp $clamped"
                }
            }
            CameraControlCommand.CapturePhoto -> captureCurrentFrame()
            CameraControlCommand.ExplainScene -> explainSceneNow(speakOut = false)
        }
    }

    // Obtain ProcessCameraProvider once
    LaunchedEffect(granted) {
        if (granted && cameraProvider == null) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                { cameraProvider = runCatching { future.get() }.getOrNull() },
                ContextCompat.getMainExecutor(context)
            )
        }
    }

    // Bind CameraX Preview + ImageCapture + ImageAnalysis
    LaunchedEffect(cameraEnabled, granted, useFrontCamera, cameraProvider, previewViewRef, visionMode, yoloDetector) {
        val provider = cameraProvider ?: return@LaunchedEffect
        val pv = previewViewRef ?: return@LaunchedEffect
        if (!granted || !cameraEnabled || capturedPhoto != null) {
            runCatching { provider.unbindAll() }
            boundCamera = null
            return@LaunchedEffect
        }
        runCatching {
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
            val imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            imageCaptureRef = imageCapture

            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                val now = System.currentTimeMillis()
                if (now - lastAnalysisMs.get() < 450L || !analyzing.compareAndSet(false, true)) {
                    imageProxy.close()
                    return@setAnalyzer
                }
                lastAnalysisMs.set(now)
                val mediaImg = imageProxy.image
                if (mediaImg == null) {
                    analyzing.set(false)
                    imageProxy.close()
                    return@setAnalyzer
                }
                val rot = imageProxy.imageInfo.rotationDegrees
                // Push a lightweight rotated JPEG snapshot into MultimodalSessionManager so voice
                // questions ("Ki dekhisa?", "Eitu ki ase?", "What can you see?") send REAL image bytes to Gemini Vision.
                runCatching {
                    val rawBmp = imageProxy.toBitmap()
                    val oriented = if (rot != 0) {
                        val m = Matrix().apply { postRotate(rot.toFloat()) }
                        Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true).also {
                            if (it !== rawBmp && !rawBmp.isRecycled) rawBmp.recycle()
                        }
                    } else rawBmp
                    val maxDim = 640
                    val scaledForVlm = if (oriented.width > maxDim || oriented.height > maxDim) {
                        val scale = maxDim.toFloat() / maxOf(oriented.width, oriented.height).toFloat()
                        val nw = (oriented.width * scale).toInt().coerceAtLeast(1)
                        val nh = (oriented.height * scale).toInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(oriented, nw, nh, true).also {
                            if (it !== oriented && !oriented.isRecycled) oriented.recycle()
                        }
                    } else oriented
                    if (ai.nexa.personal.power.HandGestureEngine.isEnabled()) {
                        if (!ai.nexa.personal.power.HandGestureEngine.isModelReady(context)) {
                            statusText = "Downloading Hand Gesture model (~7.8 MB) for offline gestures…"
                            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                val (_, dlMsg) = ai.nexa.personal.power.HandGestureEngine.ensureModelDownloadedSync(context)
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                    statusText = dlMsg
                                }
                            }
                        } else {
                        runCatching {
                            val mpClass = Class.forName("com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker")
                            val modelFile = ai.nexa.personal.power.HandGestureEngine.modelFile(context)
                            if (modelFile.exists() && mpClass != null) {
                                val mpImg = com.google.mediapipe.framework.image.BitmapImageBuilder(scaledForVlm).build()
                                val baseOpts = com.google.mediapipe.tasks.core.BaseOptions.builder()
                                    .setModelAssetPath(modelFile.absolutePath)
                                    .build()
                                val opts = com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker.HandLandmarkerOptions.builder()
                                    .setBaseOptions(baseOpts)
                                    .setNumHands(1)
                                    .build()
                                val landmarker = com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker.createFromOptions(context, opts)
                                val res = landmarker.detect(mpImg)
                                landmarker.close()
                                val hand = res.landmarks().firstOrNull()
                                if (hand != null && hand.size >= 21) {
                                    val g = ai.nexa.personal.power.HandGestureEngine.classifyLandmarks(
                                        wristY = hand[0].y(),
                                        thumbTipX = hand[4].x(), thumbTipY = hand[4].y(),
                                        indexTipX = hand[8].x(), indexTipY = hand[8].y(), indexPipY = hand[6].y(),
                                        middleTipY = hand[12].y(), middlePipY = hand[10].y(),
                                        ringTipY = hand[16].y(), ringPipY = hand[14].y(),
                                        pinkyTipY = hand[20].y(), pinkyPipY = hand[18].y()
                                    )
                                    if (g != null && ai.nexa.personal.power.HandGestureEngine.shouldTriggerWithCooldown()) {
                                        val msg = ai.nexa.personal.power.HandGestureEngine.dispatchGestureAction(context, g)
                                        statusText = msg
                                    }
                                }
                            }
                        }
                        }
                    }
                    val out = java.io.ByteArrayOutputStream()
                    scaledForVlm.compress(Bitmap.CompressFormat.JPEG, 65, out)
                    if (!scaledForVlm.isRecycled) scaledForVlm.recycle()
                    val bytes = out.toByteArray()
                    if (bytes.isNotEmpty() && bytes.size <= ai.nexa.personal.ai.GeminiVisionClient.MAX_JPEG_BYTES) {
                        MultimodalSessionManager.onFrameUpdated(bytes)
                        NexaCameraSessionCoordinator.markFrameAnalyzed(yoloDetector?.backendName ?: "CameraX Live")
                    }
                }
                when (visionMode) {
                    "ocr" -> {
                        val input = InputImage.fromMediaImage(mediaImg, rot)
                        textRecognizer.process(input)
                            .addOnSuccessListener { visionText ->
                                val clean = visionText.text.trim()
                                liveOcrText = clean
                                if (clean.isNotEmpty()) {
                                    NexaVisionSession.updateOcr(clean)
                                    statusText = clean.take(180)
                                }
                            }
                            .addOnCompleteListener { analyzing.set(false); imageProxy.close() }
                    }
                    "qr" -> {
                        val input = InputImage.fromMediaImage(mediaImg, rot)
                        barcodeScanner.process(input)
                            .addOnSuccessListener { list ->
                                val vals = list.mapNotNull { it.rawValue }.distinct()
                                liveBarcodes = vals
                                if (vals.isNotEmpty()) {
                                    NexaVisionSession.updateBarcodes(vals)
                                    statusText = vals.joinToString(" · ")
                                }
                            }
                            .addOnCompleteListener { analyzing.set(false); imageProxy.close() }
                    }
                    else -> {
                        val activeDet = yoloDetector
                        if (activeDet != null) {
                            runCatching {
                                val raw = imageProxy.toBitmap()
                                val rotated = if (rot != 0) {
                                    val m = Matrix().apply { postRotate(rot.toFloat()) }
                                    Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also {
                                        if (it !== raw && !raw.isRecycled) raw.recycle()
                                    }
                                } else raw
                                val boxes = activeDet.detect(rotated)
                                if (!rotated.isRecycled) rotated.recycle()
                                liveBoxes = boxes
                                NexaVisionSession.updateDetections(boxes, activeDet.backendName)
                                if (boxes.isNotEmpty() && (visionMode == "yolo" || visionMode == "auto")) {
                                    val top = boxes.maxByOrNull { it.confidence }
                                    if (top != null && statusText.isBlank()) {
                                        statusText = "${top.label} (${(top.confidence * 100).toInt()}%)"
                                    }
                                }
                            }.onFailure { err ->
                                statusText = "Vision error: ${err.localizedMessage ?: "detector failed"}"
                            }
                            analyzing.set(false)
                            imageProxy.close()
                        } else {
                            val input = InputImage.fromMediaImage(mediaImg, rot)
                            mlKitObjectDetector.process(input)
                                .addOnSuccessListener { objs ->
                                    val w = imageProxy.width.toFloat().coerceAtLeast(1f)
                                    val h = imageProxy.height.toFloat().coerceAtLeast(1f)
                                    val boxes = objs.mapNotNull { o ->
                                        val lbl = o.labels.maxByOrNull { it.confidence }
                                        val b = o.boundingBox
                                        DetectedObjectBox(
                                            label = lbl?.text?.ifBlank { "object" } ?: "object",
                                            confidence = lbl?.confidence ?: 0.5f,
                                            left = (b.left / w).coerceIn(0f, 1f),
                                            top = (b.top / h).coerceIn(0f, 1f),
                                            right = (b.right / w).coerceIn(0f, 1f),
                                            bottom = (b.bottom / h).coerceIn(0f, 1f)
                                        )
                                    }
                                    liveBoxes = boxes
                                    NexaVisionSession.updateDetections(boxes, "ML Kit")
                                }
                                .addOnCompleteListener { analyzing.set(false); imageProxy.close() }
                        }
                    }
                }
            }

            val selector = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            provider.unbindAll()
            val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis, imageCapture)
            boundCamera = cam
            hasFlash = cam.cameraInfo.hasFlashUnit()
            val zs = cam.cameraInfo.zoomState.value
            val expState = cam.cameraInfo.exposureState
            NexaCameraSessionCoordinator.updatePermission(true)
            NexaCameraSessionCoordinator.updateHardwareCapabilities(
                useFrontCamera = useFrontCamera,
                flashSupported = hasFlash,
                minZoom = zs?.minZoomRatio ?: 1.0f,
                maxZoom = zs?.maxZoomRatio ?: 1.0f,
                zoomRatio = zs?.zoomRatio ?: 1.0f,
                minExposure = expState.exposureCompensationRange.lower,
                maxExposure = expState.exposureCompensationRange.upper,
                exposureIndex = expState.exposureCompensationIndex,
                visionEngine = yoloDetector?.backendName ?: "ML Kit Offline"
            )
            if (torchEnabled && hasFlash && !useFrontCamera) {
                cam.cameraControl.enableTorch(true)
            }
        }.onFailure { err ->
            val msg = "Camera could not start: ${err.localizedMessage ?: "unknown error"}"
            statusText = msg
            NexaCameraSessionCoordinator.markError(msg)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                NexaCameraSessionCoordinator.updatePermission(granted)
            } else if (event == Lifecycle.Event.ON_PAUSE) {
                NexaCameraSessionCoordinator.markPaused()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { cameraProvider?.unbindAll() }
            runCatching { yoloDetector?.close() }
            runCatching { analysisExecutor.shutdownNow() }
            NexaCameraSessionCoordinator.markSessionStopped()
            MultimodalSessionManager.onCameraStopped()
            NexaVisionSession.clearSession()
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "watch-dot")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "watch-alpha"
    )

    val pillText = when {
        !granted -> "Permission needed"
        photoFromGallery && capturedPhoto != null -> "Nexa is looking"
        capturedPhoto != null -> "Photo captured"
        !cameraEnabled -> "Camera paused"
        else -> "Nexa is watching"
    }
    val pillColor = when {
        !granted || !cameraEnabled -> CamAmber
        else -> CamEmerald
    }

    // Full-screen edge-to-edge native CameraX layout matching nexa-camera-m6376e.html
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF22304A), Color(0xFF0B0B14), CamBg),
                    radius = 1400f
                )
            )
    ) {
        // 1. Live CameraX Preview or Captured/Selected Image
        val displayPhoto = capturedPhoto
        if (displayPhoto != null) {
            Image(
                bitmap = displayPhoto.asImageBitmap(),
                contentDescription = "Captured camera image",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (granted && cameraEnabled) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    }.also { previewViewRef = it }
                }
            )
        }

        // Bounding boxes overlay (real EfficientDet / ML Kit detections only)
        val boxesToDraw = if (displayPhoto != null) photoBoxes else liveBoxes
        if (boxesToDraw.isNotEmpty()) {
            Canvas(Modifier.fillMaxSize()) {
                for (box in boxesToDraw) {
                    val l = box.left * size.width
                    val t = box.top * size.height
                    val r = box.right * size.width
                    val b = box.bottom * size.height
                    drawRect(
                        color = CamCyan,
                        topLeft = Offset(l, t),
                        size = Size((r - l).coerceAtLeast(1f), (b - t).coerceAtLeast(1f)),
                        style = Stroke(width = 3.dp.toPx())
                    )
                }
            }
        }

        // 2. Top & bottom gradient scrim for crisp glass contrast
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0xAA000000),
                        0.18f to Color.Transparent,
                        0.55f to Color.Transparent,
                        1.0f to Color(0xF007070D)
                    )
                )
        )

        // 3. Top bar: "● Nexa is watching" pill + History toggle circle
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val visionAccent = LocalNexaAccent.current
            val visionSecondary = LocalNexaTheme.current.secondaryColor
            Row(
                modifier = Modifier
                    .nexaLiquidGlass(accent = pillColor, secondary = visionSecondary, radius = 999.dp, selected = true)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .alpha(if (granted && cameraEnabled && capturedPhoto == null) dotAlpha else 1f)
                        .clip(CircleShape)
                        .background(pillColor)
                )
                Text(
                    pillText,
                    color = pillColor,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Vision History toggle button (on-device consent)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .nexaLiquidGlass(accent = visionAccent, secondary = visionSecondary, radius = 22.dp, selected = historyConsent)
                    .clickable {
                        val next = !historyConsent
                        historyConsent = next
                        NexaPrefs.visionHistoryConsent = next
                        statusText = if (next) {
                            "Vision history: on (stored on-device with your consent)"
                        } else {
                            "Vision history: off"
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("🕘", fontSize = 18.sp)
            }
        }

        // 4. Floating result pill (only visible when text is non-empty)
        val bannerText = when {
            statusText.isNotBlank() -> statusText
            boxesToDraw.isNotEmpty() -> boxesToDraw.take(3).joinToString(" · ") { "${it.label} (${(it.confidence * 100).toInt()}%)" }
            liveBarcodes.isNotEmpty() -> liveBarcodes.joinToString(" · ")
            liveOcrText.isNotBlank() -> liveOcrText.take(180)
            else -> ""
        }
        if (bannerText.isNotBlank()) {
            val bannerAccent = LocalNexaAccent.current
            val bannerSecondary = LocalNexaTheme.current.secondaryColor
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 74.dp, start = 20.dp, end = 20.dp)
                    .nexaLiquidGlass(accent = bannerAccent, secondary = bannerSecondary, radius = 14.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    bannerText,
                    color = Color.White,
                    fontSize = 12.5.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }

        // 5. Floating Glassmorphism Bottom Dock (matches nexa-camera-m6376e.html)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .heightIn(max = 430.dp)
                .shadow(28.dp, RoundedCornerShape(30.dp), ambientColor = CamViolet.copy(alpha = 0.30f))
                .clip(RoundedCornerShape(30.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(0xE61B2944), Color(0xF00D1020), Color(0xEC171329))
                    )
                )
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(CamCyan.copy(alpha = 0.66f), Color(0x1FFFFFFF), CamViolet.copy(alpha = 0.73f))
                    ),
                    shape = RoundedCornerShape(30.dp)
                )
                .verticalScroll(rememberScrollState())
                .padding(top = 12.dp, bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            // Subtle handle bar
            Box(
                Modifier
                    .width(42.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color(0x40FFFFFF))
            )

            // Row 1 — Tools (#tools): Zoom −, Zoom +, Focus, Exp −, Exp +, Flash
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CamToolChip("Zoom −") {
                    NexaCameraSessionCoordinator.validateAndSetZoom(coordState.zoomRatio - 0.5f)
                }
                CamToolChip("Zoom +") {
                    NexaCameraSessionCoordinator.validateAndSetZoom(coordState.zoomRatio + 0.5f)
                }
                CamToolChip("Focus") {
                    NexaCameraSessionCoordinator.dispatch(CameraControlCommand.FocusCenter)
                }
                CamToolChip("Exp −") {
                    NexaCameraSessionCoordinator.validateAndSetExposure(coordState.exposureIndex - 1)
                }
                CamToolChip("Exp +") {
                    NexaCameraSessionCoordinator.validateAndSetExposure(coordState.exposureIndex + 1)
                }
                if (hasFlash && !useFrontCamera && cameraEnabled) {
                    CamToolChip(if (torchEnabled) "Flash ON" else "Flash OFF", highlighted = torchEnabled) {
                        val next = !torchEnabled
                        torchEnabled = next
                        runCatching { boundCamera?.cameraControl?.enableTorch(next) }
                        NexaCameraSessionCoordinator.validateFlash(next)
                    }
                }
            }

            // Row 2 — Quick actions: ✨ Explain scene, 📸 Capture, 🔊 Speak
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                CamActionChip("✨ Explain scene") { explainSceneNow(speakOut = true) }
                CamActionChip("📸 Capture") { captureCurrentFrame() }
                CamActionChip("🔊 Speak") { explainSceneNow(speakOut = true) }
            }

            // Row 3 — Vision Modes (#modes): Auto, Objects, OCR / Receipt, QR / Barcode, Explain Scene
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val modes = listOf(
                    "auto" to "Auto",
                    "yolo" to "Objects",
                    "ocr" to "OCR / Receipt",
                    "qr" to "QR / Barcode",
                    "explain" to "Explain Scene"
                )
                modes.forEach { (id, label) ->
                    CamModeChip(
                        label = label,
                        active = visionMode == id,
                        onClick = {
                            visionMode = id
                            if (id == "explain") {
                                // Explicit Explain Scene action speaks through the NEXA voice.
                                explainSceneNow(speakOut = true)
                            } else {
                                statusText = "$label mode"
                            }
                        }
                    )
                }
            }

            // Divider hairline
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0x1AFFFFFF))
            )

            // Row 4 — Main Control Bar (.ctl): Gallery | Close (Red Glowing) | Flip Camera
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Gallery button (54.dp)
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(CamCyan.copy(alpha = 0.22f), CamViolet.copy(alpha = 0.28f))))
                        .border(1.dp, CamBorder, CircleShape)
                        .clickable { galleryPicker.launch("image/*") },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(Modifier.size(22.dp)) {
                        val s = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        drawRect(Color.White, Offset(size.width * 0.12f, size.height * 0.18f), Size(size.width * 0.76f, size.height * 0.64f), style = s)
                        drawCircle(Color.White, radius = size.minDimension * 0.08f, center = Offset(size.width * 0.34f, size.height * 0.38f))
                        val path = androidx.compose.ui.graphics.Path().apply {
                            moveTo(size.width * 0.14f, size.height * 0.76f)
                            lineTo(size.width * 0.38f, size.height * 0.52f)
                            lineTo(size.width * 0.56f, size.height * 0.68f)
                            lineTo(size.width * 0.70f, size.height * 0.55f)
                            lineTo(size.width * 0.86f, size.height * 0.76f)
                        }
                        drawPath(path, Color.White, style = s)
                    }
                }

                // Close button (70.dp glowing red circle)
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .shadow(24.dp, CircleShape, ambientColor = Color(0xFFF43F5E), spotColor = Color(0xFFF43F5E))
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color(0xFFFF6B72), Color(0xFFD91F3C))))
                        .border(4.dp, Color(0x4DFFFFFF), CircleShape)
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(Modifier.size(26.dp)) {
                        val s = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(Color.White, Offset(size.width * 0.22f, size.height * 0.22f), Offset(size.width * 0.78f, size.height * 0.78f), strokeWidth = s.width, cap = s.cap)
                        drawLine(Color.White, Offset(size.width * 0.78f, size.height * 0.22f), Offset(size.width * 0.22f, size.height * 0.78f), strokeWidth = s.width, cap = s.cap)
                    }
                }

                // Switch Camera / Go Live button (54.dp)
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(CamCyan.copy(alpha = 0.22f), CamViolet.copy(alpha = 0.28f))))
                        .border(1.dp, CamBorder, CircleShape)
                        .clickable {
                            if (capturedPhoto != null) {
                                capturedPhoto = null
                                photoFromGallery = false
                                cameraEnabled = true
                                statusText = ""
                                NexaVisionSession.updateState { it.copy(frozen = false, cameraEnabled = true) }
                            } else {
                                useFrontCamera = !useFrontCamera
                                if (useFrontCamera) {
                                    torchEnabled = false
                                    runCatching { boundCamera?.cameraControl?.enableTorch(false) }
                                }
                                NexaVisionSession.updateState { it.copy(useFrontCamera = useFrontCamera, torchEnabled = torchEnabled) }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(Modifier.size(22.dp)) {
                        val s = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        drawRoundRect(
                            Color.White,
                            topLeft = Offset(size.width * 0.1f, size.height * 0.28f),
                            size = Size(size.width * 0.8f, size.height * 0.52f),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
                            style = s
                        )
                        drawCircle(
                            Color.White,
                            radius = size.minDimension * 0.14f,
                            center = Offset(size.width * 0.5f, size.height * 0.54f),
                            style = s
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CamToolChip(label: String, highlighted: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (highlighted) Brush.horizontalGradient(listOf(CamCyan, CamViolet)) else Brush.horizontalGradient(listOf(CamChipBg, CamChipBg)))
            .border(1.dp, if (highlighted) Color.Transparent else CamBorder, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            label,
            color = if (highlighted) CamBg else CamCyanText,
            fontSize = 11.5.sp,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun CamActionChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(CamChipBg)
            .border(1.dp, CamBorder, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(label, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun CamModeChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (active) Brush.horizontalGradient(listOf(CamCyan, CamViolet)) else Brush.horizontalGradient(listOf(CamChipBg, CamChipBg)))
            .border(1.dp, if (active) Color.Transparent else CamBorder, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(
            label,
            color = if (active) CamBg else Color.White,
            fontSize = 12.5.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}
