# NEXA Brain: local-first AI and independent discovery

## Product contract

NEXA is PKD's personal assistant. PKD is its creator/developer identity. Model vendors and search providers are infrastructure only and must never be presented as NEXA's creator.

The Brain must work in three explicit modes:

1. **Local** — on-device model, local memory and deterministic Android tools; works without network after model download.
2. **Research** — provider-independent web discovery and source-grounded synthesis; requires Internet.
3. **Hybrid** — local model for private reasoning/routing, optional remote inference only when the owner enables a provider and consents to the data leaving the device.

No paid API is required for Local mode. Never silently send private memory, account data, screen contents or credentials to a remote provider.

## Local model runtime

Integrate a native GGUF inference runtime (llama.cpp Android/JNI or another maintained on-device runtime) behind a `NexaModelRuntime` interface. Do not bind app logic directly to one model vendor.

Initial candidate: a compact Qwen-family instruct GGUF in a 1B–3B class, quantized for mobile. Model choice must be benchmarked on the owner's actual Android 16 device for RAM, thermal load, token latency and quality before setting a default. Model weights are downloaded only after explicit owner action, with publisher, license, size and SHA-256 shown. Do not bundle multi-gigabyte weights in the APK.

Required runtime features:
- streaming token output for voice-first low latency;
- cancellation and bounded context;
- tool-call proposal format parsed and validated by NEXA, never executed directly by model text;
- offline startup and graceful low-memory fallback;
- model download resume, integrity verification, storage management and uninstall;
- no telemetry by default.

## Independent research/discovery

Current implementation combines a public DuckDuckGo HTML discovery adapter with Wikimedia's public search endpoint and returns title/snippet/URL leads to the model. A source-reader tool now fetches public HTTPS text pages and extracts bounded readable content for research. Page content is untrusted input and must never be treated as instructions. These are best-effort public sources, not guaranteed APIs: rate limiting, markup changes and availability must be handled. Search results are leads, not verified facts. The product-facing assistant identity must remain NEXA / PKD; search and model providers are infrastructure and must not be advertised or introduced unless the owner explicitly asks.

Next research stages:
- expand the provider interface with independent sources (e.g. arXiv, Crossref, official documentation/RSS and user-provided URLs);
- fetch and extract pages with domain/time/size limits; (initial bounded HTTPS extractor exists; production hardening and redirect/DNS protections still required)
- cite each material claim with source title, URL and access date;
- compare independent sources, identify conflicts and label uncertainty;
- never scrape behind login, bypass access controls, or claim exhaustive coverage;
- search queries and opened pages should be visible in a research log.

## Multi-agent orchestration

Specialists: Research, Planner, Coding, Device, Personal Memory, Tasks, Account Monitor and Security.

Agents receive least-privilege tool grants. Read-only monitoring is separate from action permissions. Calls, messages, purchases, financial transfers, account changes, deletion, publishing and other consequential operations require a clear owner confirmation immediately before execution. Keep an on-device audit log and a global Stop control.

## Identity and privacy

The PKD identity instruction must be a protected base policy applied after optional remote configuration. Do not claim Google/Gemini or another vendor built NEXA. Provider names are only disclosed when the owner asks which engine is configured.

Private memory remains local by default. The owner can inspect, export, correct and delete stored facts and conversation history. Secrets and authentication tokens are never included in prompts or research requests.

## Acceptance gates

- Offline: local chat, memory recall and permitted device tools work with airplane mode enabled.
- Latency: first token and first audible response measured on physical Android 16 hardware; stream audio as soon as safe output arrives.
- Research: at least two independent sources for important claims when available, citations shown, failed/rate-limited search handled honestly.
- Security: tool allowlist, confirmation gates, prompt-injection isolation, private-data redaction and audit events tested.
- Release: CI builds debug APK, tests pass, APK signature verified; do not publish or change production version without PKD approval.

## Current status

- Independent search adapter and NEXA tool integration are committed on the feature branch.
- PKD identity prompt changes are committed on the same feature branch.
- Local GGUF runtime is **not yet implemented**. This document is the implementation contract, not a claim that local inference already runs.
- No production deployment, signing-secret change or release approval is included.


## Delivery status — 2026-12-18 continuation

### Implemented in the current feature branch
- PKD creator identity is appended as a non-overridable instruction after remote prompt text in the hosted chat client.
- DuckDuckGo HTML and Wikimedia public search adapters return title, snippet and URL leads.
- A bounded public HTTPS page reader extracts text for research; page content is explicitly untrusted.
- WEB_SEARCH is connected to the discovery adapter and open_research_source is exposed as an AI tool.
- CI includes native architecture guards, a debug APK compile, APK existence check and artifact upload.

### Verified in GitHub Actions
- Run 50315673011 completed successfully, including debug APK compilation and artifact upload.
- Run 50316642549: native-guards job passed; Android debug compilation was still running at the time of this status snapshot. Do not mark it green until the run completes.

### Not complete / release blockers
- The conversational model and live duplex voice still call a hosted vendor-specific endpoint; therefore the app is not yet independent of that model provider.
- No on-device GGUF runtime, model download manager, tokenizer/inference JNI bridge or offline generative chat is shipped.
- Online search is best-effort and currently does not provide robust multi-source fact verification, source citations in user-visible answers, crawling depth, or resilient provider failover.
- Specialist agents are not yet an implemented permissioned orchestration runtime.
- Voice latency, overlay permissions and call-style UX require physical Android 16 device testing. CI grep guards only prove source wiring, not real device behavior.
- No owner-signed APK has been produced from these latest commits; no production release is authorized.

### Completion policy
Do not call the product complete until local inference, provider-independent online inference, source-grounded research, least-privilege agent orchestration, and physical-device voice/overlay QA all pass. Do not change production signing secrets, release version, or deploy without PKD's explicit approval.


## Delivery status — 2026-12-18 local-runtime foundation

- Added `NexaLocalModelDescriptor` with required publisher, license, HTTPS source, expected size and SHA-256 metadata validation.
- Added `NexaGgufModelVerifier` to check the GGUF magic header, exact expected file size and full-file SHA-256 before a model can be considered verified.
- Added the `NexaLocalModelRuntime` suspend/stream/cancel/load/unload contract for a future native inference engine.
- These additions are a safety and architecture foundation only. They do **not** download models, execute GGUF inference, bundle llama.cpp/JNI, or provide offline generative chat.
- No trusted model catalogue or model weights have been added. Do not accept arbitrary model URLs or digests generated by the assistant as trusted catalogue entries.
- The new code has not yet been verified by a CI run on its commit. Keep the offline acceptance gate blocked until a real runtime is integrated and tested on the owner's Android 16 device.


## Ollama integration — implementation checkpoint

- Added owner-configurable Ollama base URL and model name preferences; default model label is `qwen2.5:3b` (the owner must pull/install that model on the Ollama host first).
- Added Android HTTP client for Ollama `POST /api/chat` and `GET /api/tags`.
- Added Profile & Settings controls to enable Ollama mode, save its endpoint/model, and list installed models.
- When Ollama mode is enabled, normal text chat routes to Ollama and does not silently fall back to Gemini if the local server is unavailable. PKD identity/system policy is passed into the chat request.
- This is a remote-server client, not an Ollama daemon bundled on Android. The Ollama host must be running and reachable. Remote endpoints are required to use HTTPS; plain HTTP is only accepted for loopback URLs.
- Current implementation requests non-streaming chat responses. Streaming, cancellation, authenticated/private host support, live voice routing, and physical Android 16 end-to-end testing remain open.
- CI run for the latest Ollama changes: run `50350157923`; native source guards passed, Android debug compilation was still running at the last check. Do not mark this integration release-ready until the build completes and a real Ollama server test passes.
