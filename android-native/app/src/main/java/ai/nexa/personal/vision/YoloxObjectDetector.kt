package ai.nexa.personal.vision

import android.graphics.Bitmap
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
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
 * On-device YOLOX-Nano object detector using ONNX Runtime Android (Apache-2.0).
 * Produces normalized [0..1] bounding boxes, COCO labels, and confidence scores.
 */
class YoloxObjectDetector(modelFile: File) : AutoCloseable {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = env.createSession(
        modelFile.absolutePath,
        OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }
    )

    fun detect(bitmap: Bitmap, scoreThreshold: Float = 0.35f, iouThreshold: Float = 0.45f): List<DetectedObjectBox> {
        val scaled = Bitmap.createScaledBitmap(bitmap, INPUT_SIZE, INPUT_SIZE, true)
        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        scaled.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
        if (scaled !== bitmap) scaled.recycle()

        val plane = INPUT_SIZE * INPUT_SIZE
        val inputBuffer = ByteBuffer.allocateDirect(3 * plane * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        // YOLOX expects BGR float32 NCHW [0..255]
        for (i in 0 until plane) {
            inputBuffer.put(i, (pixels[i] and 0xFF).toFloat()) // B
            inputBuffer.put(plane + i, ((pixels[i] shr 8) and 0xFF).toFloat()) // G
            inputBuffer.put(2 * plane + i, ((pixels[i] shr 16) and 0xFF).toFloat()) // R
        }
        inputBuffer.rewind()

        val inputName = session.inputNames.first()
        val tensor = OnnxTensor.createTensor(env, inputBuffer, longArrayOf(1L, 3L, INPUT_SIZE.toLong(), INPUT_SIZE.toLong()))
        return try {
            session.run(mapOf(inputName to tensor)).use { result ->
                val out = result.get(0) as OnnxTensor
                val shape = out.info.shape
                val rows = shape[1].toInt()
                val cols = shape[2].toInt()
                val floats = FloatArray(rows * cols)
                out.floatBuffer.get(floats)
                decodeAndNms(floats, rows, cols, scoreThreshold, iouThreshold)
            }
        } finally {
            tensor.close()
        }
    }

    override fun close() {
        runCatching { session.close() }
    }

    companion object {
        const val INPUT_SIZE = 416
        private val STRIDES = intArrayOf(8, 16, 32)

        internal fun decodeAndNms(
            output: FloatArray,
            rows: Int,
            cols: Int,
            scoreThreshold: Float,
            iouThreshold: Float
        ): List<DetectedObjectBox> {
            val grid = ArrayList<Triple<Int, Int, Int>>(rows)
            for (stride in STRIDES) {
                val g = INPUT_SIZE / stride
                for (y in 0 until g) {
                    for (x in 0 until g) {
                        grid.add(Triple(x, y, stride))
                    }
                }
            }
            val limit = min(rows, grid.size)
            val candidates = ArrayList<DetectedObjectBox>()
            for (i in 0 until limit) {
                val base = i * cols
                val objConf = output[base + 4]
                if (objConf < 0.1f) continue
                var bestCls = -1
                var bestClsScore = 0f
                for (c in 5 until cols) {
                    val s = output[base + c]
                    if (s > bestClsScore) {
                        bestClsScore = s
                        bestCls = c - 5
                    }
                }
                val conf = objConf * bestClsScore
                if (conf < scoreThreshold || bestCls < 0) continue

                val (gx, gy, stride) = grid[i]
                val cx = (output[base] + gx) * stride / INPUT_SIZE.toFloat()
                val cy = (output[base + 1] + gy) * stride / INPUT_SIZE.toFloat()
                val w = kotlin.math.exp(output[base + 2].coerceIn(-10f, 10f)) * stride / INPUT_SIZE.toFloat()
                val h = kotlin.math.exp(output[base + 3].coerceIn(-10f, 10f)) * stride / INPUT_SIZE.toFloat()

                val left = (cx - w / 2f).coerceIn(0f, 1f)
                val top = (cy - h / 2f).coerceIn(0f, 1f)
                val right = (cx + w / 2f).coerceIn(0f, 1f)
                val bottom = (cy + h / 2f).coerceIn(0f, 1f)
                if (right <= left || bottom <= top) continue

                val label = COCO_LABELS.getOrElse(bestCls) { "object_$bestCls" }
                candidates.add(DetectedObjectBox(label, conf.coerceIn(0f, 1f), left, top, right, bottom))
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
