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
