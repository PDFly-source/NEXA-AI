**Current signed release:** v0.9.1 (versionCode 901) - https://github.com/PDFly-source/NEXA-AI/releases/tag/v0.9.1

## Live voice model

`AI connections` exposes a `Live voice model` field (default `gemini-3.8-live`). The value is
mirrored to Android preferences and used by the cold-background wake service, so a Gemini Live
model retirement is a settings change, not an APK rebuild. The active Gemini key is mirrored to
the phone as soon as it is saved; `Remember my API key on this device` only controls whether the
browser keeps its own copy.

## Current release — 2026-12-05

**v0.8.0**, Android versionCode **800**, source commit `6ff49f227e20f94f35ce94524081121ddb116e86` (`6ff49f2`). Signed APK and AAB built in [release workflow #21](https://github.com/PDFly-source/NEXA-AI/actions/runs/47490434049). APK: `ai.nexa.personal`, minSdk 24, targetSdk 35, **43,169,855 bytes**, SHA-256 `6c4f08e9f5fb7eaf53cc355af8eefeb7b58329926c4c267c5833a994e59fd633`. Signature v2 and v3 verified, one RSA-2048 signer, zipalign verification successful, and the **same certificate** as 0.4.0 and 0.7.0 (SHA-256 `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de`), so upgrade installs continue to work.

Download the signed artifacts from the run's **Artifacts** section (GitHub sign-in required): `NEXA-AI-release-apk` (id `15919744794`, 17.33 MB), `NEXA-AI-release-aab` (id `15920506352`, 17.05 MB), `NEXA-AI-apk-verification` (id `15919954056`). Artifacts expire 90 days after the run.

0.8.0 adds 23 features on top of 0.7.0: voice routines, expense ledger, JSON backup and restore, the banking/OTP privacy shield, persona, notes and tasks by voice, screen answers, camera vision, translator, orb gestures, NEXA Halo, voice cleanup, multi-provider AI, notification digest, proactive alerts, agent missions, call follow-up, driving mode, home-screen widget and shortcut, voice reply, document Q&A and the default-assistant role. What each one does is listed in [docs/COMMANDS.md](docs/COMMANDS.md) and the status table in [docs/PRODUCTION-ROADMAP.md](docs/PRODUCTION-ROADMAP.md).

Voice Pack v3: [ZIP download](https://github.com/PDFly-source/NEXA-AI/releases/download/voicepack-v3/nexa-voicepack-v3.zip), 111 lines / 444 clips, English + Hindi, male + female; fixed-line coverage 65%. Free-form speech still uses device TTS; Assamese neural voice is not shipped. Vosk “Hey NEXA” is implemented with an English model but still needs physical-device verification.

**Device status:** the owner confirmed v0.7.0 physical Android 16 fresh install, first launch and in-place upgrade on 2026-12-04. That confirmation does **not** cover v0.8.0. Install/upgrade and all new v0.8.0 native features still require separate Android 16 validation.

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

These capabilities have source implementations and are packaged into the Android app where noted, but implementation and CI compilation are not proof of runtime behaviour. The owner's latest confirmed physical result is v0.7.0 fresh install / first launch / upgrade on Android 16; v0.8.0 native feature behaviour remains pending device validation.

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

- v0.8.0 release #21 is signed and artifact-verified; APK/AAB are available from the workflow.
- CI #182 and GitHub Pages #102 passed for source commit `6ff49f2`.
- The owner's Android 16 install / first-launch / upgrade confirmation applies to v0.7.0 only. v0.8.0 device testing is pending.
- Seven PRs were open at the latest audit: #20 Premium Voice Pack Pro (draft), #18 native Android foundation (draft), #16 Profile & Memory, #13 PDF/DOCX vault import, #10 Gemini model discovery, #6 PDF/DOCX encrypted vault import, and #5 Gradle dependency resolution. Recheck GitHub before merging; do not assume these remain open.
- The smoke suite currently reports 112 assertions across both mount styles. The native bridge is stubbed in browser smoke tests; this is not physical Android evidence.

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
