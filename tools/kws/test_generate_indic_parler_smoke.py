import unittest
import numpy as np
from generate_indic_parler_smoke import pcm16_16k, PHRASES, MODEL_ID

class IndicParlerSmokeTest(unittest.TestCase):
    def test_languages_and_model(self):
        self.assertEqual(set(PHRASES), {"as", "hi", "en"})
        self.assertEqual(PHRASES["as"][0], "হে নেক্সা")
        self.assertEqual(PHRASES["hi"][0], "हे नेक्सा")
        self.assertEqual(PHRASES["en"][0], "Hey NEXA")
        self.assertEqual(MODEL_ID, "ai4bharat/indic-parler-tts")
    def test_resamples_to_16k(self):
        source = np.sin(np.linspace(0, 10, 8000, dtype=np.float32)) * 0.5
        result = pcm16_16k(source, 8000)
        self.assertEqual(result.size, 16000)
        self.assertEqual(result.dtype, np.float32)
    def test_rejects_nonfinite(self):
        with self.assertRaisesRegex(ValueError, "non-finite"):
            pcm16_16k(np.array([0.0, np.nan], dtype=np.float32), 16000)
    def test_rejects_empty(self):
        with self.assertRaisesRegex(ValueError, "non-empty mono"):
            pcm16_16k(np.array([], dtype=np.float32), 16000)

if __name__ == "__main__":
    unittest.main()
