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

## Next gates

1. Obtain and independently verify the exact Omnilingual archive and extracted model/token file hashes, sizes, immutable revision, and license notices.
2. Add a model-specific configuration and a controlled inference smoke test using a licensed test utterance.
3. Measure Assamese, Hindi, English, and code-switching accuracy plus cold-load time, peak memory, real-time factor, and thermal/battery impact on the Android 16 target handset.
4. Only after the model passes, define the atomic one-pack installer and one shared `NexaVoiceEngine` integration for wake and commands.

Do not label offline multilingual voice as ready until these gates and physical-device QA pass.
