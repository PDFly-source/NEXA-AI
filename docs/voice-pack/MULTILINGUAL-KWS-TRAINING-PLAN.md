# NEXA multilingual wake-word training and integration plan

Status: engineering plan; no trained model is currently approved or shipped.

## Goal

Build a reproducible, consent-based, offline-capable wake-word detector for the exact phrase "Hey NEXA" across Assamese, Hindi and English speech. Wake-word detection is a small command-classification task; it is not general speech recognition. Whisper remains the downstream ASR path and must not be treated as the KWS engine.

## Non-negotiable data rules

- Do not collect, upload, retain or label an owner's personal microphone recordings without explicit, informed opt-in.
- Prefer volunteer-recorded, purpose-built clips with a written consent record and a revocation/deletion path.
- Record dataset provenance, speaker consent scope, language, phrase variant, sample rate, duration and split assignment.
- Do not use scraped/private voice recordings or infer consent from app microphone permission.
- Keep evaluation speakers disjoint from training speakers. Do not put augmented copies of one source recording across splits.
- Keep raw audio out of Git. Store only approved manifests and reproducibility metadata in the repository.

## Reproducible training stages

1. **Dataset specification**
   - Define the accepted spoken phrase and natural Assamese, Hindi and English pronunciations with native-speaker review.
   - Collect positive wake clips and hard negatives (ordinary conversation, similar-sounding phrases, silence, music and device playback) under documented consent.
   - Normalize to mono 16 kHz PCM for training input; retain source hashes and conversion commands.
   - Split by speaker into train/validation/test and publish counts by language, speaker and class.

2. **Training**
   - Pin the NanoWakeWord trainer, Python/runtime dependencies and dataset manifest revision.
   - Fix random seeds and record all hyperparameters, feature parameters and augmentation recipes.
   - Include background-noise and playback-echo negatives, but never allow a speaker to leak across splits.
   - Train a separate candidate per experiment; never overwrite a previously evaluated artifact.

3. **Export and validation**
   - Export the candidate to the runtime-supported ONNX opset and document input tensor shape, feature frontend, sample rate, frame/hop sizes and output semantics.
   - Run ONNX Runtime CPU validation on deterministic fixtures and compare scores against the training framework within a documented tolerance.
   - Verify model file SHA-256, exact byte count, license, source revision and immutable HTTPS artifact URL.
   - Evaluate per-language recall, false accepts per hour, false rejects, latency, memory and battery impact on the target Android API 36 device.
   - Reject a model that passes aggregate metrics but fails any language-specific safety threshold.

4. **Android integration**
   - Add a dedicated KWS inference component; do not route Whisper transcripts into passive wake detection.
   - Reuse the existing 16 kHz PCM microphone stream with bounded frame buffering and explicit lifecycle ownership.
   - Keep passive wake disabled until model, frontend, runtime, manifest and on-device evaluation all pass.
   - Debounce detections, enforce cooldown, and ensure TTS playback cannot trigger wake detection from speaker echo.
   - Keep active listening/Whisper ASR and passive KWS as separate states with explicit transitions and cancellation.

5. **Voice-pack delivery**
   - Publish a reviewed manifest containing model id/revision, language coverage, HTTPS URL, license, byte count, SHA-256, runtime/opset and compatibility constraints.
   - Download to a temporary file, verify size and SHA-256 before atomic install, and reject mismatches.
   - Show progress, pause/retry, storage errors and a truthful unavailable state. Never show "installed" before validation succeeds.

## Required release gates

| Gate | Required evidence |
|---|---|
| Dataset consent | Consent ledger, provenance and deletion process; no private recordings |
| Dataset quality | Speaker-disjoint splits and per-language/class counts |
| Training reproducibility | Pinned environment, seed, manifest revision and repeatable metrics |
| ONNX correctness | Runtime load + deterministic fixture parity |
| Model provenance | License, immutable URL, exact size and SHA-256 |
| Acoustic quality | Per-language test results and false-accept/false-reject report |
| Android runtime | API 36 arm64 instrumentation tests and sustained microphone lifecycle test |
| Device QA | Owner-approved physical tests for Assamese, Hindi, English, noise, silence, TTS echo and interruption |
| Packaging | Full API 36 APK build, install/launch smoke test and artifact checksum |

## Current verified state (2026-12-21)

- Whisper Android arm64 GGML compatibility compile/link: PASS, run 50834182137, commit 24d907fdde97f99fa3ed862e20a87f2e615e1393.
- This workflow does not prove APK packaging, KWS inference, model download or device-level recognition.
- No approved multilingual KWS model or voice-pack manifest is available yet.
- Passive wake must remain fail-closed. No model URL, checksum, license or performance claim may be fabricated.
- PR #51 remains draft; do not merge, sign/release, deploy production, change secrets or alter production configuration without explicit owner approval.
