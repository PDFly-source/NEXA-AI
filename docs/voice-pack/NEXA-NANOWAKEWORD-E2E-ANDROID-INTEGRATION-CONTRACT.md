# NEXA NanoWakeWord E2E Android integration contract

Status: source-verified design only. No trained NEXA model, Android KWS runtime, or passive-wake activation is claimed.

## Verified upstream pin

- Repository: https://github.com/arcosoph/nanowakeword
- Version: 3.0.1
- Immutable source commit: `6806e7934aadb80771cd35bd431b9dbfc16b9d09`
- The commit's `pyproject.toml` sets version 3.0.1.
- The source `LICENSE` at this exact commit is Apache License 2.0.
- The GitHub v3.0.1 release tag currently resolves to `569cfb1f426acfd5a01e0ff01ff930f168ac2711`; the pinned commit above is a separate exact 3.0.1 version-bump commit, not the release tag target.
- Preserve the Apache-2.0 license and applicable upstream attribution/NOTICE material when redistributing covered source. Separately review licenses and permissions for every dependency, pretrained component, training recording, and trained model.

## What E2E means in this upstream version

The pinned E2E example configuration specifies:
- `mode: e2e`
- `model_type: e2e_dnn` (or the documented E2E alternatives)
- `sample_rate: 16000`
- `clip_samples: 16000` (one second at 16 kHz)
- mono waveform input; the E2E network includes its own raw-audio frontend.

The upstream v3.0.0 changelog describes the exported E2E ONNX model as carrying `mode=e2e` metadata and the Python NanoInterpreter as accumulating raw audio until `clip_samples` is available. It is not the embedding-mode graph that expects precomputed 96-dimensional feature tensors.

Do not assume that a successful Python export proves Android compatibility. Inspect the actual NEXA-trained ONNX graph at integration time for input/output names, rank, dimensions, dtype, normalization, score/logit semantics, metadata, and supported ONNX operators. Pin and test the exact ONNX Runtime Android arm64 version against that exact graph.

## Streaming adapter required on Android

NEXA's KWS adapter must be a bounded, streaming window over the one passive microphone capture:

1. Capture 16 kHz mono PCM16 from the existing single microphone owner.
2. Convert PCM16 to the exact float input convention confirmed from the trained graph (normally normalized waveform, but verify rather than assume).
3. Maintain a bounded rolling buffer of exactly `clip_samples` samples.
4. Advance using a validated hop size; do not treat arbitrary AudioRecord callback frame sizes as model window sizes.
5. Run ONNX inference off the audio callback thread with a bounded queue and explicit dropped-frame telemetry.
6. Apply calibrated score smoothing, threshold, hysteresis, cooldown, and duplicate-trigger suppression using validation-selected parameters.
7. On accepted wake, stop and release KWS inference and microphone ownership before the existing active-listening handoff; do not run two AudioRecord instances concurrently.
8. Close ONNX session, executor, and audio resources on stop, permission loss, service destruction, and error.

Do not wire the E2E ONNX graph through Sherpa's embedding-mode feature interface unless graph inspection proves that contract. Do not use Whisper transcript matching as passive KWS.

## Training data policy

- Obtain the exact approved phrase and pronunciation for each language before recording.
- Positive real-speaker clips must have documented consent for recording, training, evaluation, storage, and any redistribution.
- Synthetic/TTS may be used only as supplemental augmentation/negative material when appropriate; it must not replace real-speaker positive evaluation.
- Keep speaker-disjoint train/validation/test partitions. Never split clips from the same speaker across partitions.
- Upstream model author FAQ recommends 10,000+ clean wake-word samples from multiple voices as a starting point and negative audio duration at least 3x positive duration. Treat this as an upstream starting recommendation, not a guarantee of accuracy or a substitute for NEXA validation.
- Record continuous negative audio and report false accepts per hour, not only clip accuracy.

## NEXA source integration status at this review

The current PR #50 head contains:
- `NexaWhisperOfflineSession`: bounded inference executor and utterance segmenter receiving 16 kHz mono PCM frames; it does not create an AudioRecord.
- `NexaWakeService`: active-listening path verifies the persisted Whisper manifest, starts a single `NexaAudio` capture, forwards `(frame, read)` to `acceptPcmFrame`, and routes the first nonblank transcript through `handleCommand`.
- Passive wake is deliberately fail-closed and does not start Vosk or Whisper as a wake detector.

These source paths are code-inspection evidence only. They do not prove a working physical microphone session, correct real-world transcription, acceptable latency, or Android 16 lifecycle behavior. CI compile/unit tests are not physical-device QA.

## Release gates

Do not enable passive wake until all are true:
- a phrase-approved, consent-audited dataset exists;
- the exact training config, source/dependency pins, dataset/split hashes, and training logs are preserved;
- a trained ONNX model passes speaker-disjoint Assamese evaluation and continuous negative-audio false-accept testing;
- graph contract and SHA-256/byte count are independently verified;
- Android arm64 ONNX Runtime integration tests pass on the exact graph;
- deterministic streaming/window/lifecycle tests pass;
- Android 16 physical-device screen-off/background soak, battery/thermal, and false-trigger QA pass.

Until then, keep the passive wake switch disabled. The existing active Whisper route and KWS candidate are separate features.
