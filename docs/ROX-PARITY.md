# NEXA v1.0.0 — Rox-parity map

Every row of the *NEXA AI — Rox-Grade A-to-Z System Architecture* blueprint, mapped to the
code that implements it in this repository. "Source" means it exists, compiles and is covered
by the repo's checks. "Device" means it still needs a run on the owner's Infinix Android 16
phone before it counts as verified. No row claims device evidence it does not have.

## 1. Core architectural philosophy — hybrid 2-layer

| Blueprint | Implementation | Status |
| --- | --- | --- |
| NEXA presentation layer (orb, type mode, overlay) | `public/nexa-app.html` (WebGL orb, type mode, 20 themes), `NexaBubble.java` (floating overlay) | Source |
| Rox-grade native engine (services, router, automation) | `NexaWakeService`, `NexaVoiceService`, `NexaLocalRouter`, `NexaTools`, `NexaAccessibilityService` | Source |

## 2. Tech stack

| Layer | What this repo uses |
| --- | --- |
| UI / orb / type mode | HTML5 + WebGL canvas inside the Capacitor `WebView`, Tailwind-free hand CSS |
| JS-to-native bridge | Capacitor plugin `NexaNative` (`NexaNativePlugin.java`, 72 methods) |
| Background service | `NexaWakeService` (`foregroundServiceType="microphone"`) |
| Wake word | Vosk offline model (`NexaWakeWord.java`) with the recogniser fallback |
| STT | Android `SpeechRecognizer` + Gemini Live socket (`NexaLiveSocket.java`) |
| AI brain | Gemini 2.5 Flash with **function calling** (`NexaAi.java` + `NexaTools.java`) |
| TTS | Device `TextToSpeech` with **sentence chunking** (`NexaSpeech.java`), voice pack clips first |
| OS automation | Intents + `SystemManagers` + `AccessibilityService` |
| Local memory | **SQLite** (`NexaMemory.java`): turns, facts, contact aliases |

## 3. End-to-end pipeline

Trigger → orb state → STT or type mode → dual-brain router → native executor → speak + card.

| Stage | Code |
| --- | --- |
| Orb LISTENING / THINKING / SPEAKING / **EXECUTING** | `setState()` + `.executing` styles in `public/nexa-app.html` |
| Fast path (0 ms, offline) | `NexaLocalRouter.java` (background) and the shell's device gate (in-app) |
| Smart path (LLM + tools) | `NexaAi.callWithTools()` |
| Native executor | `NexaTools.execute()` |
| Response engine | `NexaSpeech.speakStream()` |

## 4. Subsystems

### A. Always-on wake word & background service
`NexaWakeService` claims the microphone foreground service, runs `NexaWakeWord`, opens the
bubble, captures the command, routes it and speaks the answer with no WebView. Device test
still pending.

### B. Low-latency voice pipeline
- STT: `SpeechRecognizer` with partial results (`NexaNativePlugin.startListening`) and the
  Gemini Live socket for full duplex.
- **Streaming TTS:** `NexaSpeech` splits on `. ! ? । ॥`, speaks the first sentence
  immediately and chains the rest.
- **Barge-in:** `NexaSpeech.stop()` invalidates the queue; the Live socket has its own RMS
  barge-in with a 350 ms grace window.

### C. Dual-brain intelligence
- Tier 1: `NexaLocalRouter` (torch, volume, alarm, timer, call, settings, app open).
- Tier 2: `NexaAi` sends the tool schema from `NexaTools.schema()` to Gemini, receives a
  `functionCall`, runs it on the phone, returns the real result to the model, and only then
  speaks. Three tool rounds maximum.

### D. Native OS control & accessibility
| Capability | Code |
| --- | --- |
| Torch | `NexaTools.torch` (CameraManager) |
| Volume / media | `NexaTools.volume`, `NexaTools.media` (AudioManager + KeyEvent) |
| Calls | `NexaTools.call` (ContactsContract → ACTION_CALL, dialer fallback) |
| Alarms / timers | `NexaTools.alarm`, `NexaTools.timer` (AlarmClock intents) |
| Open any app | `NexaTools.openApp` (known table → launcher scan → Play Store search) |
| Settings panels | `NexaTools.settings` |
| WhatsApp auto-send | `NexaTools.whatsapp` + `NexaAccessibilityService.clickSendButton` |
| YouTube auto-play | `NexaTools.youtube` + `NexaAccessibilityService.clickFirstVideoResult` |
| Global actions | `NexaAccessibilityService.back/home/recents/screenshot/notifications` |

Every automation reports honestly: if accessibility is off, NEXA says the message is typed
and one tap is needed instead of claiming it was sent.

## 5. Preserved NEXA UI

| Feature | Status |
| --- | --- |
| Dynamic colour-changing orb, 20 themes + auto shift + custom picker | Unchanged (NEXA only) |
| State-reactive animation (idle / listening / thinking / speaking / **executing**) | Extended with EXECUTING |
| Type mode (glassmorphism bar, quick chips, history, silent mode) | Unchanged (NEXA only) |
| `window.nexaUI` host bridge (`setState`, `setAudioLevel`, `appendMessage`, `flash`) | Added |

## 6. Permissions

`scripts/apply-android-native.mjs` writes the manifest: RECORD_AUDIO, FOREGROUND_SERVICE,
FOREGROUND_SERVICE_MICROPHONE, SYSTEM_ALERT_WINDOW, CALL_PHONE, READ_CONTACTS, SEND_SMS,
CAMERA, QUERY_ALL_PACKAGES, INTERNET, WAKE_LOCK, REQUEST_IGNORE_BATTERY_OPTIMIZATIONS.
`AccessibilityService` and `NotificationListenerService` are declared as services and enabled
by the owner in the onboarding wizard.

## 7. Hybrid bridge contract

Native → shell: `window.nexaUI.*`. Shell → native: the `NexaNative` plugin, including the
new `executeTool`, `listTools`, `memoryStatus`, `memoryClearTurns`, `memoryForgetAll`,
`memoryRemember` and `stopSpeechQueue`.

## 8. Roadmap phases

| Phase | Status |
| --- | --- |
| 1. Native shell & permission wizard | Done (source) |
| 2. Floating orb overlay & type-mode bridge | Done (source) |
| 3. Fast-path local OS controls | Done (source) |
| 4. Cloud LLM tool calling + streaming TTS | **Done in v1.0.0 (source)** |
| 5. Accessibility automation & wake word | Done (source), device verification pending |

## 9. Memory, privacy, performance

- `NexaMemory` keeps turns, facts and contact aliases in the app's private SQLite file.
- Contact numbers are resolved on the phone and never placed in a model request; only the
  name the owner said is sent.
- `NexaBridge.BLOCKED` still refuses money, credential and keyboard packages, strips OTP-like
  values and never reads a password field.
- Battery: the wake service is a foreground service; the owner is still asked to exempt NEXA
  from OEM battery optimisation during onboarding.

## What is still not done

1. On-device acceptance for v1.0.0 (wake, background answers, WhatsApp/YouTube automation,
   streaming TTS feel, battery drain) on the Infinix Android 16 phone.
2. Voice Pack Pro neural runtime and Assamese neural TTS (unchanged workstream).
3. A battery-friendly wake duty cycle, which needs on-device measurement first.
