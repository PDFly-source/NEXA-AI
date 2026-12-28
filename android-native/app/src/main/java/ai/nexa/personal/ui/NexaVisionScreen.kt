package ai.nexa.personal.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.speech.tts.TextToSpeech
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ai.nexa.personal.ai.NexaLocalModelRuntimeManager
import ai.nexa.personal.ai.NexaRemoteConfig
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.service.NexaWakeService
import ai.nexa.personal.vision.DetectedObjectBox
import ai.nexa.personal.vision.EfficientDetMediaPipeDetector
import ai.nexa.personal.vision.NexaVisionModelStore
import ai.nexa.personal.vision.NexaVisionSession
import ai.nexa.personal.vision.OcrResult
import ai.nexa.personal.vision.PaddleOcrEngine
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

@Composable
internal fun NexaVisionModal(initialMode: String = "auto", onClose: () -> Unit) {
    GlassCard(modifier = Modifier.fillMaxWidth(.98f).navigationBarsPadding()) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 880.dp)
                .verticalScroll(rememberScrollState())
        ) {
            NexaNativeCamera(initialMode = initialMode, onClose = onClose)
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NexaNativeCamera(initialMode: String = "auto", onClose: () -> Unit) {
    val context = LocalContext.current
    val accent = LocalNexaAccent.current
    val clipboard = LocalClipboardManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    val visionStore = remember(context) { NexaVisionModelStore(context) }
    var visionMode by remember(initialMode) { mutableStateOf(initialMode) } // "auto" | "yolo" | "ocr" | "qr"
    var cameraEnabled by remember { mutableStateOf(true) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var imageCaptureRef by remember { mutableStateOf<ImageCapture?>(null) }

    var yoloReady by remember { mutableStateOf(visionStore.isObjectDetectorReady()) }
    var ocrReady by remember { mutableStateOf(visionStore.isOcrReady()) }
    var downloadProgress by remember { mutableStateOf(0) }
    var liveBoxes by remember { mutableStateOf<List<DetectedObjectBox>>(emptyList()) }
    var liveOcrText by remember { mutableStateOf("") }
    var liveBarcodes by remember { mutableStateOf<List<String>>(emptyList()) }
    var visionStatus by remember { mutableStateOf("Starting live CameraX Vision…") }
    var capturedPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var photoBoxes by remember { mutableStateOf<List<DetectedObjectBox>>(emptyList()) }
    var ocrResult by remember { mutableStateOf<OcrResult?>(null) }
    var photoQuestion by remember { mutableStateOf("") }
    var photoAnswer by remember { mutableStateOf("") }
    var photoBusy by remember { mutableStateOf(false) }
    var historyConsent by remember { mutableStateOf(NexaPrefs.visionHistoryConsent) }
    val history by NexaVisionSession.history.collectAsState()
    val photoScope = rememberCoroutineScope()

    val tts = remember(context) {
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                runCatching { instance?.setLanguage(Locale.US) }
            }
        }
        instance
    }

    LaunchedEffect(Unit) {
        NexaVisionSession.loadHistory()
        NexaVisionSession.updateState { it.copy(cameraOpen = true, cameraEnabled = true, mode = initialMode) }
    }

    LaunchedEffect(cameraEnabled, granted) {
        if (cameraEnabled && granted) {
            val shouldAnnounce = ai.nexa.personal.ai.MultimodalSessionManager.onCameraStarted(useFrontCamera)
            if (shouldAnnounce) {
                runCatching {
                    tts.speak(
                        ai.nexa.personal.ai.MultimodalSessionManager.CAMERA_ANNOUNCEMENT_HI_EN,
                        TextToSpeech.QUEUE_FLUSH,
                        null,
                        "nexa-camera-ready"
                    )
                }
            }
        } else {
            ai.nexa.personal.ai.MultimodalSessionManager.onCameraStopped()
        }
    }

    val photoCapture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        capturedPhoto = bitmap
        photoAnswer = ""
        photoBoxes = emptyList()
        ocrResult = null
        visionStatus = if (bitmap == null) "No photo captured." else "Photo ready for EfficientDet-Lite0 / OCR or NEXA Q&A."
    }
    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()?.let { bmp ->
                capturedPhoto = bmp
                photoAnswer = ""
                photoBoxes = emptyList()
                ocrResult = null
                visionStatus = "Image loaded from gallery."
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            ai.nexa.personal.vision.NexaCameraSessionCoordinator.markSessionStopped()
            ai.nexa.personal.ai.MultimodalSessionManager.onCameraStopped()
            NexaVisionSession.clearSession()
            runCatching { tts.stop(); tts.shutdown() }
        }
    }
    LaunchedEffect(Unit) { if (!granted) permission.launch(android.Manifest.permission.CAMERA) }

    Column(
        Modifier
            .fillMaxWidth()
            .nexaGlassPanel(accent = accent, secondary = LocalNexaTheme.current.secondaryColor, radius = 22.dp)
            .padding(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("NEXA LIVE VISION", color = accent, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (cameraEnabled && granted) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xCC0D1117))
                        .border(1.dp, Color(0x6622C55E), RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF22C55E))
                            .padding(horizontal = 4.dp)
                    )
                    Text(
                        "Nexa is watching",
                        color = Color(0xFFF0FDF4),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.padding(horizontal = 4.dp))
            }
            Text("✕", color = NexaText, modifier = Modifier.clickable(onClick = onClose).padding(6.dp))
        }
        Spacer(Modifier.height(6.dp))

        // Execute voice-driven CameraX actions emitted by NexaRouter
        val pendingCameraCommand by ai.nexa.personal.core.NexaBus.cameraCommand.collectAsState()
        LaunchedEffect(pendingCameraCommand) {
            val cmd = pendingCameraCommand ?: return@LaunchedEffect
            ai.nexa.personal.core.NexaBus.consumeCameraCommand()
            when (cmd) {
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.SWITCH_FRONT -> {
                    useFrontCamera = true
                    torchEnabled = false
                    runCatching { boundCamera?.cameraControl?.enableTorch(false) }
                    NexaVisionSession.updateState { it.copy(useFrontCamera = true, torchEnabled = false) }
                    visionStatus = "Switched to front camera."
                }
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.SWITCH_BACK -> {
                    useFrontCamera = false
                    NexaVisionSession.updateState { it.copy(useFrontCamera = false) }
                    visionStatus = "Switched to rear camera."
                }
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.TORCH_ON -> {
                    if (hasFlash && !useFrontCamera && cameraEnabled) {
                        torchEnabled = true
                        runCatching { boundCamera?.cameraControl?.enableTorch(true) }
                        NexaVisionSession.updateState { it.copy(torchEnabled = true) }
                        visionStatus = "Flash turned on."
                    } else {
                        visionStatus = "Flash is unavailable on the current camera."
                    }
                }
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.TORCH_OFF -> {
                    torchEnabled = false
                    runCatching { boundCamera?.cameraControl?.enableTorch(false) }
                    NexaVisionSession.updateState { it.copy(torchEnabled = false) }
                    visionStatus = "Flash turned off."
                }
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.ZOOM_IN -> {
                    val zs = boundCamera?.cameraInfo?.zoomState?.value
                    if (zs != null) {
                        val target = (zs.zoomRatio * 1.5f).coerceIn(zs.minZoomRatio, zs.maxZoomRatio)
                        runCatching { boundCamera?.cameraControl?.setZoomRatio(target) }
                        visionStatus = "Zoomed in (${"%.1f".format(target)}x)."
                    }
                }
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.ZOOM_OUT -> {
                    val zs = boundCamera?.cameraInfo?.zoomState?.value
                    if (zs != null) {
                        val target = (zs.zoomRatio / 1.5f).coerceIn(zs.minZoomRatio, zs.maxZoomRatio)
                        runCatching { boundCamera?.cameraControl?.setZoomRatio(target) }
                        visionStatus = "Zoomed out (${"%.1f".format(target)}x)."
                    }
                }
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.CAPTURE -> {
                    val ic = imageCaptureRef
                    if (cameraEnabled && granted && ic != null) {
                        ic.takePicture(
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) {
                                    runCatching {
                                        val raw = image.toBitmap()
                                        val rot = image.imageInfo.rotationDegrees
                                        val rotated = if (rot != 0) {
                                            val m = Matrix().apply { postRotate(rot.toFloat()) }
                                            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also {
                                                if (it !== raw && !raw.isRecycled) raw.recycle()
                                            }
                                        } else raw
                                        capturedPhoto = rotated
                                        photoBoxes = liveBoxes
                                        NexaVisionSession.updateState { it.copy(frozen = true) }
                                        visionStatus = "Captured frame via CameraX ImageCapture."
                                    }.onFailure {
                                        capturedPhoto = previewViewRef?.bitmap
                                    }
                                    image.close()
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    visionStatus = "Capture failed: ${exception.message ?: "camera error"}"
                                }
                            }
                        )
                    } else {
                        visionStatus = "Camera is not ready to capture."
                    }
                }
                ai.nexa.personal.core.NexaBus.CameraVoiceCommand.CLOSE -> {
                    onClose()
                }
            }
        }

        // Execute structured commands emitted by NexaToolRegistry / NexaRouter via NexaCameraSessionCoordinator
        val pendingCoordCmd by ai.nexa.personal.vision.NexaCameraSessionCoordinator.pendingCommand.collectAsState()
        val coordState by ai.nexa.personal.vision.NexaCameraSessionCoordinator.state.collectAsState()
        LaunchedEffect(pendingCoordCmd) {
            val c = pendingCoordCmd ?: return@LaunchedEffect
            ai.nexa.personal.vision.NexaCameraSessionCoordinator.consumeCommand()
            when (c) {
                is ai.nexa.personal.vision.CameraControlCommand.Start -> {
                    cameraEnabled = true
                    visionMode = c.mode
                }
                ai.nexa.personal.vision.CameraControlCommand.Stop -> onClose()
                ai.nexa.personal.vision.CameraControlCommand.SwitchFront -> {
                    useFrontCamera = true
                    torchEnabled = false
                    runCatching { boundCamera?.cameraControl?.enableTorch(false) }
                }
                ai.nexa.personal.vision.CameraControlCommand.SwitchRear -> {
                    useFrontCamera = false
                }
                is ai.nexa.personal.vision.CameraControlCommand.SetFlash -> {
                    if (hasFlash && !useFrontCamera && cameraEnabled) {
                        torchEnabled = c.enabled
                        runCatching { boundCamera?.cameraControl?.enableTorch(c.enabled) }
                    }
                }
                ai.nexa.personal.vision.CameraControlCommand.ToggleFlash -> {
                    if (hasFlash && !useFrontCamera && cameraEnabled) {
                        val next = !torchEnabled
                        torchEnabled = next
                        runCatching { boundCamera?.cameraControl?.enableTorch(next) }
                    }
                }
                is ai.nexa.personal.vision.CameraControlCommand.SetZoom -> {
                    val zs = boundCamera?.cameraInfo?.zoomState?.value
                    if (zs != null) {
                        val clamped = c.ratio.coerceIn(zs.minZoomRatio, zs.maxZoomRatio)
                        runCatching { boundCamera?.cameraControl?.setZoomRatio(clamped) }
                        visionStatus = "Zoom set to ${"%.1f".format(clamped)}x."
                    }
                }
                ai.nexa.personal.vision.CameraControlCommand.ZoomIn -> {
                    val zs = boundCamera?.cameraInfo?.zoomState?.value
                    if (zs != null) {
                        val clamped = (zs.zoomRatio * 1.5f).coerceIn(zs.minZoomRatio, zs.maxZoomRatio)
                        runCatching { boundCamera?.cameraControl?.setZoomRatio(clamped) }
                        visionStatus = "Zoomed in (${"%.1f".format(clamped)}x)."
                    }
                }
                ai.nexa.personal.vision.CameraControlCommand.ZoomOut -> {
                    val zs = boundCamera?.cameraInfo?.zoomState?.value
                    if (zs != null) {
                        val clamped = (zs.zoomRatio / 1.5f).coerceIn(zs.minZoomRatio, zs.maxZoomRatio)
                        runCatching { boundCamera?.cameraControl?.setZoomRatio(clamped) }
                        visionStatus = "Zoomed out (${"%.1f".format(clamped)}x)."
                    }
                }
                ai.nexa.personal.vision.CameraControlCommand.FocusCenter -> {
                    val pv = previewViewRef
                    val cam = boundCamera
                    if (pv != null && cam != null) {
                        val point = pv.meteringPointFactory.createPoint(pv.width / 2f, pv.height / 2f)
                        runCatching { cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point).build()) }
                        ai.nexa.personal.vision.NexaCameraSessionCoordinator.updateFocusState("focused")
                        visionStatus = "Autofocus triggered at center."
                    }
                }
                is ai.nexa.personal.vision.CameraControlCommand.SetExposure -> {
                    val cam = boundCamera
                    if (cam != null) {
                        val range = cam.cameraInfo.exposureState.exposureCompensationRange
                        val clamped = c.index.coerceIn(range.lower, range.upper)
                        runCatching { cam.cameraControl.setExposureCompensationIndex(clamped) }
                        visionStatus = "Exposure set to $clamped."
                    }
                }
                ai.nexa.personal.vision.CameraControlCommand.CapturePhoto -> {
                    ai.nexa.personal.core.NexaBus.requestCameraCommand(ai.nexa.personal.core.NexaBus.CameraVoiceCommand.CAPTURE)
                }
                ai.nexa.personal.vision.CameraControlCommand.ExplainScene -> {
                    visionStatus = NexaVisionSession.describeCurrentScene("explain the scene")
                }
            }
        }

        // CAMERA Section (responsive FlowRow — zero horizontal clipping)
        Text("CAMERA", color = NexaText.copy(alpha = 0.65f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(3.dp))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Choice(if (cameraEnabled) "Camera: ON" else "Camera: OFF", cameraEnabled) {
                cameraEnabled = !cameraEnabled
                if (!cameraEnabled) {
                    torchEnabled = false
                    ai.nexa.personal.vision.NexaCameraSessionCoordinator.markSessionStopped()
                }
                NexaVisionSession.updateState { it.copy(cameraEnabled = cameraEnabled, torchEnabled = torchEnabled) }
            }
            Choice(if (useFrontCamera) "Front Cam" else "Rear Cam", useFrontCamera) {
                useFrontCamera = !useFrontCamera
                if (useFrontCamera) torchEnabled = false
                NexaVisionSession.updateState { it.copy(useFrontCamera = useFrontCamera, torchEnabled = torchEnabled) }
            }
            if (hasFlash && !useFrontCamera && cameraEnabled) {
                Choice(if (torchEnabled) "Flash: ON" else "Flash: OFF", torchEnabled) {
                    val next = !torchEnabled
                    torchEnabled = next
                    runCatching { boundCamera?.cameraControl?.enableTorch(next) }
                    ai.nexa.personal.vision.NexaCameraSessionCoordinator.validateFlash(next)
                    NexaVisionSession.updateState { it.copy(torchEnabled = next) }
                }
            }
            if (cameraEnabled && granted) {
                Choice("Capture", capturedPhoto != null) {
                    val ic = imageCaptureRef
                    if (ic != null) {
                        ic.takePicture(
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) {
                                    runCatching {
                                        val raw = image.toBitmap()
                                        val rot = image.imageInfo.rotationDegrees
                                        val rotated = if (rot != 0) {
                                            val m = Matrix().apply { postRotate(rot.toFloat()) }
                                            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also {
                                                if (it !== raw && !raw.isRecycled) raw.recycle()
                                            }
                                        } else raw
                                        capturedPhoto = rotated
                                        photoBoxes = liveBoxes
                                        NexaVisionSession.updateState { it.copy(frozen = true) }
                                        visionStatus = "Captured frame via CameraX ImageCapture."
                                    }.onFailure {
                                        capturedPhoto = previewViewRef?.bitmap
                                    }
                                    image.close()
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    val fallback = previewViewRef?.bitmap
                                    if (fallback != null) {
                                        capturedPhoto = fallback
                                        photoBoxes = liveBoxes
                                        visionStatus = "Frame captured from preview."
                                    } else {
                                        visionStatus = "Capture failed: ${exception.localizedMessage}"
                                    }
                                }
                            }
                        )
                    } else {
                        val bmp = previewViewRef?.bitmap
                        if (bmp != null) {
                            capturedPhoto = bmp
                            photoBoxes = liveBoxes
                            visionStatus = "Frame captured from live preview."
                        } else {
                            visionStatus = "Preview frame not ready yet."
                        }
                    }
                }
            }
            Choice("Clear", false) {
                capturedPhoto = null
                photoBoxes = emptyList()
                ocrResult = null
                photoAnswer = ""
                photoQuestion = ""
                liveBoxes = emptyList()
                liveOcrText = ""
                liveBarcodes = emptyList()
                NexaVisionSession.clearSession()
                NexaVisionSession.updateState { it.copy(cameraOpen = true, cameraEnabled = cameraEnabled, mode = visionMode) }
                visionStatus = "Visual context cleared."
            }
        }
        Spacer(Modifier.height(6.dp))

        // VISION Section
        Text("VISION", color = NexaText.copy(alpha = 0.65f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(3.dp))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Choice("Auto", visionMode == "auto") { visionMode = "auto" }
            Choice("Objects", visionMode == "yolo") { visionMode = "yolo" }
            Choice("OCR / Receipt", visionMode == "ocr") { visionMode = "ocr" }
            Choice("QR / Barcode", visionMode == "qr") { visionMode = "qr" }
            Choice("Explain Scene", false) {
                val desc = NexaVisionSession.describeCurrentScene("explain the scene")
                visionStatus = desc
                runCatching { tts.speak(desc, TextToSpeech.QUEUE_FLUSH, null, "nexa-explain-scene") }
            }
        }
        Spacer(Modifier.height(6.dp))

        // ADVANCED Section (Zoom, Focus, Exposure, Engine Status)
        if (cameraEnabled && granted) {
            Text(
                "ADVANCED · ${coordState.lifecycleState.label} · ${"%.1f".format(coordState.zoomRatio)}x · Exp ${coordState.exposureIndex}",
                color = NexaText.copy(alpha = 0.65f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(3.dp))
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Choice("Zoom −", false) {
                    ai.nexa.personal.vision.NexaCameraSessionCoordinator.validateAndSetZoom(coordState.zoomRatio / 1.5f)
                }
                Choice("Zoom +", false) {
                    ai.nexa.personal.vision.NexaCameraSessionCoordinator.validateAndSetZoom(coordState.zoomRatio * 1.5f)
                }
                Choice("Focus", false) {
                    ai.nexa.personal.vision.NexaCameraSessionCoordinator.dispatch(ai.nexa.personal.vision.CameraControlCommand.FocusCenter)
                }
                if (coordState.exposureSupported) {
                    Choice("Exp −", false) {
                        ai.nexa.personal.vision.NexaCameraSessionCoordinator.validateAndSetExposure(coordState.exposureIndex - 1)
                    }
                    Choice("Exp +", false) {
                        ai.nexa.personal.vision.NexaCameraSessionCoordinator.validateAndSetExposure(coordState.exposureIndex + 1)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        if (!yoloReady || !ocrReady) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!yoloReady) {
                    Text(
                        "Get EfficientDet-Lite0 (4.4MB)",
                        color = accent, fontSize = 11.sp,
                        modifier = Modifier.nexaGlassRow(accent, radius = 12.dp)
                            .clickable(enabled = !photoBusy) {
                                photoBusy = true
                                downloadProgress = 5
                                photoScope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        visionStore.ensureObjectDetector { pct, msg ->
                                            photoScope.launch(Dispatchers.Main) {
                                                downloadProgress = pct
                                                visionStatus = msg
                                            }
                                        }
                                    }
                                    yoloReady = visionStore.isObjectDetectorReady()
                                    visionStatus = res.fold(
                                        { "EfficientDet-Lite0 INT8 verified (Apache-2.0)." },
                                        { "EfficientDet-Lite0 download failed: ${it.message}" }
                                    )
                                    photoBusy = false
                                }
                            }.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                if (!ocrReady) {
                    Text(
                        "Get PaddleOCRv4 (15MB)",
                        color = accent, fontSize = 11.sp,
                        modifier = Modifier.nexaGlassRow(accent, radius = 12.dp)
                            .clickable(enabled = !photoBusy) {
                                photoBusy = true
                                downloadProgress = 5
                                photoScope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        visionStore.ensureOcr { pct, msg ->
                                            photoScope.launch(Dispatchers.Main) {
                                                downloadProgress = pct
                                                visionStatus = msg
                                            }
                                        }
                                    }
                                    ocrReady = visionStore.isOcrReady()
                                    visionStatus = res.fold(
                                        { "PaddleOCRv4 verified (Apache-2.0)." },
                                        { "PaddleOCR download failed: ${it.message}" }
                                    )
                                    photoBusy = false
                                }
                            }.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            if (photoBusy && downloadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { downloadProgress / 100f },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    color = accent
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        if (granted) {
            val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
            val cameraDisposed = remember { AtomicBoolean(false) }
            val lastAnalyzedAt = remember { AtomicLong(0L) }
            val mlkitDetector = remember {
                ObjectDetection.getClient(
                    ObjectDetectorOptions.Builder()
                        .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
                        .enableMultipleObjects()
                        .enableClassification()
                        .build()
                )
            }
            val mlkitTextRecognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
            val mlkitBarcodeScanner = remember { BarcodeScanning.getClient() }
            val yoloDetector = remember(yoloReady) {
                if (yoloReady) {
                    visionStore.verifiedFile(NexaVisionModelStore.EFFICIENTDET_LITE0_INT8)
                        ?.let { runCatching { EfficientDetMediaPipeDetector(it, context) }.getOrNull() }
                } else null
            }

            DisposableEffect(yoloDetector) {
                onDispose { yoloDetector?.close() }
            }
            DisposableEffect(Unit) {
                cameraDisposed.set(false)
                onDispose {
                    cameraDisposed.set(true)
                    runCatching { cameraProvider?.unbindAll() }
                    runCatching { mlkitDetector.close() }
                    runCatching { mlkitTextRecognizer.close() }
                    runCatching { mlkitBarcodeScanner.close() }
                    analysisExecutor.shutdown()
                }
            }

            // Rebind CameraX whenever cameraEnabled or useFrontCamera changes while keeping live PreviewView visible
            LaunchedEffect(cameraEnabled, useFrontCamera, cameraProvider, previewViewRef, visionMode, yoloDetector) {
                val provider = cameraProvider ?: return@LaunchedEffect
                val pv = previewViewRef ?: return@LaunchedEffect
                if (!cameraEnabled) {
                    runCatching { provider.unbindAll() }
                    boundCamera = null
                    hasFlash = false
                    visionStatus = "Camera turned OFF."
                    return@LaunchedEffect
                }
                runCatching {
                    val preview = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        if (cameraDisposed.get()) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val now = System.currentTimeMillis()
                        val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
                        val isPowerSave = pm?.isPowerSaveMode == true
                        val isThermalThrottled = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q &&
                            (pm?.currentThermalStatus ?: 0) >= android.os.PowerManager.THERMAL_STATUS_MODERATE
                        val minIntervalMs = if (isPowerSave || isThermalThrottled) 850L else 260L
                        if (now - lastAnalyzedAt.get() < minIntervalMs) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        lastAnalyzedAt.set(now)

                        val mediaImage = imageProxy.image
                        if (mediaImage == null) {
                            imageProxy.close()
                            return@setAnalyzer
                        }

                        val mode = visionMode
                        val activeDetector = yoloDetector
                        if (mode == "ocr") {
                            val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                            mlkitTextRecognizer.process(input)
                                .addOnSuccessListener { text ->
                                    if (!cameraDisposed.get()) {
                                        val clean = text.text.trim()
                                        liveOcrText = clean
                                        NexaVisionSession.updateOcr(clean)
                                        visionStatus = if (clean.isBlank()) "OCR: scanning for text…" else "OCR: ${clean.replace('\n', ' ').take(90)}"
                                    }
                                }
                                .addOnFailureListener { err ->
                                    if (!cameraDisposed.get()) visionStatus = "OCR error: ${err.localizedMessage}"
                                }
                                .addOnCompleteListener { imageProxy.close() }
                        } else if (mode == "qr") {
                            val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                            mlkitBarcodeScanner.process(input)
                                .addOnSuccessListener { barcodes ->
                                    if (!cameraDisposed.get()) {
                                        val vals = barcodes.mapNotNull { it.rawValue?.takeIf(String::isNotBlank) }.distinct()
                                        liveBarcodes = vals
                                        NexaVisionSession.updateBarcodes(vals)
                                        visionStatus = if (vals.isEmpty()) "Scanning for QR / barcode…" else "Code: ${vals.joinToString(", ").take(90)}"
                                    }
                                }
                                .addOnFailureListener { err ->
                                    if (!cameraDisposed.get()) visionStatus = "Barcode error: ${err.localizedMessage}"
                                }
                                .addOnCompleteListener { imageProxy.close() }
                        } else if (activeDetector != null && (mode == "yolo" || mode == "auto")) {
                            try {
                                val rawBmp = imageProxy.toBitmap()
                                val rot = imageProxy.imageInfo.rotationDegrees
                                val bmp = if (rot != 0) {
                                    val m = Matrix().apply { postRotate(rot.toFloat()) }
                                    Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true).also {
                                        if (it !== rawBmp && !rawBmp.isRecycled) rawBmp.recycle()
                                    }
                                } else rawBmp
                                val boxes = activeDetector.detect(bmp)
                                if (mode == "auto") {
                                    val input = InputImage.fromBitmap(bmp, 0)
                                    mlkitTextRecognizer.process(input).addOnSuccessListener { t ->
                                        if (!cameraDisposed.get()) {
                                            val clean = t.text.trim()
                                            if (clean.isNotBlank()) {
                                                liveOcrText = clean
                                                NexaVisionSession.updateOcr(clean)
                                            }
                                        }
                                    }
                                    mlkitBarcodeScanner.process(input).addOnSuccessListener { bs ->
                                        if (!cameraDisposed.get()) {
                                            val vals = bs.mapNotNull { it.rawValue?.takeIf(String::isNotBlank) }.distinct()
                                            if (vals.isNotEmpty()) {
                                                liveBarcodes = vals
                                                NexaVisionSession.updateBarcodes(vals)
                                            }
                                        }
                                    }
                                }
                                if (!bmp.isRecycled) bmp.recycle()
                                if (!cameraDisposed.get()) {
                                    liveBoxes = boxes
                                    NexaVisionSession.updateDetections(boxes, activeDetector.backendName)
                                    val counts = boxes.groupingBy { it.label }.eachCount()
                                    visionStatus = if (boxes.isEmpty()) {
                                        "EfficientDet-Lite0 (${activeDetector.backendName}): scanning…"
                                    } else {
                                        counts.entries.joinToString(" · ") { "${it.value}x ${it.key}" }.take(110)
                                    }
                                }
                            } catch (e: Exception) {
                                if (!cameraDisposed.get()) visionStatus = "EfficientDet error: ${e.localizedMessage}"
                            } finally {
                                imageProxy.close()
                            }
                        } else {
                            try {
                                val w = imageProxy.width.toFloat().coerceAtLeast(1f)
                                val h = imageProxy.height.toFloat().coerceAtLeast(1f)
                                val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                                if (mode == "auto") {
                                    mlkitTextRecognizer.process(input).addOnSuccessListener { t ->
                                        if (!cameraDisposed.get()) {
                                            val clean = t.text.trim()
                                            liveOcrText = clean
                                            NexaVisionSession.updateOcr(clean)
                                        }
                                    }
                                }
                                mlkitDetector.process(input)
                                    .addOnSuccessListener { detected ->
                                        if (!cameraDisposed.get()) {
                                            val boxes = detected.map { obj ->
                                                val lbl = obj.labels.firstOrNull()?.text ?: "Object"
                                                val conf = obj.labels.firstOrNull()?.confidence ?: 0.5f
                                                val b = obj.boundingBox
                                                DetectedObjectBox(
                                                    lbl, conf,
                                                    (b.left / w).coerceIn(0f, 1f),
                                                    (b.top / h).coerceIn(0f, 1f),
                                                    (b.right / w).coerceIn(0f, 1f),
                                                    (b.bottom / h).coerceIn(0f, 1f)
                                                )
                                            }
                                            liveBoxes = boxes
                                            NexaVisionSession.updateDetections(boxes, "ML Kit")
                                            visionStatus = if (boxes.isEmpty()) "Live camera active · scanning…" else boxes.joinToString(" · ") { "${it.label} ${(it.confidence * 100).toInt()}%" }.take(110)
                                        }
                                    }
                                    .addOnFailureListener { error ->
                                        if (!cameraDisposed.get()) visionStatus = "Vision analysis unavailable: ${error.localizedMessage ?: "unknown error"}"
                                    }
                                    .addOnCompleteListener { imageProxy.close() }
                            } catch (error: Exception) {
                                imageProxy.close()
                                if (!cameraDisposed.get()) visionStatus = "Vision analysis unavailable: ${error.localizedMessage ?: "unknown error"}"
                            }
                        }
                    }
                    val selector = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                    val imageCapture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    imageCaptureRef = imageCapture
                    provider.unbindAll()
                    val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis, imageCapture)
                    boundCamera = cam
                    hasFlash = cam.cameraInfo.hasFlashUnit()
                    val zs = cam.cameraInfo.zoomState.value
                    val expState = cam.cameraInfo.exposureState
                    ai.nexa.personal.vision.NexaCameraSessionCoordinator.updatePermission(true)
                    ai.nexa.personal.vision.NexaCameraSessionCoordinator.updateHardwareCapabilities(
                        useFrontCamera = useFrontCamera,
                        flashSupported = hasFlash,
                        minZoom = zs?.minZoomRatio ?: 1.0f,
                        maxZoom = zs?.maxZoomRatio ?: 1.0f,
                        zoomRatio = zs?.zoomRatio ?: 1.0f,
                        minExposure = expState.exposureCompensationRange.lower,
                        maxExposure = expState.exposureCompensationRange.upper,
                        exposureIndex = expState.exposureCompensationIndex,
                        visionEngine = if (yoloReady) "EfficientDet-Lite0 + ML Kit" else "ML Kit Offline"
                    )
                    if (torchEnabled && hasFlash && !useFrontCamera) {
                        cam.cameraControl.enableTorch(true)
                    }
                }.onFailure { error ->
                    val msg = "Camera could not start: ${error.localizedMessage ?: "unknown error"}"
                    visionStatus = msg
                    ai.nexa.personal.vision.NexaCameraSessionCoordinator.markError(msg)
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(370.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black)
            ) {
                if (cameraEnabled) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            val pv = PreviewView(ctx).apply {
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            }
                            previewViewRef = pv
                            val providerFuture = ProcessCameraProvider.getInstance(ctx)
                            providerFuture.addListener({
                                runCatching {
                                    val provider = providerFuture.get()
                                    if (!cameraDisposed.get()) {
                                        cameraProvider = provider
                                    }
                                }.onFailure { error ->
                                    visionStatus = "Camera provider failed: ${error.localizedMessage ?: "unknown error"}"
                                }
                            }, ContextCompat.getMainExecutor(ctx))
                            pv
                        }
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Camera is OFF. Tap 'Camera: OFF' above to resume live feed.", color = NexaMuted, fontSize = 12.sp)
                    }
                }

                // Bounding Box Overlay
                Canvas(Modifier.fillMaxSize()) {
                    liveBoxes.forEach { box ->
                        val l = box.left * size.width
                        val t = box.top * size.height
                        val r = box.right * size.width
                        val b = box.bottom * size.height
                        drawRect(
                            color = accent,
                            topLeft = Offset(l, t),
                            size = Size((r - l).coerceAtLeast(2f), (b - t).coerceAtLeast(2f)),
                            style = Stroke(width = 3.dp.toPx())
                        )
                    }
                }

                // Live detected labels & counts badge overlay
                if (liveBoxes.isNotEmpty()) {
                    val counts = liveBoxes.groupingBy { it.label }.eachCount()
                    Text(
                        counts.entries.joinToString(" · ") { (lbl, cnt) ->
                            val top = liveBoxes.filter { it.label == lbl }.maxOf { (it.confidence * 100).toInt() }
                            if (cnt > 1) "${cnt}x $lbl ($top%)" else "$lbl ($top%)"
                        },
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.65f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Text(visionStatus, color = NexaMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))

            // Live OCR & QR/Barcode quick readouts
            if (liveOcrText.isNotBlank()) {
                Column(Modifier.fillMaxWidth().padding(top = 6.dp).nexaGlassRow(accent, radius = 10.dp).padding(8.dp)) {
                    Text("Live Text (OCR)", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(liveOcrText.take(260), color = NexaText, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Speak", color = accent, fontSize = 11.sp, modifier = Modifier.clickable {
                            tts.speak(liveOcrText.take(500), TextToSpeech.QUEUE_FLUSH, null, "nexa_vision_ocr")
                        }.padding(4.dp))
                        Text("Copy", color = accent, fontSize = 11.sp, modifier = Modifier.clickable {
                            clipboard.setText(AnnotatedString(liveOcrText))
                            visionStatus = "Copied live OCR text."
                        }.padding(4.dp))
                    }
                }
            }
            if (liveBarcodes.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(top = 6.dp).nexaGlassRow(accent, radius = 10.dp).padding(8.dp)) {
                    Text("Detected QR / Barcode", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    liveBarcodes.forEach { code ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(code, color = NexaText, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Text("Copy", color = accent, fontSize = 11.sp, modifier = Modifier.clickable {
                                clipboard.setText(AnnotatedString(code))
                                visionStatus = "Copied QR/barcode value."
                            }.padding(4.dp))
                            if (code.startsWith("http://") || code.startsWith("https://")) {
                                Text("Open", color = accent, fontSize = 11.sp, modifier = Modifier.clickable {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(code)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }.padding(4.dp))
                            }
                        }
                    }
                }
            }

            if (liveBoxes.isNotEmpty() || liveOcrText.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                    Text(
                        "Explain scene with NEXA",
                        color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable {
                            val scene = NexaVisionSession.describeCurrentScene("what can you see")
                            NexaVisionSession.recordHistoryIfConsented(visionMode, scene)
                            NexaWakeService.sendText(context, "$scene Briefly explain what is in front of me.")
                        }.padding(vertical = 4.dp)
                    )
                    Text(
                        "Speak scene",
                        color = NexaText, fontSize = 11.sp,
                        modifier = Modifier.clickable {
                            val scene = NexaVisionSession.describeCurrentScene("what can you see")
                            tts.speak(scene, TextToSpeech.QUEUE_FLUSH, null, "nexa_vision_scene")
                        }.padding(vertical = 4.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Capture photo",
                    color = accent,
                    modifier = Modifier.nexaGlassRow(accent, radius = 12.dp)
                        .clickable(enabled = !photoBusy) { photoCapture.launch(null) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
                Text(
                    "Pick from gallery",
                    color = NexaText,
                    modifier = Modifier.nexaGlassRow(accent, radius = 12.dp)
                        .clickable(enabled = !photoBusy) { galleryPicker.launch("image/*") }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }

            capturedPhoto?.let { bitmap ->
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(12.dp))) {
                    Image(bitmap.asImageBitmap(), contentDescription = "Captured photo preview", modifier = Modifier.fillMaxSize())
                    if (photoBoxes.isNotEmpty()) {
                        Canvas(Modifier.fillMaxSize()) {
                            photoBoxes.forEach { box ->
                                drawRect(
                                    color = accent,
                                    topLeft = Offset(box.left * size.width, box.top * size.height),
                                    size = Size(((box.right - box.left) * size.width).coerceAtLeast(2f), ((box.bottom - box.top) * size.height).coerceAtLeast(2f)),
                                    style = Stroke(width = 2.5.dp.toPx())
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Detect Objects",
                        color = accent, fontSize = 11.sp,
                        modifier = Modifier.nexaGlassRow(accent, radius = 10.dp)
                            .clickable(enabled = !photoBusy) {
                                photoBusy = true
                                photoScope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val model = visionStore.ensureObjectDetector { _, msg -> visionStatus = msg }.getOrThrow()
                                            EfficientDetMediaPipeDetector(model, context).use { it.detect(bitmap) }
                                        }
                                    }
                                    yoloReady = visionStore.isObjectDetectorReady()
                                    res.fold(
                                        onSuccess = { boxes ->
                                            photoBoxes = boxes
                                            NexaVisionSession.updateDetections(boxes, "EfficientDet-Lite0")
                                            val summary = if (boxes.isEmpty()) "No objects detected in photo." else boxes.joinToString(" · ") { "${it.label} ${(it.confidence * 100).toInt()}%" }
                                            visionStatus = summary
                                            NexaVisionSession.recordHistoryIfConsented("photo_objects", summary)
                                        },
                                        onFailure = { err ->
                                            visionStatus = "Object detection failed: ${err.message ?: "unknown error"}"
                                        }
                                    )
                                    photoBusy = false
                                }
                            }.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                    Text(
                        "Read Text (PaddleOCR)",
                        color = accent, fontSize = 11.sp,
                        modifier = Modifier.nexaGlassRow(accent, radius = 10.dp)
                            .clickable(enabled = !photoBusy) {
                                photoBusy = true
                                photoScope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val (det, rec, keys) = visionStore.ensureOcr { _, msg -> visionStatus = msg }.getOrThrow()
                                            PaddleOcrEngine(det, rec, keys).use { it.recognize(bitmap) }
                                        }
                                    }
                                    ocrReady = visionStore.isOcrReady()
                                    res.fold(
                                        onSuccess = { ocr ->
                                            ocrResult = ocr
                                            NexaVisionSession.updateOcr(ocr.fullText)
                                            val summary = if (ocr.fullText.isBlank()) "No readable text found." else "OCR extracted ${ocr.blocks.size} line(s) (${(ocr.averageConfidence * 100).toInt()}% conf)."
                                            visionStatus = summary
                                            NexaVisionSession.recordHistoryIfConsented("photo_ocr", ocr.fullText.take(200))
                                        },
                                        onFailure = { err ->
                                            visionStatus = "OCR failed: ${err.message ?: "unknown error"}"
                                        }
                                    )
                                    photoBusy = false
                                }
                            }.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                ocrResult?.takeIf { it.fullText.isNotBlank() }?.let { ocr ->
                    Spacer(Modifier.height(6.dp))
                    Column(Modifier.fillMaxWidth().nexaGlassRow(accent, selected = true, radius = 12.dp).padding(10.dp)) {
                        Text("Extracted Text (${(ocr.averageConfidence * 100).toInt()}% confidence)", color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(ocr.fullText, color = NexaText, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Speak", color = accent, fontSize = 11.sp, modifier = Modifier.clickable {
                                tts.speak(ocr.fullText.take(800), TextToSpeech.QUEUE_FLUSH, null, "nexa_photo_ocr")
                            }.padding(4.dp))
                            Text("Copy", color = accent, fontSize = 11.sp, modifier = Modifier.clickable {
                                clipboard.setText(AnnotatedString(ocr.fullText))
                                visionStatus = "Copied extracted text."
                            }.padding(4.dp))
                            Text("Share", color = accent, fontSize = 11.sp, modifier = Modifier.clickable {
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, ocr.fullText)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(Intent.createChooser(share, "Share extracted text"))
                            }.padding(4.dp))
                            Text("Ask NEXA about text", color = accent, fontSize = 11.sp, modifier = Modifier.clickable {
                                val q = photoQuestion.ifBlank { "Summarize this receipt or document and highlight key details:" }
                                NexaWakeService.sendText(context, "$q\n\n${ocr.fullText}")
                            }.padding(4.dp))
                        }
                    }
                }
                OutlinedTextField(
                    value = photoQuestion,
                    onValueChange = { photoQuestion = it.take(1200) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("What would you like to know?") },
                    placeholder = { Text("Describe this photo or ask about the receipt…") },
                    minLines = 2
                )
                Text(
                    if (photoBusy) "Analysing photo…" else "Ask NEXA",
                    color = if (photoBusy) NexaMuted else accent,
                    modifier = Modifier.clickable(enabled = !photoBusy) {
                        photoBusy = true
                        photoAnswer = ""
                        photoScope.launch {
                            photoAnswer = withContext(Dispatchers.IO) {
                                val q = photoQuestion.ifBlank { "Describe this photo clearly and concisely." }
                                val ratio = minOf(1f, 1280f / maxOf(bitmap.width, bitmap.height))
                                val scaled = if (ratio < 1f) Bitmap.createScaledBitmap(
                                    bitmap,
                                    (bitmap.width * ratio).toInt().coerceAtLeast(1),
                                    (bitmap.height * ratio).toInt().coerceAtLeast(1),
                                    true
                                ) else bitmap
                                val stream = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 82, stream)
                                if (scaled !== bitmap) scaled.recycle()
                                ai.nexa.personal.ai.NexaAiClient.askWithImage(
                                    context,
                                    "$q\nOn-device vision context: ${NexaVisionSession.describeCurrentScene(q)}",
                                    stream.toByteArray(),
                                    "en"
                                ) ?: ai.nexa.personal.ai.NexaAiClient.lastError ?: "Photo analysis failed. Please try again."
                            }
                            photoBusy = false
                        }
                    }.padding(vertical = 8.dp)
                )
                if (photoAnswer.isNotBlank()) {
                    Text(photoAnswer, color = NexaText, fontSize = 12.sp)
                }
            }

            // Consent-based Camera Analysis History
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().nexaGlassRow(accent, radius = 10.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Save vision history (on-device)", color = NexaText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text("Stored locally only with your consent", color = NexaMuted, fontSize = 10.sp)
                }
                Switch(
                    checked = historyConsent,
                    onCheckedChange = {
                        historyConsent = it
                        NexaPrefs.visionHistoryConsent = it
                    }
                )
            }
            if (history.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent analyses (${history.size})", color = NexaMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    Text("Clear", color = accent, fontSize = 11.sp, modifier = Modifier.clickable {
                        NexaVisionSession.clearHistory()
                    }.padding(4.dp))
                }
                history.take(3).forEach { item ->
                    Text(
                        "• [${item.mode}] ${item.summary.take(90)}",
                        color = NexaMuted,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        } else {
            Text(
                "Grant camera permission to open the live NEXA Camera Vision feed.",
                color = NexaMuted,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Allow Camera",
                color = accent,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .nexaGlassRow(accent, radius = 12.dp)
                    .clickable { permission.launch(android.Manifest.permission.CAMERA) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
}
