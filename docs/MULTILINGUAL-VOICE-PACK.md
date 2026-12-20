# NEXA One-Pack Multilingual Voice Engine

## Product requirement

NEXA must offer exactly one downloadable offline speech model pack for:
- English (`en`)
- Hindi (`hi`)
- Assamese (`as`)

Do not create separate English, Hindi, or Assamese downloads, language-specific model files, or parallel model managers. The selected language is a runtime recognition hint/configuration over the same installed model file.

## Selected model direction

Use one multilingual Whisper model in whisper.cpp GGML format (initial target: `ggml-base.bin`, approximately 142 MB as published by the Android Whisper integration reference). Whisper's language-token inventory includes English, Hindi, and Assamese. Model support does not guarantee equal accuracy: real Assamese, Hindi, English, and code-switched speech must be tested on-device before claiming production readiness.

Reference implementation:
- whisper.cpp supports Android and CPU/NEON inference: https://github.com/ggml-org/whisper.cpp
- Android sample recommends tiny/base models: https://github.com/ggml-org/whisper.cpp/tree/master/examples/whisper.android
- Whisper language inventory includes `en`, `hi`, and `as`: https://github.com/openai/whisper/blob/main/whisper/tokenizer.py

## Single-pack architecture

One canonical asset and one manager:
- Asset filename: `nexa-multilingual-base.ggml` (rename/copy the verified upstream `ggml-base.bin` only; do not re-encode without recording the exact source and checksum).
- One download, one checksum, one atomic install, one verified-ready state.
- One native recognizer/model instance shared by passive wake detection and foreground command transcription; serialize inference and release/reacquire the microphone/model safely across state transitions.
- Wake detection uses a constrained post-transcription phrase policy for "Hey NEXA"; it must not keep the old English-only Vosk model as a second required download.
- Foreground speech uses the same installed model with language auto-detection or an explicit `en`, `hi`, or `as` hint. A language preference must never trigger another model download.
- Keep cloud/live voice as an optional separate feature, never as a dependency for the offline pack.

## Download and storage requirements

- Explain the single initial download size before consent; download only on owner action.
- Stream to `.part`, enforce a maximum size, verify a pinned SHA-256 before activation, and install atomically.
- Keep a valid prior model until the new model is fully verified.
- Show real progress, pause/retry behavior, available storage checks, and actionable failure reasons.
- Store the model in app-private storage; never request broad storage permission.
- Provide one status row: Not downloaded / Downloading / Verifying / Ready / Error.
- Uninstalling or clearing app data removes the pack; do not leave orphaned copies.

## Required acceptance tests

1. A fresh install exposes exactly one multilingual pack and exactly one Download action.
2. A single model file is installed and loaded; no English-only Vosk archive is downloaded.
3. Offline English, Hindi, and Assamese transcription tests pass from saved PCM/WAV fixtures.
4. Mixed English-Hindi and Assamese-English command phrases are tested and failures are visible, not silently reported as success.
5. "Hey NEXA" wake detection uses the same model file and does not start a second model download.
6. Microphone handoff between passive wake and command transcription is serialized; no concurrent microphone owners.
7. Low-memory, corrupt-download, interrupted-download, checksum-mismatch, and insufficient-storage cases recover safely.
8. Android 14–16 foreground-service, notification, battery restriction, and reboot-resume behavior is tested on physical devices.

## Current implementation gap

The current branch still uses an English-only Vosk model for passive wake detection and Android `SpeechRecognizer` for foreground recognition. It is therefore **not yet** the requested one-pack multilingual offline implementation. Do not relabel the existing Vosk download as multilingual, and do not mark this requirement complete until the shared Whisper runtime, installer, and physical tests are integrated.
