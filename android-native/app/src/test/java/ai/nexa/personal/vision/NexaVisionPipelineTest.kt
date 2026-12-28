package ai.nexa.personal.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaVisionPipelineTest {
    @Test
    fun modelSpecsArePinnedWithApache20LicensesAndSha256() {
        assertEquals("Apache-2.0", NexaVisionModelStore.EFFICIENTDET_LITE0_INT8.license)
        assertEquals(64, NexaVisionModelStore.EFFICIENTDET_LITE0_INT8.sha256.length)
        assertTrue(NexaVisionModelStore.EFFICIENTDET_LITE0_INT8.fileName.endsWith(".tflite"))
        assertEquals(4_602_795L, NexaVisionModelStore.EFFICIENTDET_LITE0_INT8.expectedBytes)

        listOf(
            NexaVisionModelStore.PPOCR_DET,
            NexaVisionModelStore.PPOCR_REC,
            NexaVisionModelStore.PPOCR_KEYS
        ).forEach { spec ->
            assertEquals("Apache-2.0", spec.license)
            assertEquals(64, spec.sha256.length)
        }
    }

    @Test
    fun efficientDetNormalizesClampsAndFiltersDetections() {
        val valid = EfficientDetMediaPipeDetector.normalizeDetection(
            label = "person",
            confidence = 0.87f,
            leftPx = -10f,
            topPx = 120f,
            rightPx = 320f,
            bottomPx = 650f,
            imageWidth = 640f,
            imageHeight = 480f,
            minScore = 0.35f
        )
        assertNotNull(valid)
        assertEquals("person", valid!!.label)
        assertEquals(0.87f, valid.confidence, 0.001f)
        assertEquals(0.0f, valid.left, 0.001f)
        assertEquals(0.25f, valid.top, 0.001f)
        assertEquals(0.50f, valid.right, 0.001f)
        assertEquals(1.0f, valid.bottom, 0.001f)

        val lowScore = EfficientDetMediaPipeDetector.normalizeDetection(
            label = "cup",
            confidence = 0.20f,
            leftPx = 10f,
            topPx = 10f,
            rightPx = 100f,
            bottomPx = 100f,
            imageWidth = 640f,
            imageHeight = 480f,
            minScore = 0.35f
        )
        assertNull(lowScore)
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

    @Test
    fun hindiCameraSummaryUsesOnlyFreshObservedDetections() {
        NexaVisionSession.clearSession()
        NexaVisionSession.updateState {
            it.copy(cameraOpen = true, cameraEnabled = true, updatedAt = System.currentTimeMillis())
        }
        NexaVisionSession.updateDetections(
            listOf(DetectedObjectBox("person", 0.94f, 0.1f, 0.1f, 0.8f, 0.9f)),
            "test-detector"
        )
        val hindi = NexaVisionSession.describeCurrentSceneHindi()
        assertTrue(hindi.contains("एक व्यक्ति"))
        assertTrue(hindi.contains("दिखाई"))
        NexaVisionSession.clearSession()
    }

    @Test
    fun offlineCacheValidatesSha256AndRejectsCorruptFiles() {
        val tempDir = java.nio.file.Files.createTempDirectory("nexa-vision-test").toFile()
        try {
            val store = NexaVisionModelStore(tempDir)
            val payload = "efficientdet-lite0-test-payload".toByteArray()
            val expectedSha = java.security.MessageDigest.getInstance("SHA-256")
                .digest(payload)
                .joinToString("") { "%02x".format(it) }
            val spec = VisionModelSpec(
                id = "test-efficientdet",
                fileName = "efficientdet_lite0.tflite",
                url = "https://127.0.0.1:1/unreachable.tflite",
                sha256 = expectedSha,
                license = "Apache-2.0",
                expectedBytes = payload.size.toLong()
            )
            // Missing file -> null
            assertNull(store.verifiedFile(spec))

            // Corrupt file -> rejected
            val target = java.io.File(tempDir, spec.fileName)
            target.writeBytes("corrupted-bytes".toByteArray())
            assertNull(store.verifiedFile(spec))

            // Valid SHA-256 file -> persisted offline & returned without network
            target.writeBytes(payload)
            val cached = store.verifiedFile(spec)
            assertNotNull(cached)
            assertEquals(target.absolutePath, cached!!.absolutePath)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
