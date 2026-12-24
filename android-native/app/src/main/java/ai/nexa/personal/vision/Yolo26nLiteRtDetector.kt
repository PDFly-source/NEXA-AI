package ai.nexa.personal.vision

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
 * Native Android Google LiteRT object detector for Ultralytics YOLO26n (.tflite).
 *
 * - Supports GPU delegate acceleration when supported, with automatic CPU XNNPACK fallback.
 * - Adapts thread count on low-RAM devices to prevent OOM/thermal throttling.
 * - Decodes both YOLO26n end-to-end NMS-free [1, N, 6] outputs and raw [1, 84, M] / [1, M, 84]
 *   outputs (including INT8-quantized tensors with scale/zeroPoint dequantization).
 */
class Yolo26nLiteRtDetector(
    modelFile: File,
    context: Context? = null,
    preferGpu: Boolean = true
) : AutoCloseable {

    private var gpuDelegate: GpuDelegate? = null
    private val interpreter: Interpreter
    val backendName: String

    init {
        val lowRam = (context?.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
            ?.isLowRamDevice == true
        val options = Interpreter.Options().apply {
            setNumThreads(if (lowRam) 2 else 4)
            setUseXNNPACK(true)
        }
        var activeBackend = "LiteRT CPU (XNNPACK)"
        if (preferGpu && !lowRam) {
            val compat = runCatching { CompatibilityList() }.getOrNull()
            if (compat?.isDelegateSupportedOnThisDevice == true) {
                runCatching {
                    val delegate = GpuDelegate(compat.bestOptionsForThisDevice)
                    options.addDelegate(delegate)
                    gpuDelegate = delegate
                    activeBackend = "LiteRT GPU"
                }
            }
        }
        backendName = activeBackend
        interpreter = try {
            Interpreter(modelFile, options)
        } catch (_: Throwable) {
            // Automatic CPU fallback if GPU delegate initialization fails on device driver.
            gpuDelegate?.close()
            gpuDelegate = null
            val cpuOptions = Interpreter.Options().apply {
                setNumThreads(if (lowRam) 2 else 4)
                setUseXNNPACK(true)
            }
            Interpreter(modelFile, cpuOptions)
        }
    }

    @Synchronized
    fun detect(bitmap: Bitmap, scoreThreshold: Float = 0.35f, iouThreshold: Float = 0.45f): List<DetectedObjectBox> {
        val inTensor = interpreter.getInputTensor(0)
        val inShape = inTensor.shape() // [1, H, W, 3]
        val inputH = inShape.getOrElse(1) { INPUT_SIZE }.coerceAtLeast(1)
        val inputW = inShape.getOrElse(2) { INPUT_SIZE }.coerceAtLeast(1)

        val scaled = Bitmap.createScaledBitmap(bitmap, inputW, inputH, true)
        val pixels = IntArray(inputW * inputH)
        scaled.getPixels(pixels, 0, inputW, 0, 0, inputW, inputH)
        if (scaled !== bitmap) scaled.recycle()

        val inputBuffer = prepareInputBuffer(pixels, inputW, inputH, inTensor.dataType(), inTensor.quantizationParams())
        val outTensor = interpreter.getOutputTensor(0)
        val outShape = outTensor.shape()
        val totalOut = outShape.fold(1) { acc, d -> acc * d }
        val outType = outTensor.dataType()

        val floats: FloatArray = when (outType) {
            DataType.FLOAT32 -> {
                val outBuf = ByteBuffer.allocateDirect(totalOut * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
                interpreter.run(inputBuffer, outBuf)
                outBuf.rewind()
                FloatArray(totalOut).also { outBuf.asFloatBuffer().get(it) }
            }
            DataType.INT8, DataType.UINT8 -> {
                val outBuf = ByteBuffer.allocateDirect(totalOut).order(ByteOrder.nativeOrder())
                interpreter.run(inputBuffer, outBuf)
                outBuf.rewind()
                val raw = ByteArray(totalOut)
                outBuf.get(raw)
                val q = outTensor.quantizationParams()
                dequantize(raw, outType == DataType.UINT8, q.scale, q.zeroPoint)
            }
            else -> error("Unsupported YOLO26n output tensor type: $outType")
        }

        return decodeOutput(floats, outShape, inputW, inputH, scoreThreshold, iouThreshold)
    }

    override fun close() {
        runCatching { interpreter.close() }
        runCatching { gpuDelegate?.close() }
        gpuDelegate = null
    }

    companion object {
        const val INPUT_SIZE = 640

        private fun prepareInputBuffer(
            pixels: IntArray,
            width: Int,
            height: Int,
            dataType: DataType,
            quant: org.tensorflow.lite.Tensor.QuantizationParams
        ): ByteBuffer {
            val count = width * height * 3
            return when (dataType) {
                DataType.FLOAT32 -> {
                    val buf = ByteBuffer.allocateDirect(count * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
                    val fb = buf.asFloatBuffer()
                    for (px in pixels) {
                        fb.put(((px shr 16) and 0xFF) / 255f)
                        fb.put(((px shr 8) and 0xFF) / 255f)
                        fb.put((px and 0xFF) / 255f)
                    }
                    buf.rewind()
                    buf
                }
                DataType.INT8, DataType.UINT8 -> {
                    val buf = ByteBuffer.allocateDirect(count).order(ByteOrder.nativeOrder())
                    val scale = if (quant.scale > 0f) quant.scale else 1f / 255f
                    val zp = quant.zeroPoint
                    val signed = dataType == DataType.INT8
                    for (px in pixels) {
                        val r = ((px shr 16) and 0xFF) / 255f
                        val g = ((px shr 8) and 0xFF) / 255f
                        val b = (px and 0xFF) / 255f
                        val qr = (r / scale + zp).toInt()
                        val qg = (g / scale + zp).toInt()
                        val qb = (b / scale + zp).toInt()
                        if (signed) {
                            buf.put(qr.coerceIn(-128, 127).toByte())
                            buf.put(qg.coerceIn(-128, 127).toByte())
                            buf.put(qb.coerceIn(-128, 127).toByte())
                        } else {
                            buf.put(qr.coerceIn(0, 255).toByte())
                            buf.put(qg.coerceIn(0, 255).toByte())
                            buf.put(qb.coerceIn(0, 255).toByte())
                        }
                    }
                    buf.rewind()
                    buf
                }
                else -> error("Unsupported YOLO26n input tensor type: $dataType")
            }
        }

        internal fun dequantize(raw: ByteArray, unsigned: Boolean, scale: Float, zeroPoint: Int): FloatArray {
            val effectiveScale = if (scale == 0f) 1f else scale
            return FloatArray(raw.size) { i ->
                val v = if (unsigned) (raw[i].toInt() and 0xFF) else raw[i].toInt()
                (v - zeroPoint) * effectiveScale
            }
        }

        internal fun decodeOutput(
            output: FloatArray,
            shape: IntArray,
            inputW: Int = INPUT_SIZE,
            inputH: Int = INPUT_SIZE,
            scoreThreshold: Float = 0.35f,
            iouThreshold: Float = 0.45f
        ): List<DetectedObjectBox> {
            if (shape.size != 3) return emptyList()
            val d1 = shape[1]
            val d2 = shape[2]

            // Case 1: End-to-end NMS-free YOLO26n layout [1, N, 6] -> [x1, y1, x2, y2, conf, cls]
            if (d2 == 6) {
                val results = ArrayList<DetectedObjectBox>()
                for (i in 0 until d1) {
                    val base = i * 6
                    val conf = output[base + 4]
                    if (!conf.isFinite() || conf < scoreThreshold) continue
                    val clsId = output[base + 5].toInt()
                    var x1 = output[base]
                    var y1 = output[base + 1]
                    var x2 = output[base + 2]
                    var y2 = output[base + 3]
                    // Normalize if coordinates are in pixel space (0..640)
                    if (max(x2, y2) > 1.5f) {
                        x1 /= inputW.toFloat()
                        x2 /= inputW.toFloat()
                        y1 /= inputH.toFloat()
                        y2 /= inputH.toFloat()
                    }
                    val left = x1.coerceIn(0f, 1f)
                    val top = y1.coerceIn(0f, 1f)
                    val right = x2.coerceIn(0f, 1f)
                    val bottom = y2.coerceIn(0f, 1f)
                    if (right <= left || bottom <= top) continue
                    results.add(
                        DetectedObjectBox(
                            label = COCO_LABELS.getOrElse(clsId) { "object_$clsId" },
                            confidence = conf.coerceIn(0f, 1f),
                            left = left,
                            top = top,
                            right = right,
                            bottom = bottom
                        )
                    )
                }
                return results.sortedByDescending { it.confidence }
            }

            // Case 2: Raw YOLO26n one-to-many layout [1, 84, 8400] (channels-first) or [1, 8400, 84]
            val channelsFirst = d1 < d2
            val numBoxes = if (channelsFirst) d2 else d1
            val numAttrs = if (channelsFirst) d1 else d2
            if (numAttrs < 5) return emptyList()
            val numClasses = numAttrs - 4
            val candidates = ArrayList<DetectedObjectBox>()

            for (i in 0 until numBoxes) {
                fun at(attr: Int): Float =
                    if (channelsFirst) output[attr * numBoxes + i] else output[i * numAttrs + attr]

                var bestCls = -1
                var bestScore = 0f
                for (c in 0 until numClasses) {
                    val s = at(4 + c)
                    if (s > bestScore) {
                        bestScore = s
                        bestCls = c
                    }
                }
                if (bestCls < 0 || bestScore < scoreThreshold) continue

                var cx = at(0)
                var cy = at(1)
                var w = at(2)
                var h = at(3)
                if (max(cx, max(cy, max(w, h))) > 1.5f) {
                    cx /= inputW.toFloat()
                    cy /= inputH.toFloat()
                    w /= inputW.toFloat()
                    h /= inputH.toFloat()
                }
                val left = (cx - w / 2f).coerceIn(0f, 1f)
                val top = (cy - h / 2f).coerceIn(0f, 1f)
                val right = (cx + w / 2f).coerceIn(0f, 1f)
                val bottom = (cy + h / 2f).coerceIn(0f, 1f)
                if (right <= left || bottom <= top) continue
                candidates.add(
                    DetectedObjectBox(
                        label = COCO_LABELS.getOrElse(bestCls) { "object_$bestCls" },
                        confidence = bestScore.coerceIn(0f, 1f),
                        left = left,
                        top = top,
                        right = right,
                        bottom = bottom
                    )
                )
            }
            return nms(candidates, iouThreshold)
        }

        internal fun nms(boxes: List<DetectedObjectBox>, iouThreshold: Float): List<DetectedObjectBox> {
            val sorted = boxes.sortedByDescending { it.confidence }
            val kept = ArrayList<DetectedObjectBox>()
            for (cand in sorted) {
                if (kept.none { it.label == cand.label && iou(it, cand) > iouThreshold }) {
                    kept.add(cand)
                }
            }
            return kept
        }

        private fun iou(a: DetectedObjectBox, b: DetectedObjectBox): Float {
            val ix1 = max(a.left, b.left)
            val iy1 = max(a.top, b.top)
            val ix2 = min(a.right, b.right)
            val iy2 = min(a.bottom, b.bottom)
            val inter = max(0f, ix2 - ix1) * max(0f, iy2 - iy1)
            val areaA = max(0f, a.right - a.left) * max(0f, a.bottom - a.top)
            val areaB = max(0f, b.right - b.left) * max(0f, b.bottom - b.top)
            val union = areaA + areaB - inter
            return if (union <= 0f) 0f else inter / union
        }

        val COCO_LABELS = listOf(
            "person", "bicycle", "car", "motorcycle", "airplane", "bus", "train", "truck", "boat",
            "traffic light", "fire hydrant", "stop sign", "parking meter", "bench", "bird", "cat",
            "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe", "backpack",
            "umbrella", "handbag", "tie", "suitcase", "frisbee", "skis", "snowboard", "sports ball",
            "kite", "baseball bat", "baseball glove", "skateboard", "surfboard", "tennis racket",
            "bottle", "wine glass", "cup", "fork", "knife", "spoon", "bowl", "banana", "apple",
            "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake", "chair",
            "couch", "potted plant", "bed", "dining table", "toilet", "tv", "laptop", "mouse",
            "remote", "keyboard", "cell phone", "microwave", "oven", "toaster", "sink",
            "refrigerator", "book", "clock", "vase", "scissors", "teddy bear", "hair drier",
            "toothbrush"
        )
    }
}
