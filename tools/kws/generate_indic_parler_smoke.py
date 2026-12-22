#!/usr/bin/env python3
"""Generate explicitly synthetic Indic Parler-TTS smoke clips (never human data)."""
from __future__ import annotations
import argparse, hashlib, json, os
from pathlib import Path
import numpy as np
import soundfile as sf
from scipy.signal import resample_poly

MODEL_ID = "ai4bharat/indic-parler-tts"
PHRASES = {"as": ("হে নেক্সা", "Amit"), "hi": ("हे नेक्सा", "Rohit"), "en": ("Hey NEXA", "Mary")}
CAPTIONS = {
    "as": "Amit speaks Assamese clearly in a close, dry recording at a natural moderate pace.",
    "hi": "Rohit speaks Hindi clearly in a close, dry recording at a natural moderate pace.",
    "en": "Mary speaks Indian English clearly in a close, dry recording at a natural moderate pace.",
}

def pcm16_16k(audio: np.ndarray, source_rate: int) -> np.ndarray:
    audio = np.asarray(audio, dtype=np.float32).squeeze()
    if audio.ndim != 1 or audio.size == 0:
        raise ValueError("TTS output must be a non-empty mono waveform")
    if not np.isfinite(audio).all():
        raise ValueError("TTS output contains non-finite samples")
    if source_rate <= 0:
        raise ValueError("Invalid source sample rate")
    if source_rate != 16000:
        import math
        divisor = math.gcd(source_rate, 16000)
        audio = resample_poly(audio, 16000 // divisor, source_rate // divisor)
    peak = float(np.max(np.abs(audio)))
    if peak > 1.0:
        audio = audio / peak
    return np.clip(audio, -1.0, 1.0).astype(np.float32)

def load_generator(revision: str):
    if not revision or revision in {"main", "master", "latest"}:
        raise ValueError("An immutable Hugging Face commit revision is required")
    if not os.environ.get("HF_TOKEN") and not Path.home().joinpath(".cache/huggingface/token").exists():
        raise RuntimeError("Accept model access conditions and run hf auth login first")
    import torch
    from parler_tts import ParlerTTSForConditionalGeneration
    from transformers import AutoTokenizer
    token = os.environ.get("HF_TOKEN")
    model = ParlerTTSForConditionalGeneration.from_pretrained(MODEL_ID, revision=revision, token=token)
    device = "cuda:0" if torch.cuda.is_available() else "cpu"
    model = model.to(device).eval()
    tokenizer = AutoTokenizer.from_pretrained(MODEL_ID, revision=revision, token=token)
    desc_tokenizer = AutoTokenizer.from_pretrained(model.config.text_encoder._name_or_path, token=token)
    return model, tokenizer, desc_tokenizer, device

def synthesize(model, tokenizer, desc_tokenizer, device, language: str):
    import torch
    phrase, _speaker = PHRASES[language]
    desc = desc_tokenizer(CAPTIONS[language], return_tensors="pt").to(device)
    prompt = tokenizer(phrase, return_tensors="pt").to(device)
    with torch.inference_mode():
        generated = model.generate(input_ids=desc.input_ids, attention_mask=desc.attention_mask,
            prompt_input_ids=prompt.input_ids, prompt_attention_mask=prompt.attention_mask)
    return pcm16_16k(generated.detach().cpu().numpy().squeeze(), int(model.config.sampling_rate))

def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--revision", required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--clips-per-language", type=int, default=20)
    args = parser.parse_args()
    if not 1 <= args.clips_per_language <= 100:
        parser.error("--clips-per-language must be between 1 and 100")
    model, tokenizer, desc_tokenizer, device = load_generator(args.revision)
    args.output.mkdir(parents=True, exist_ok=True)
    manifest = {"dataset_type": "SYNTHETIC_TTS_SMOKE_ONLY", "model_id": MODEL_ID,
        "model_revision": args.revision, "model_license": "Apache-2.0 per model card; verify at use time",
        "production_training_eligible": False, "human_recordings": False,
        "notice": "Synthetic TTS only; not human recordings and not production evaluation data.",
        "sample_rate": 16000, "channels": 1, "sample_format": "PCM_16", "clips": []}
    for language in ("as", "hi", "en"):
        for index in range(args.clips_per_language):
            pcm = synthesize(model, tokenizer, desc_tokenizer, device, language)
            rel = Path(language) / f"synthetic_{index + 1:04d}.wav"
            target = args.output / rel
            target.parent.mkdir(parents=True, exist_ok=True)
            sf.write(target, pcm, 16000, subtype="PCM_16")
            manifest["clips"].append({"path": rel.as_posix(), "language": language,
                "transcript": PHRASES[language][0], "source": "indic_parler_tts_synthetic",
                "speaker_id": f"synthetic-{PHRASES[language][1].lower()}",
                "sha256": hashlib.sha256(target.read_bytes()).hexdigest(),
                "production_training_eligible": False})
    (args.output / "synthetic_manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Created {len(manifest['clips'])} synthetic clips at {args.output}")
    print("Not human recordings; not production training/evaluation eligible.")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
