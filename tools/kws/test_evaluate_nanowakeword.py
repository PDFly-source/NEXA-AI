"""Deterministic tests for NanoWakeWord evaluation policy; no model/audio required."""
import csv
import hashlib
import tempfile
import unittest
import wave
from pathlib import Path

from evaluate_nanowakeword import confusion, load_rows, per_language, select_threshold


class EvaluationPolicyTest(unittest.TestCase):
    def _prepared_fixture(self, root: Path):
        rows = []
        for split_index, split in enumerate(("train", "validation", "test")):
            for language_index, language in enumerate(("as", "hi", "en")):
                for label_index, label in enumerate(("positive", "negative")):
                    clip_id = f"{split}-{language}-{label}"
                    audio_path = root / f"{clip_id}.wav"
                    with wave.open(str(audio_path), "wb") as wav:
                        wav.setnchannels(1)
                        wav.setsampwidth(2)
                        wav.setframerate(16000)
                        wav.writeframes((b"\\x01\\x00" * 160) + bytes([split_index, language_index, label_index, 0]))
                    rows.append({
                        "clip_id": clip_id, "relative_path": audio_path.name, "split": split,
                        "label": label, "language": language, "speaker_id": f"speaker-{split}",
                        "sha256": hashlib.sha256(audio_path.read_bytes()).hexdigest(),
                    })
        with (root / "prepared_manifest.csv").open("w", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
            writer.writeheader()
            writer.writerows(rows)

    def test_load_rows_verifies_manifest_and_audio_integrity(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._prepared_fixture(root)
            self.assertEqual(len(load_rows(root, "test")), 6)

    def test_load_rows_rejects_speaker_leakage(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._prepared_fixture(root)
            path = root / "prepared_manifest.csv"
            with path.open("r", newline="", encoding="utf-8") as stream:
                rows = list(csv.DictReader(stream))
            rows[0]["speaker_id"] = rows[-1]["speaker_id"]
            with path.open("w", newline="", encoding="utf-8") as stream:
                writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
                writer.writeheader()
                writer.writerows(rows)
            with self.assertRaisesRegex(ValueError, "speaker leakage"):
                load_rows(root, "test")

    def test_load_rows_rejects_audio_tampering(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._prepared_fixture(root)
            audio = root / "test-as-positive.wav"
            audio.write_bytes(audio.read_bytes() + b"tamper")
            with self.assertRaisesRegex(ValueError, "SHA-256 mismatch"):
                load_rows(root, "test")

    def test_threshold_is_selected_from_validation_rows(self):
        rows = [
            {"label": 1, "score": 0.91, "language": "as"},
            {"label": 1, "score": 0.82, "language": "hi"},
            {"label": 0, "score": 0.12, "language": "en"},
            {"label": 0, "score": 0.18, "language": "as"},
        ]
        threshold, metrics = select_threshold(rows)
        self.assertGreaterEqual(threshold, 0.18)
        self.assertLessEqual(threshold, 0.82)
        self.assertEqual(metrics["fp"], 0)
        self.assertEqual(metrics["fn"], 0)

    def test_rejects_validation_without_both_classes(self):
        with self.assertRaisesRegex(ValueError, "both positive wake and negative"):
            select_threshold([{"label": 1, "score": 0.8, "language": "as"}])

    def test_confusion_counts_false_activations(self):
        rows = [
            {"label": 1, "score": 0.8},
            {"label": 1, "score": 0.1},
            {"label": 0, "score": 0.9},
            {"label": 0, "score": 0.2},
        ]
        result = confusion(rows, 0.5)
        self.assertEqual((result["tp"], result["fn"], result["fp"], result["tn"]), (1, 1, 1, 1))
        self.assertEqual(result["false_positive_rate"], 0.5)

    def test_language_metrics_are_separate(self):
        rows = [
            {"label": 1, "score": 0.9, "language": "as"},
            {"label": 0, "score": 0.8, "language": "as"},
            {"label": 1, "score": 0.9, "language": "hi"},
            {"label": 0, "score": 0.1, "language": "und"},
        ]
        result = per_language(rows, 0.5)
        self.assertEqual(set(result), {"as", "hi"})
        self.assertEqual(result["as"]["fp"], 1)


if __name__ == "__main__":
    unittest.main()
