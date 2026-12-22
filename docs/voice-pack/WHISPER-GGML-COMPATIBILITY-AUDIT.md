# Whisper / GGML compatibility source audit

Date: 2026-12-20

Status: source-level declaration audit only. This is not a compile, link, ABI, runtime, or Android-device pass.

## Exact revisions inspected

| Component | Revision |
|---|---|
| NEXA llama.cpp submodule | `a537382b2dbc91d3b8bb15c33c0b0b813299b0e0` |
| Candidate whisper.cpp | `c331e9ca30b539cb5104150cabd654b6d6cd011c` |

The NEXA app CMake currently adds its llama.cpp submodule before any proposed Whisper integration.

## CMake finding

At the candidate Whisper revision, the top-level CMake checks `if (NOT TARGET ggml)`. It adds the bundled `ggml` subdirectory only when that target does not already exist; otherwise it assumes GGML was supplied by the parent project. Therefore, adding Whisper after NEXA's llama.cpp directory will intentionally reuse the existing `ggml` target rather than build a second target with the same name.

This resolves the narrow duplicate-target question, but does not prove that the two revisions are source- or binary-compatible.

## Header declaration audit

Compared these public headers at the exact revisions above:

- `ggml/include/ggml.h`
- `ggml/include/ggml-backend.h`
- `ggml/include/ggml-cpu.h`
- `ggml/include/ggml-alloc.h`
- `ggml/include/ggml-opt.h`

A source scan of the candidate `src/whisper.cpp` found 104 distinct `ggml_*` call names. All callable names in that scan had matching declarations in the five llama.cpp headers. The two unmatched tokens were not missing callable APIs: `ggml_type` is a type token and `ggml_backend_set_n_threads_fn` is a local function-pointer variable name.

This is a useful positive signal for the inspected translation unit, not a complete API compatibility proof. It does not cover every Whisper source file, conditional compilation branch, struct layout, enum/value compatibility, backend behavior, symbol export, or ABI.

## Required next proof

1. Add the candidate Whisper source at the exact pinned revision to a disposable native build harness, with the existing NEXA llama.cpp subdirectory added first.
2. Configure the Android arm64-v8a NDK toolchain with Whisper tests, examples, server, OpenMP, and optional accelerator backends disabled.
3. Build the Whisper library and a small JNI-facing compile/link probe against the reused GGML target.
4. Verify the final target graph contains exactly one GGML target and no duplicate GGML source build.
5. Run the same configure/build in CI on the PR head. Preserve the current Llama build and test jobs.
6. Only after that passes, add the JNI runtime. A successful native build still does not replace Android 16 device testing.

## Decision

The evidence now supports testing a shared-GGML build instead of immediately isolating/renaming Whisper's GGML target. Do not add JNI, remove Vosk/SpeechRecognizer, or publish a model manifest based on this source audit alone. The candidate Whisper revision remains a feasibility pin, not yet an adopted dependency.

## Follow-up implementation evidence — 2026-12-21

The later PR-head CI work added the Android arm64 Whisper/GGML shared-library build and a JNI-facing link probe. The successful CI run is recorded in the PR discussion/workflow evidence; it proves the configured native targets compile and link, not that a real model loads or transcribes audio on a phone.

The JNI adapter accepts the Whisper language codes `en`, `hi`, and `as`. The pinned upstream whisper.cpp language table includes Assamese as `as` (language ID 91), Hindi as `hi`, and English as `en`. This confirms that the language identifiers are recognized by the upstream tokenizer/runtime; it does **not** establish Assamese accuracy for any particular GGML model. Model training coverage, dialect/code-switch performance, and audio quality still require a selected model and real test utterances.

The native context initialization path is now protected by the same process-wide mutex used for transcription and destruction. This closes the native create-vs-inference/free synchronization gap in the JNI wrapper. The Java offline session remains an opt-in adapter and is not connected to `NexaWakeService`'s existing microphone callback. Do not describe offline recognition as integrated or enabled by default until that service wiring, model delivery/verification, routing, and Android 16 device tests are complete.

References:

- Upstream OpenAI Whisper tokenizer language map: https://github.com/openai/whisper/blob/main/whisper/tokenizer.py
- Upstream whisper.cpp language table: https://github.com/ggml-org/whisper.cpp/blob/master/src/whisper.cpp

