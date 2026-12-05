**Current signed release:** v0.9.1 (versionCode 901) - https://github.com/PDFly-source/NEXA-AI/releases/tag/v0.9.1

## Live voice model

`AI connections` exposes a `Live voice model` field (default `gemini-3.8-live`). The value is
mirrored to Android preferences and used by the cold-background wake service, so a Gemini Live
model retirement is a settings change, not an APK rebuild. The active Gemini key is mirrored to
the phone as soon as it is saved; `Remember my API key on this device` only controls whether the
browser keeps its own copy.

## Current release — 2026-12-05

**v0.9.1**, Android versionCode **901**, source commit `5bb1bc963b56fd26d5e2a5cd3983ffa7bd0a3470` (`5bb1bc9`). Signed APK and AAB published in [release v0.9.1](https://github.com/PDFly-source/NEXA-AI/releases/tag/v0.9.1); [release workflow](https://github.com/PDFly-source/NEXA-AI/actions/runs/47497099816) completed successfully. Package `ai.nexa.personal`, minSdk 24, targetSdk 35. APK size **43,606,501 bytes**, SHA-256 `03a789b6e98b40f41f67d42f7898aadc4f86fd4b0f1b4755454f89997f9230df`. Signature v2 and v3 verified, zipalign passed, and the existing production certificate is unchanged (SHA-256 `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de`).

Release workflow artifacts (90-day retention; available until 2027-03-05):
- APK `NEXA-AI-release-apk` — artifact ID `15922794222`
- AAB `NEXA-AI-release-aab` — artifact ID `15922524338`
- Verification `NEXA-AI-apk-verification` — artifact ID `15922808841`

The v0.9.1 changes add the Gemini Live model selector/fallback chain, native mirroring of the active Gemini key, and echo-aware barge-in. These are source-implemented and CI/build-verified, **not yet physically verified** on the Android 16 Infinix. The AAB is built but is not published to Google Play.

Voice Pack v3 remains 111 lines / 444 clips (English + Hindi, male + female; about 65% fixed-line coverage). Free-form speech still uses device TTS; **Assamese neural TTS is not shipped**.
---

# NEXA AI

Privacy-first personal AI assistant for Web, PWA and Android.

## Product principles

- Local-first workspace data with explicit controls.
- Optional Gemini connection using the user's own Google AI Studio API key.
- No mandatory paid billing, ads, analytics, or app-owned chat backend.
- Screen and camera input require a user-initiated action.
- Native Android powers are never represented as active before the relevant service and permission flow exists.

## Current web capabilities

- Local chat, notes and task workspace.
- Optional Gemini text generation.
- Multi-agent Mission Studio (planner, researcher, analyst, critic, synthesizer) using user-provided context.
- Declarative workflow engine with registered handlers and explicit approval gates.
- Appearance preferences: dark/light/system and accent palette.
- Assamese, Hindi, English and Hinglish speech-recognition preference; device speech synthesis preview and optional spoken assistant replies.
- User-selected image analysis through Gemini vision.
- One-time user-initiated screen share and screen description through Gemini.

## Android native capability status

These capabilities have source implementations and are packaged into the Android app where noted, but implementation and CI compilation are not proof of runtime behaviour. The owner's latest confirmed physical result remains v0.7.0 fresh install / first launch / upgrade on Android 16. v0.9.1 install/upgrade and native feature behaviour remain pending device validation.

| Capability | Class | Device evidence |
| --- | --- | --- |
| Background Hey NEXA wake phrase and floating bubble | `NexaVoiceService` | pending |
| Accessibility screen reading and tap/type/scroll | `NexaAccessibilityService` | pending |
| Notification listener and media controls | `NexaNotificationListener` | pending |
| Call announcement (no automatic answer or end) | `NexaCallScreeningService` | pending |
| Native torch, volume, ringer and battery | `NexaBridge` / `NexaNativePlugin` | pending |
| Native speech recognition and TTS | `NexaNativePlugin`, `NexaBridge` | pending |

Every toggle is gated by its real permission: the switch only stays on when the service is
actually connected. No always-on microphone or hidden screen capture is used, and audio never
leaves the device. See `docs/HANDOVER.md` section 15 for what is verified and what is not.

## Privacy notes

- Gemini requests send the prompt and any selected image/screen frame to Google using the user's API key.
- The app does not operate a chat backend. Workspace and mission data are stored in browser storage on this device.
- The Gemini key is session-only by default. If the user explicitly enables Remember on this device, it is encrypted with AES-256-GCM and stored in IndexedDB; the user can clear it from settings.
- Ordinary workspace preferences and some profile fields use browser storage and are not encrypted. The Knowledge Vault and opt-in remembered Gemini key use separate encryption flows. Do not treat browser storage as a hardware-backed secure enclave.
- The app does not include ad or analytics scripts.

## Current validation boundary — 2026-12-05

- v0.9.1 release is signed and published. [Release workflow #47497099816](https://github.com/PDFly-source/NEXA-AI/actions/runs/47497099816) completed all signing, APK/AAB build, signature verification and artifact upload steps successfully.
- Source commit `5bb1bc9`: GitHub CI, Pages deploy and Android APK build all completed successfully (runs `47496339296`, `47496339282`, `47496339273`).
- APK SHA-256: `03a789b6e98b40f41f67d42f7898aadc4f86fd4b0f1b4755454f89997f9230df`; production signing certificate unchanged.
- The owner's Android 16 install / first-launch / upgrade confirmation applies to v0.7.0 only. v0.9.1 fresh install, upgrade from v0.8.0 and native feature tests are pending.
- Seven PRs remain open at this audit: #20 Premium Voice Pack Pro (draft), #18 native Android foundation (draft), #16 Profile & Memory, #13 PDF/DOCX vault import, #10 Gemini model discovery, #6 PDF/DOCX encrypted vault import, and #5 Gradle dependency resolution. PRs #13 and #6 overlap; reconcile before merging.
- Smoke suite: 112 assertions across both mount styles. The native bridge is stubbed in browser smoke tests; this is not physical Android evidence.
- v0.9.1 device gates: cold-background wake and command capture, offline wake, Gemini Live negotiated model, key sync, echo-canceller attachment/barge-in, bubble controls, battery/background reliability, and upgrade/splash on the Infinix Android 16 device.

## Docs for the next maintainer

- [`docs/HANDOVER.md`](docs/HANDOVER.md): architecture, what is verified, gotchas, test recipes.
- [`docs/PRODUCTION-ROADMAP.md`](docs/PRODUCTION-ROADMAP.md): what is left before production.
- [`scripts/smoke/README.md`](scripts/smoke/README.md): one-command headless verification.

## Development

```sh
npm install
npm run dev
npm run build
npm run smoke:all    # both mount styles in headless Chrome, 112 assertions
```

## Android packaging

The APK is built in CI (`.github/workflows/android-apk.yml`): it builds the web app,
generates the Capacitor project, installs the native bridge
(`scripts/apply-android-native.mjs`), and uploads `NEXA-AI-debug-apk`.

Locally:

```sh
npm run build
npx cap add android
npx cap sync android
node scripts/apply-android-native.mjs
npx cap open android
```

The build must stay path-agnostic (`base: "./"`): Pages serves it under `/NEXA-AI/`, the
APK serves it from `https://localhost/`.

Release signing must use GitHub Actions secrets. Never commit keystores, API keys, or signing passwords.

## Deployment

GitHub Actions publishes `dist/` to GitHub Pages from `main`. Configure Pages to use GitHub Actions.

## Roadmap still requiring implementation and verification

- True semantic/vector knowledge retrieval (current local retrieval is relevance-ranked keyword search), OCR for scanned PDFs, and independent security review of encrypted backup/restore.
- Verifiable web research with citations and source provenance.
- Persistent mission queue, retries, budgets, cancellation UI and robust provider timeouts.
- Device-verify v0.8.0 Android native voice assistant, wake-word foreground service, floating bubble, accessibility automation, call follow-up, widget/shortcut and notification actions; implementation is not device acceptance. The current permission bridge/self-test is not proof that these services are complete.
- Native torch, brightness, volume, app launching and share intents.
- Local model runtime, biometric lock and signed production APK.
- Security, accessibility, performance and end-to-end device QA.

A successful web build is not proof that Android native features work. Each native feature requires real-device verification.


## Encrypted Knowledge Vault

The main branch includes a passphrase-protected local vault using PBKDF2-SHA-256 (310,000 iterations) and AES-256-GCM. Vault metadata and records are stored in IndexedDB; notes and TXT, Markdown, CSV and JSON imports are encrypted before persistence. The verifier and each record use independent random 96-bit nonces. Unlocking decrypts content in the browser; locking clears the in-memory key held by the React view. The passphrase is not recoverable. This is not biometric or hardware-backed storage, and clearing site data may permanently destroy the vault. PDF/DOCX text extraction and encrypted backup/restore are implemented; semantic/vector retrieval, OCR for scanned PDFs and independent security review remain future work.
