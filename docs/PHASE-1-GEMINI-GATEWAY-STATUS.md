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


## Latest verification update (2026-12-15)
- Latest PR head: `f971108b4b987d4411b92b4db39dbbac954b3c92`.
- NEXA native-guards workflow run `49462373579`: **success**. This includes staging public health/config checks, unauthenticated REST self-test/generation and Live WebSocket rejection, plus source guards for preserving the Live WebSocket handshake and stripping the app-specific key header upstream.
- Android workflow run `49462373585`: **success**. Debug APK built, unsigned Release variant compiled, package/version facts reported, Vosk/JNA native libraries verified inside the APK, and artifact uploaded.
- Debug APK artifact: `NEXA-AI-debug-apk`, artifact ID `16843881028`, expires 2027-01-14. SHA-256 of uploaded artifact archive: `c1f9852e8e287fc19551dfcb4c9594f33e07dcfbfd62673d4b4c76b15518d582`.
- Build facts: package `ai.nexa.personal`, versionName `1.0.9`, versionCode `10009`, target SDK 35. The build emits existing Android deprecation warnings in vibration/audio routing APIs; they did not fail compilation.
- The workflow produces a **debug-signed APK**, not the final owner-signed release APK. The Release variant was compile-checked unsigned only. Do not describe this artifact as a signed production release.

## Remaining release blockers (reconfirmed)
- Authenticated Gemini REST generation, self-test and function-calling need the owner's personal Gemini key and a real request.
- Authenticated Gemini Live WebSocket setup/audio input/output/interruption/reconnect need a real session with the owner's personal key. CI currently verifies only the public health/config and no-key rejection paths plus source-level handshake/header guards.
- Physical Android 16 acceptance is not evidenced by GitHub CI.
- Owner release signing, signer continuity, final APK alignment/signature checks and secret scan of the release artifact are not yet evidenced.
- Production v1.0.9 / 10009 remains unchanged; final v1.1.0 / 10100 release remains blocked pending the gates above.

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


## Latest continuation verification (2026-12-15, 15:14 UTC)
- PR head: `0a33c29502dc4d81e92ed423cae9aee9681b020e`.
- NEXA CI run `49517926172`: **success**. Native guards, package/version identity, state machine/call/audio checks, Live gateway source guards, staging health/config and unauthenticated REST/Live rejection all passed.
- Android build run `49517926175`: **success**. Java/Gradle setup, Debug APK build, unsigned Release variant compilation, build facts, Vosk/JNA binary checks and artifact upload all passed.
- Debug artifact: `NEXA-AI-debug-apk`, artifact ID `16867388263`, archive size 24,198,413 bytes, SHA-256 `739b2c7ff6a290a82ab2abcd393eda5e54f53524fcc897b1ce9736f9d28d9255`, expires 2027-01-14.
- This is a **debug-signed** APK. The Release variant was compiled without the owner keystore. No owner-signed release artifact or signer-continuity result is produced by this workflow.
- Source version remains `1.0.9 / 10009`; production remains unchanged.

## Security review notes (code-level, not a penetration test)
- The Android REST and Live clients send the personal key in the HTTPS `x-nexa-gemini-key` header; the Worker removes that header before forwarding and supplies Google's `x-goog-api-key` upstream. The key is not placed in the request URL.
- The Worker accepts only bounded personal-key header values, limits REST body size to 1 MiB, restricts REST model IDs to an allowlist, and returns no-store response headers.
- The staging Worker has no configured provider secret and does not use a shared-key fallback. Public health/config are intentionally non-secret; authenticated calls reject missing personal keys.
- Rate limiting is only an isolate-local in-memory per-IP counter. It is not durable, global, identity-based, or a spend/quota guarantee. Treat it as best-effort only.
- The current CI checks prove selected source invariants and unauthenticated rejection behavior. They do not prove provider authentication, function-call execution, Live audio round-trip, resistance to distributed abuse, or runtime Android behavior.

## Current exact remaining gates
1. Owner runs Test Key and Gemini REST generation/function calling with their own key on the installed app; never send the key to an agent or commit it.
2. Owner runs a real Gemini Live session and verifies audio input/output, interruption, reconnect and tool responses.
3. Physical Android 16 acceptance: install/upgrade behavior, microphone/notification/overlay permissions, foreground service, wake, background and network recovery.
4. Build an owner-signed release candidate with the existing keystore; verify package/version, zip alignment, v1/v2/v3 signatures, signer certificate continuity against the installed production app, and scan the final APK for embedded credentials.
5. Only after all gates pass and explicit release approval, consider v1.1.0 / 10100. Do not merge or deploy production as complete before then.


## Staging security sync — 2026-12-17

The isolated staging Worker `nexa-gemini-proxy-staging` was updated from the reviewed branch source after CI detected that staging still exposed the old public `providerSecretConfigured` health field.

- Source: `cloudflare/nexa-gemini-proxy/worker.js` at `bb4dd99dbe51e1394ad0c10627885faf7889e1b0`.
- Staging deployment ID: `5617eb352b6542e9806f697fb05f9380`.
- Compatibility date preserved: `2026-12-06`.
- Existing staging script settings were read first: no bindings were configured; no secrets were changed or added.
- Production Worker `nexa-gemini-proxy` was not modified.
- Staging health no longer reveals whether a provider secret is configured.
- REST request body cap now counts streamed bytes and cancels the request once it exceeds 1 MiB, including requests without a trustworthy Content-Length header.

The CI staging smoke test must pass against this deployment before this change is considered verified. This deployment is staging-only and is not a production release.
