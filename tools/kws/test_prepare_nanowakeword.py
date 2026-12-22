"""Regression tests for generated NanoWakeWord E2E config compatibility."""
import csv
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import yaml

from prepare_nanowakeword import prepare


class PrepareConfigTest(unittest.TestCase):
    def test_emits_upstream_e2e_data_manifest_and_keeps_test_holdout(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            dataset = root / "private-dataset"
            output = root / "prepared"
            (dataset / "metadata").mkdir(parents=True)
            rows = []
            for split in ("train", "validation", "test"):
                for label, cls in (("positive", "positive_wake"), ("negative", "hard_negative")):
                    relative = f"audio/{split}-{label}.wav"
                    source = dataset / relative
                    source.parent.mkdir(parents=True, exist_ok=True)
                    source.write_bytes(b"fixture")
                    rows.append({
                        "clip_id": f"{split}-{label}",
                        "relative_path": relative,
                        "class": cls,
                        "language": "as",
                        "split": split,
                        "speaker_id": f"speaker-{split}",
                        "sha256": "fixture-digest",
                    })
            with (dataset / "metadata" / "clips.csv").open("w", newline="", encoding="utf-8") as stream:
                writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
                writer.writeheader()
                writer.writerows(rows)

            with patch("prepare_nanowakeword.validate", return_value={
                "clips": len(rows), "positive_languages": ["as", "en", "hi"]
            }):
                config_path = prepare(dataset, output)

            config = yaml.safe_load(config_path.read_text(encoding="utf-8"))
            self.assertEqual(config["mode"], "e2e")
            self.assertIn("data_manifest", config)
            self.assertNotIn("feature_manifest", config)
            self.assertEqual(
                set(config["data_manifest"]["targets"]),
                {"positive_train"},
            )
            self.assertEqual(
                set(config["data_manifest"]["negatives"]),
                {"negative_train"},
            )
            self.assertEqual(
                set(config["data_manifest"]["targets_val"]),
                {"positive_validation"},
            )
            self.assertEqual(
                set(config["data_manifest"]["negatives_val"]),
                {"negative_validation"},
            )
            self.assertEqual(
                config["batch_composition"],
                {"positive_train": 64, "negative_train": 192},
            )
            serialized = str(config["data_manifest"])
            self.assertNotIn("/test/", serialized)
            self.assertTrue((output / "test" / "positive" / "test-positive.wav").is_file())
            self.assertTrue((output / "test" / "negative" / "test-negative.wav").is_file())


if __name__ == "__main__":
    unittest.main()
