# NEXA Gemini Gateway — Phase 1

## Staging deployment (2026-12-14)
- Staging Worker: `nexa-gemini-proxy-staging`
- Staging endpoint: `https://nexa-gemini-proxy-staging.sbn50088.workers.dev`
- Created from the exact `cloudflare/nexa-gemini-proxy/worker.js` source on branch `phase-1/security-remediation` at commit `a59fe45f1e656f46bec93e0299b8f681b8283a51`.
- Cloudflare deployment ID: `ad6ea08e7d0545c08af865116df6e009`
- No provider secret is bound to staging. Requests require the owner's personal Gemini key in the `x-nexa-gemini-key` header.
- The PR branch Android BuildConfig now targets staging, not the legacy production Worker.

## Legacy production Worker
- Worker: `nexa-gemini-proxy`
- Endpoint: `https://nexa-gemini-proxy.sbn50088.workers.dev`
- Existing deployment remains untouched. Its deployed source predates the personal-key-only branch architecture; do not treat it as verified for the new Android client.
- Existing `NEXA_GATEWAY_TOKEN` binding was observed by metadata only. Secret values were not read.
- Do not add a Gemini provider secret to this public gateway or enable shared-secret fallback.

## Client behavior on this branch
- REST generation requests use the NEXA gateway path `/api/v1beta/models/{model}:generateContent` with `x-nexa-gemini-key`.
- Gemini Live WebSocket sessions use `/api/live/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent` and the same personal-key header.
- Non-secret model metadata is read from `/api/config`.
- Personal Gemini key entry remains in profile settings. Persistence uses encrypted preferences when available and process-memory-only otherwise; no plaintext fallback.
- The key is not placed in a URL query parameter or sent directly from the Android client to Google.

## Verification status
- GitHub Actions for head `a59fe45f1e656f46bec93e0299b8f681b8283a51`: Android debug APK and unsigned release compilation passed; NEXA CI native guards passed.
- Staging Worker upload succeeded and Cloudflare returned deployment ID above.
- Live HTTP health/config, Gemini REST self-test/function-calling, and Live WebSocket/audio end-to-end requests still require runtime verification from a client network. A successful upload is not proof those flows work.
- Physical Android 16 acceptance and signed APK signer continuity remain pending.

## Security limits
- The current Worker requires a user-provided personal Gemini key and does not use a shared provider secret.
- Its per-IP limiter is in-memory and isolate-local. It is best-effort, not durable global abuse prevention or a quota/spend control.
- Do not expose a platform-owned provider key through an unauthenticated public endpoint. A server-managed key requires real user/device authentication, durable rate/quota controls and abuse monitoring first.

## Release gate
1. Verify staging `/health` and `/api/config` responses from an external client.
2. Verify REST `/api/self-test`, generation and function-calling with the owner's personal key.
3. Verify Live WebSocket handshake, setup, audio input/output, interruption and reconnect.
4. Run the Android app on a physical Android 16 device and record permission/background/network behavior.
5. Verify signed APK package `ai.nexa.personal`, version, signer continuity, alignment and absence of embedded Gemini credentials.
6. Keep production v1.0.9 / versionCode 10009 unchanged until all gates pass and release is explicitly approved. Final target remains v1.1.0 / versionCode 10100.

No R2, paid mandatory service, or Google-framework dependency is introduced by this staging step.
