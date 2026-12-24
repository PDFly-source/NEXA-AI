package ai.nexa.personal.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaVisionPipelineTest {
    @Test
    fun modelSpecsAreApache20AndPinnedWithSha256() {
        val specs = listOf(
            NexaVisionModelStore.YOLOX_NANO,
            NexaVisionModelStore.PPOCR_DET,
            NexaVisionModelStore.PPOCR_REC,
            NexaVisionModelStore.PPOCR_KEYS
        )
        specs.forEach { spec ->
            assertEquals("Apache-2.0", spec.license)
            assertEquals(64, spec.sha256.length)
        }
        assertEquals(80, YoloxObjectDetector.COCO_LABELS.size)
    }

    @Test
    fun yoloxNmsSuppressesOverlappingSameLabelBoxes() {
        val boxes = listOf(
            DetectedObjectBox("cup", 0.90f, 0.10f, 0.10f, 0.50f, 0.50f),
            DetectedObjectBox("cup", 0.75f, 0.12f, 0.12f, 0.48f, 0.48f),
            DetectedObjectBox("laptop", 0.85f, 0.10f, 0.10f, 0.50f, 0.50f)
        )
        val kept = YoloxObjectDetector.nms(boxes, 0.45f)
        assertEquals(2, kept.size)
        assertEquals("cup", kept[0].label)
        assertEquals("laptop", kept[1].label)
    }

    @Test
    fun paddleOcrCtcGreedyDecodesAndSortsReadingOrder() {
        val keys = listOf("A", "B", "C")
        val vocab = 5 // 0=blank, 1=A, 2=B, 3=C, 4=space
        // Steps: [A, A, blank, B, C] -> "ABC"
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
