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

data class OcrTextBlock(
    val text: String,
    val confidence: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class OcrResult(
    val blocks: List<OcrTextBlock>,
    val fullText: String,
    val averageConfidence: Float
)

/**
 * Native on-device PaddleOCRv4 (Apache-2.0) pipeline via ONNX Runtime Android.
 * Stage 1: ch_PP-OCRv4_det.onnx locates text-line regions in reading order.
 * Stage 2: ch_PP-OCRv4_rec.onnx decodes each region via greedy CTC against ppocr_keys_v1.txt.
 */
class PaddleOcrEngine(
    detFile: File,
    recFile: File,
    keysFile: File
) : AutoCloseable {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val opts = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }
    private val detSession: OrtSession = env.createSession(detFile.absolutePath, opts)
    private val recSession: OrtSession = env.createSession(recFile.absolutePath, opts)
    private val keys: List<String> = keysFile.readLines(Charsets.UTF_8)

    fun recognize(bitmap: Bitmap): OcrResult {
        val boxes = detectTextRegions(bitmap)
        if (boxes.isEmpty()) {
            // Fallback: try recognizing full image as a single line if det found no boxes
            val (line, conf) = recognizeCrop(bitmap)
            return if (line.isBlank()) OcrResult(emptyList(), "", 0f)
            else OcrResult(listOf(OcrTextBlock(line, conf, 0f, 0f, 1f, 1f)), line, conf)
        }
        val blocks = ArrayList<OcrTextBlock>(boxes.size)
        for (b in boxes) {
            val x1 = (b.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
            val y1 = (b.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
            val x2 = (b.right * bitmap.width).toInt().coerceIn(x1 + 1, bitmap.width)
            val y2 = (b.bottom * bitmap.height).toInt().coerceIn(y1 + 1, bitmap.height)
            val crop = Bitmap.createBitmap(bitmap, x1, y1, x2 - x1, y2 - y1)
            val (text, conf) = recognizeCrop(crop)
            if (crop !== bitmap) crop.recycle()
            if (text.isNotBlank()) {
                blocks.add(OcrTextBlock(text, conf, b.left, b.top, b.right, b.bottom))
            }
        }
        val ordered = sortReadingOrder(blocks)
        val fullText = ordered.joinToString("\n") { it.text }
        val avgConf = if (ordered.isEmpty()) 0f else ordered.map { it.confidence }.average().toFloat()
        return OcrResult(ordered, fullText, avgConf)
    }

    private fun detectTextRegions(bitmap: Bitmap): List<NormalizedBox> {
        val detSize = DET_SIZE
        val scaled = Bitmap.createScaledBitmap(bitmap, detSize, detSize, true)
        val pixels = IntArray(detSize * detSize)
        scaled.getPixels(pixels, 0, detSize, 0, 0, detSize, detSize)
        if (scaled !== bitmap) scaled.recycle()

        val plane = detSize * detSize
        val buf = ByteBuffer.allocateDirect(3 * plane * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        for (i in 0 until plane) {
            val r = ((pixels[i] shr 16) and 0xFF) / 255f
            val g = ((pixels[i] shr 8) and 0xFF) / 255f
            val b = (pixels[i] and 0xFF) / 255f
            buf.put(i, (r - mean[0]) / std[0])
            buf.put(plane + i, (g - mean[1]) / std[1])
            buf.put(2 * plane + i, (b - mean[2]) / std[2])
        }
        buf.rewind()

        val inputName = detSession.inputNames.first()
        val tensor = OnnxTensor.createTensor(env, buf, longArrayOf(1L, 3L, detSize.toLong(), detSize.toLong()))
        return try {
            detSession.run(mapOf(inputName to tensor)).use { result ->
                val out = result.get(0) as OnnxTensor
                val map = FloatArray(plane)
                out.floatBuffer.get(map)
                extractBoxesFromProbMap(map, detSize, detSize)
            }
        } finally {
            tensor.close()
        }
    }

    private fun recognizeCrop(crop: Bitmap): Pair<String, Float> {
        val targetH = REC_HEIGHT
        val aspect = crop.width.toFloat() / max(1, crop.height).toFloat()
        val targetW = (targetH * aspect).toInt().coerceIn(32, 640)
        val scaled = Bitmap.createScaledBitmap(crop, targetW, targetH, true)
        val pixels = IntArray(targetW * targetH)
        scaled.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        if (scaled !== crop) scaled.recycle()

        val plane = targetW * targetH
        val buf = ByteBuffer.allocateDirect(3 * plane * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (i in 0 until plane) {
            val b = ((pixels[i] and 0xFF) / 255f - 0.5f) / 0.5f
            val g = (((pixels[i] shr 8) and 0xFF) / 255f - 0.5f) / 0.5f
            val r = (((pixels[i] shr 16) and 0xFF) / 255f - 0.5f) / 0.5f
            buf.put(i, b)
            buf.put(plane + i, g)
            buf.put(2 * plane + i, r)
        }
        buf.rewind()

        val inputName = recSession.inputNames.first()
        val tensor = OnnxTensor.createTensor(env, buf, longArrayOf(1L, 3L, targetH.toLong(), targetW.toLong()))
        return try {
            recSession.run(mapOf(inputName to tensor)).use { result ->
                val out = result.get(0) as OnnxTensor
                val shape = out.info.shape
                val steps = shape[1].toInt()
                val vocab = shape[2].toInt()
                val logits = FloatArray(steps * vocab)
                out.floatBuffer.get(logits)
                ctcGreedyDecode(logits, steps, vocab, keys)
            }
        } finally {
            tensor.close()
        }
    }

    override fun close() {
        runCatching { detSession.close() }
        runCatching { recSession.close() }
    }

    data class NormalizedBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

    companion object {
        const val DET_SIZE = 640
        const val REC_HEIGHT = 48

        internal fun ctcGreedyDecode(
            probs: FloatArray,
            steps: Int,
            vocab: Int,
            keys: List<String>
        ): Pair<String, Float> {
            val sb = StringBuilder()
            var prevIdx = 0
            var confSum = 0f
            var confCount = 0
            for (t in 0 until steps) {
                val base = t * vocab
                var bestIdx = 0
                var bestProb = Float.NEGATIVE_INFINITY
                for (c in 0 until vocab) {
                    val p = probs[base + c]
                    if (p > bestProb) {
                        bestProb = p
                        bestIdx = c
                    }
                }
                if (bestIdx != 0 && bestIdx != prevIdx) {
                    val ch = when {
                        bestIdx - 1 < keys.size -> keys[bestIdx - 1]
                        bestIdx == keys.size + 1 -> " "
                        else -> ""
                    }
                    sb.append(ch)
                    confSum += bestProb.coerceIn(0f, 1f)
                    confCount++
                }
                prevIdx = bestIdx
            }
            val avg = if (confCount == 0) 0f else confSum / confCount
            return sb.toString().trim() to avg
        }

        internal fun extractBoxesFromProbMap(
            map: FloatArray,
            width: Int,
            height: Int,
            threshold: Float = 0.30f
        ): List<NormalizedBox> {
            val visited = BooleanArray(width * height)
            val boxes = ArrayList<NormalizedBox>()
            val queue = IntArray(width * height)
            for (y in 0 until height step 2) {
                for (x in 0 until width step 2) {
                    val start = y * width + x
                    if (visited[start] || map[start] < threshold) continue
                    var head = 0
                    var tail = 0
                    queue[tail++] = start
                    visited[start] = true
                    var minX = x; var maxX = x; var minY = y; var maxY = y
                    var count = 0
                    while (head < tail) {
                        val cur = queue[head++]
                        val cx = cur % width
                        val cy = cur / width
                        count++
                        if (cx < minX) minX = cx
                        if (cx > maxX) maxX = cx
                        if (cy < minY) minY = cy
                        if (cy > maxY) maxY = cy
                        val neighbors = intArrayOf(cur - 1, cur + 1, cur - width, cur + width)
                        for (n in neighbors) {
                            if (n in 0 until width * height && !visited[n] && map[n] >= threshold) {
                                val nx = n % width
                                if (kotlin.math.abs(nx - cx) <= 1) {
                                    visited[n] = true
                                    queue[tail++] = n
                                }
                            }
                        }
                    }
                    if (count >= 16 && (maxX - minX) >= 6 && (maxY - minY) >= 4) {
                        val padX = ((maxX - minX) * 0.08f).toInt().coerceAtLeast(3)
                        val padY = ((maxY - minY) * 0.15f).toInt().coerceAtLeast(3)
                        boxes.add(
                            NormalizedBox(
                                left = max(0, minX - padX) / width.toFloat(),
                                top = max(0, minY - padY) / height.toFloat(),
                                right = min(width - 1, maxX + padX) / width.toFloat(),
                                bottom = min(height - 1, maxY + padY) / height.toFloat()
                            )
                        )
                    }
                }
            }
            return boxes.take(64)
        }

        internal fun sortReadingOrder(blocks: List<OcrTextBlock>): List<OcrTextBlock> =
            blocks.sortedWith(compareBy<OcrTextBlock> { (it.top * 20).toInt() }.thenBy { it.left })
    }
}
