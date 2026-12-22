#!/usr/bin/env python3
"""Evaluate a NanoWakeWord ONNX model on validation and untouched test speakers.

Threshold selection uses validation only. Test metrics are computed once with
that frozen threshold. This script does not enable Android passive wake.
"""
from __future__ import annotations

import argparse
import csv
import hashlib
import json
import sys
import wave
from collections import defaultdict
from pathlib import Path

import numpy as np


def read_pcm(path: Path) -> np.ndarray:
    with wave.open(str(path), "rb") as wav:
        if (wav.getframerate(), wav.getnchannels(), wav.getsampwidth(), wav.getcomptype()) != (16000, 1, 2, "NONE"):
            raise ValueError(f"Expected 16 kHz mono PCM16 WAV: {path}")
        raw = wav.readframes(wav.getnframes())
    return np.frombuffer(raw, dtype="<i2").copy()


def score_clip(interpreter: NanoInterpreter, path: Path, chunk_samples: int) -> float:
    if chunk_samples <= 0:
        raise ValueError("chunk_samples must be greater than zero.")
    pcm = read_pcm(path)
    if pcm.size == 0:
        raise ValueError(f"Empty audio clip: {path}")
    scores = []
    try:
        for start in range(0, pcm.size, chunk_samples):
            chunk = pcm[start:start + chunk_samples]
            if chunk.size < chunk_samples:
                chunk = np.pad(chunk, (0, chunk_samples - chunk.size))
            result = interpreter.predict(chunk)
            scores.append(float(result.score))
    finally:
        # Never leak recurrent/streaming state from one clip into the next,
        # including when inference raises midway through a clip.
        interpreter.reset()
    if not all(np.isfinite(scores)):
        raise ValueError(f"Non-finite model score for {path}")
    return max(scores)


def load_rows(root: Path, split: str):
    root = root.resolve(strict=True)
    manifest = root / "prepared_manifest.csv"
    with manifest.open("r", encoding="utf-8", newline="") as stream:
        reader = csv.DictReader(stream)
        required = {"clip_id", "relative_path", "split", "label", "language", "speaker_id", "sha256"}
        missing = required - set(reader.fieldnames or [])
        if missing:
            raise ValueError("Prepared manifest missing columns: " + ", ".join(sorted(missing)))
        all_rows = list(reader)

    if not all_rows:
        raise ValueError("Prepared manifest is empty.")
    seen_ids = set()
    speaker_splits = {}
    coverage = {}
    for row in all_rows:
        clip_id = row["clip_id"].strip()
        if not clip_id or clip_id in seen_ids:
            raise ValueError("Prepared manifest has a missing or duplicate clip_id.")
        seen_ids.add(clip_id)
        row_split = row["split"].strip()
        label = row["label"].strip()
        language = row["language"].strip()
        speaker = row["speaker_id"].strip()
        if row_split not in {"train", "validation", "test"}:
            raise ValueError(f"Unsupported split in prepared manifest: {row_split}")
        if label not in {"positive", "negative"}:
            raise ValueError(f"Unsupported label in prepared manifest: {label}")
        if language not in {"as", "hi", "en", "und"} or not speaker:
            raise ValueError("Invalid language or missing speaker_id in prepared manifest.")
        relative = Path(row["relative_path"])
        if relative.is_absolute() or ".." in relative.parts:
            raise ValueError(f"Unsafe prepared audio path for clip {clip_id}.")
        audio = (root / relative).resolve(strict=True)
        if root not in audio.parents or not audio.is_file():
            raise ValueError(f"Prepared audio path escapes dataset or is not a file: {clip_id}")
        digest = hashlib.sha256(audio.read_bytes()).hexdigest()
        if digest != row["sha256"].strip().lower():
            raise ValueError(f"Prepared audio SHA-256 mismatch: {clip_id}")
        speaker_splits.setdefault(speaker, set()).add(row_split)
        if label == "positive" and language == "und":
            raise ValueError(f"Positive clip has unknown language: {clip_id}")
        if language != "und":
            coverage.setdefault((row_split, language), set()).add(label)

    leaked = sorted(speaker for speaker, splits in speaker_splits.items() if len(splits) != 1)
    if leaked:
        raise ValueError("Prepared manifest speaker leakage across splits: " + ", ".join(leaked[:10]))
    for row_split in ("train", "validation", "test"):
        for language in ("as", "hi", "en"):
            if coverage.get((row_split, language), set()) != {"positive", "negative"}:
                raise ValueError(f"{row_split} split needs positive and negative clips for {language}.")
    rows = [row for row in all_rows if row["split"] == split]
    if not rows:
        raise ValueError(f"No {split} rows in prepared_manifest.csv")
    return rows


def evaluate(interpreter, root: Path, split: str, chunk_samples: int):
    rows = load_rows(root, split)
    results = []
    for row in rows:
        path = root / row["relative_path"]
        score = score_clip(interpreter, path, chunk_samples)
        results.append({
            "clip_id": row["clip_id"],
            "language": row["language"],
            "label": 1 if row["label"] == "positive" else 0,
            "score": score,
            "speaker_id": row["speaker_id"],
        })
    return results


def confusion(rows, threshold):
    tp = sum(r["label"] == 1 and r["score"] >= threshold for r in rows)
    fn = sum(r["label"] == 1 and r["score"] < threshold for r in rows)
    fp = sum(r["label"] == 0 and r["score"] >= threshold for r in rows)
    tn = sum(r["label"] == 0 and r["score"] < threshold for r in rows)
    return {"tp": tp, "fn": fn, "fp": fp, "tn": tn,
            "false_negative_rate": fn / max(1, tp + fn),
            "false_positive_rate": fp / max(1, fp + tn)}


def select_threshold(rows):
    if not any(r["label"] == 1 for r in rows) or not any(r["label"] == 0 for r in rows):
        raise ValueError("Validation split needs both positive wake and negative clips.")
    candidates = [round(x / 100, 2) for x in range(5, 100)]
    # Conservative objective: penalize false activations 4x more than misses.
    scored = []
    for threshold in candidates:
        m = confusion(rows, threshold)
        loss = 4 * m["fp"] + m["fn"]
        scored.append((loss, m["fp"], -threshold, threshold, m))
    best = min(scored)
    return best[3], best[4]


def per_language(rows, threshold):
    languages = sorted({r["language"] for r in rows if r["language"] != "und"})
    return {lang: confusion([r for r in rows if r["language"] == lang], threshold) for lang in languages}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dataset", type=Path, required=True, help="Prepared NanoWakeWord dataset directory.")
    parser.add_argument("--model", type=Path, required=True, help="Trained full ONNX model.")
    parser.add_argument("--chunk-samples", type=int, default=1280, help="16 kHz samples per streaming inference frame.")
    parser.add_argument("--report", type=Path, default=Path("kws-evaluation.json"))
    args = parser.parse_args()
    try:
        # Import the optional runtime only for real model evaluation; unit tests can
        # exercise the deterministic scoring/threshold logic without downloading it.
        from nanowakeword import NanoInterpreter
        interpreter = NanoInterpreter.load_model(str(args.model))
        validation = evaluate(interpreter, args.dataset, "validation", args.chunk_samples)
        threshold, validation_metrics = select_threshold(validation)
        test = evaluate(interpreter, args.dataset, "test", args.chunk_samples)
        if not any(r["label"] == 1 for r in test) or not any(r["label"] == 0 for r in test):
            raise ValueError("Test split needs both positive wake and negative clips.")
        report = {
            "model": str(args.model),
            "threshold_selected_on": "validation",
            "threshold": threshold,
            "validation": validation_metrics,
            "validation_by_language": per_language(validation, threshold),
            "held_out_test": confusion(test, threshold),
            "held_out_test_by_language": per_language(test, threshold),
            "test_speakers": sorted({r["speaker_id"] for r in test}),
            "test_clips": len(test),
            "passive_wake_enabled": False,
        }
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(json.dumps(report, ensure_ascii=False, indent=2))
        print(f"Evaluation report written to {args.report}")
    except Exception as exc:
        print(f"NEXA KWS EVALUATION BLOCKED: {exc}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
