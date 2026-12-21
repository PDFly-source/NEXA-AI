"""Synthetic TTS generator tests; generated samples remain smoke-test-only."""
import json
import tempfile
import unittest
import wave
from pathlib import Path
from unittest.mock import patch

import numpy as np

from generate_synthetic_smoke import synthesize, resample_pcm16


class SyntheticSmokeGeneratorTest(unittest.TestCase):
    def fake_espeak(self, command, check, capture_output, text):
        output = Path(command[command.index("-w") + 1])
        with wave.open(str(output), "wb") as wav:
            wav.setnchannels(1)
            wav.setsampwidth(2)
            wav.setframerate(22050)
            wav.writeframes(np.arange(2205, dtype="<i2").tobytes())

    def test_generated_clip_is_explicitly_not_production_data(self):
        with tempfile.TemporaryDirectory() as tmp:
            with patch("generate_synthetic_smoke.subprocess.run", side_effect=self.fake_espeak):
                report = synthesize("espeak", Path(tmp), "hi", 2)
            self.assertEqual(report["dataset_type"], "SYNTHETIC_SMOKE_TEST_ONLY")
            self.assertEqual(len(report["clips"]), 2)
            for row in report["clips"]:
                self.assertEqual(row["source"], "synthetic_espeak")
                self.assertFalse(row["production_training_eligible"])
                with wave.open(str(Path(tmp) / row["path"]), "rb") as wav:
                    self.assertEqual((wav.getframerate(), wav.getnchannels(), wav.getsampwidth()), (16000, 1, 2))

    def test_manifest_lists_every_language_not_generated(self):
        with tempfile.TemporaryDirectory() as tmp:
            with patch("generate_synthetic_smoke.subprocess.run", side_effect=self.fake_espeak):
                report = synthesize("espeak", Path(tmp), "en", 1)
            self.assertEqual(report["languages_not_generated"], ["as", "hi"])
            saved = json.loads((Path(tmp) / "synthetic_manifest.json").read_text(encoding="utf-8"))
            self.assertIn("Not human speech", saved["notice"])

    def test_assamese_is_not_falsely_claimed(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaisesRegex(ValueError, "Assamese is not available"):
                synthesize("espeak", Path(tmp), "as", 1)

    def test_resampler_outputs_pcm16_at_target_rate(self):
        result = resample_pcm16(np.array([0, 1000, -1000], dtype=np.int16), 8000, 16000)
        self.assertEqual(result.dtype, np.dtype("<i2"))
        self.assertEqual(len(result), 6)


if __name__ == "__main__":
    unittest.main()
