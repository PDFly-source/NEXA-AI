package ai.nexa.personal.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaVisionPipelineTest {
    @Test
    fun modelSpecsArePinnedWithExpectedLicensesAndSha256() {
        assertEquals("AGPL-3.0 / Ultralytics Enterprise", NexaVisionModelStore.YOLO26N_LITERT.license)
        assertEquals(64, NexaVisionModelStore.YOLO26N_LITERT.sha256.length)
        assertTrue(NexaVisionModelStore.YOLO26N_LITERT.fileName.endsWith(".tflite"))

        listOf(
            NexaVisionModelStore.PPOCR_DET,
            NexaVisionModelStore.PPOCR_REC,
            NexaVisionModelStore.PPOCR_KEYS
        ).forEach { spec ->
            assertEquals("Apache-2.0", spec.license)
            assertEquals(64, spec.sha256.length)
        }
        assertEquals(80, Yolo26nLiteRtDetector.COCO_LABELS.size)
    }

    @Test
    fun yolo26nDecodesEndToEndNmsFreeTensorLayout() {
        // [1, 2, 6]: row0 = person in 640px space, row1 = low-confidence noise
        val output = floatArrayOf(
            64f, 128f, 320f, 512f, 0.91f, 0f,
            10f, 10f, 50f, 50f, 0.12f, 2f
        )
        val boxes = Yolo26nLiteRtDetector.decodeOutput(output, intArrayOf(1, 2, 6), 640, 640, 0.35f)
        assertEquals(1, boxes.size)
        assertEquals("person", boxes[0].label)
        assertEquals(0.91f, boxes[0].confidence, 0.001f)
        assertEquals(0.10f, boxes[0].left, 0.001f)
        assertEquals(0.20f, boxes[0].top, 0.001f)
        assertEquals(0.50f, boxes[0].right, 0.001f)
        assertEquals(0.80f, boxes[0].bottom, 0.001f)
    }

    @Test
    fun yolo26nDecodesRawChannelsFirstAndAppliesNms() {
        // [1, 84, 2] -> two overlapping "cup" (class 41) predictions
        val numBoxes = 2
        val numAttrs = 84
        val output = FloatArray(numAttrs * numBoxes)
        // box 0: cx=0.5, cy=0.5, w=0.2, h=0.2, cls41=0.88
        output[0 * numBoxes + 0] = 0.5f
        output[1 * numBoxes + 0] = 0.5f
        output[2 * numBoxes + 0] = 0.2f
        output[3 * numBoxes + 0] = 0.2f
        output[(4 + 41) * numBoxes + 0] = 0.88f
        // box 1: overlapping cup with lower score 0.70
        output[0 * numBoxes + 1] = 0.51f
        output[1 * numBoxes + 1] = 0.51f
        output[2 * numBoxes + 1] = 0.2f
        output[3 * numBoxes + 1] = 0.2f
        output[(4 + 41) * numBoxes + 1] = 0.70f

        val boxes = Yolo26nLiteRtDetector.decodeOutput(output, intArrayOf(1, numAttrs, numBoxes), 640, 640, 0.35f, 0.45f)
        assertEquals(1, boxes.size)
        assertEquals("cup", boxes[0].label)
        assertEquals(0.88f, boxes[0].confidence, 0.001f)
    }

    @Test
    fun yolo26nDequantizesInt8OutputsAccurately() {
        val raw = byteArrayOf(0, 64, -64)
        val floats = Yolo26nLiteRtDetector.dequantize(raw, unsigned = false, scale = 0.01f, zeroPoint = 0)
        assertEquals(0f, floats[0], 0.0001f)
        assertEquals(0.64f, floats[1], 0.0001f)
        assertEquals(-0.64f, floats[2], 0.0001f)
    }

    @Test
    fun paddleOcrCtcGreedyDecodesAndSortsReadingOrder() {
        val keys = listOf("A", "B", "C")
        val vocab = 5
        val probs = FloatArray(5 * vocab)
        probs[0 * vocab + 1] = 0.9f
        probs[1 * vocab + 1] = 0.8f
        probs[2 * vocab + 0] = 0.95f
        probs[3 * vocab + 2] = 0.85f
        probs[4 * vocab + 3] = 0.95f

        val (text, conf) = PaddleOcrEngine.ctcGreedyDecode(probs, 5, vocab, keys)
        assertEquals("ABC", text)
        assertTrue(conf > 0.85f)

        val blocks = listOf(
            OcrTextBlock("Line2", 0.9f, 0.1f, 0.40f, 0.5f, 0.45f),
            OcrTextBlock("Right1", 0.9f, 0.6f, 0.10f, 0.9f, 0.15f),
            OcrTextBlock("Left1", 0.9f, 0.1f, 0.10f, 0.4f, 0.15f)
        )
        val sorted = PaddleOcrEngine.sortReadingOrder(blocks)
        assertEquals(listOf("Left1", "Right1", "Line2"), sorted.map { it.text })
    }
}
