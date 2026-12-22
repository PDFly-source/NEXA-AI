# NEXA multilingual KWS execution and owner QA handoff

Status date: 2026-12-22

This document is the fail-closed execution contract for the Assamese (as), Hindi
(hi), and English (en) "Hey NEXA" wake phrase pipeline. A green CI job is not
evidence of a trained model, model accuracy, or working passive wake.

## Current verified state

- KWS data preflight/unit-test workflow passed on the reviewed commit.
- The preflight tests validate code paths and fixtures only; they do not contain
  or create a consented real-speaker dataset.
- `generate_synthetic_smoke.py` supports synthetic English and Hindi through
  eSpeak when those voices are installed. It explicitly does not claim an
  Assamese voice.
- `generate_indic_parler_smoke.py` contains an Indic Parler synthetic
  generation path for all three languages. It requires accepted model access
  conditions and an immutable model revision. No CI secret is assumed to exist.
- `validate_dataset.py` requires 16 kHz mono PCM16 WAVs, SHA-256, clip and
  speaker provenance, auditable revocable consent, speaker-disjoint
  train/validation/test splits, all three languages in each split, and
  language-matched hard negatives. Its coverage report includes per-language
  positive and hard-negative clip, speaker, and session counts. These counts
  are descriptive only until evidence-based numeric minimums are reviewed;
  preflight PASS is not a production-readiness or model-accuracy PASS.
- `prepare_nanowakeword.py` prepares a training config only. It does not train.
- `evaluate_nanowakeword.py` evaluates an already-trained ONNX model only.
  It selects a threshold on validation and reports held-out test metrics.
- Android physical QA previously reported 13/25 checks complete. The
  multilingual model/runtime and verified downloadable model manifest remain
  absent; passive wake is intentionally disabled.

## Execution gates

### Gate A — synthetic TTS smoke data

1. Use only a model whose current license and access conditions are reviewed
   and compatible with the intended use.
2. Pin an immutable model revision. Do not use `main`, `master`, or `latest`.
3. Generate separate Assamese, Hindi, and English output directories.
4. Validate every WAV as mono 16 kHz PCM16, non-empty, finite, and playable.
5. Write a manifest containing model ID, immutable revision, license/source,
   language, transcript, sample rate, duration, byte count, and SHA-256.
6. Label every synthetic clip `production_training_eligible: false`.
7. Synthetic clips are smoke-test inputs only; never count them as human
   recordings, held-out real-world evaluation, or production accuracy evidence.

No Hugging Face token or other credential may be added to repository secrets
without explicit owner approval. Never put tokens in source, logs, artifacts,
APK assets, or manifests.

### Gate B — real-speaker dataset

The owner/research participants must supply recordings and a matching consent
ledger. Do not fabricate participants, consent IDs, speaker IDs, or audio.
Consent must explicitly cover KWS research and training and remain revocable.
Keep raw voice data private and out of Git history and public Actions artifacts.

Run `validate_dataset.py --required-positive-languages as,hi,en`. A failure
blocks training. Do not weaken the validator to make a dataset pass.

### Gate C — reproducible NanoWakeWord training

- Record the NanoWakeWord package/version and source revision, Python/runtime
  versions, config, dataset manifest digest, random seeds, and environment.
- Train only from the validated real-speaker dataset.
- Keep held-out test speakers and test WAVs out of trainer inputs.
- Preserve the training log and model provenance report without publishing raw
  recordings or personal data.
- A training process exit code alone is not a quality PASS.

### Gate D — ONNX export and evaluation

- Export the trained checkpoint using the pinned training/export toolchain.
- Record model input/output names, tensor shapes, data types, sample rate,
  frame/chunk size, recurrent-state contract, opset, file size, and SHA-256.
- Run ONNX Runtime evaluation on validation and untouched test splits.
- Freeze the decision threshold using validation only.
- Report per-language false-positive and false-negative rates, test speaker
  count, and test clip count. Define acceptance thresholds before inspecting
  the held-out test results.
- Do not claim accuracy PASS unless every predeclared acceptance threshold
  passes on the real held-out test set.

### Gate E — Android ARM64 and native integration

- Compare Python/reference and Android ARM64 inference over identical PCM
  vectors, including boundary values, silence, short frames, and streaming
  state resets. Record max absolute/relative error and agreed tolerance.
- Verify sustained streaming, lifecycle stop/restart, microphone permission,
  battery/background behavior, and no false active-listener UI.
- Ship a model pack only with reviewed immutable revision, HTTPS URL, license,
  exact byte count, SHA-256, and runtime compatibility metadata.
- Keep passive wake fail-closed until all prior gates pass and the verified
  model pack is installed. Whisper ASR is not a wake-word detector.

## Final APK and owner physical QA handoff

Only after Gates A–E pass:
1. Run the complete Android API 36 debug build and automated test suite.
2. Verify package ID, version, APK signature/alignment, artifact size, and
   SHA-256.
3. Upload one all-in-one debug APK artifact plus a QA manifest and install steps.
4. Give the owner the artifact for physical Android 16 QA. The owner performs
   device-only checks (permissions, OEM autostart/battery settings, background
   passive wake, false activations, playback echo, and normal speech barge-in).
5. Physical QA is owner-executed and must not be marked complete by CI.

## Release boundaries

This work does not authorize merging PR #51, production deployment, release
signing, production configuration changes, secret changes, or publication of
private voice recordings. Keep PR #51 draft and preserve passive-wake
fail-closed behavior until the evidence above exists.
