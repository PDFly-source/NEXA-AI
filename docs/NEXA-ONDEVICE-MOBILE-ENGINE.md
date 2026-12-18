# NEXA On-Device Mobile Engine

Status: implementation contract and integration plan. This document does not claim native inference is already shipped.

## Goal
Run an open-weight model inside the NEXA Android process, including airplane mode, without an Ollama daemon, desktop, LAN host, API key, account, or paid service. Keep the current Ollama connector as an optional remote-host mode.

## Runtime decision
### Primary: llama.cpp Android/JNI with GGUF
Use a pinned, reviewed llama.cpp Android/JNI integration. Build native libraries for arm64-v8a with Android NDK and runtime CPU feature detection; use ARM KleidiAI where supported and retain a portable CPU path. Do not use host-native CPU flags for Android cross-compilation.

GGUF is the preferred initial format because it supports mobile quantized community models and matches the existing GGUF verifier. The runtime executes in-process, supports token streaming and cancellation, and does not require Ollama.

### Optional experiment: LiteRT-LM
Evaluate LiteRT-LM as a separate backend after GGUF is stable. It uses .litertlm files and a Kotlin API; it is not a drop-in GGUF or Ollama runtime. Do not relabel or silently convert model files.

## Architecture
Chat and Live Voice -> explicit NexaModelRouter (Local / Ollama Host / Remote) -> NexaLocalModelRuntime -> NexaLlamaCppRuntime (Kotlin/JNI) -> llama.cpp -> GGUF in app-private storage.
Optional remote path: NexaOllamaClient -> owner-configured Ollama host (network required).

Local mode must never call Ollama, Gemini, or any remote inference endpoint. If no local model is installed, show an install/select-model action and a clear error. Never silently fall back.

## Required implementation slices
1. Native build: pin upstream llama.cpp commit; add CMake + NDK arm64-v8a build; package JNI libraries; include license notices; verify ABI and exported symbols.
2. JNI bridge: safe model/context handles; load/unload on Dispatchers.IO; UTF-8 token streaming; prompt cancellation; prevent double-close and concurrent generation.
3. Trusted model catalogue: publisher, license, HTTPS source, exact byte size, SHA-256, quantization, context length, minimum and recommended RAM. Never trust model-generated metadata.
4. Downloader: explicit owner action, resumable HTTPS, bounded storage, temporary partial file, checksum and GGUF verification, atomic activation and safe uninstall. Never auto-download multi-GB weights.
5. Device-aware selection: inspect ABI and available memory; recommend a small quantized model first; allow owner choice; warn that Android can kill or throttle large models.
6. Chat integration: use existing protected system prompt and local memory policy; bound context/output; preserve PKD identity after configurable prompts; redact secrets.
7. Voice integration: stream safe partial output to TTS; stop generation on interruption; serialize microphone/TTS/model lifecycle; require physical-device testing.
8. Tool safety: model output is only a proposal. Parse a constrained schema, validate allowlisted tools, require owner confirmation for consequential actions, and audit actions.
9. QA: unit tests, native smoke test, corrupt-model rejection, cancellation, repeated load/unload, low-memory behavior, airplane-mode chat, thermal soak and Android 16 benchmarks.

## Mobile performance and UX
- Start evaluation with a 1B-3B instruct model in mobile quantization; choose the default only after benchmarking the owner's actual phone.
- Never read a multi-GB model into a byte array; use file-backed/native mmap where supported.
- Keep inference off the main thread. Show model loading and measured first-token latency.
- Show model size, quantization, context, memory estimate, backend and storage use.
- Provide Stop, Unload, Delete Model and Clear Local Chat controls.
- On memory pressure, stop safely and unload; never corrupt model files.
- Claim GPU/NPU acceleration only after that backend initializes successfully.

## Security and privacy
- Local mode must work with network access denied.
- Use app-private storage; request no broad storage permission.
- Model files remain untrusted until metadata, size, GGUF header and SHA-256 pass.
- Never execute shell commands or native code supplied by a model.
- Keep prompts, memory and output on-device in Local mode; no telemetry by default.
- Review model licenses and usage terms before catalogue inclusion.

## Acceptance gates
- Owner can download/import, verify, load, select and delete a model from Android UI.
- Real in-process inference succeeds with Wi-Fi and mobile data disabled.
- Streaming emits incremental tokens; Stop interrupts generation promptly.
- Repeated load/unload/reload works without stale JNI handles or crashes.
- Memory, CPU, thermal behavior and tokens/second are measured on the owner's Android 16 phone.
- PKD identity and NEXA policy are present in local prompts; prompt injection cannot override identity or tool permissions.
- Instrumentation/network tests prove Local mode makes zero outbound inference requests.
- CI builds the debug APK with required ABI libraries. Signing and physical-device QA remain separate release gates.

## Explicit boundaries
Ollama is a model-serving process; its server API is not an embedded Android inference runtime. Keep the existing Ollama connector for a separately running host.
A future local HTTP compatibility facade must bind to loopback by default and must not expose an unauthenticated LAN server.
No production version bump, signing-secret change, merge, release or deployment is authorized by this work.