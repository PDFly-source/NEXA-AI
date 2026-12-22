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


## Upstream feasibility check (researched 2026-12-20)

- The upstream OpenAI Whisper tokenizer includes the language code `as` for Assamese. The whisper.cpp language table also includes `as` / Assamese. This establishes language-token support, not a guarantee of acceptable Assamese accuracy.
- The official whisper.cpp project lists Android as a supported platform and maintains an Android JNI example. Its Android example documentation recommends trying tiny or base models on-device. This is implementation evidence, not a performance result for NEXA's target Android 16 handset.
- The official Android example demonstrates that a native Android path is feasible, but NEXA must integrate its own JNI wrapper with its existing CMake/llama.cpp build rather than importing a second app or adding another APK.
- A multilingual checkpoint is mandatory; do not select any model variant whose name ends in `.en`. The exact candidate must be benchmarked on Assamese, Hindi, and English before the manifest can be published.

Research references:
- OpenAI Whisper language tokenizer: https://github.com/openai/whisper/blob/main/whisper/tokenizer.py
- whisper.cpp language table: https://github.com/ggml-org/whisper.cpp/blob/master/src/whisper.cpp
- whisper.cpp Android JNI example: https://github.com/ggml-org/whisper.cpp/tree/master/examples/whisper.android
- whisper.cpp Android example README: https://github.com/ggml-org/whisper.cpp/blob/master/examples/whisper.android/README.md

## Explicit implementation sequencing

1. Pin a reviewed whisper.cpp revision and integrate its Android JNI/CMake sources into the existing native target. Keep llama.cpp and Whisper as separate libraries/namespaces; do not conflate STT with local LLM inference.
2. Add Kotlin runtime API and instrumentation tests using a tiny, checked-in-free test fixture only where licensing permits. Add model lifecycle tests against a local mock HTTP server.
3. Benchmark at least one multilingual tiny/base candidate on the actual Android 16 device with airplane mode enabled. Choose one artifact only after Assamese/Hindi/English quality and latency are measured.
4. Add the single signed model manifest and atomic downloader only after the candidate URL, redistribution terms, revision, byte size, and SHA-256 are independently verified.
5. Wire the same loaded runtime into passive wake and active command modes. Use PCM frame buffering / utterance segmentation so short wake phrases are not passed as isolated tiny chunks that Whisper cannot decode reliably. Keep one microphone owner and serialize inference.
6. Remove Vosk and Android SpeechRecognizer only after end-to-end offline tests and regressions pass. Until then keep the current path available behind an explicit development fallback, never describe it as the unified offline pack.


## Implemented draft component (not yet wired into the voice pipeline)

- Added `NexaVoiceModelManifest` and `NexaVoiceModelStore` in `android-native/app/src/main/java/ai/nexa/personal/audio/NexaVoiceModelStore.kt`.
- The manifest accepts only the canonical `nexa-one-multilingual` model ID, requires HTTPS, a license, pinned revision, exact byte count, and a 64-character SHA-256.
- The store downloads to an app-private `.part` file, enforces the declared byte limit and exact content length, fsyncs, verifies SHA-256, and only then promotes the file.
- No URL, hash, or model artifact is bundled because a specific model has not passed the language-quality, licensing, and Android 16 performance gate.
- This component is not yet connected to `NexaWakeWord` or `NexaWakeService`; Vosk and Android SpeechRecognizer remain active in the current app path. No inference capability is claimed by this storage component.


## Manifest validation tests added

- Added `NexaVoiceModelManifestTest` for the canonical single-model identity, rejection of language-specific model IDs, HTTPS-only URLs, required revision/license, SHA-256 shape, and model-size bounds.
- These are unit-test source additions only. They have not been executed in CI or on a device in this workflow.

## Assamese quality gate — Whisper is not approved (2026-12-20)

A source review found a material risk that the earlier "one GGML model for all three languages" assumption does not satisfy the user's Assamese quality requirement:

- OpenAI Whisper maintainer guidance says Whisper is not practically usable for Assamese in the reported low-resource-language discussion: https://github.com/openai/whisper/discussions/1791
- A separate 30-clip Assamese evaluation reports very poor Large-v3 results; this is third-party evidence, not a NEXA benchmark: https://inferenceapis.com/speech-to-text/assamese
- Therefore, Whisper's `as` language token and successful JNI compilation must not be treated as evidence of acceptable Assamese transcription.

### Better candidate for one user-facing download

Research found an Android-oriented sherpa-onnx model repository that documents:
- Assamese and Hindi via language-specific, CTC-masked AI4Bharat IndicConformer int8 exports, sharing a common Indic token file;
- English via an int8 NVIDIA NeMo Fast-Conformer CTC export;
- direct Kotlin/Android use through sherpa-onnx `OfflineRecognizer`;
- on-device operation after download, with no network required for inference;
- repository metadata marked Apache-2.0, while the documented source-model attributions include AI4Bharat MIT and NVIDIA NeMo CC-BY-4.0.

Reference: https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx

This can still meet the product requirement of **one installable NEXA voice pack**: one owner-visible download/install action and one verified archive containing the required English, Hindi, and Assamese assets plus their token/config files. The archive may contain different internal language engines; the user must never be asked to install three separate packs. One microphone owner and one voice-session API remain mandatory, with language routing inside that session.

### Decision and remaining verification

- Do not publish or activate a Whisper-only manifest for English/Hindi/Assamese.
- Treat the sherpa-onnx multi-engine archive as the leading candidate, not yet approved.
- Before implementation, pin a full repository commit, enumerate only the required files, independently verify each file's exact byte count and SHA-256, preserve all source licenses/attributions, and assemble a single deterministic archive with its own SHA-256.
- Verify whether the published English and Indic model files support the same expected PCM format and streaming/endpointing behavior through the Android AAR version selected by NEXA.
- Add CI checks for archive contents, per-file hashes, and license notices. Do not download the entire 10+ GB upstream repository.
- Benchmark English, Hindi, and Assamese on the Android 16 target handset in airplane mode. No quality or performance claim is accepted from a model card alone.

This is a correction to the model-selection direction, not a completed model pack or runtime integration. The existing Whisper JNI compile spike may remain useful research, but the user-facing one-pack implementation should not proceed with Whisper as the Assamese engine unless NEXA's own measured tests overturn the evidence above.

## IndicConformer candidate inventory and redistribution review (2026-12-20)

The current candidate repository README and file listings were reviewed. The proposed **single user-facing pack** is a coordinated bundle, not one universal acoustic model:

| Pack file | Language | Published size | Source-model licence |
|---|---|---:|---|
| `as/model.int8.onnx` | Assamese | 198 MB | AI4Bharat MIT |
| `hi/model.int8.onnx` | Hindi | 198 MB | AI4Bharat MIT |
| `tokens.txt` | Shared Assamese/Hindi vocabulary | 67.6 kB | AI4Bharat MIT |
| `en/model.int8.onnx` | English | 175 MB | NVIDIA NeMo CC-BY-4.0 |
| `en/tokens.txt` | English vocabulary | 11.4 kB | NVIDIA NeMo / sherpa-onnx attribution to be retained |

Approximate total is **571 MB**, before manifest, license notices, and archive overhead. These are published rounded file sizes, not exact byte counts. This pack is larger than a typical small model download; storage and data-use UX must disclose the size before the single download starts.

Repository: https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx
Observed current README revision at review: short commit `9721eb7` (full immutable commit ID still must be retrieved and pinned before release).

### Important license distinction

The Hugging Face repository metadata says Apache-2.0 for the packaging repository, but its README explicitly says each exported model retains its upstream source-model license: AI4Bharat Indian models MIT and English NeMo model CC-BY-4.0. Do not apply the packaging repository's Apache-2.0 label to all model weights. Ship the correct license texts, notices, attributions, and any required source references alongside the downloaded files.

### Current release blockers

- Exact immutable full commit SHA and per-file LFS SHA-256 / byte counts are not yet independently verified for all four model/token files.
- The README's Android instructions establish use of sherpa-onnx `OfflineRecognizer` with `OfflineNemoEncDecCtcModelConfig`; exact AAR version/API compatibility with this NEXA Gradle/Kotlin toolchain still needs a compile spike.
- The candidate's claims of Android use do not replace NEXA target-device measurements. Assamese and Hindi must be evaluated with natural Guwahati/Assam speech, code-switching, and varied speakers, not only read test utterances.
- This inventory is not yet an active manifest. No downloader or recognizer must treat the candidate as approved until all hashes, licenses, and device tests pass.

The owner-facing UX remains exactly one "Download NEXA multilingual voice pack" action. Internally it installs the three language models and their matching token files into one atomic versioned pack directory; the app must not show three independent language-pack install flows.

## Clarify "one pack" versus internal recognizer models (2026-12-21)

The owner-facing requirement is **one pack / one download / one setup flow**; it does not require forcing three languages through one acoustic model. The reviewed candidate uses three CTC recognizer models internally:

- Assamese IndicConformer CTC model + shared Indic tokens;
- Hindi IndicConformer CTC model + the same shared Indic tokens;
- English NeMo Fast-Conformer CTC model + its English token file.

NEXA must wrap these behind one `NexaVoiceEngine` / session API and one microphone owner. The language router selects the appropriate already-installed recognizer. To control RAM on the target handset, recognizers should be loaded lazily and released when switching language if device benchmarks show simultaneous residency is too expensive. Do not create three user-visible pack downloads or three permission/microphone flows.

The model repository's own documentation describes these as separate CTC model files and explicitly says Android clients configure `OfflineNemoEncDecCtcModelConfig` for the Indic and English models. The candidate README also identifies a separate English token file. This is the correct architecture to test; do not claim a single shared neural network handles all three languages.

Sherpa-onnx has an Android AAR / Kotlin API and the official Android guide documents JitPack integration. NEXA's current Gradle repositories do not include JitPack, so dependency adoption requires an explicit repository + AAR compile spike and native ABI-size review before changing app dependencies. References:
- https://k2-fsa.github.io/sherpa/onnx/java-api/android.html
- https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx

## Single-model alternative discovered: Omnilingual ASR CTC 300M int8 (2026-12-21)

A better candidate for the strict **one acoustic model / one pack** interpretation has been identified:

- Meta Omnilingual ASR CTC 300M is documented for 1,600+ languages.
- The official language-ID source explicitly lists Assamese as `asm_Beng`, Hindi as `hin_Deva`, and English as `eng_Latn`.
- sherpa-onnx publishes an Android-compatible CTC runtime path and an int8 model export.
- A converted v2 int8 archive is listed at approximately **235 MB**, with SHA-256:
  `b72bef9be75862684098e722d79fefecf9f10fefd3a0b2950738977b4c6b4147`.
- Candidate archive: `sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8-2026-02-05.tar.bz2`.
- Converted model repository: https://huggingface.co/Edison2ST/sherpa-onnx-omnilingual-asr-1600-languages-ctc-v2
- Meta source model/license: https://huggingface.co/facebook/omniASR-CTC-300M (Apache-2.0).
- sherpa-onnx Android docs: https://k2-fsa.github.io/sherpa/onnx/omnilingual-asr/index.html

This candidate can potentially replace the earlier 3-engine ~571 MB IndicConformer/NeMo bundle with one ~235 MB acoustic model plus one tokens file. It better matches the user's one-pack and one-runtime preference.

### Critical limitations — candidate, not approved

- The CTC model does **not** support language conditioning or context examples. A sherpa-onnx maintainer explicitly confirmed that a language hint cannot be passed for this model. Language/script selection must therefore be evaluated as an application-level strategy, not assumed to work.
- Presence of `asm_Beng`, `hin_Deva`, and `eng_Latn` in the language inventory proves coverage metadata only; it does not establish acceptable Assamese, Hindi, or English accuracy on NEXA's use cases.
- The published checksum above is from the converted v2 archive README; it still needs an independent download-and-hash verification against the exact immutable artifact before it can enter the signed NEXA manifest.
- Validate Android runtime model configuration, archive contents, memory footprint, inference latency, wake-word precision, and real Guwahati Assamese speech on the Android 16 target device.
- Test code-switching (Assamese-English and Hindi-English), Assamese-script output, Hindi Devanagari, and English separately. The CTC model's lack of language conditioning may be a blocker if it mixes scripts or language outputs.

References:
- Official language IDs: https://github.com/facebookresearch/omnilingual-asr/blob/main/src/omnilingual_asr/models/wav2vec2_llama/lang_ids.py
- sherpa-onnx Omnilingual model docs and Android examples: https://k2-fsa.github.io/sherpa/onnx/omnilingual-asr/models.html
- Maintainer response on lack of CTC language conditioning: https://github.com/k2-fsa/sherpa-onnx/issues/2812

Decision: benchmark this single-model candidate first. Do not proceed with the 3-engine IndicConformer bundle unless the one-model candidate fails a documented quality or device-performance gate. Do not yet remove the Whisper spike or activate a model download in NEXA.

## Correction: Omnilingual CTC artifact size and verified language inventory (2026-12-21)

The earlier note describing the Omnilingual v2 candidate as a verified ~235 MB archive with a verified checksum was too strong. That figure came from a third-party converted mirror and is not yet independently verified against the official sherpa-onnx release. Do not use that size or hash in a NEXA release manifest.

The official sherpa-onnx model page currently documents the v1 int8 CTC release as:
- `model.int8.onnx`: approximately 348 MB;
- `tokens.txt`: approximately 84 KB;
- unpacked directory total shown as 713,792 KB, including README, license, and test audio fixtures. NEXA should not ship the test audio fixtures unless required.
- Official model documentation: https://k2-fsa.github.io/sherpa/onnx/omnilingual-asr/models.html

The Meta supported-language inventory explicitly contains `asm_Beng` (Assamese), `hin_Deva` (Hindi), and `eng_Latn` (English). This is a stronger language-coverage signal than a generic claim of "1600+ languages", but remains metadata coverage, not an accuracy guarantee.
- Exact language inventory: https://github.com/facebookresearch/omnilingual-asr/blob/main/src/omnilingual_asr/models/wav2vec2_llama/lang_ids.py

The official sherpa-onnx docs include an Omnilingual Android APK section and Kotlin API examples. The CTC 300M model accepts mono PCM16 audio and its documented CTC configuration does not expose a language-conditioning field. The CTC path therefore must be evaluated for script/language confusion and code-switching rather than assuming language can be forced at decode time.

The upstream Meta repository states Apache-2.0 for its code and models. NEXA must preserve the upstream license and the sherpa-onnx export's own license/notice files in the pack.

### Updated model decision

- Prefer a single Omnilingual CTC acoustic model as the first candidate to benchmark, because it aligns with one model file + one tokenizer + one installer.
- Do not adopt the third-party ~235 MB size/hash as verified.
- Before adding a downloader manifest, retrieve the official release asset at an immutable version, independently calculate archive and extracted-file SHA-256 values, exact byte sizes, and license notices.
- Compile the official sherpa-onnx Android Kotlin API in a throwaway NEXA branch/CI spike before wiring production code.
- Confirm target-device RAM, cold-load time, RTF, thermal/battery use, and accuracy on Guwahati Assamese, Hindi, English, and code-switched speech. No physical QA is claimed yet.

## CTC language-selection limitation and acceptance gate (2026-12-21)

The official sherpa-onnx maintainer response for Omnilingual CTC explicitly says the CTC model does not support a language hint and cannot be restricted to a target language at the application layer. The same response says the LLM variant may help, but sherpa-onnx does not support that variant in the cited discussion:
https://github.com/k2-fsa/sherpa-onnx/issues/2812

This materially changes the risk assessment:
- The 300M CTC model may emit the wrong language/script or mix languages for Assamese/Hindi/English code-switching; the app cannot solve that by passing `asm_Beng`, `hin_Deva`, or `eng_Latn` as a decoder option.
- Language IDs in Meta's inventory establish that the languages are represented in the supported-language set, not that each language meets NEXA's required accuracy.
- Meta's published aggregate evaluation shows quality varies strongly by resource bucket. Do not infer a low-resource Assamese CER from the headline "1600+ languages" statement or from aggregate metrics.
- The 300M CTC candidate is still useful as a benchmark candidate because it offers a compact single acoustic model and Android runtime path, but it is not yet a safe production selection.

### Required comparison before committing to one model

Benchmark the official sherpa-onnx 300M CTC int8 model against at least one alternative that supports explicit language conditioning or separate language-specific decoding behind one NEXA pack. Evaluate:
1. Assamese speech in Assamese script, including natural Guwahati accents and common English code-switching.
2. Hindi in Devanagari and Hinglish.
3. English commands and names.
4. Automatic language choice, false language switches, insertion/deletion/substitution errors, and command intent success.
5. End-to-end wake-to-command latency, peak resident memory, cold model load, battery and thermal behavior on the Android 16 handset.

Do not mark any of the three languages as supported in product UI until its own test set meets an agreed acceptance threshold. If CTC fails Assamese, prefer the one-download multi-model IndicConformer/NeMo bundle or another explicitly language-conditioned model rather than shipping a misleading "1600+ languages" badge.

The official sherpa-onnx page documents the v1 int8 archive as a ~348 MB ONNX model plus ~84 KB tokens file (archive also contains license, README, and test audio). The third-party v2 ~235 MB archive remains a separate converted candidate with its own published hash; neither archive size/hash is a signed NEXA manifest until exact bytes are downloaded and independently verified.
Sources:
- https://k2-fsa.github.io/sherpa/onnx/omnilingual-asr/models.html
- https://github.com/k2-fsa/sherpa-onnx/issues/2812
- https://ai.meta.com/research/publications/omnilingual-asr-open-source-multilingual-speech-recognition-for-1600-languages/

## Final candidate comparison update (2026-12-21)

The official Meta model documentation clarifies that Omnilingual has two different decoder families:

- **CTC 300M v2:** supports parallel decoding and is fast, but explicitly has no language conditioning or context examples. The official reference model is 1.3 GiB FP32; sherpa-onnx offers an int8 export around 348 MB. It can only be accepted if automatic language/script selection and code-switching pass NEXA's own tests.
- **LLM-ASR 300M v2:** supports optional language conditioning, but the model card lists 1,627,603,584 parameters and 6.1 GiB FP32 download size, with ~5 GiB inference VRAM on A100. This is not a realistic default for the current Android target without a separately verified quantized mobile export and memory benchmark.

Sources:
- Meta model specifications: https://huggingface.co/facebook/omniASR-CTC-300M
- Official inference guide: https://github.com/facebookresearch/omnilingual-asr/blob/main/src/omnilingual_asr/models/inference/README.md
- Meta launch explanation: https://ai.meta.com/blog/omnilingual-asr-advancing-automatic-speech-recognition/

The sherpa-onnx Android API is available through JitPack; current official docs show Android dependency `com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.5`. Current upstream release notes list a prebuilt Android AAR for sherpa-onnx v2.0.4 at 55.4 MB. Do not assume the older JitPack demo version and newer AAR are API/binary interchangeable; choose one pinned release and compile against it. NEXA is arm64-only today, so the final package should avoid shipping unused ABIs where possible.
- Android Java/Kotlin API guide: https://k2-fsa.github.io/sherpa/onnx/java-api/android.html
- Android release assets: https://github.com/k2-fsa/sherpa-onnx/releases

### Current selection stance

For a phone-first, no-paid, one-download experience:
1. Keep the **one user-visible pack** requirement.
2. Benchmark the 348 MB Omnilingual CTC int8 single-model candidate first because it best fits one acoustic model and one runtime; its lack of language hint is a hard risk, not a solved problem.
3. In parallel retain the ~571 MB IndicConformer/NeMo bundle as the fallback candidate; it uses language-specific internal engines but can still be delivered as exactly one atomic pack and one install action.
4. Do not select the large Omnilingual LLM-ASR model for this Android target unless an actual mobile quantized artifact and measured memory/latency prove viable.
5. Do not ship any candidate until exact immutable artifact revision, byte counts, SHA-256, license notices, Kotlin API compile, and physical Android 16 multilingual tests pass.

## Runtime-format compatibility and latest session hardening (2026-12-21)

### Do not mix the current Whisper spike with sherpa-onnx candidates

The current `NexaWhisperRuntime` calls `whisper_init_from_file_with_params` and expects a whisper.cpp-compatible GGML Whisper model. The Omnilingual/IndicConformer sherpa-onnx candidates are ONNX models with sherpa-specific configuration/token files. They **cannot** be passed to the existing Whisper JNI loader, renamed to `.ggml`, or downloaded through the current single-file GGML manifest and expected to work.

Consequences:
- The current `NexaVoiceModelStore` / `NexaWhisperRuntime` path remains an isolated Whisper feasibility spike.
- The official Omnilingual sherpa-onnx candidate needs its own compatible Kotlin/JNI runtime, ONNX model configuration, tokenizer, and pack-aware atomic installer.
- Do not wire the candidate into `NexaWhisperRuntime`; do not populate the GGML manifest with an ONNX URL or hash.
- The model choice must be made before choosing the production runtime and manifest schema. This avoids a successful download followed by a native model-load failure.

### Bounded inference queue correction

Commit `7082c305` changes `NexaWhisperOfflineSession` to a single worker plus a one-item bounded queue. If decoding falls behind, additional completed utterances are counted and dropped rather than accumulating unbounded PCM arrays and exhausting memory. Teardown now stops accepting frames, shuts down the queue, and releases the native runtime after accepted inference drains, without blocking the microphone/service teardown caller.

This is a resource-safety improvement only. The class is still not wired into `NexaWakeService`, has no active wake/command mode router, and is not a completed offline voice engine.

### Required next implementation gate

1. Build a throwaway Android compile spike for the selected sherpa-onnx AAR/API, pinned to one exact release.
2. Validate the exact Omnilingual archive and extracted model/token files, SHA-256, sizes, license notices, and immutable upstream revision.
3. Implement a single atomic multilingual pack installer that verifies every file before activation and can roll back to the previous working pack.
4. Implement one `NexaVoiceEngine` abstraction over the selected runtime; language detection/routing and wake phrase scoring must be explicitly supported by the selected model, not assumed from language IDs.
5. Connect only to the existing `NexaWakeService` microphone PCM callback; route both passive wake and active commands through one serialized owner.
6. Add deterministic unit/instrumentation tests, airplane-mode inference tests, and physical Android 16 measurements before removing Vosk or Android SpeechRecognizer.

## Completion definition

This work is complete only when the JNI runtime, verified single model manifest/downloader, shared wake+command pipeline, all three offline language test reports, regression suite, and Android 16 physical QA evidence are present. Until then the feature must remain visibly incomplete and must not claim offline multilingual recognition is ready.

## Native build compatibility spike (2026-12-20)

A source-level integration check was performed against the existing NEXA native build and upstream whisper.cpp:

- NEXA currently adds `android-native/llama.cpp` directly from its app CMake project. The CI workflow checks out llama.cpp at `a537382b2dbc91d3b8bb15c33c0b0b813299b0e0`.
- The upstream whisper.cpp revision inspected for this spike is `c331e9ca30b539cb5104150cabd654b6d6cd011c` (upstream version reports 1.9.6-dev). This is a source inspection pin only; it has not yet been adopted as an application dependency.
- whisper.cpp's top-level CMake adds its bundled `ggml` only when a CMake target named `ggml` does not already exist. Since NEXA already adds llama.cpp first, a naive second `add_subdirectory(whisper.cpp)` can silently bind Whisper to the llama.cpp-provided GGML target instead of the GGML revision bundled with Whisper.
- Therefore, do not simply add whisper.cpp as another `add_subdirectory` and assume it is isolated. Before changing the build, verify the two GGML API/revision compatibility or deliberately isolate/rename the Whisper GGML target and its dependent symbols. Keep the public JNI library names distinct.

### Integration decision

The existing `NexaAudio` PCM callback and `NexaWakeService` single microphone/session owner remain the intended integration boundary. No second microphone service is needed. The JNI runtime must accept complete buffered utterances (not independent 20 ms frames), serialize access to one Whisper context, and expose separate wake-phrase and command-transcription operations over the same loaded model.

No native source or Gradle dependency was changed in this spike because a naive CMake integration risks a GGML target/API collision. The upstream revision above is not yet a pinned production dependency. No model URL, license, checksum, APK, or device-performance claim is introduced by this research.

## Microphone ownership correction (2026-12-20)

- Refactored `NexaWhisperOfflineSession` to accept PCM frames through `acceptPcmFrame` instead of constructing its own `NexaAudio` / `AudioRecord`.
- This makes the future integration boundary explicit: `NexaWakeService` remains the sole microphone/session owner and can forward its existing 16 kHz PCM callback into the offline recognizer.
- The session owns only bounded utterance segmentation and serialized Whisper inference. It does not start or stop microphone capture.
- This is an ownership-safety correction, not end-to-end integration. `NexaWakeService` still uses Vosk for passive wake detection and Android `SpeechRecognizer` for its recognizer fallback; both must be deliberately migrated and regression-tested before the one-pack feature is complete.

## PCM utterance buffering groundwork (2026-12-20)

- Added `NexaPcmUtteranceBuffer`, a bounded 16 kHz mono PCM segmenter with configurable pre-roll, trailing-silence termination, minimum speech duration, and a hard maximum utterance duration.
- Added JVM unit-test source for pre-roll/onset capture, trailing silence, short-noise rejection, duration cap, and invalid frame lengths.
- The segmenter is intentionally not wired into `NexaWakeService` yet. It does not own a microphone, load Whisper, or claim wake/command recognition. Integration waits for a reviewed native runtime and a tested shared engine lifecycle.
- The PCM callback currently supplies 16 kHz mono frames from the single `NexaAudio` owner; this helper provides the complete-utterance boundary required by Whisper rather than passing independent short frames to inference.
- Tests are source additions only and have not been executed in CI or on an Android 16 device.

## PCM segmenter correctness hardening (2026-12-20)

A follow-up source review found and fixed three edge cases in `NexaPcmUtteranceBuffer`:

- The first voiced frame was being included in the pre-roll audio but not counted toward minimum speech duration. Pre-roll entries now retain their voiced classification, and the minimum-duration check counts the actual voiced samples.
- With pre-roll disabled, the onset frame was not appended. It is now appended directly.
- A microphone read can be larger than the configured pre-roll window. The ring buffer now trims to the exact sample bound, including partial-frame trimming, rather than retaining an oversized frame or losing the onset.

The JVM test source now covers voiced pre-roll, minimum speech rejection, zero-pre-roll onset, maximum utterance cap, oversized input frame trimming, and invalid frame lengths. These are source-level tests only; CI/device execution remains outstanding.

## Speech-onset preservation correction (2026-12-20)

A further edge-case review found that a voiced first read larger than the pre-roll window must not be truncated to the pre-roll duration. Pre-roll now stores only frames classified as silence before onset; when speech starts, the complete onset frame is appended separately. This preserves the user's first phoneme even when an AudioRecord read is larger than the pre-roll window. A regression test now expects the complete 40 ms onset plus 10 ms trailing silence. The PCM helper remains unconnected to the live microphone pipeline until the Whisper runtime and lifecycle are ready.


## GGML compatibility source audit (2026-12-20)

A follow-up audit compared the exact candidate Whisper and NEXA llama.cpp revisions. The Whisper top-level CMake uses the existing parent `ggml` target when present; it does not add a second GGML directory in that case. A scan of candidate `src/whisper.cpp` found 104 distinct GGML call names, all with declarations in the five checked llama.cpp public headers. This is only a source-level declaration signal: it does not prove full translation-unit coverage, struct/enum compatibility, ABI, or successful Android linking. See `docs/voice-pack/WHISPER-GGML-COMPATIBILITY-AUDIT.md` for exact revisions, scope, and the required native compile/link proof.

Decision: proceed to a disposable shared-GGML Android CMake build harness. Keep JNI implementation and voice-path replacement blocked until that build and link probe pass.


## Initial JNI runtime skeleton added (2026-12-20)

- Added a pinned whisper.cpp FetchContent dependency to the Android app's existing native CMake project, after the existing llama.cpp subdirectory. The existing Llama library remains separate; Whisper is exposed as a separate `nexa-whisper` JNI shared library.
- Added `NexaWhisperRuntime.kt` and `nexa_whisper_jni.cpp`. The API loads a caller-supplied model path, accepts complete 16 kHz mono PCM16 utterances, converts samples to float, serializes access to the Whisper context, and supports `auto`, English (`en`), Hindi (`hi`), and Assamese (`as`) language selection.
- This is an initial compile-oriented runtime skeleton. It is not connected to `NexaWakeService`, `NexaAudio`, or `NexaPcmUtteranceBuffer`; it does not perform wake phrase filtering, model downloading, or any automatic fallback.
- No model URL, checksum, redistribution license, or binary is bundled. The existing Vosk wake path and Android SpeechRecognizer command path remain unchanged.
- The PR-head Android CI is now compiling this app-level CMake/JNI integration. The earlier disposable shared-GGML harness PASS does not by itself prove this new JNI target compiles or that inference works.
- Remaining gates: app-level JNI compile/link CI, Kotlin/native lifecycle tests, PCM buffer integration, reviewed single multilingual model selection and licensing, offline language accuracy/performance measurements, then Android 16 physical-device QA.


## sherpa-onnx Android release pin research (2026-12-21)

Inspected the official upstream sherpa-onnx GitHub release metadata for tag `v2.0.4` and its Android AAR asset.

- Upstream release: https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4
- Android AAR: `sherpa-onnx-2.0.4.aar`
- Published byte size: `58,117,176`
- GitHub asset SHA-256: `1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc`
- Release metadata reports the tag/release as not immutable. Therefore, the release tag alone is not a sufficient supply-chain pin; any future CI fetch must verify the exact asset SHA-256 before using it.
- Upstream Android sample at the same tag constructs `OnlineRecognizer` from `OnlineRecognizerConfig` and consumes 16 kHz float samples through an `OnlineStream`. The sample owns its own `AudioRecord`; NEXA must not copy that microphone code. NEXA's existing `NexaAudio` remains the only microphone owner.
- The AAR is a runtime library artifact, not a speech model. Its presence does not select, download, or validate Omnilingual/IndicConformer model files.

### Decision

Pin `v2.0.4` as the first candidate for a disposable Android API compile spike only, with the AAR digest above enforced. Do not yet add the AAR to the production app dependency graph or package it into the normal APK: its 58 MB size has packaging impact, and the production model family/runtime choice remains unapproved. Next engineering proof is an isolated compile-only spike against the exact AAR and an API wrapper that accepts PCM from NEXA's existing microphone owner. No model manifest or production voice-path change is authorized by this research.


## Latest CI and model-candidate review (2026-12-21)

### Current PR-head CI

At PR head `b9750a9439f66d6b51922ad81d10f6d5b4e28a1a`, all three workflows completed successfully:

- NEXA CI run [50719242684](https://github.com/PDFly-source/NEXA-AI/actions/runs/50719242684): Android debug build, app-level Whisper arm64 shared-GGML compile/link, and native guards — all success.
- Sherpa API compile spike [50719242645](https://github.com/PDFly-source/NEXA-AI/actions/runs/50719242645): `compile-sherpa-api` — success.
- Whisper GGML compatibility [50719242653](https://github.com/PDFly-source/NEXA-AI/actions/runs/50719242653): Android arm64 compile/link — success.

The NEXA workflow uploaded debug artifact `nexa-native-debug-378017e40985b32fb8c054c7e5bd1759001f01f4` (19,179,927 bytes; artifact digest `sha256:38f2ffc4a00b3130e9358c2cca0f7c86668a3e512ad64ecd14a9928809a78957`; expires 2026-12-28). This is a debug artifact, not a signed release APK and not evidence of model inference.

### Additional compact CTC candidate for benchmark only

The official sherpa-onnx documentation still describes the v1 300M CTC int8 archive as approximately 348 MB ONNX weights plus tokens, README, LICENSE, and test WAVs. The official docs show the expected model/token paths and mono 16-bit WAV decoding. [Official model documentation](https://k2-fsa.github.io/sherpa/onnx/omnilingual-asr/models.html).

A separate third-party conversion repository, `Edison2ST/sherpa-onnx-omnilingual-asr-1600-languages-ctc-v2`, publishes a smaller 300M CTC v2 int8 archive (approximately 235 MB) and lists SHA-256 `b72bef9be75862684098e722d79fefecf9f10fefd3a0b2950738977b4c6b4147`. Its README labels the conversion Apache-2.0 and says the archive includes model, tokens, license and test audio. A pinned repository snapshot is available at commit `117cc213211720a50668777a4b2c390dedeb5718`: [pinned README](https://huggingface.co/Edison2ST/sherpa-onnx-omnilingual-asr-1600-languages-ctc-v2/blob/117cc213211720a50668777a4b2c390dedeb5718/README.md).

This is a **third-party converted candidate**, not an official Meta or sherpa-onnx release artifact. Its published digest and approximate size are research leads only; NEXA has not downloaded the archive or independently verified the archive/extracted-file hashes, exact byte sizes, embedded licenses, or model output. Do not put it into a production manifest or enable a download button yet. The v1 official archive and v2 third-party conversion must be benchmarked on the same Assamese, Hindi, English and code-switch test corpus before choosing.

The CTC model's lack of a language-conditioning hint remains a material risk. Language inventory entries do not establish acceptable Assamese accuracy. Keep the language-specific fallback candidate available if automatic language/script selection or code-switching quality fails.

### Next gates

1. Download both CTC candidates in isolated CI; independently verify archive SHA-256, safe extraction, exact model/token byte sizes and SHA-256, and all license/attribution files.
2. Run deterministic inference on included test audio, then a reproducible licensed/owner-recorded Assamese, Hindi, English and code-switch corpus. Report CER/WER and script/language confusion per language.
3. Compare cold-load time, peak memory, real-time factor, thermal/battery behavior on the Android 16 target handset.
4. Only after selecting a candidate, design its correct multi-file ONNX pack manifest/atomic installer. Do not reuse the single-file Whisper GGML manifest for ONNX assets.
5. Integrate one selected runtime through the existing microphone owner, then route passive wake and active commands through a single serialized `NexaVoiceEngine`.

Do not merge PR #48, publish a model, create a signed release APK, change secrets/signing configuration, deploy production, or run migrations without explicit owner approval.

## Owner-requested completion audit — 2026-12-21

This audit explicitly tracks the five requested completion items. **None of the five is accepted as complete yet.** Existing compile/test evidence is not substituted for model inference or physical-device evidence.

| Requested item | Current evidence | Acceptance status |
|---|---|---|
| Model download, checksum, license | A third-party v2 CTC archive publishes a SHA-256, but NEXA has not independently downloaded it, hashed it, enumerated extracted files, or reviewed the actual embedded license files. The official sherpa v1 archive is documented with an Apache-2.0 model family but its documentation does not publish a pinned archive digest. | BLOCKED — no production manifest or downloader activation |
| Wire offline session into existing microphone | `NexaWhisperOfflineSession` accepts PCM and owns bounded inference, but the source comment explicitly says it is not wired to `NexaWakeService`. Current wake path still includes Vosk and command recognition still includes Android `SpeechRecognizer`. | BLOCKED — no claim of offline wake/command integration |
| Assamese/Hindi/English real audio tests | Unit tests and native compile/link checks exist. No NEXA-owned, reproducible three-language audio inference report or CER/WER report is present. | BLOCKED — model inference not demonstrated |
| Natural TTS / call-style Android 16 testing | TTS prosody, language cue and voice-selection JVM tests exist. They do not execute Android's installed TTS engine or prove audible Assamese/Hindi voices, timing, interruption or call-style quality on the target handset. | BLOCKED — physical device QA required |
| Call Assistant system role and permissions | The current app manifest declares general phone/call-related permissions but does not declare an Android `CallScreeningService` with `BIND_SCREENING_SERVICE`, nor a `ROLE_CALL_SCREENING` acquisition workflow. A permission declaration alone does not make NEXA the system caller-ID/spam screening app. | BLOCKED — real default-role integration absent |

### Model selection / licensing clarification

The official Meta Omnilingual CTC 300M family is published under Apache-2.0 and the official sherpa-onnx documentation provides an Android-compatible int8 CTC export workflow. The official sherpa archive documentation describes a multi-file package (ONNX model, tokens, README, LICENSE and test WAVs) and reports the ONNX weights at about 348 MB. This confirms that a single multilingual acoustic-model candidate exists, but not that its exact archive has a NEXA-verifiable checksum or meets Assamese accuracy/performance targets. The third-party v2 int8 archive's README-published digest is not an independent NEXA verification.

Do not point `NexaVoiceModelManifest` at either archive: the current store is single-file GGML and cannot atomically install a multi-file ONNX package. A proper pack installer must stage an entire versioned directory, verify the archive digest before extraction, reject path traversal/symlinks and unexpected files, verify each extracted file and required license notice, then atomically switch the active directory with rollback.

### Call Assistant acceptance requirements

- Implement a concrete `android.telecom.CallScreeningService` declared with `android.permission.BIND_SCREENING_SERVICE` and the required service intent filter.
- Request `RoleManager.ROLE_CALL_SCREENING` through a user-visible activity flow; never silently claim screening is enabled because a runtime permission was granted.
- Return a valid `CallResponse` within the platform deadline, defaulting to allow when NEXA cannot safely decide. Do not block calls on network access or model inference.
- Read only the call details delivered to the screening callback; do not add broad call-log access as a substitute for the role.
- Implement Android 14+ full-screen call alert behavior separately with notification channel importance, full-screen intent capability checks, and user settings; test lock-screen and denied-permission paths.
- Add instrumentation tests for role granted/denied, unknown caller, timeout/failure, and full-screen alert permission unavailable.

### Device evidence still required

The Android 16 target handset must be used for: offline airplane-mode inference in all three languages; natural TTS playback and barge-in; app background/lock-screen call alerts; granting/denying the default caller-ID & spam role; and battery/thermal/memory/latency measurements. A GitHub Actions runner cannot prove these hardware- and user-consent-dependent outcomes. No physical handset result is recorded by this commit.

### Safety / release boundary

PR #48 remains Draft. Do not remove existing Vosk/SpeechRecognizer fallback, activate an unverified model download, change signing secrets, publish a release, merge, deploy, or migrate production without explicit owner approval. The five requested items remain visible blockers until their evidence is attached to this PR.

## Caller ID source implementation follow-up — 2026-12-21

The Android caller-ID source skeleton is now present in PR #48:
- `NexaCallScreeningService` is declared with `BIND_SCREENING_SERVICE` and the `android.telecom.CallScreeningService` action.
- `NexaCallerIdPolicy` is a fail-open, display-only policy. Its default response allows the call and preserves the system call log and notification.
- The service responds to Android before publishing an in-memory UI status, and only publishes when both the app preference and `ROLE_CALL_SCREENING` are held.
- The settings flow requests the Android role and rechecks it on resume.
- JVM policy tests cover role gating, unknown/blank numbers, number display, and allow-by-default behavior.
- A CI guard now checks the manifest declaration, role reference, prompt response, and fail-open policy.

This is source-level implementation plus automated guard coverage. It is **not yet a verified Android system integration**: debug compilation must pass; Android 14+/16 role grant/revoke and incoming-call behavior must be tested on a handset; and the separate full-screen incoming-call notification workflow remains unverified. The earlier audit table's "not implemented" wording should be read as the status before this follow-up. Acceptance remains BLOCKED until device evidence is recorded.


## Caller ID follow-up CI and debug artifact evidence — 2026-12-21

Verified against commit `ff9f438c4b13c1fc54dfec75761ebf060b5c5007`:
- NEXA CI run [50726214749](https://github.com/PDFly-source/NEXA-AI/actions/runs/50726214749): `native-guards` PASS, including the Android Caller ID declaration/role/fail-open guard; `android-debug-build` PASS; Whisper Android arm64 shared-GGML compile/link PASS.
- Whisper GGML compatibility run [50726214680](https://github.com/PDFly-source/NEXA-AI/actions/runs/50726214680): PASS.
- Isolated sherpa-onnx API compile run [50726214678](https://github.com/PDFly-source/NEXA-AI/actions/runs/50726214678): PASS. This remains a compile spike only; it does not package sherpa into the app.
- NEXA debug artifact: `nexa-native-debug-f13c44a69addabd89a5cfa6436e72586e2e5d854`, 40,445,876-byte APK; artifact ZIP SHA-256 `8bb3cf888d25f6fbc2e4a342a6929a1f207b4c8eecc210e3d8db097ed3eb89a5`; extracted APK SHA-256 `fa9428f2c320162acb3241b4800afb6a6e28aca3e883eab4a213ca89145d099b`.

These results establish CI compilation, policy-guard and artifact existence only. They do not establish Android 16 role-grant/incoming-call behavior, full-screen alert behavior, offline ASR accuracy, naturalness of installed TTS voices, or battery/thermal performance. Device QA remains BLOCKED pending handset evidence. PR #48 remains Draft; no merge, release signing, production deployment, secret change, model activation or migration was performed.
