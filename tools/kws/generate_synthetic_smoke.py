#!/usr/bin/env python3
"""Generate explicitly synthetic KWS smoke-test audio with local eSpeak.

These clips are NOT human recordings, do NOT satisfy consent/provenance checks,
and MUST NOT be used for production training or evaluation. eSpeak currently
has Hindi and English voices on the supported CI image; no Assamese voice is
claimed. Assamese is intentionally omitted rather than mislabeled Bengali.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import subprocess
import tempfile
import wave
from pathlib import Path

import numpy as np

PHRASES = {
    "en": ["Hey NEXA", "Hey, NEXA", "Hello NEXA"],
    "hi": ["हे नेक्सा", "अरे नेक्सा", "हेलो नेक्सा"],
}
VOICE = {"en": "en-us", "hi": "hi"}


def resample_pcm16(samples: np.ndarray, source_rate: int, target_rate: int = 16000) -> np.ndarray:
    if source_rate <= 0 or target_rate <= 0:
        raise ValueError("sample rates must be positive")
    if source_rate == target_rate:
        return samples.astype("<i2", copy=False)
    target_len = max(1, round(len(samples) * target_rate / source_rate))
    old_x = np.arange(len(samples), dtype=np.float64)
    new_x = np.linspace(0, max(0, len(samples) - 1), target_len)
    converted = np.interp(new_x, old_x, samples.astype(np.float64))
    return np.clip(np.rint(converted), -32768, 32767).astype("<i2")


def synthesize(espeak: str, output: Path, language: str, repetitions: int) -> dict:
    if language not in PHRASES:
        raise ValueError("Only explicitly supported synthetic voices are en and hi; Assamese is not available.")
    output.mkdir(parents=True, exist_ok=True)
    rows = []
    for index in range(repetitions):
        phrase = PHRASES[language][index % len(PHRASES[language])]
        with tempfile.TemporaryDirectory() as temp:
            source = Path(temp) / "source.wav"
            subprocess.run(
                [espeak, "-v", VOICE[language], "-s", str(145 + (index % 3) * 12),
                 "-w", str(source), phrase],
                check=True, capture_output=True, text=True,
            )
            with wave.open(str(source), "rb") as wav:
                if wav.getnchannels() != 1 or wav.getsampwidth() != 2:
                    raise ValueError("Unexpected eSpeak WAV format")
                rate = wav.getframerate()
                pcm = np.frombuffer(wav.readframes(wav.getnframes()), dtype="<i2").copy()
        pcm = resample_pcm16(pcm, rate)
        target = output / f"synthetic_{language}_{index + 1:04d}.wav"
        with wave.open(str(target), "wb") as wav:
            wav.setnchannels(1)
            wav.setsampwidth(2)
            wav.setframerate(16000)
            wav.writeframes(pcm.tobytes())
        rows.append({
            "clip_id": target.stem,
            "path": target.name,
            "language": language,
            "phrase": phrase,
            "source": "synthetic_espeak",
            "speaker_id": f"synthetic_espeak_{VOICE[language]}",
            "consent_status": "not_applicable_synthetic",
            "sha256": hashlib.sha256(target.read_bytes()).hexdigest(),
            "allowed_use": "development_smoke_test_only",
            "production_training_eligible": False,
        })
    manifest = {
        "dataset_type": "SYNTHETIC_SMOKE_TEST_ONLY",
        "languages_generated": [language],
        "languages_not_generated": sorted({"as", "hi", "en"} - {language}),
        "notice": "Not human speech. Not consented volunteer data. Do not use for production training or held-out evaluation.",
        "clips": rows,
    }
    (output / "synthetic_manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    return manifest


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--language", choices=sorted(PHRASES), required=True)
    parser.add_argument("--repetitions", type=int, default=12)
    parser.add_argument("--espeak", default=shutil.which("espeak-ng") or shutil.which("espeak") or "espeak")
    args = parser.parse_args()
    if args.repetitions < 1 or args.repetitions > 1000:
        parser.error("--repetitions must be between 1 and 1000")
    try:
        report = synthesize(args.espeak, args.output, args.language, args.repetitions)
    except (OSError, subprocess.CalledProcessError, ValueError) as exc:
        parser.exit(2, f"SYNTHETIC KWS GENERATION BLOCKED: {exc}\n")
    print(json.dumps({k: v for k, v in report.items() if k != "clips"} | {"clip_count": len(report["clips"])}, ensure_ascii=False, indent=2))
    print("SYNTHETIC ONLY: production training eligibility = false")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
