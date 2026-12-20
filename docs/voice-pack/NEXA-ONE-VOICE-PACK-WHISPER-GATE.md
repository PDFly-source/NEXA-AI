# NEXA ONE VOICE PACK — Whisper Integration Gate

Status: engineering specification only. This file does not claim that Whisper is integrated, that a model is published, or that Android 16 device QA has passed.

## Product invariant

Ship exactly one downloadable offline speech model for English, Hindi, and Assamese. The owner must not be asked to install separate language packs. The same model artifact and native inference runtime must serve both:
- passive "Hey NEXA" wake phrase detection; and
- active voice-command transcription.

One download, one model, all three languages. Do not commit model binaries to this repository.

## Verified baseline (main, 2026-12-20)

- `NexaWakeWord.kt` loads a Vosk English-US model named `vosk-model-small-en-us-0.15`; its grammar contains English wake phrases.
- `NexaWakeService.startRecogniser()` uses Android `SpeechRecognizer` / `createOnDeviceSpeechRecognizer` when available, otherwise the system recognizer. It explicitly does not force offline mode.
- `NexaLiveSession` streams microphone audio to Gemini Live, so this is not the offline recognition path.
- `NexaLlamaCppRuntime` is a GGUF text-generation runtime, not an STT engine.
- Gradle currently includes `com.alphacephei:vosk-android:0.3.75`; the Android app builds native code through CMake and currently filters to `arm64-v8a`.

## Required architecture

1. Add a dedicated Whisper/whisper.cpp Android JNI runtime (separate from llama.cpp text generation).
2. Add one app-private model manager with a single canonical model ID and filename. Download once over HTTPS into a temporary file, verify the pinned SHA-256 and expected size, validate the model header, then atomically promote it. Resume/retry and cancellation must not expose partial models as ready.
3. Keep model binaries outside Git. The release manifest must pin the exact upstream artifact URL, upstream license, model revision, byte size, and SHA-256. Do not enable a download action while any of those values are unknown or unverified.
4. Create one serialized speech engine/session owner. It accepts PCM from the existing microphone owner and exposes two modes: constrained wake phrase matching and full command transcription. Both modes load the same model path and runtime; do not instantiate separate language engines or download language-specific assets.
5. Route both wake detection and active commands through this engine. Remove the Vosk model download/inference path and Android SpeechRecognizer fallback from the NEXA-owned voice path only after the shared engine passes tests. Do not disturb typed input, TTS, Gemini Live opt-in, call assistant, or microphone ownership/state transitions.
6. Run inference locally with network disabled. Cloud/live voice may remain an explicitly separate opt-in feature, never a silent fallback for offline mode.

## Model selection gate

Do not assume a model is suitable merely because Whisper is multilingual. Before publishing a model, record:
- documented language coverage for English, Hindi, and Assamese;
- license and redistribution terms for the exact model artifact;
- pinned source revision, exact byte size, and SHA-256;
- real-device RAM, storage, cold-load time, real-time factor, thermal impact, and battery use;
- transcription quality on owner-recorded or properly licensed test utterances in all three languages, including code-switching.

Choose one model that meets the measured minimums across all three languages. If a candidate fails Assamese or Android 16 performance, it is not ready; do not mark the language green in UI. Model choice must be evidence-based rather than silently selecting a tiny model with unacceptable accuracy.

## Acceptance tests

### Model lifecycle
- First install offers exactly one model download action.
- Interrupted, corrupted, truncated, wrong-hash, and wrong-version downloads never become active.
- A valid model is downloaded once and reused by both modes.
- No model binary is committed to Git; no duplicate language model directories are created.

### Recognition
- Offline airplane-mode tests pass for English, Hindi (Devanagari and common Hinglish), and Assamese (Assamese script and common code-switching).
- The same model file hash is reported by wake and command modes.
- Wake phrase precision/false-wake and missed-wake rates are measured in quiet and noisy environments.
- Command WER/CER is measured separately for all three languages; record device, test corpus provenance, and results.
- Wake-to-command handoff does not open two microphone owners or load a second model.

### Regression and device QA
- Existing Hey NEXA state transitions, barge-in, follow-up, typed mode, TTS, mute, stop, and call assistant regressions pass.
- Android 16 physical-device tests record device model, Android build, ABI, model hash, offline status, RAM, latency, and battery/thermal observations.
- CI unit/instrumentation tests pass. A CI pass is not a substitute for physical-device QA.

## Completion definition

This work is complete only when the JNI runtime, verified single model manifest/downloader, shared wake+command pipeline, all three offline language test reports, regression suite, and Android 16 physical QA evidence are present. Until then the feature must remain visibly incomplete and must not claim offline multilingual recognition is ready.
