#!/usr/bin/env python3
"""Fail-closed preflight for private, consented NEXA KWS WAV datasets.

This validates provenance, speaker-disjoint splits and the exact 16 kHz mono
PCM16 audio contract. It does not train a model or upload audio.
"""
from __future__ import annotations

import argparse
import csv
import hashlib
import json
import sys
import wave
from collections import Counter, defaultdict
from pathlib import Path

REQUIRED_COLUMNS = {
    "clip_id", "relative_path", "class", "language", "phrase_variant",
    "speaker_id", "session_id", "sample_rate_hz", "channels", "sample_format",
    "duration_ms", "sha256", "split", "consent_record_id", "source_license",
    "consent_scope",
}
LANGUAGES = {"as", "hi", "en", "und"}
CLASSES = {"positive_wake", "hard_negative", "silence", "playback_echo"}
SPLITS = {"train", "validation", "test"}
CONSENT_SCOPE = "kws_research_and_training"
CONSENT_COLUMNS = {"consent_record_id", "speaker_id", "consent_scope", "status", "revocable"}
# Keep this allowlist narrow. Add another source only after documenting and
# reviewing its specific usage rights; arbitrary non-empty strings are unsafe.
ALLOWED_SOURCE_LICENSES = {"consented-volunteer"}


class DatasetError(ValueError):
    pass


def digest(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def validate(dataset: Path, required_languages: set[str]) -> dict:
    dataset = dataset.resolve(strict=True)
    manifest = dataset / "metadata" / "clips.csv"
    if not manifest.is_file():
        raise DatasetError("Missing metadata/clips.csv; no training data may be inferred or fabricated.")

    with manifest.open("r", encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream)
        missing = REQUIRED_COLUMNS - set(reader.fieldnames or [])
        if missing:
            raise DatasetError("Manifest missing columns: " + ", ".join(sorted(missing)))
        rows = list(reader)

    if not rows:
        raise DatasetError("Dataset manifest is empty; no model training is allowed.")

    consent_manifest = dataset / "metadata" / "consents.csv"
    if not consent_manifest.is_file():
        raise DatasetError("Missing metadata/consents.csv; a clip-level consent string is not proof of an auditable consent record.")
    with consent_manifest.open("r", encoding="utf-8-sig", newline="") as stream:
        consent_reader = csv.DictReader(stream)
        missing_consent_columns = CONSENT_COLUMNS - set(consent_reader.fieldnames or [])
        if missing_consent_columns:
            raise DatasetError("Consent ledger missing columns: " + ", ".join(sorted(missing_consent_columns)))
        consent_rows = list(consent_reader)
    consent_by_id: dict[str, dict[str, str]] = {}
    for consent_row_number, consent_row in enumerate(consent_rows, start=2):
        consent_id = (consent_row.get("consent_record_id") or "").strip()
        if not consent_id or consent_id in consent_by_id:
            raise DatasetError(f"Consent ledger row {consent_row_number}: missing or duplicate consent_record_id.")
        consent_by_id[consent_id] = {key: (consent_row.get(key) or "").strip() for key in CONSENT_COLUMNS}

    seen_ids: set[str] = set()
    seen_audio_digests: dict[str, str] = {}
    speaker_splits: dict[str, set[str]] = defaultdict(set)
    session_splits: dict[str, set[str]] = defaultdict(set)
    counts = Counter()
    positive_languages: set[str] = set()
    positive_languages_by_split: dict[str, set[str]] = defaultdict(set)
    positive_speakers_by_split_language: dict[tuple[str, str], set[str]] = defaultdict(set)
    positive_clips_by_split_language = Counter()
    negative_splits: set[str] = set()
    hard_negative_languages_by_split: dict[str, set[str]] = defaultdict(set)
    hard_negative_speakers_by_split_language: dict[tuple[str, str], set[str]] = defaultdict(set)
    hard_negative_clips_by_split_language = Counter()

    for row_number, row in enumerate(rows, start=2):
        def need(key: str) -> str:
            value = (row.get(key) or "").strip()
            if not value:
                raise DatasetError(f"Row {row_number}: {key} is required.")
            return value

        clip_id = need("clip_id")
        if clip_id in seen_ids:
            raise DatasetError(f"Row {row_number}: duplicate clip_id {clip_id}.")
        seen_ids.add(clip_id)

        relative = Path(need("relative_path"))
        if relative.is_absolute() or ".." in relative.parts:
            raise DatasetError(f"Row {row_number}: unsafe relative_path.")
        audio = (dataset / relative).resolve(strict=True)
        if dataset not in audio.parents or not audio.is_file():
            raise DatasetError(f"Row {row_number}: audio path escapes dataset or is not a file.")

        clip_class = need("class")
        language = need("language")
        split = need("split")
        if clip_class not in CLASSES:
            raise DatasetError(f"Row {row_number}: unsupported class {clip_class}.")
        if language not in LANGUAGES:
            raise DatasetError(f"Row {row_number}: unsupported language {language}.")
        if split not in SPLITS:
            raise DatasetError(f"Row {row_number}: unsupported split {split}.")

        speaker = need("speaker_id")
        speaker_splits[speaker].add(split)
        session_id = need("session_id")
        session_splits[session_id].add(split)
        need("phrase_variant")
        need("consent_record_id")
        source_license = need("source_license")
        if source_license not in ALLOWED_SOURCE_LICENSES:
            raise DatasetError(
                f"Row {row_number}: unreviewed source_license {source_license!r}; "
                "allowed values are: " + ", ".join(sorted(ALLOWED_SOURCE_LICENSES)) + "."
            )
        if need("consent_scope") != CONSENT_SCOPE:
            raise DatasetError(f"Row {row_number}: explicit KWS training consent is required.")
        consent_id = need("consent_record_id")
        consent = consent_by_id.get(consent_id)
        if consent is None:
            raise DatasetError(f"Row {row_number}: consent_record_id {consent_id} is absent from metadata/consents.csv.")
        if consent["speaker_id"] != speaker or consent["consent_scope"] != CONSENT_SCOPE:
            raise DatasetError(f"Row {row_number}: consent ledger speaker or scope does not match clip.")
        if consent["status"] != "granted" or consent["revocable"].lower() not in {"true", "yes", "1"}:
            raise DatasetError(f"Row {row_number}: consent is not actively granted and revocable.")
        if int(need("sample_rate_hz")) != 16000 or int(need("channels")) != 1:
            raise DatasetError(f"Row {row_number}: manifest audio must be 16 kHz mono.")
        if need("sample_format") != "pcm_s16le":
            raise DatasetError(f"Row {row_number}: audio must be PCM16 little-endian.")

        try:
            with wave.open(str(audio), "rb") as wav:
                params = wav.getparams()
                if (params.framerate, params.nchannels, params.sampwidth, params.comptype) != (16000, 1, 2, "NONE"):
                    raise DatasetError(f"Row {row_number}: WAV is not 16 kHz mono PCM16.")
                actual_duration = round(params.nframes * 1000 / params.framerate)
        except (wave.Error, EOFError) as exc:
            raise DatasetError(f"Row {row_number}: invalid WAV: {exc}") from exc

        if actual_duration != int(need("duration_ms")):
            raise DatasetError(f"Row {row_number}: duration_ms does not match WAV.")
        actual_digest = digest(audio).lower()
        declared_digest = need("sha256").lower()
        if actual_digest != declared_digest:
            raise DatasetError(f"Row {row_number}: SHA-256 mismatch.")
        previous_clip = seen_audio_digests.get(actual_digest)
        if previous_clip is not None:
            raise DatasetError(
                f"Row {row_number}: duplicate audio content also used by clip_id {previous_clip}."
            )
        seen_audio_digests[actual_digest] = clip_id

        if clip_class in {"hard_negative", "silence", "playback_echo"}:
            negative_splits.add(split)
        if clip_class == "hard_negative" and language != "und":
            hard_negative_languages_by_split[split].add(language)
            hard_negative_speakers_by_split_language[(split, language)].add(speaker)
            hard_negative_clips_by_split_language[(split, language)] += 1
        if clip_class == "positive_wake":
            if language == "und":
                raise DatasetError(f"Row {row_number}: positive wake clips need an explicit language.")
            positive_languages.add(language)
            positive_languages_by_split[split].add(language)
            positive_speakers_by_split_language[(split, language)].add(speaker)
            positive_clips_by_split_language[(split, language)] += 1
        counts[(split, clip_class, language)] += 1

    populated_splits = {split for split, _, _ in counts}
    missing_splits = SPLITS - populated_splits
    if missing_splits:
        raise DatasetError("Dataset must contain train, validation and test splits; missing: " + ", ".join(sorted(missing_splits)))

    leaked = sorted(speaker for speaker, splits in speaker_splits.items() if len(splits) != 1)
    if leaked:
        raise DatasetError("Speaker leakage across splits: " + ", ".join(leaked[:10]))
    leaked_sessions = sorted(session for session, splits in session_splits.items() if len(splits) != 1)
    if leaked_sessions:
        raise DatasetError("Session leakage across splits: " + ", ".join(leaked_sessions[:10]))

    missing_languages = required_languages - positive_languages
    if missing_languages:
        raise DatasetError(
            "Missing consented real-speaker positive clips for: "
            + ", ".join(sorted(missing_languages))
            + ". Do not substitute TTS or fabricated samples."
        )
    for split in sorted(SPLITS):
        missing_in_split = required_languages - positive_languages_by_split[split]
        if missing_in_split:
            raise DatasetError(
                f"Missing consented positive clips in {split} split for: "
                + ", ".join(sorted(missing_in_split))
                + ". Each language needs real positive samples in train, validation and test."
            )
    for split in sorted(SPLITS):
        if split not in negative_splits:
            raise DatasetError(f"Missing negative audio in {split} split.")
        missing_hard_negatives = required_languages - hard_negative_languages_by_split[split]
        if missing_hard_negatives:
            raise DatasetError(
                f"Missing language-matched hard negatives in {split} split for: "
                + ", ".join(sorted(missing_hard_negatives))
            )

    return {
        "clips": len(rows),
        "speakers": len(speaker_splits),
        "sessions": len(session_splits),
        "positive_languages": sorted(positive_languages),
        "coverage": [
            {
                "split": split,
                "language": language,
                "positive_clips": positive_clips_by_split_language[(split, language)],
                "positive_speakers": len(positive_speakers_by_split_language[(split, language)]),
                "hard_negative_clips": hard_negative_clips_by_split_language[(split, language)],
                "hard_negative_speakers": len(hard_negative_speakers_by_split_language[(split, language)]),
            }
            for split in sorted(SPLITS)
            for language in sorted(required_languages)
        ],
        "counts": [
            {"split": split, "class": cls, "language": lang, "clips": count}
            for (split, cls, lang), count in sorted(counts.items())
        ],
        "raw_audio_uploaded": False,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dataset", type=Path, required=True, help="Private dataset directory; never commit raw audio.")
    parser.add_argument("--required-positive-languages", default="as,hi,en")
    args = parser.parse_args()
    required = {item.strip() for item in args.required_positive_languages.split(",") if item.strip()}
    if not required or not required <= {"as", "hi", "en"}:
        parser.error("required languages must be a non-empty subset of as,hi,en")
    try:
        report = validate(args.dataset, required)
    except (DatasetError, OSError, ValueError) as exc:
        print(f"KWS DATASET BLOCKED: {exc}", file=sys.stderr)
        return 2
    print(json.dumps(report, ensure_ascii=False, indent=2))
    print("KWS DATASET PREFLIGHT: PASS (validation only; training not run)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
