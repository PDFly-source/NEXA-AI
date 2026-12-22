# NEXA sherpa-onnx offline API spike — CI evidence

Date: 2026-12-21  
Branch: `feat/nexa-one-voice-pack-whisper-gate-20261220`  
Tested commit: `c8231486f17154583fe96e47cf4b996b1ada2c36`

## Verified

The pinned sherpa-onnx v2.0.4 Android AAR was downloaded by CI, checked against its SHA-256, and checked against its expected byte size before compilation.

- AAR: `sherpa-onnx-2.0.4.aar`
- Expected bytes: `58117176`
- SHA-256: `1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc`
- Workflow run: [50718062356](https://github.com/PDFly-source/NEXA-AI/actions/runs/50718062356)
- Job: `compile-sherpa-api` — success
- Executed Gradle tasks: `:app:testDebugUnitTest` and `:app:compileDebugKotlin`
- Result: `BUILD SUCCESSFUL`; 22 actionable tasks executed.

The spike adapter now uses sherpa-onnx `OfflineRecognizer`, creates a stream per complete utterance, supplies normalized 16 kHz PCM, decodes once, reads the result, and releases the stream in a `finally` block. Unit tests cover PCM16 normalization, polarity, bounds, frame count, and empty-buffer conversion.

## Scope limits

This proves that the isolated Kotlin adapter compiles against the pinned AAR and that its JVM unit tests pass. It does **not** prove that an Omnilingual model can be loaded, that speech is transcribed correctly, or that the runtime is integrated into the NEXA app.

The spike does not open a microphone and is not wired to `NexaWakeService`. The production app still has its existing wake/recognition path. No model weights, model manifest, or downloader are approved by this result.

## Latest PR-head CI evidence (2026-12-21)

The current PR #48 head `b9750a9439f66d6b51922ad81d10f6d5b4e28a1a` completed all three relevant workflows successfully:

- [NEXA CI run 50719242684](https://github.com/PDFly-source/NEXA-AI/actions/runs/50719242684): `android-debug-build`, `Whisper Android arm64 shared-GGML compile and link`, and `native-guards` — all success.
- [Sherpa API compile spike run 50719242645](https://github.com/PDFly-source/NEXA-AI/actions/runs/50719242645): `compile-sherpa-api` — success.
- [Whisper GGML compatibility run 50719242653](https://github.com/PDFly-source/NEXA-AI/actions/runs/50719242653): Android arm64 shared-GGML compile and link — success.

The NEXA CI run uploaded a **debug-only** artifact:
- Artifact: `nexa-native-debug-378017e40985b32fb8c054c7e5bd1759001f01f4`
- Size: 19,179,927 bytes
- Artifact SHA-256: `38f2ffc4a00b3130e9358c2cca0f7c86668a3e512ad64ecd14a9928809a78957`
- Retention expiry reported by GitHub: 2026-12-28.

These results establish build/compile/test gates only. They do not establish successful model inference, multilingual accuracy, airplane-mode behavior, or physical Android 16 performance. The artifact is not a signed release APK.

## Next gates

1. Obtain and independently verify the exact Omnilingual archive and extracted model/token file hashes, sizes, immutable revision, and license notices.
2. Add a model-specific configuration and a controlled inference smoke test using a licensed test utterance.
3. Measure Assamese, Hindi, English, and code-switching accuracy plus cold-load time, peak memory, real-time factor, and thermal/battery impact on the Android 16 target handset.
4. Only after the model passes, define the atomic one-pack installer and one shared `NexaVoiceEngine` integration for wake and commands.

Do not label offline multilingual voice as ready until these gates and physical-device QA pass.
