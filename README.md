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

These are implemented as Android services and compiled into every APK. They are reachable
from the six toggles, from voice, and from the Device powers screen. They are **not yet
verified on a physical phone**: the last confirmed device result is the 0.3.0 compat install.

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

## Docs for the next maintainer

- [`docs/HANDOVER.md`](docs/HANDOVER.md): architecture, what is verified, gotchas, test recipes.
- [`docs/PRODUCTION-ROADMAP.md`](docs/PRODUCTION-ROADMAP.md): what is left before production.
- [`scripts/smoke/README.md`](scripts/smoke/README.md): one-command headless verification.

## Development

```sh
npm install
npm run dev
npm run build
npm run smoke:all    # both mount styles in headless Chrome, 75 assertions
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
- Complete and device-verify Android native voice assistant, wake-word foreground service, floating bubble, accessibility automation, call controls and notification actions. The current permission bridge/self-test is not proof that these services are complete.
- Native torch, brightness, volume, app launching and share intents.
- Local model runtime, biometric lock and signed production APK.
- Security, accessibility, performance and end-to-end device QA.

A successful web build is not proof that Android native features work. Each native feature requires real-device verification.


## Encrypted Knowledge Vault

The main branch includes a passphrase-protected local vault using PBKDF2-SHA-256 (310,000 iterations) and AES-256-GCM. Vault metadata and records are stored in IndexedDB; notes and TXT, Markdown, CSV and JSON imports are encrypted before persistence. The verifier and each record use independent random 96-bit nonces. Unlocking decrypts content in the browser; locking clears the in-memory key held by the React view. The passphrase is not recoverable. This is not biometric or hardware-backed storage, and clearing site data may permanently destroy the vault. PDF/DOCX text extraction and encrypted backup/restore are implemented; semantic/vector retrieval, OCR for scanned PDFs and independent security review remain future work.
