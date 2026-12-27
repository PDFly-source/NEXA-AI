# NEXA ONE

**Local-First Native Android Personal AI Assistant**  
`ai.nexa.personal` · Android 16 (API 36) · Kotlin + Jetpack Compose · Cloudflare Workers + D1

> **Created by PKD • NEXA Developer**

---

## 1. Overview & Vision

NEXA ONE is a privacy-focused, local-first native Android personal AI assistant engineered in Kotlin and Jetpack Compose with **zero WebView** and **zero JavaScript bridge**. Personal data, reminders, memories, and the **Type to NEXA** local glass chat operate on-device first, while optional authenticated account sync uses a single canonical Cloudflare Worker (`nexa-push-reminder`) and Cloudflare D1 (`nexa-one-db`).

## 2. Current Implementation Status Summary

| Feature Area | Status | Notes |
| --- | --- | --- |
| Native Kotlin + Jetpack Compose UI (API 36) | **Implemented** | Zero WebView / JS bridge |
| SQLCipher + Room Encrypted Local Memory | **Implemented** | Keystore-backed local encryption |
| 56-Plugin Control Center (`NexaPluginRegistry`) | **Implemented** | Dynamic registry, permission & confirmation gates |
| Reminder & Alarm Engine (Native `AlarmManager`) | **Implemented** | 12-hour AM/PM, repeat rules, IANA timezone, offline Test Reminder/Alarm |
| 3D Glassmorphism Avatar Studio (34 Characters) | **Implemented** | 34 bundled offline WebP assets (`500.9 KiB`), 6 glass presets, swipe + grid |
| Native Terms of Service & Privacy Policy Screens | **Implemented** | Fixed scrollable header & bottom bar with safe Android 16 insets |
| Cloudflare Worker + D1 Account Persistence (`0001..0006`) | **Implemented (Live v1.1.5)** | Automatic zero-manual-passphrase envelope recovery for memories & API keys |
| A–Z Self-Knowledge Registry (`NexaKnowledgeRegistry`) | **Implemented (v1.1.6 branch)** | Dynamic plugin/avatar manifest + EN/HI/AS retrieval |
| Modular 12-Module Remote Prompt Backend (`0007`) | **Implemented (Branch only — NOT deployed)** | Worker routes + tests complete; migration `0007` NOT applied to production |
| Type to NEXA — Local Glass Chat (`NexaChatGlassScreen`) | **Implemented (v1.1.6 branch)** | Orb-color glass background, 9 quick chips, Add to NEXA sheet, **strictly zero AI API calls** |
| Local Brain (GGUF / `llama.cpp`) | **Partially implemented** | Runtime wrapper present; model pack must be installed by user |
| Offline OCR / Object Detection | **Partially implemented** | Engine bindings present; reports honestly when local model pack is absent |
| Physical Android 16 QA Sign-Off | **Pending** | Emulator tests automated in CI; physical device verification tracked separately |

## 3. Architecture

```mermaid
flowchart LR
    A["NEXA ONE Android\n(Kotlin + Jetpack Compose, API 36)"] --> B["Local SQLCipher + Room\n(Memories, Facts, FTS)"]
    A --> C["NexaLocalChatEngine\n(Strict Local-Only Type to NEXA)"]
    A --> D["Native AlarmManager\n(Reminders, Alarms, Boot Recovery)"]
    A --> E["NexaPluginRegistry\n(56 Registered Plugins)"]
    A --> F["Firebase Auth & FCM\n(Identity & Push Only)"]
    A --> G["Cloudflare Worker\n(nexa-push-reminder)"]
    G --> H["Cloudflare D1\n(nexa-one-db)"]
```

- **No Firebase Firestore** for user data.
- **No Firebase Storage** and **no Cloudflare R2**.
- **No WebView / HTML rendering engine / JS bridge** inside the Android app.

## 4. Core Features

- **Voice Assistant & Breathing Orb**: Interactive breathing orb with customizable primary/secondary orb colors (`NexaPrefs.orbColor`, `NexaPrefs.orbSecondaryColor`), voice controls, wake word status, and floating Bubble toggle.
- **Type to NEXA (Local Glass Chat)**: Native Jetpack Compose glassmorphism chat screen tinted dynamically by your selected orb colors. Includes spinning halo hero, 2-row 9 quick chips, 26-bar animated waveform pill, `Copy` & native `TextToSpeech` `Listen` buttons, and the **Add to NEXA** bottom sheet.
- **Profile & Memory**: Manage display name, 3D avatar DP, personal facts, and encrypted SQLCipher + Room memories with automatic cloud recovery.
- **56-Plugin Control Center**: Real native plugin execution across Core, Schedule, Productivity, Device, Audio, Vision, Automation, Education, Safety, and Online categories.
- **Reminders & Alarms Engine**: 12-hour AM/PM scheduling, Never/Daily/Weekly/Monthly/Yearly recurrence, Banner / Alarm Reminder / No Reminder styles, IANA timezones (default `Asia/Kolkata`), edit/pause/resume/snooze/delete, and immediate offline **Test Reminder** & **Test Alarm** buttons.
- **Automation & Routines**: Battery, charging, schedule, and manual rule evaluation.

## 5. 3D Glassmorphism Avatar Studio (34 Characters)

- **34 unique offline WebP characters** bundled in `res/drawable-nodpi/nexa_studio_01_aria.webp` .. `nexa_studio_34_vex.webp` (`500.9 KiB` total).
- **Default character**: `#25 Victor` (`studio_25_victor`).
- **Views**: Interactive 3D tilt spotlight card, horizontal swipe carousel (`HorizontalPager`), and 2-column grid view.
- **Filters**: `All (34)`, `Female`, `Male`, `Glasses`, `Headwear`.
- **6 Glass Tint Presets**: `Auto`, `Crystal`, `Aurora`, `Cyber`, `Sunset`, `Emerald`.
- **Cloud Sync**: Syncs **only** stable string IDs (`selectedAvatarId`, `avatarGlassPreset`) — zero image binaries stored in D1.

## 6. Dynamic A–Z Self-Knowledge System

[`NexaKnowledgeRegistry.kt`](android-native/app/src/main/java/ai/nexa/personal/ai/NexaKnowledgeRegistry.kt) builds a live versioned `NexaKnowledgeManifest` directly from:
- `NexaPluginRegistry.allPlugins` (**56 unique plugins**)
- `NexaAvatarCatalog.ALL_AVATARS` (**34 unique avatars**) and `GLASS_PRESETS` (**6 presets**)
- Core screens, navigation paths, settings locations, privacy/encryption disclosures, offline limits, troubleshooting, and version history.

Supports multilingual retrieval in **English, Hindi, and Assamese**.

## 7. Modular Remote Prompt Management

- **12 versioned modules**: `identity_prompt`, `core_system_prompt`, `self_knowledge_prompt`, `local_brain_prompt`, `voice_assistant_prompt`, `automation_prompt`, `plugin_system_prompt`, `memory_prompt`, `text_to_nexa_prompt`, `privacy_security_prompt`, `response_style_prompt`, `feature_manifest`.
- **Additive D1 schema**: `cloudflare-worker/migrations/0007_remote_prompts.sql` (**NOT yet applied to production**).
- **Public read-only routes**: `GET /api/v1/assistant/prompts` and `GET /api/v1/assistant/prompts/:moduleKey` with `ETag`, SHA-256 `integrityHash`, and `appVersion` compatibility filtering.
- **Admin-only routes**: `GET /api/v1/assistant/admin/prompts`, `POST /api/v1/assistant/admin/prompts/:moduleKey`, and `POST .../rollback`, fail-closed on verified Firebase JWT `sub` membership in `NEXA_ADMIN_UIDS`.
- **Legacy compatibility**: `GET /api/v1/assistant/prompt` remains active.

## 8. Type to NEXA — Strict Local-Only Policy

`NexaChatGlassScreen` + `NexaLocalChatEngine` enforce:
- **ZERO** calls to Gemini, Google AI Studio, OpenAI, or any paid AI API.
- **ZERO** silent cloud fallback.
- Native execution for self-knowledge answers, simple math, offline phrasebook translation, extractive summarization, local draft templates, torch (`CameraManager`), volume (`AudioManager`), display brightness settings, safe dialer (`ACTION_DIAL`), email drafts (`ACTION_SENDTO`), Maps, Music, Photo Picker, and SAF files.
- Online tools (**Web search**, **Weather**, **News**) are visibly badged **Online** and explicitly refused in Local-Only mode.

## 9. Authentication, Cloud Persistence & Security Disclosure

- **Identity**: Firebase Authentication RS256 ID tokens verified server-side; all records are bound exclusively to the verified JWT `sub` claim (never client-supplied UIDs, never email-based merging).
- **Local Encryption**: SQLCipher + Room database and Android `EncryptedSharedPreferences` where supported by the device.
- **Cloud Encryption at Rest**: Synced memories and user-supplied API keys use AES-256-GCM before entering Cloudflare D1. Zero plaintext API keys or memories are stored in D1.
- **Recovery Disclosure**: Automatic zero-manual-passphrase recovery wraps each account's 256-bit data encryption key (DEK) with a server-side Cloudflare Worker secret (`NEXA_DATA_MASTER_KEY`) and UID-bound AAD. **This provides encryption at rest in D1, NOT end-to-end encryption against the Cloudflare Worker operator.**
- **Legal Screens**: Native **Terms of Service** and **Privacy Policy** screens are accessible beneath **Sign in to NEXA ONE** with fixed header/bottom navigation bars.

## 10. Database Migrations (Cloudflare D1 `nexa-one-db`)

| Migration | Purpose | Status |
| --- | --- | --- |
| `0001` – `0002` | Core devices, reminders, automations, notifications | Applied in Production |
| `0003_fcm_delivery_claims.sql` | Durable FCM claim idempotency & stale claim protection | Applied in Production |
| `0004` – `0005` | Account profile, plugins, reminders, workspace persistence | Applied in Production |
| `0006_account_envelope_keys.sql` | Per-account wrapped DEK envelope keys | Applied in Production |
| `0007_remote_prompts.sql` | 12-module remote prompt revisions & admin audit log | **Prepared only (NOT applied)** |

## 11. Local Development & Verification

### Cloudflare Worker
```bash
cd cloudflare-worker
npm run typecheck
npm test
```

### Android (API 36)
Android compilation, unit tests, Android 16 emulator instrumentation tests, security guards, and signed debug APK builds run via GitHub Actions CI (`.github/workflows/ci.yml`).

```bash
# Requires Gradle 8.11.1+ / JDK 17 / Android SDK 36
cd android-native
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

## 12. Repository Layout

```text
android-native/app/src/main/java/ai/nexa/personal/
├── ai/         # NexaKnowledgeRegistry, NexaLocalChatEngine, NexaPromptManager, Local Brain
├── core/       # NexaAvatarCatalog (34), NexaPrefs, NexaCapabilityRegistry
├── memory/     # SQLCipher + Room database, FTS, HybridMemoryRetriever
├── plugins/    # NexaPluginFramework (56 plugins)
├── service/    # NexaAlarmStore, NexaAlarmEngine, NexaWakeService, FCM
└── ui/         # NexaAppUi, NexaChatGlassScreen, NexaAvatarPicker, NexaLegalScreens, panels
cloudflare-worker/
├── migrations/ # Additive D1 SQL migrations (0001..0007)
└── src/        # Worker router, account_sync, prompts, fcm, automation, reminder_do, tests
```

## 13. Attribution & License

- **Created by PKD • NEXA Developer**
- Repository: `https://github.com/PDFly-source/NEXA-AI`
- Package ID: `ai.nexa.personal`
- No hardcoded secrets, API keys, or private credentials are stored in this repository.
