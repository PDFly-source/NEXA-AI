import csv
import hashlib
import struct
import tempfile
import unittest
import wave
from pathlib import Path

from validate_dataset import DatasetError, validate


FIELDS = [
    "clip_id", "relative_path", "class", "language", "phrase_variant",
    "speaker_id", "session_id", "sample_rate_hz", "channels", "sample_format",
    "duration_ms", "sha256", "split", "consent_record_id", "source_license",
    "consent_scope",
]


class DatasetPreflightTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        (self.root / "metadata").mkdir()
        (self.root / "audio").mkdir()

    def tearDown(self):
        self.temp.cleanup()

    def add_clip(self, clip_id, language, split, speaker, cls="positive_wake"):
        path = self.root / "audio" / f"{clip_id}.wav"
        with wave.open(str(path), "wb") as wav:
            wav.setnchannels(1)
            wav.setsampwidth(2)
            wav.setframerate(16000)
            sample = (int.from_bytes(hashlib.sha256(clip_id.encode("utf-8")).digest()[:2], "little") % 30000) + 1
            wav.writeframes(struct.pack("<h", sample) * 1600)
        digest = hashlib.sha256(path.read_bytes()).hexdigest()
        return {
            "clip_id": clip_id, "relative_path": f"audio/{clip_id}.wav",
            "class": cls, "language": language, "phrase_variant": "Hey NEXA",
            "speaker_id": speaker, "session_id": f"session-{clip_id}",
            "sample_rate_hz": "16000", "channels": "1", "sample_format": "pcm_s16le",
            "duration_ms": "100", "sha256": digest, "split": split,
            "consent_record_id": f"consent-{speaker}", "source_license": "consented-volunteer",
            "consent_scope": "kws_research_and_training",
        }

    def write_rows(self, rows, complete_splits=True):
        if complete_splits:
            present = {row["split"] for row in rows}
            for split in ("train", "validation", "test"):
                if split not in present:
                    rows.append(self.add_clip(f"filler-{split}", "und", split, f"filler-{split}", cls="silence"))
        with (self.root / "metadata" / "clips.csv").open("w", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, fieldnames=FIELDS)
            writer.writeheader()
            writer.writerows(rows)
        with (self.root / "metadata" / "consents.csv").open("w", newline="", encoding="utf-8") as stream:
            fields = ["consent_record_id", "speaker_id", "consent_scope", "status", "revocable"]
            writer = csv.DictWriter(stream, fieldnames=fields)
            writer.writeheader()
            unique = {row["consent_record_id"]: row for row in rows}
            for row in unique.values():
                writer.writerow({"consent_record_id": row["consent_record_id"], "speaker_id": row["speaker_id"], "consent_scope": "kws_research_and_training", "status": "granted", "revocable": "true"})

    def test_accepts_consent_audited_speaker_disjoint_multilingual_data(self):
        rows = []
        index = 0
        for split in ("train", "validation", "test"):
            for lang in ("as", "hi", "en"):
                rows.append(self.add_clip(f"p{index}", lang, split, f"speaker-{index}"))
                index += 1
            for lang in ("as", "hi", "en"):
                rows.append(self.add_clip(f"n{index}", lang, split, f"negative-speaker-{index}", cls="hard_negative"))
                index += 1
        self.write_rows(rows)
        report = validate(self.root, {"as", "hi", "en"})
        self.assertEqual(report["clips"], 18)
        self.assertEqual(report["positive_languages"], ["as", "en", "hi"])
        self.assertFalse(report["raw_audio_uploaded"])

    def test_rejects_missing_language_positive(self):
        self.write_rows([self.add_clip("p0", "as", "train", "speaker-0")])
        with self.assertRaisesRegex(DatasetError, "Missing consented"):
            validate(self.root, {"as", "hi", "en"})

    def test_rejects_missing_positive_language_in_validation_or_test(self):
        rows = [
            self.add_clip("p0", "as", "train", "speaker-0"),
            self.add_clip("p1", "hi", "train", "speaker-1"),
            self.add_clip("p2", "en", "train", "speaker-2"),
        ]
        self.write_rows(rows)
        with self.assertRaisesRegex(DatasetError, "Missing consented positive clips in test split"):
            validate(self.root, {"as", "hi", "en"})

    def test_rejects_speaker_leakage(self):
        rows = [
            self.add_clip("p0", "as", "train", "speaker-0"),
            self.add_clip("p1", "hi", "validation", "speaker-0"),
            self.add_clip("p2", "en", "test", "speaker-2"),
        ]
        self.write_rows(rows)
        with self.assertRaisesRegex(DatasetError, "Speaker leakage"):
            validate(self.root, {"as", "hi", "en"})

    def test_rejects_missing_auditable_consent_record(self):
        row = self.add_clip("p0", "as", "train", "speaker-0")
        self.write_rows([row])
        (self.root / "metadata" / "consents.csv").unlink()
        with self.assertRaisesRegex(DatasetError, "Missing metadata/consents.csv"):
            validate(self.root, {"as"})

    def test_rejects_consent_record_for_different_speaker(self):
        row = self.add_clip("p0", "as", "train", "speaker-0")
        self.write_rows([row])
        consent_path = self.root / "metadata" / "consents.csv"
        with consent_path.open("w", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, fieldnames=["consent_record_id", "speaker_id", "consent_scope", "status", "revocable"])
            writer.writeheader()
            writer.writerow({"consent_record_id": row["consent_record_id"], "speaker_id": "someone-else", "consent_scope": "kws_research_and_training", "status": "granted", "revocable": "true"})
        with self.assertRaisesRegex(DatasetError, "consent ledger speaker or scope does not match"):
            validate(self.root, {"as"})

    def test_rejects_non_revocable_consent(self):
        row = self.add_clip("p0", "as", "train", "speaker-0")
        self.write_rows([row])
        consent_path = self.root / "metadata" / "consents.csv"
        with consent_path.open("w", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, fieldnames=["consent_record_id", "speaker_id", "consent_scope", "status", "revocable"])
            writer.writeheader()
            writer.writerow({"consent_record_id": row["consent_record_id"], "speaker_id": "speaker-0", "consent_scope": "kws_research_and_training", "status": "granted", "revocable": "false"})
        with self.assertRaisesRegex(DatasetError, "not actively granted and revocable"):
            validate(self.root, {"as"})

    def test_rejects_revoked_consent(self):
        row = self.add_clip("p0", "as", "train", "speaker-0")
        self.write_rows([row])
        consent_path = self.root / "metadata" / "consents.csv"
        with consent_path.open("w", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, fieldnames=["consent_record_id", "speaker_id", "consent_scope", "status", "revocable"])
            writer.writeheader()
            writer.writerow({"consent_record_id": row["consent_record_id"], "speaker_id": row["speaker_id"], "consent_scope": "kws_research_and_training", "status": "revoked", "revocable": "true"})
        with self.assertRaisesRegex(DatasetError, "not actively granted and revocable"):
            validate(self.root, {"as"})

    def test_rejects_missing_training_consent(self):
        row = self.add_clip("p0", "as", "train", "speaker-0")
        row["consent_scope"] = "app_microphone_permission"
        self.write_rows([row])
        with self.assertRaisesRegex(DatasetError, "explicit KWS training consent"):
            validate(self.root, {"as"})

    def test_rejects_duplicate_audio_content(self):
        first = self.add_clip("p0", "as", "train", "speaker-0")
        second = self.add_clip("p1", "hi", "validation", "speaker-1")
        # Distinct IDs and speakers must not disguise the same underlying recording.
        (self.root / "audio" / "p1.wav").write_bytes((self.root / "audio" / "p0.wav").read_bytes())
        second["sha256"] = hashlib.sha256((self.root / "audio" / "p1.wav").read_bytes()).hexdigest()
        self.write_rows([first, second, self.add_clip("p2", "en", "test", "speaker-2")])
        with self.assertRaisesRegex(DatasetError, "duplicate audio content"):
            validate(self.root, {"as", "hi", "en"})

    def test_rejects_missing_required_split(self):
        self.write_rows([self.add_clip("p0", "as", "train", "speaker-0")], complete_splits=False)
        with self.assertRaisesRegex(DatasetError, "must contain train, validation and test"):
            validate(self.root, {"as"})

    def test_rejects_audio_digest_mismatch(self):
        row = self.add_clip("p0", "as", "train", "speaker-0")
        row["sha256"] = "0" * 64
        self.write_rows([row])
        with self.assertRaisesRegex(DatasetError, "SHA-256 mismatch"):
            validate(self.root, {"as"})


    def test_rejects_session_leakage(self):
        rows = [
            self.add_clip("p0", "as", "train", "speaker-0"),
            self.add_clip("p1", "hi", "validation", "speaker-1"),
            self.add_clip("p2", "en", "test", "speaker-2"),
        ]
        rows[1]["session_id"] = rows[0]["session_id"]
        self.write_rows(rows)
        with self.assertRaisesRegex(DatasetError, "Session leakage"):
            validate(self.root, {"as", "hi", "en"})


    def test_rejects_unreviewed_source_provenance(self):
        row = self.add_clip("p0", "as", "train", "speaker-0")
        row["source_license"] = "unknown-public-dataset-license"
        self.write_rows([row])
        with self.assertRaisesRegex(DatasetError, "unreviewed source_license"):
            validate(self.root, {"as"})

    def test_rejects_duplicate_consent_record_ids(self):
        rows = [
            self.add_clip("p0", "as", "train", "speaker-0"),
            self.add_clip("p1", "hi", "validation", "speaker-1"),
        ]
        self.write_rows(rows)
        consent_path = self.root / "metadata" / "consents.csv"
        with consent_path.open("a", newline="", encoding="utf-8") as stream:
            writer = csv.writer(stream)
            writer.writerow(["consent-speaker-0", "speaker-0", "kws_research_and_training", "granted", "true"])
        with self.assertRaisesRegex(DatasetError, "duplicate consent_record_id"):
            validate(self.root, {"as"})


if __name__ == "__main__":
    unittest.main()
