# NEXA AI — Phase 1 Baseline Audit (v1.0.9)

Audit date: 2026-12-06  
Repository: https://github.com/PDFly-source/NEXA-AI  
Audited branch: `main`  
Audited commit: `ab8557eb01920ac77ba6c11c0234badcd53ecfaf`  
Android package: `ai.nexa.personal`

## 1. Owner-approved product and release constraints

- Current baseline is **v1.0.9 / versionCode 10009**. This is the current version, not the final target.
- Target production release after the ten implementation phases: **v1.1.0 / versionCode 10100**.
- Preserve the existing NEXA Orb implementation, animation, colour behaviour and state integration. Do not replace or redesign it as part of the platform work.
- Preserve application ID `ai.nexa.personal`, production signing certificate and app-private user data. Upgrade must remain in-place.
- Gemini API-key entry remains available inside the app (Add / Test / Update / Remove). The key must not be embedded in the APK or committed to source.
- Target architecture includes Offline First, Online First and Auto Hybrid.
- Cloudflare services may be used where justified; **Cloudflare R2 is explicitly prohibited**. Do not create R2 buckets, bindings, dependencies or storage paths.
- Google AI Studio / Gemini API is the selected online AI provider. Do not make Google Play Services or Google AI a mandatory dependency for offline operation.
- No paid service or billing activation is mandatory. Any usage-based service must be optional, quota-aware and fail safely to local operation.

## 2. Repository and current source baseline

- Repository visibility: public.
- Default branch: `main`.
- Latest main SHA at audit: `ab8557eb01920ac77ba6c11c0234badcd53ecfaf`.
- Latest main commit fixes OkHttp 4 DNS implementation in `NexaDns.kt`; it does not change product version.
- Android implementation is a pure native Kotlin + Jetpack Compose project under `android-native/`. The app build does not use a WebView, Capacitor or JavaScript bridge.
- Android Gradle configuration: AGP 8.7.3, Kotlin 2.0.21, Java 17, compileSdk 35, minSdk 24, targetSdk 35.
- App identity from Gradle: `ai.nexa.personal`, versionName `1.0.9`, versionCode `10009`.
- Existing key UI and native preference path are present. `NexaPrefs.geminiKey` is the current key source of truth.
- Existing Orb is implemented in `android-native/app/src/main/java/ai/nexa/personal/ui/Orb.kt` as the animated plasma sphere with accent bloom, gradient body, swirls, specular highlight, rotating state rings and audio-amplitude response.
- Existing Android components include `NexaWakeService`, Vosk wake-word support, `NexaAccessibilityService`, `NexaNotificationListener`, native tools and local memory.
- Existing offline command routing is not equivalent to a full offline conversational LLM. A local LLM runtime/model lifecycle remains a required future feature.

## 3. Latest production release — verified evidence

GitHub latest release API reports **v1.0.9**, published 2026-12-06.

Release page: https://github.com/PDFly-source/NEXA-AI/releases/tag/v1.0.9

Assets:
- Signed APK: https://github.com/PDFly-source/NEXA-AI/releases/download/v1.0.9/NEXA-1.0.9-release-signed.apk (48,372,215 bytes)
- AAB: https://github.com/PDFly-source/NEXA-AI/releases/download/v1.0.9/NEXA-1.0.9-release.aab (21,281,873 bytes)
- Verification report: https://github.com/PDFly-source/NEXA-AI/releases/download/v1.0.9/NEXA-1.0.9-signature-verification.txt

The verification artifact from workflow run `47657453517` was downloaded and inspected:
- Package: `ai.nexa.personal`
- versionName: `1.0.9`
- versionCode: `10009`
- minSdk: 24
- targetSdk: 35
- APK SHA-256: `91348085b5835872b9b9fcf412278de2fa19f33a3d13064415de6a58e4e6fdc6`
- APK Signature Scheme v2: verified true
- APK Signature Scheme v3: verified true
- Signer certificate SHA-256: `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de`
- zipalign: verification successful
- One signer; RSA 2048-bit certificate.

This matches the established production signing certificate fingerprint recorded in prior release verification. The v1.0.9 APK cryptographic checks are therefore **CI/artifact verified**. They are not proof of physical-device functional acceptance.

## 4. Latest CI and release workflow evidence

All runs below target latest main SHA `ab8557eb01920ac77ba6c11c0234badcd53ecfaf` unless noted.

- NEXA CI: run [47657040156](https://github.com/PDFly-source/NEXA-AI/actions/runs/47657040156) — completed SUCCESS. Native guards, package/version guard, state-machine/AEC guard, live speech wiring, wake engine dependency guard and Compose/no-bridge guard passed.
- Android debug APK: run [47657040090](https://github.com/PDFly-source/NEXA-AI/actions/runs/47657040090) — completed SUCCESS. Debug APK, unsigned release variant compilation, wake engine binary check and artifact upload passed.
- Signed release: run [47657453517](https://github.com/PDFly-source/NEXA-AI/actions/runs/47657453517) — completed SUCCESS. Keystore decode, signed APK/AAB build, APK signature verification, zipalign and verification artifact upload passed.
- A preceding Android APK run [47656633708](https://github.com/PDFly-source/NEXA-AI/actions/runs/47656633708) failed on parent commit `bff87fa`; the latest main commit has a succeeding Android build. Keep the failure in history; do not describe every recent run as green.

## 5. Findings and required remediation

### P1 — API key transport and server architecture

Current `NexaAiClient.kt` constructs Gemini REST URLs with the API key in the query string (`?key=$key`) and calls `generativelanguage.googleapis.com` directly from Android. This does not yet implement the owner-approved Cloudflare Worker proxy architecture.

Required design:
1. Keep the in-app API-key editor and connection test.
2. Store a user-supplied key encrypted on-device; transmit it only over HTTPS to an authenticated Worker request when needed.
3. Do not persist a user's personal key in Cloudflare D1/KV or logs by default.
4. Allow an optional Worker-managed default Gemini key stored only as a Worker Secret.
5. Ensure logs, analytics, error reports and URLs never contain API keys.
6. Support key rotation/removal and a safe no-key state.
7. Preserve local-only operation when the Worker or Gemini is unavailable.

### P1 — Encryption fallback can persist the Gemini key in plain preferences

Current `NexaPrefs.kt` catches encrypted-preferences initialization failure and falls back to a regular private SharedPreferences file. Since `geminiKey` uses this store, this fallback can persist a sensitive key without the intended encrypted-at-rest protection.

Required remediation:
- Fail closed for API-key persistence when encrypted storage is unavailable.
- Offer a session-only key option instead of writing the key to plain preferences.
- Keep non-sensitive preferences available if appropriate, without silently downgrading key storage.
- Add tests for encryption initialization failure, save, read, clear and migration behaviour.
- Do not delete existing user data or invalidate the production signing identity.

### P2 — Offline AI is currently incomplete

Vosk is used for wake-word recognition, and a deterministic local command router exists. These do not constitute an offline conversational LLM.

Required remediation:
- Add a provider-neutral local inference interface and a compatible on-device quantized model runtime.
- Add model manifest, license checks, download/resume, checksum verification, storage limits, install/remove and runtime memory handling.
- Make Offline First usable without Gemini, Cloudflare or network access.
- Benchmark memory, CPU, thermal load, storage and battery on the target Infinix Android 16 device before claiming support.

### P2 — Privacy review of notification and Android permissions

The notification listener stores up to 30 recent notification entries in process memory. Review collection minimization, package allow/deny controls, sensitive-notification filtering and explicit user-triggered read behaviour.

The manifest declares sensitive capabilities including call log, SMS, contacts, camera, package visibility, call and settings permissions. Map every permission to an implemented user-facing feature, remove unused permissions, and document why each retained permission is necessary. Never imply that a manifest permission alone means a feature is functional.

### P2 — Device verification is not established

Repository/release notes state that wake, bubble, tools, voice, permissions, battery behaviour and other runtime behaviour have not been fully verified on the owner's Infinix Android 16 device.

Create a physical-device acceptance matrix and mark each feature PASS / FAIL / NOT TESTED with evidence. CI, APK signing and static source guards must not be described as device testing.

### P2 — Documentation version drift

The current README begins by describing v1.0.7 as the published production release, while GitHub's latest release API and the verified signed workflow artifact establish v1.0.9 / 10009 as current. Synchronize README, HANDOVER, roadmap and release notes to v1.0.9 without changing the already published release.

## 6. Existing pull requests requiring reconciliation

At audit time the repository has multiple open PRs, including:
- #24 ROX → NEXA Option B package migration — draft, not mergeable; conflicts with preserving the existing package identity and must not be merged into this baseline.
- #23 Option A rebrand — draft, not mergeable; review scope and current relevance before any action.
- #20 Premium Voice Pack Pro — draft; its own description says neural inference runtime/model binaries and device tests are incomplete.
- #18 Capacitor native foundation — draft and based on an older hybrid architecture; the current app is pure native Kotlin/Compose. Do not merge blindly.
- #16 Profile & Memory / permission self-test — inspect for overlap with current native implementation.
- #13 and #6 PDF/DOCX import PRs — overlapping vault-import work; compare before considering consolidation.
- #10 Gemini model discovery — review against current key and Gemini model-selection implementation.
- #5 Gradle dependency resilience — review whether its workaround is still required.

No PR was merged as part of this audit. Do not merge stale branches without rebasing, reviewing changed files and running current checks.

## 7. Cloudflare architecture guardrails for later phases

Cloudflare is not yet established as the current backend in the audited native source. Future backend work may use Workers, D1, KV, Durable Objects, Queues, Workflows, Cron Triggers, Analytics Engine and optional AI Gateway where each has a clear need.

**R2 is prohibited.** Add a CI guard later to reject `r2_buckets`, R2 bucket creation/configuration and R2 SDK/storage dependencies. Do not store private user files in Cloudflare by default. Gemini credentials must be Worker Secrets, never committed to GitHub.

## 8. Phase 1 exit criteria

Phase 1 is not complete until:
- The current v1.0.9 / 10009 source, release, signing identity and workflows are documented.
- The P1 key-storage and key-transport design is implemented and covered by tests or explicitly tracked as a blocking security task before cloud integration.
- The README and handover docs reflect the actual v1.0.9 release.
- The existing Orb, package ID, signing identity and user-data compatibility are protected by regression guards.
- The target v1.1.0 / 10100 version policy is documented and enforced for the final release.
- A device acceptance checklist is ready; physical test results remain NOT TESTED until evidence is supplied.

## 9. Phase 1 status

**Baseline source, release metadata, signing artifact, and latest CI/release workflow runs: audited.**

**Not yet complete:** P1 key-storage/transport remediation, README/handover synchronization, regression guards, and physical-device acceptance. No production release or main-branch change was made during this audit.

Next action: complete the security design and documentation updates on this Phase 1 branch, then open a reviewable PR. Production v1.1.0 remains the final target after all ten phases and owner approval.
