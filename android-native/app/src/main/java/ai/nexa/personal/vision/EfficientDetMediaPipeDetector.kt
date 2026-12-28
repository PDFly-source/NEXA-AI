package ai.nexa.personal.vision

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

data class DetectedObjectBox(
    val label: String,
    val confidence: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

/**
 * Native Android MediaPipe Tasks Vision ObjectDetector backed by EfficientDet-Lite0 INT8 (.tflite).
 *
 * - Apache-2.0 model & runtime (no AGPL-3.0 or Enterprise license obligations).
 * - Uses GPU delegate when supported and not low-RAM, with automatic CPU fallback.
 * - Thread-safe closeable lifecycle to prevent camera/memory leaks.
 */
class EfficientDetMediaPipeDetector(
    modelFile: File,
    context: Context,
    preferGpu: Boolean = true,
    private val scoreThreshold: Float = 0.35f,
    private val maxResults: Int = 10
) : AutoCloseable {

    private val closed = AtomicBoolean(false)
    private val appCtx: Context
    private val modelFileRef: File
    @Volatile
    private var detector: ObjectDetector
    @Volatile
    private var usingGpu: Boolean = false
    @Volatile
    var backendName: String
        private set

    init {
        require(modelFile.isFile && modelFile.length() > 0L) {
            "EfficientDet-Lite0 model file missing or empty: ${modelFile.absolutePath}"
        }
        appCtx = context.applicationContext
        modelFileRef = modelFile
        val lowRam = (appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
            ?.isLowRamDevice == true

        var created: ObjectDetector? = null
        var activeBackend = "MediaPipe CPU (INT8)"

        if (preferGpu && !lowRam) {
            created = runCatching {
                buildDetector(appCtx, modelFile, Delegate.GPU)
            }.onSuccess {
                activeBackend = "MediaPipe GPU (INT8)"
                usingGpu = true
            }.getOrNull()
        }

        if (created == null) {
            created = buildDetector(appCtx, modelFile, Delegate.CPU)
            activeBackend = "MediaPipe CPU (INT8)"
            usingGpu = false
        }

        detector = created
        backendName = activeBackend
    }

    private fun buildDetector(
        appContext: Context,
        modelFile: File,
        delegate: Delegate
    ): ObjectDetector {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath(modelFile.absolutePath)
            .setDelegate(delegate)
            .build()
        val options = ObjectDetector.ObjectDetectorOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.IMAGE)
            .setMaxResults(maxResults)
            .setScoreThreshold(scoreThreshold)
            .build()
        return ObjectDetector.createFromOptions(appContext, options)
    }

    private fun runInference(scaledArgb: Bitmap): List<DetectedObjectBox> {
        val mpImage = BitmapImageBuilder(scaledArgb).build()
        val result = detector.detect(mpImage)
        val w = scaledArgb.width.toFloat()
        val h = scaledArgb.height.toFloat()
        return result.detections().mapNotNull { det ->
            val cat = det.categories().maxByOrNull { it.score() } ?: return@mapNotNull null
            val box = det.boundingBox()
            normalizeDetection(
                label = cat.categoryName().orEmpty().ifBlank { "object" },
                confidence = cat.score(),
                leftPx = box.left,
                topPx = box.top,
                rightPx = box.right,
                bottomPx = box.bottom,
                imageWidth = w,
                imageHeight = h,
                minScore = scoreThreshold
            )
        }
    }

    fun detect(bitmap: Bitmap): List<DetectedObjectBox> {
        if (closed.get() || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return emptyList()
        }
        val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) {
            bitmap
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        val shouldRecycleArgb = argb !== bitmap
        // Scale to contiguous 320x320 ARGB_8888 to match EfficientDet-Lite0 INT8 tensor stride/size
        // and prevent MediaPipe ToTensorConverter "input data size does not match expected size" errors.
        val scaled = if (argb.width == MODEL_INPUT_SIZE && argb.height == MODEL_INPUT_SIZE) {
            argb
        } else {
            Bitmap.createScaledBitmap(argb, MODEL_INPUT_SIZE, MODEL_INPUT_SIZE, true)
        }
        val shouldRecycleScaled = scaled !== argb && scaled !== bitmap
        return try {
            try {
                runInference(scaled)
            } catch (firstErr: Throwable) {
                if (usingGpu && !closed.get()) {
                    // GPU delegate initialized on this device but failed at runtime inference; fall back to CPU permanently.
                    synchronized(this) {
                        if (usingGpu && !closed.get()) {
                            runCatching { detector.close() }
                            detector = buildDetector(appCtx, modelFileRef, Delegate.CPU)
                            usingGpu = false
                            backendName = "MediaPipe CPU (INT8)"
                        }
                    }
                    runInference(scaled)
                } else {
                    throw firstErr
                }
            }
        } finally {
            if (shouldRecycleScaled && !scaled.isRecycled) scaled.recycle()
            if (shouldRecycleArgb && !argb.isRecycled) argb.recycle()
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { detector.close() }
        }
    }

    companion object {
        const val MODEL_INPUT_SIZE = 320

        internal fun normalizeDetection(
            label: String,
            confidence: Float,
            leftPx: Float,
            topPx: Float,
            rightPx: Float,
            bottomPx: Float,
            imageWidth: Float,
            imageHeight: Float,
            minScore: Float = 0.35f
        ): DetectedObjectBox? {
            if (imageWidth <= 0f || imageHeight <= 0f) return null
            if (!confidence.isFinite() || confidence < minScore) return null
            val l = (min(leftPx, rightPx) / imageWidth).coerceIn(0f, 1f)
            val t = (min(topPx, bottomPx) / imageHeight).coerceIn(0f, 1f)
            val r = (max(leftPx, rightPx) / imageWidth).coerceIn(0f, 1f)
            val b = (max(topPx, bottomPx) / imageHeight).coerceIn(0f, 1f)
            if (r - l <= 0.005f || b - t <= 0.005f) return null
            return DetectedObjectBox(
                label = label.ifBlank { "object" },
                confidence = confidence.coerceIn(0f, 1f),
                left = l,
                top = t,
                right = r,
                bottom = b
            )
        }
    }
}
