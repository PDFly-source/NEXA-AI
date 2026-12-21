# Synthetic multilingual TTS smoke audio (not human recordings)

## Selected model
Use ai4bharat/indic-parler-tts for development-only synthetic speech. Its model card lists Assamese, Hindi and English support and Apache-2.0 licensing. It is a gated Hugging Face repository: the operator must independently accept the access conditions and authenticate. Never put a Hugging Face token in Git, an APK, or project secrets.

- Model: https://huggingface.co/ai4bharat/indic-parler-tts
- Model card: 0.9B parameters; CPU-only generation may be slow and memory intensive.
- This produces synthetic TTS, never human recordings.

## Purpose and limits
Generated clips are only for WAV decode/resample/16 kHz mono PCM16 pipeline tests, Android microphone-format smoke tests, and early synthetic-only experiments. They must NOT be used as real-speaker training evidence, held-out evaluation data, production accuracy evidence, or production acceptance gates. The manifest must keep production_training_eligible=false. Keep generated files outside Git and outside the consented real-speaker dataset.

## Run
1. Review and accept model access conditions at the model page.
2. Install pinned Python requirements in an isolated environment.
3. Resolve and record an immutable Hugging Face model revision; do not use a floating branch.
4. Authenticate locally with hf auth login (never commit the token).
5. Run:

    python tools/kws/generate_indic_parler_smoke.py --revision IMMUTABLE_MODEL_COMMIT --output /private/nexa-synthetic-parler --clips-per-language 20

Phrases: Assamese হে নেক্সা; Hindi हे नेक्सा; English Hey NEXA. A fluent Assamese reviewer must listen to and approve Assamese pronunciation before clips are labelled linguistically usable.

## Production data remains separate
A real KWS dataset still requires multiple consenting human speakers, exact wake-phrase recordings, speaker-disjoint train/validation/test splits, negative/hard-negative audio and signed consent records. Synthetic TTS is not a substitute.
