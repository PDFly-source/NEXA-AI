"""Streaming evaluator safety tests; no trained model or real recordings required."""
import tempfile
import unittest
import wave
from pathlib import Path
from types import SimpleNamespace

import numpy as np

from evaluate_nanowakeword import score_clip


class FakeInterpreter:
    def __init__(self, fail_on_call=None):
        self.calls = 0
        self.resets = 0
        self.fail_on_call = fail_on_call

    def predict(self, pcm):
        self.calls += 1
        if self.calls == self.fail_on_call:
            raise RuntimeError("inference failure")
        return SimpleNamespace(score=0.7)

    def reset(self):
        self.resets += 1


class StreamingEvaluatorTest(unittest.TestCase):
    def make_wav(self, root):
        path = Path(root) / "fixture.wav"
        with wave.open(str(path), "wb") as wav:
            wav.setnchannels(1)
            wav.setsampwidth(2)
            wav.setframerate(16000)
            wav.writeframes(np.zeros(2000, dtype="<i2").tobytes())
        return path

    def test_rejects_non_positive_chunk_size(self):
        with tempfile.TemporaryDirectory() as root:
            interpreter = FakeInterpreter()
            with self.assertRaisesRegex(ValueError, "greater than zero"):
                score_clip(interpreter, self.make_wav(root), 0)
            self.assertEqual(interpreter.resets, 0)

    def test_resets_stream_after_success(self):
        with tempfile.TemporaryDirectory() as root:
            interpreter = FakeInterpreter()
            score = score_clip(interpreter, self.make_wav(root), 1280)
            self.assertEqual(score, 0.7)
            self.assertEqual(interpreter.calls, 2)
            self.assertEqual(interpreter.resets, 1)

    def test_resets_stream_when_inference_fails(self):
        with tempfile.TemporaryDirectory() as root:
            interpreter = FakeInterpreter(fail_on_call=2)
            with self.assertRaisesRegex(RuntimeError, "inference failure"):
                score_clip(interpreter, self.make_wav(root), 1280)
            self.assertEqual(interpreter.resets, 1)


if __name__ == "__main__":
    unittest.main()
