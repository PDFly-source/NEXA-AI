#!/usr/bin/env python3
"""Prepare a speaker-disjoint dataset for NanoWakeWord without inventing audio.

The private dataset must pass validate_dataset.py first. This script only copies
already validated WAVs into train/validation/test directories and writes a
reproducible E2E config. It never synthesizes or downloads speech.
"""
from __future__ import annotations

import argparse
import csv
import shutil
import sys
from pathlib import Path

import yaml

from validate_dataset import DatasetError, validate

NEGATIVE_CLASSES = {"hard_negative", "silence", "playback_echo"}
SPLITS = {"train", "validation", "test"}


def prepare(dataset: Path, output: Path) -> Path:
    dataset = dataset.resolve(strict=True)
    output = output.resolve()
    if output == dataset or dataset in output.parents:
        raise DatasetError("Output directory must be outside the source dataset.")
    report = validate(dataset, {"as", "hi", "en"})
    manifest = dataset / "metadata" / "clips.csv"
    with manifest.open("r", encoding="utf-8-sig", newline="") as stream:
        rows = list(csv.DictReader(stream))

    if output.exists() and any(output.iterdir()):
        raise DatasetError(f"Output directory is not empty: {output}")
    output.mkdir(parents=True, exist_ok=True)

    prepared_rows = []
    for split in sorted(SPLITS):
        for label in ("positive", "negative"):
            (output / split / label).mkdir(parents=True, exist_ok=True)

    for row in rows:
        clip_class = row["class"].strip()
        label = "positive" if clip_class == "positive_wake" else "negative"
        if clip_class not in NEGATIVE_CLASSES | {"positive_wake"}:
            raise DatasetError(f"Unsupported class during preparation: {clip_class}")
        source = (dataset / row["relative_path"]).resolve(strict=True)
        filename = f"{row['clip_id']}.wav"
        target = output / row["split"] / label / filename
        shutil.copy2(source, target)
        prepared_rows.append({
            "clip_id": row["clip_id"],
            "relative_path": target.relative_to(output).as_posix(),
            "split": row["split"],
            "label": label,
            "language": row["language"],
            "source_class": clip_class,
            "speaker_id": row["speaker_id"],
            "sha256": row["sha256"],
        })

    with (output / "prepared_manifest.csv").open("w", encoding="utf-8", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(prepared_rows[0]))
        writer.writeheader()
        writer.writerows(prepared_rows)

    config = {
        "mode": "e2e",
        "model_type": "e2e_dnn",
        "model_name": "nexa_hey_nexa_multilingual_v1",
        "target_phrase": "Hey NEXA",
        "output_dir": str((output / "trained_models").resolve()),
        "generate_clips": False,
        "transform_clips": False,
        "train_model": True,
        "sample_rate": 16000,
        "clip_samples": 32000,
        "onnx_opset_version": 17,
        "steps": 20000,
        # NanoWakeWord E2E consumes directories of WAVs through data_manifest.
        # Keep held-out test directories out of every trainer input.
        "data_manifest": {
            "targets": {"positive_train": str((output / "train" / "positive").resolve())},
            "negatives": {"negative_train": str((output / "train" / "negative").resolve())},
            "targets_val": {"positive_validation": str((output / "validation" / "positive").resolve())},
            "negatives_val": {"negative_validation": str((output / "validation" / "negative").resolve())},
        },
        "batch_composition": {"positive_train": 64, "negative_train": 192},
        "stabilization_steps": 5000,
        "distillation": {"enabled": False},
    }
    config_path = output / "nanowakeword.yaml"
    with config_path.open("w", encoding="utf-8") as stream:
        yaml.safe_dump(config, stream, sort_keys=False, allow_unicode=True)

    print(f"Validated clips: {report['clips']}")
    print(f"Positive languages: {', '.join(report['positive_languages'])}")
    print(f"Prepared training config: {config_path}")
    print(f"Held-out test data: {output / 'test'}")
    print("Training has NOT been run. Inspect the config, then run NanoWakeWord manually.")
    return config_path


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dataset", type=Path, required=True, help="Private validated KWS dataset.")
    parser.add_argument("--output", type=Path, required=True, help="New, empty output directory outside the source dataset.")
    args = parser.parse_args()
    try:
        prepare(args.dataset, args.output)
    except (DatasetError, OSError, ValueError, yaml.YAMLError) as exc:
        print(f"NEXA KWS PREPARATION BLOCKED: {exc}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
