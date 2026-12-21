# NEXA ONE offline voice integration plan

Status: implementation gate / not a claim of working offline recognition.

Reviewed against PR #50 head `9efa0d9f73632f149f051aa0033f8dc9dc0fdd42` on 2026-12-21.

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


## PR #50 revalidation — 2026-12-21

The current `NexaWakeService.kt` was re-read at head `9efa0d9f73632f149f051aa0033f8dc9dc0fdd42`:

- `startPassive()` constructs `NexaWakeWord` and sends the service-owned 16 kHz PCM frames to `engine.accept(...)`. `NexaWakeWord` still loads the English-only `vosk-model-small-en-us-0.15`; the passive multilingual migration is not complete.
- `startListening()` tries Gemini Live first and otherwise starts Android `SpeechRecognizer`. The fallback recognizer owns its capture; the service does not yet forward a `NexaAudio.onPcm` callback into `NexaWhisperOfflineSession`.
- `startLiveMic()` sends 16 kHz PCM to the live session only. It does not fan out audio to Whisper. This avoids competing microphone owners but means offline Whisper command recognition is still not integrated.
- The added JVM test `routesAssameseHindiAndEnglishThroughTheSame16KhzPcmPipeline` now ran in PR CI: `:app:testDebugUnitTest` completed with `BUILD SUCCESSFUL` on run `50774367856`. It validates the session adapter with a fake engine, not real acoustic recognition.

### CI evidence at the current PR head

- NEXA CI run `50774367856`: Android Kotlin/unit tests and app JNI/native compile passed; native guards passed. APK packaging was intentionally not run.
- Sherpa compile spike run `50774367852`: exact upstream AAR digest verification and isolated Kotlin adapter compile passed; this is not production-app runtime integration.
- Whisper GGML compatibility run `50774367865`: pinned Android arm64 shared-GGML compile/link probe passed; this is not proof of successful model inference.

No verified multilingual model manifest is present, so wiring the service to a guessed model path would bypass the existing integrity/license gate. Keep Vosk/SpeechRecognizer behavior explicit until a model family, immutable artifacts, checksums, and licenses are approved; then integrate one PCM owner and test the full lifecycle. Android 16 physical-device and real-audio tests remain outstanding.


## Current-head revalidation — 2026-12-21 (c0d56eff51f6227457d3fb02c79ffd4e13d8246e)

This section supersedes older head references above.

### Confirmed implementation boundaries

- NexaWakeService.startPassive() still creates NexaWakeWord and feeds the passive PCM stream to Vosk. NexaWakeWord remains the legacy English wake detector.
- startListening() still chooses Gemini Live first, then Android SpeechRecognizer. There is no active-command route through NexaWhisperOfflineSession or the Sherpa CTC adapter.
- NexaPcmUtteranceBuffer segments bounded 16 kHz PCM utterances; NexaWhisperOfflineSession accepts caller-owned PCM and runs serialized inference. These are components, not a connected microphone path.
- NexaSherpaModelPackStore verifies a five-file archive and per-file hashes transactionally, but it has no production manifest values (pinned model revision, archive URL/size/hash, and independently reviewed per-artifact license evidence).
- android-native/sherpa-spike is compile-only and is not a production runtime in the app module. Its CTC adapter supports the API shape but does not establish actual model loading or recognition on the target device.
- Whisper GGML and Sherpa ONNX are different model formats and must not share a store or runtime.

### CI evidence for this exact head

- NEXA CI run 50779536083 — completed, success.
- Sherpa API compile spike run 50779536102 — completed, success.
- Whisper GGML compatibility run 50779536148 — completed, success.

These are compile/unit/native compatibility gates only. APK packaging was not run. They do not prove model availability, transcription quality, wake detection, or Android 16 device behavior.

### Work that remains blocked (do not mark complete)

1. Choose and pin one deterministic user-facing voice-pack archive containing the Assamese, Hindi, and English assets. The leading Sherpa CTC candidate needs independent upstream artifact/license verification; no trustworthy production manifest values are currently approved.
2. Add the production Sherpa runtime dependency and adapter to the app module, including explicit language routing and per-language config/token handling. Keep it separate from Whisper GGML.
3. Wire one microphone owner in NexaWakeService: feed the existing 16 kHz PCM frames to the offline active-command session when enabled; ensure live duplex and recognizer paths stop before ownership changes; post transcripts to the main thread with generation/state guards and exactly-once routing.
4. Replace Vosk passive wake only after a tested wake-capable multilingual model/runtime is available. CTC command-recognition models do not automatically provide keyword spotting or reliable always-on wake detection. Do not falsely label a CTC transcript loop as a wake-word detector.
5. Add production-app tests for service PCM handoff, stale callbacks, teardown, no competing microphone capture, language routing, and model-missing/error behavior.
6. Run real Assamese, Hindi, English and code-switch audio evaluations in airplane mode; record WER/CER, false-wake/missed-wake rates, latency, RAM, thermal and battery measurements on the Android 16 target handset.
7. Only after those gates pass, request approval for the API 36 debug APK packaging step. Do not merge, sign/release, deploy, change secrets, or bypass the manual packaging gate.

Status: integration remains incomplete. A successful compile is not an offline voice release.


## Current-head revalidation — 2026-12-21 (`b543472b580986b3c7290d779fb229780ab159af`)

This section supersedes every earlier status block in this document.

### Changes now present in the production app module

- Active-command fallback now attempts `NexaWhisperOfflineSession` after Gemini Live declines. It opens one `NexaAudio` capture at 16 kHz mono PCM16 and forwards each frame through `acceptPcmFrame`; completed transcripts are posted to the service main thread and routed to `handleCommand`.
- The Whisper path is attempted only when `NexaVoiceModelStore.verifiedInstalledModel()` finds an installed model whose persisted sidecar manifest matches the exact model ID, immutable revision, HTTPS source URL, concrete license identifier, expected byte count, and SHA-256. A filename-only model is not trusted.
- Model-store tests now cover manifest persistence, manifest mismatch, copied model without sidecar, checksum mismatch, truncation, redirect rejection, and oversized downloads.
- Legacy Vosk passive wake has been disabled in `NexaWakeService.startPassive()`. The UI no longer offers the legacy Vosk archive downloader or treats its presence as multilingual readiness. When passive KWS is unavailable, users must start an active session with the mic control.
- Whisper ASR and passive KWS are intentionally separate. A CTC ASR model or a Whisper model is not a low-power wake-word detector.

### Important model research finding

The pinned public source `voicute/onnx-wakeword` at revision `636b4ce0aab25f517590e074f8d5d616075593c3` documents support for Hindi and English, but its published language list does not include Assamese. The source repository code is MIT-licensed; custom trained model artifacts are separately generated/licensed and are not covered automatically by the engine's MIT license. Therefore it is not a verified Assamese+Hindi+English drop-in KWS pack. Do not add its Hindi demo model or an unreviewed custom model to the NEXA app as if it satisfied the multilingual requirement.

### Exact CI status for the prior integration commit

- NEXA CI #928 — success.
- Whisper GGML compatibility #160 — success.
- Sherpa-ONNX API compile spike #124 — success.

These runs completed before the subsequent current-head model-store, KWS-disable, and UI cleanup commits. They do not verify the latest head. They also do not test acoustic recognition or a physical handset. API 36 APK packaging, artifact verification and upload were skipped by the explicit owner-approval gate.

### Remaining release blockers

1. Approve and pin a real multilingual Whisper GGML model artifact with a real upstream URL, immutable revision, exact byte size, SHA-256 and redistribution license. No production manifest is supplied or fabricated in this branch yet.
2. Integrate a wake-word/KWS model that genuinely supports the required wake phrase and Assamese/Hindi/English requirements. The reviewed public Voicute candidate does not meet Assamese coverage; its custom-model licensing and artifact need separate review.
3. Add production-service tests for PCM forwarding, exactly-once transcript routing, stale callback rejection, teardown during inference, watchdog behavior, and no competing microphone owners. Existing session tests use a fake engine and do not prove service-level acoustic recognition.
4. Run recorded/consented real Assamese, Hindi, English and code-switch speech tests, then airplane-mode tests and measure WER/CER, false/missed wake rate, latency, RAM, thermal behavior and battery drain.
5. Run physical Android 16 QA on the target Infinix handset, including background restrictions, screen-off capture, permission revocation, reboot/resume, and audio route changes.
6. Only after the above gates pass, request the explicit owner approval needed for a fresh API 36 debug APK build and artifact verification.

Status: **partial integration only; not a complete offline multilingual voice release.** PR remains draft/open. No merge, production deployment, secret change, release signing or APK packaging was performed.


## Assamese KWS candidate follow-up

A candidate review is now recorded in `docs/voice-pack/NEXA-ASSAMESE-KWS-CANDIDATE-REVIEW.md`.

NanoWakeWord E2E at upstream revision `6806e7934aadb80771cd35bd431b9dbfc16b9d09` is a plausible *training framework* for a custom Assamese wake phrase: its documented E2E path accepts raw waveform and exports ONNX, and its source is Apache-2.0. It is not a ready-made Assamese model, and it is not yet integrated into Android. Positive/negative audio data, speaker-disjoint evaluation, exact exported graph metadata, ONNX Runtime Android validation, and the resulting model's own hash/license are still required. Passive wake remains disabled.
