# NEXA Premium Voice Pack Pro v1

Status: architecture and configuration scaffold; model assets, native runtime, and device verification are not yet complete.

## Product goal

A premium, privacy-first voice studio for NEXA AI with two selectable personas:

- **NEXA Aura** — warm, confident male presentation.
- **NEXA Nova** — smooth, expressive female presentation.

Target languages: Indian English, Hindi, Hinglish, Assamese. All model assets are optional, on-demand downloads. The app must continue to work with the Android device speech services when a model is not installed.

## Important size correction

A single 140–185 MB archive containing every requested STT and TTS model is not a verified or realistic target:

- The official Vosk catalogue lists `vosk-model-small-en-in-0.4` at 36 MB, Apache-2.0.
- The official Vosk catalogue lists `vosk-model-small-hi-0.22` at 42 MB, Apache-2.0. It is a valid candidate for the Hindi module.
- An Android-ready IndicConformer export includes Assamese and Hindi, estimating about 190 MB per language model plus shared tokens. This is a larger alternative to the smaller Hindi Vosk model; Assamese STT alone can exceed the original total archive budget.
- The Sherpa-ONNX published TTS catalogue includes Hindi and English model families, but not Assamese in its listed monolingual set.

Therefore v1 uses **modular packs** instead of one mandatory ZIP. Users download only the languages/personas they want. A future size budget must be based on the exact model files and measured compressed/uncompressed sizes.

## Capability matrix

| Capability | v1 strategy | Offline guarantee |
| --- | --- | --- |
| Wake phrase | Existing Android foreground listener first; optional offline model-backed recognizer after runtime integration | Device-dependent until model-backed runtime is shipped |
| Indian English STT | Vosk small en-in candidate | Offline after verified model download |
| Hindi STT | Android offline recognizer initially; IndicConformer/Sherpa module candidate | Only after model module is downloaded and tested |
| Assamese STT | IndicConformer Assamese/Sherpa module candidate; command lexicon supplements routing | Only after model module is downloaded and tested |
| Hinglish STT | Hindi/English routing; optional dedicated Whisper Swift model | Optional model is large; not part of base install |
| English/Hindi TTS | Piper/Sherpa candidates after exact voice and dataset licenses are checked | Offline after model download |
| Assamese TTS | Android installed voice data first | Depends on device voice-data availability; no bundled Assamese neural model claim |
| Studio clips | Add only original or properly licensed generated recordings with source metadata | Offline once included |
| SFX | Original NEXA sound assets with source/license metadata | Offline |
| Speaker verification | Deferred; opt-in only, local-only, threat-model and consent review required | Not in v1 |

## Runtime design

1. Keep the existing NEXA system recognizer path as a working fallback.
2. Add a model registry with per-module state: not installed, downloading, verifying, extracting, ready, failed, update available.
3. Download to an app-private temporary file. Enforce expected size and SHA-256 from a signed/release-pinned manifest.
4. Reject path traversal, unexpected archive entries, missing model files, checksum mismatch, and insufficient storage.
5. Extract atomically into app-private storage; never mark a pack ready before a runtime load succeeds.
6. Keep language modules independent so one corrupt or missing language does not break the others.
7. Provide pause/cancel/retry, storage usage, delete pack, and explicit update controls.
8. Do not put 100–200 MB model binaries in the APK or Git repository. Publish versioned GitHub Release assets or trusted upstream model files with pinned checksums and license notices.
9. The native Android layer must use a compatible Sherpa-ONNX/Vosk Android runtime and ABI packaging. A model file alone does not enable inference.
10. Verify microphone foreground-service behavior, thermal/battery use, memory, latency, and Android 16 compatibility on the owner's physical device.

## Voice processing

- Strip markdown syntax and raw URLs before speaking, but preserve the underlying words.
- Split long responses into bounded sentence chunks.
- Apply short punctuation pauses (120 ms comma, 240 ms sentence, 380 ms paragraph) only where the TTS engine permits reliable timing.
- Pitch and rate are presentation adjustments, not proof of a different speaker identity.
- Audio ducking is best-effort and depends on Android audio focus behavior; do not promise control over every third-party player.

## Asset licensing and attribution

Every model release must include:
- upstream repository and exact immutable revision;
- model license and source dataset license;
- required attribution and notices;
- exact file sizes and SHA-256 checksums;
- tested Android ABI/runtime version.

Do not bundle Edge TTS output as a guaranteed free, offline, redistributable asset. Edge TTS is an online service and its terms and generated-audio redistribution rights must be reviewed before publishing clips.

## Acceptance criteria

- No fake progress or false "Ready" state.
- Checksums verified before extraction.
- Download resumes or restarts safely after process death.
- User can delete each language/persona pack independently.
- English, Hindi, Assamese and Hinglish are tested with recorded test utterances.
- Aura/Nova switching changes the actual loaded voice when an appropriate licensed model exists; otherwise the UI clearly identifies the device fallback.
- Airplane-mode tests prove each advertised offline capability.
- Wake listener stops when the user disables it and obeys Android microphone foreground-service restrictions.
- Automated CI checks validate the manifest/configs and archive traversal handling.
- Physical Android 16 device test required before production claims.

## Upstream references

- Vosk model catalogue: https://alphacephei.com/vosk/models
- Sherpa-ONNX TTS model catalogue: https://k2-fsa.github.io/sherpa/onnx/tts/all/
- Android-ready IndicConformer/Sherpa exports: https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx
- Piper Hindi voice catalogue: https://piperhub.org/voices/language/hi/

## Current state

This commit adds the product configuration and a realistic implementation contract only. It does **not** contain neural model binaries, the Sherpa-ONNX/Vosk Android runtime, published release archives, or a completed downloader. Those must be implemented and verified in subsequent commits; the existing NEXA voice path remains the fallback.
