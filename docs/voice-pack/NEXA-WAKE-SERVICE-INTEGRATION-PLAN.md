# NEXA ONE offline voice integration plan

Status: implementation gate / not a claim of working offline recognition.

Reviewed against PR #50 head `ec258740d62b9c0b5842277d9f0f01fcb694091f` on 2026-12-21.

## Current verified code boundaries

- `NexaAudio` is the sole Android microphone owner. It captures 16 kHz mono PCM16 and invokes its optional `onPcm(ShortArray, Int)` callback from the capture thread.
- `NexaWakeService.startPassive()` currently forwards passive frames only to `NexaWakeWord` (legacy Vosk wake-word detector).
- After wake, `NexaWakeService.startListening()` prefers the live session and otherwise uses Android `SpeechRecognizer`; it does not yet feed frames to `NexaWhisperOfflineSession`.
- `NexaWhisperOfflineSession` already accepts caller-owned PCM, segments bounded utterances, serializes inference (one running + one queued), and drains accepted inference before releasing its JNI runtime.
- `NexaWhisperRuntime` loads one GGML Whisper file. It is not compatible with ONNX files.
- The Sherpa-ONNX compile spike is isolated under `android-native/sherpa-spike/`; its Kotlin adapter is not part of the production app.

## Safe integration sequence

1. Keep passive wake and active command recognition as separate modes. Do not feed a long-running stream to the utterance segmenter while passive wake owns the same frames unless a deliberate shared-frame fan-out is implemented and tested.
2. For active command mode, preserve the existing single-microphone rule: after live speech-to-speech declines, create one `NexaAudio` instance with `onPcm` forwarding to the selected offline session. Never create a second AudioRecord in the runtime/session.
3. Only construct the Whisper session if the exact GGML manifest is approved and `NexaVoiceModelStore.isReady(manifest)` succeeds. Do not treat an ONNX IndicConformer/NeMo pack as a Whisper GGML file.
4. On a completed transcript, post back to the service main thread, verify the session generation and current state, then route exactly once through `handleCommand(text, speak = true, typed = false)`. Ignore stale callbacks after cancellation/teardown.
5. Stop and release the active audio capture before starting a new recognizer or switching to live duplex audio. On timeout, empty transcript, model error, permission revocation, and service destruction, close the session and reset the segmenter.
6. Keep Android SpeechRecognizer as a clearly labelled fallback only when the owner has not enabled/installed offline recognition. Never label that fallback as offline.
7. Add tests for callback thread handoff, duplicate transcript suppression, stale-generation rejection, teardown during inference, model-missing behavior, timeout, and no simultaneous microphone owners.

## Model decision remains blocked

The Sherpa IndicConformer/English NeMo candidate is a multi-file ONNX pack; the existing production store is a single-file GGML Whisper store. A separate pack-aware installer and production runtime adapter are required before that candidate can be installed. Do not place ONNX files in the Whisper store.

Before enabling any download, pin an immutable upstream revision and independently verify the exact byte size, SHA-256, and redistribution license/attribution for every required artifact. The current candidate requires five files: Assamese ONNX, Hindi ONNX, shared Indic tokens, English ONNX, and English tokens. A repository-level license label is not a substitute for upstream model-weight licenses.

## Acceptance gates

- No model URL, hash, or download button becomes active until the complete manifest is reviewed.
- CI proves compilation and deterministic unit behavior only; it does not prove recognition quality.
- Real Assamese, Hindi, English, and code-switch audio evaluation, airplane-mode verification, latency/RAM/thermal/battery measurements, and Android 16 physical-device QA remain mandatory.
- APK packaging remains behind the existing explicit manual approval gate. No merge, release, deployment, secrets, or migration is authorized by this document.
