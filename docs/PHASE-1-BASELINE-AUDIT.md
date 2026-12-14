# NEXA AI — Phase 1 Baseline Audit

Date: 2026-12-14  
Working branch: `phase-1/security-remediation`  
Pull request: #26  
Production baseline: `1.0.9` / `10009`  
Release target: `1.1.0` / `10100`

## Scope and preservation rules

This phase records the current native Android baseline and the security boundary for Gemini integration. It does not authorize a production deployment or change the production version. Keep the existing application ID `ai.nexa.personal`, signing identity, installed-user data, and NEXA Orb implementation. Do not introduce Cloudflare R2, WebView, Capacitor, or mandatory paid dependencies.

## Repository inventory

The native Android source inventory includes Kotlin/Compose UI, Orb, Gemini REST/Live clients, routing and tool execution, encrypted preferences, local memory, wake-word/VAD/audio playback, foreground wake service, accessibility, notification listener, call session, floating bubble, and permission helpers. The Cloudflare gateway source is at `cloudflare/nexa-gemini-proxy/worker.js`.

Key source locations:
- Orb: `android-native/app/src/main/java/ai/nexa/personal/ui/Orb.kt`
- Native app entry: `android-native/app/src/main/java/ai/nexa/personal/ui/MainActivity.kt`
- Profile/key UI: `android-native/app/src/main/java/ai/nexa/personal/ui/NexaPanels.kt`
- Gemini REST: `android-native/app/src/main/java/ai/nexa/personal/ai/NexaAiClient.kt`
- Gemini Live: `android-native/app/src/main/java/ai/nexa/personal/ai/NexaLiveSession.kt`
- Key/preferences: `android-native/app/src/main/java/ai/nexa/personal/core/NexaPrefs.kt`
- Worker: `cloudflare/nexa-gemini-proxy/worker.js`

## Verified baseline facts

- Gradle source baseline remains `versionName = "1.0.9"`, `versionCode = 10009`.
- Application ID remains `ai.nexa.personal`.
- Existing Orb source is retained; this PR does not redesign or replace it.
- Gemini REST requests are routed to the NEXA Worker and send a user-entered key in the `x-nexa-gemini-key` HTTPS header, not in a URL query string.
- Gemini Live requests target the NEXA Worker WebSocket path.
- Profile UI contains Test Key, Save Key, remember/session-only, Show/Hide, and Clear Key actions.
- Key persistence uses EncryptedSharedPreferences when available. If encryption is unavailable, a remembered key is not written to the plaintext fallback preferences; it remains process-memory-only. Clear removes encrypted and legacy plaintext entries.
- Worker does not fall back to a shared `GEMINI_API_KEY` for unauthenticated/public requests. It currently requires a caller-supplied personal key.
- Worker rate limiting currently uses an isolate-local in-memory map. This is best-effort only and is not a durable/global abuse-control system.
- No R2 binding, bucket, or R2 storage dependency is introduced by this work.

## Fixes in this phase branch

1. Route Gemini REST and key self-test through the NEXA Worker.
2. Route Gemini Live WebSocket through the NEXA Worker.
3. Send the selected Live model in the initial Live setup envelope.
4. Remove the direct Google key diagnostic path from the Profile UI.
5. Make key persistence fail closed when encrypted storage is unavailable.
6. Add/retain explicit key test/save/show/hide/clear controls.
7. Add CI assertions for the NEXA Live gateway route and run Android debug + unsigned release compilation on pull requests.

## Open security and release gates

These are intentionally not represented as complete:

- The Worker is not verified as deployed from this branch.
- A platform-owned Gemini Worker Secret is not enabled for app traffic. Do not enable shared-secret fallback until real app/user authentication and durable quota controls exist; an open endpoint could expose the owner's Gemini quota to abuse.
- The current per-IP in-memory rate limiter is not durable across Worker isolates.
- Gemini Live proxy handshake and real audio round-trip need live integration testing against the deployed Worker.
- Physical Android 16 acceptance testing is still required (permissions, foreground-service lifecycle, wake, microphone, audio output, background delivery).
- The release keystore/certificate continuity must be checked against the installed production APK before any signed upgrade.
- The current PR CI build is not a signed production release.
- Offline conversational LLM/model packaging and full Offline/Online/Auto Hybrid parity remain later roadmap work; existing offline command routing is not equivalent to an offline LLM.

## Release decision

**Do not merge as a completed Phase 1 release and do not deploy production from this branch yet.** Keep production at `1.0.9 / 10009`. The final release target remains `1.1.0 / 10100`, after the security, device, signing, and integration gates above are evidenced.