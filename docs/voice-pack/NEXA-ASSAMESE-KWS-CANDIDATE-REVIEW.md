# NEXA multilingual KWS candidate review

Review date: 2026-12-21

## Decision

**Candidate for an Assamese custom wake-word experiment: NanoWakeWord E2E. Not approved as a production runtime/model yet.**

Pinned upstream source revision reviewed:

- Repository: https://github.com/arcosoph/nanowakeword
- Revision: `6806e7934aadb80771cd35bd431b9dbfc16b9d09`
- Version at that revision: 3.0.1
- Source-code license: Apache-2.0 (upstream LICENSE checked)
- E2E training configuration documents raw 16 kHz audio and `clip_samples: 16000`.
- Upstream README describes E2E training from raw WAV and ONNX export/inference.

This is a language-agnostic *training framework* candidate, not a ready-made Assamese wake model. It does not provide a pre-trained Assamese NEXA wake-word artifact. The engine license does not automatically license training recordings, generated voices, pretrained dependencies, or the resulting model weights; those must be reviewed separately.

## Why this candidate is more promising than an ASR model

A wake-word/KWS detector answers whether a target phrase was spoken. It is not a speech recognizer. NanoWakeWord documents an E2E mode which trains directly from raw waveform and embeds its front-end in the exported ONNX graph. This avoids treating Whisper or a CTC ASR model as a wake-word detector.

Upstream references:

- README: https://github.com/arcosoph/nanowakeword/blob/6806e7934aadb80771cd35bd431b9dbfc16b9d09/README.md
- E2E training example: https://github.com/arcosoph/nanowakeword/blob/6806e7934aadb80771cd35bd431b9dbfc16b9d09/examples/e2e_training_config.yaml
- Configuration guide: https://github.com/arcosoph/nanowakeword/blob/6806e7934aadb80771cd35bd431b9dbfc16b9d09/CONFIGURATION_GUIDE.md
- Apache license: https://github.com/arcosoph/nanowakeword/blob/6806e7934aadb80771cd35bd431b9dbfc16b9d09/LICENSE

## Data and training gates

Before creating a NEXA model, collect/approve a dataset for the actual wake phrase:

1. Positive Assamese phrase recordings from multiple consenting speakers, accents, distances, microphones and speaking styles.
2. Hindi and English phrase variants only if NEXA intends to recognize those variants as independent wake phrases. Language coverage is determined by trained phrase data, not by merely calling a framework multilingual.
3. Hard negatives: similar-sounding Assamese/Hindi/English phrases, ordinary conversation, television/audio playback and silence.
4. Noise/room recordings with clear reuse rights.
5. Speaker-disjoint train/validation/test partitions. No speaker leakage across partitions.
6. A held-out real-device test set recorded on the target Android handset.

Do not rely solely on synthetic TTS positives for an Assamese production wake model. TTS voices and their model/data licenses need independent review, and synthetic validation is not a substitute for real speakers.

## Android integration gates

- Verify exported ONNX graph input/output names, tensor shapes, sample rate and exact clip/window semantics from the trained artifact.
- Confirm the graph is truly E2E raw PCM. Do not accidentally feed log-mel or embeddings to a waveform model.
- Run ONNX Runtime Android on arm64 with a pinned runtime version; verify model loading and streaming-window behavior on-device.
- Use the existing single 16 kHz mono microphone pipeline. Do not add a second AudioRecord owner.
- Add deterministic Kotlin tests for PCM framing, window overlap, score smoothing, hysteresis, cooldown, false-trigger suppression and lifecycle teardown.
- Benchmark CPU, latency, memory, battery and thermal load with screen off and background restrictions.

## Artifact integrity

No trained NEXA KWS artifact exists at this review point. Therefore there is intentionally no model URL, model revision, byte count, SHA-256, or model license declared here. Those values must be generated from the actual trained ONNX artifact and recorded only after the model is exported, independently checked and licensed for redistribution.

## Acceptance criteria before enabling passive wake

- [ ] User-approved wake phrase and consented multilingual training data.
- [ ] Reproducible training recipe and speaker-disjoint evaluation.
- [ ] Real Assamese/Hindi/English and code-switch negative tests.
- [ ] False accept / false reject measurements across quiet, noisy, pocket and distance conditions.
- [ ] ONNX graph metadata and artifact checksum pinned.
- [ ] Apache-2.0 notices for framework code and separate notices for every data/model dependency.
- [ ] Android 16 physical-device soak test and battery measurement.
- [ ] CI test for the exact pinned ONNX artifact.
- [ ] Explicit release approval before packaging.

**Current NEXA behavior remains fail-closed:** passive wake stays disabled. Active Whisper ASR remains a separate feature. This review does not claim that the candidate has been trained, integrated, or device-tested.
