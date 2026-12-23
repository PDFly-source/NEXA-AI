# NEXA ONE v1.1.3 — API 36 Release Targets

This document is the acceptance checklist for the requested final ARM64 debug APK.
It is a target specification, not a claim that every item has passed.

## Immutable build identity
- applicationId: `ai.nexa.personal`
- versionName: `1.1.3`
- versionCode: `10103`
- compileSdk / targetSdk: `36 / 36`
- ABI: `arm64-v8a`
- Native Kotlin + Jetpack Compose; no WebView, Capacitor, or JavaScript bridge.
- Output: `:app:testDebugUnitTest :app:assembleDebug`; artifact must be named and retained as NEXA ONE v1.1.3 API 36 debug APK.

## Wake-word acceptance — mandatory release gate
- Replace Vosk completely; no Vosk imports, dependencies, model downloads, native libraries, or runtime fallback remain.
- NanoWakeWord is the sole passive wake engine for Assamese (হে নেক্সা), Hindi (हे नेक्सा), and English (Hey NEXA).
- Use only approved dataset archive `hey_nexa_wakeword_dataset_verified (1).zip`; never use ZIP 2.
- Do not rerun Training #42. Do not open the sealed held-out test set without explicit owner approval.
- Strict checkpoint load into the original training architecture must pass before any export-time graph rewrites.
- PyTorch reference ↔ ONNX Runtime CPU parity; Python NanoInterpreter ↔ ONNX Runtime parity; PCM preprocessing, normalization, windowing, labels and sigmoid mapping must all pass with documented tolerances.
- Android ARM64 ONNX Runtime output must match the validated reference within documented tolerances.
- Silence, room noise, music, ordinary Assamese/Hindi/English speech and the approved negative corpus must pass false-trigger gates. A 3,000/3,000 negative-trigger result is an automatic FAIL.
- Positive detection must be measured on permitted validation data with speaker-disjoint reporting. No held-out test leakage.
- Add lifecycle, mic handoff, service restart, low-memory, airplane/offline and battery/thermal tests.
- No silent Vosk fallback and no unvalidated NanoWakeWord promotion.

## App-level acceptance
- Hey NEXA controls and model-pack download/progress/error/retry must work.
- Single microphone owner; wake → 150 ms handoff → listening → response → follow-up → passive wake.
- Permissions, foreground service, notification, battery optimization guidance and microphone denial/recovery must work on Android 16.
- Voice: Assamese + Hindi + English; male/female style selection must actually change the voice; no stuck "Voice connecting", clipping or stutter in tested sessions.
- Menu, Profile & Memory, Self Test, Permissions, Report, Settings and Automations controls must be functional.
- Memory CRUD/search/export/backup and local-first brain selection must work without mandatory paid API or silent Gemini fallback.
- Glassmorphism and Orb visual states must be verified on device.

## CI evidence required before calling this final
- API 36 SDK installation, Gradle build and unit tests PASS.
- APK package/version/targetSdk verified from the built artifact.
- APK inspection confirms no Vosk/JNA native libraries or Vosk dependency and confirms ONNX Runtime ARM64 library/model assets.
- Instrumentation/device smoke test on Android 16 PASS.
- Publish SHA-256, artifact link, run URL and test summary.
- If any mandatory gate fails, label the build candidate/blocked, not final.

## Current known state at checklist creation
- API 36 / version 1.1.3 configuration has been set on the release branch.
- Current `NexaWakeWord.kt` and Gradle dependencies still use Vosk. NanoWakeWord is NOT yet integrated.
- Private no-training ONNX diagnostics are still running; previous negative-corpus results were unacceptable.
- Therefore the final-release gate remains BLOCKED. Do not represent an interim APK as complete.
