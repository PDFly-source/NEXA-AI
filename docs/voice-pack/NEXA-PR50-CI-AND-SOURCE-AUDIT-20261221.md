# NEXA PR #50 — 2026-12-21 source and CI continuation audit

Status: source/CI audit. This is not a release approval, a trained model, or physical-device evidence.

## Verified head and CI

- PR: https://github.com/PDFly-source/NEXA-AI/pull/50
- Branch: `fix/nexa-voice-glass-ui-followup-20261221`
- Audited head: `aeab3dac061cbb5cc3a6b1b5963feb556c5ccf0f`
- NEXA CI run `50793183229` (#950): all jobs completed successfully.
  - `android-debug-build`: Kotlin compilation and Android unit tests passed; Android arm64 JNI/native compilation passed.
  - `native-guards`: passed, including no-WebView checks and passive-wake fail-closed guard.
  - `Whisper Android arm64 shared-GGML compile and link`: passed.
  - API 36 APK assemble, APK verification, and artifact upload were explicitly skipped by the owner-approval gate.
  - Run had no APK artifacts.
- Sherpa ONNX compile spike run `50793183204` (#146): exact upstream AAR digest verification and Kotlin adapter compilation passed. This validates the isolated adapter compile only; it does not establish that the production NEXA app has integrated or runs the model.
- Whisper GGML run `50792728847` (#181): passed.

## Source audit findings

### Passive wake remains correctly disabled

`NexaWakeService.startPassive()` fails closed and does not open a microphone or run Vosk/Whisper as a wake detector. The wake setup UI currently sets `modelReady = false`; Hey NEXA cannot be enabled through that setup flow. Keep this behavior until an evaluated KWS model and runtime are actually integrated.

### Active speech is not yet a complete offline-only user experience

The current `NexaWakeService.startRecogniser()` attempts the verified Whisper model path, but if no valid installed model is available, it calls `startSystemRecogniser()`. If Whisper loading/inference fails, it also falls back to Android's system speech service. That system service is not guaranteed to be offline. Do not describe the present path as guaranteed offline recognition. Keep the fallback behavior explicit and user-visible until product policy decides whether to disable it in offline-only mode.

### Whisper and sherpa-onnx are separate feasibility paths

- `NexaWhisperRuntime` loads whisper.cpp GGML models only.
- IndicConformer and Omnilingual candidates are ONNX/sherpa-onnx artifacts and cannot be passed to the Whisper GGML loader.
- The Sherpa AAR compile spike is isolated. No production `NexaVoiceEngine`, atomic multi-file pack installer, or ONNX model inference path is proven by that spike.
- No real model artifact, signed manifest, per-file verified release pack, or real-audio score report is present at this audit head.

## Next implementation sequence

1. Add a production-package sherpa-onnx runtime adapter behind a narrow `NexaVoiceEngine` contract, using the exact AAR version and API proven by the compile spike.
2. Add a pack-aware atomic installer: stage all model/config/token/license files, verify each pinned digest and size, validate expected paths, then atomically activate the complete versioned pack. A partial pack must never be marked ready.
3. Add a manifest schema that identifies the runtime/model family. Never let ONNX manifests enter the GGML Whisper store.
4. Add deterministic tests for archive traversal/path safety, missing/extra files, wrong hash/size, interrupted download, rollback, and install concurrency.
5. Add recognizer adapter tests with tiny permitted fixtures or deterministic fakes; add actual model smoke tests only when a legally redistributable pinned artifact is verified.
6. Implement language strategy based on the chosen model's real API. Do not pass unsupported language hints to Omnilingual CTC. Compare the single Omnilingual CTC candidate against the one-download IndicConformer/NeMo bundle on real Assamese, Hindi, English, and code-switch samples.
7. Build passive KWS as a separate, explicitly validated mode. ASR is not wake detection. One microphone owner and serialized handoff remain mandatory.
8. Make active offline mode visibly fail closed if its offline model is unavailable; do not silently claim Android system speech is offline.
9. Run Android 16 physical QA, then seek explicit owner approval for API 36 debug APK packaging.

## Hard constraints

- Do not fabricate model URL, revision, byte count, SHA-256, or license.
- Do not upload user audio or model weights to the public repository.
- Do not enable passive wake based on ASR or an untrained KWS candidate.
- Do not merge PR #50, change secrets, deploy production, sign/release, or bypass APK packaging approval without explicit authorization.
