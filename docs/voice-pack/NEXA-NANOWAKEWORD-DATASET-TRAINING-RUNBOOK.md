# NEXA NanoWakeWord dataset and training runbook

Status: preparation only. No user recordings, trained model, ONNX artifact, or production runtime is included by this document.

## Goal

Train and evaluate an explicitly approved NEXA wake phrase with NanoWakeWord E2E. Keep wake detection separate from ASR: Whisper/Sherpa transcription output must never be treated as an always-on wake detector.

## Approval and consent gate

Before recording or importing audio:

- Record the exact wake phrase in Assamese script and an owner-approved pronunciation/romanization. Do not silently substitute an English pronunciation.
- Obtain affirmative, documented consent from every speaker for recording, ML training, evaluation, storage, and any redistribution that is intended.
- Record speaker ID as a pseudonymous random identifier; do not place names, phone numbers, or contact details in filenames or metadata.
- Record the permitted purpose, retention/deletion date, license/permission scope, and withdrawal contact/process.
- Do not scrape public audio or use generated/TTS speech as a substitute for consented real-speaker positives.
- Keep raw audio private and out of Git. Never commit recordings, consent forms, personal data, or unreviewed weights.

## Dataset layout (local/private workspace only)

Use one utterance per WAV file, mono PCM16, 16 kHz. Preserve the untouched original recording separately where consent permits.

```text
dataset/
  positive/
    as/
    hi/
    en/
  hard_negative/
    as/
    hi/
    en/
    code_switch/
    television_playback/
    room_noise/
    silence/
  metadata/
    clips.csv
    speaker_splits.csv
```

If only the Assamese phrase is approved, do not fabricate Hindi/English positive variants. Keep those languages as hard negatives until their exact wake phrases are separately approved and recorded.

## Required clip metadata

Each clip row must include:

- opaque clip_id; relative path; class (positive/negative); language; phrase_id;
- pseudonymous speaker_id; session_id; device/microphone class; room/noise condition;
- sample rate, channel count, sample format, duration and clipping check;
- consent_record_id (opaque reference, not the consent document itself);
- source/license identifier and permitted use;
- split (train/validation/test), assigned by speaker, not by random clip.

Do not include personally identifying metadata.

## Data quality and split rules

- Use multiple consenting speakers, accents, speaking rates, distances and microphone conditions.
- Include confusing near-homophones, ordinary conversation, code-switching, TV/audio playback, silence and representative room noise as negatives.
- Assign speakers to train/validation/test before augmentation. A speaker must appear in exactly one split.
- Keep a sealed, speaker-disjoint test set. Do not tune thresholds against it.
- Track augmentation recipe and random seed; never let augmented copies cross split boundaries.
- Inspect duration, clipping, silence, sample-rate conversion and label errors before training.

## Reproducible training record

For every run, preserve privately or in a non-sensitive CI artifact:

- NanoWakeWord repository and immutable source revision;
- Python/runtime and dependency lockfile hashes;
- full training configuration and command;
- dataset manifest hash (not raw audio), split manifest hash and consent audit result;
- random seeds, training logs, validation metrics and selected checkpoint;
- ONNX exporter/tool versions and export command;
- ONNX input/output names, tensor types/shapes, sample rate, window/stride and score semantics.

The reviewed upstream source pin is `6806e7934aadb80771cd35bd431b9dbfc16b9d09` (NanoWakeWord 3.0.1, Apache-2.0 source). Re-check the upstream license and dependency notices at the pinned revision before distributing derived artifacts. The framework license does not grant rights to recordings, pretrained dependencies, or trained weights.

## Evaluation gates

Report per-language and overall:

- false accepts per hour on continuous negative audio;
- false rejects / missed detections on held-out positive utterances;
- precision/recall and threshold selected on validation only;
- performance by speaker, accent, distance, noise and device;
- detection latency, CPU, peak RAM, battery and thermal behavior;
- confusion against similar-sounding phrases and code-switch negatives.

Do not claim multilingual coverage unless each advertised positive phrase has consented real-speaker training and held-out evaluation. Synthetic/TTS-only scores are not production evidence.

## ONNX and Android gates

- Confirm the exported graph consumes raw waveform exactly as configured; do not feed log-mel features or embeddings unless the graph explicitly requires them.
- Verify graph names, shapes, dtype, sample rate and window/stride against the actual artifact.
- Compute SHA-256 and exact byte count from the final ONNX file; independently recompute before publishing the manifest.
- Record model artifact license/permissions separately from NanoWakeWord source license.
- Validate with a pinned ONNX Runtime Android arm64 build in an isolated test before app integration.
- Feed frames from the existing single 16 kHz mono microphone owner; never create a second AudioRecord.
- Add deterministic tests for framing, overlap, smoothing, hysteresis, cooldown, false-trigger suppression and lifecycle teardown.
- Run screen-off/background and Android 16 physical-device soak tests before enabling passive wake.

## Fail-closed policy

Until every gate is reviewed and passed, passive wake remains disabled. A framework candidate, successful ONNX export, unit test, or compile-only CI run is not evidence of a trained, accurate, licensed, Android-ready wake model. Do not create a model URL/hash/size placeholder, enable a download button, or enable passive wake with guessed values.
