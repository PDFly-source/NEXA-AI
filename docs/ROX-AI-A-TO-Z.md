> **v1.0.1 note:** the app is now pure Kotlin + Compose (`android-native/`). File names in this
> document describe the design; where they name a `.java` file from the retired hybrid layer, the
> native equivalent is listed in [PURE-NATIVE.md](PURE-NATIVE.md).

# Rox AI — A to Z

The complete reference for the Rox-grade architecture NEXA AI implements: every layer, every
subsystem, the latency budget it is designed against, and the exact code that carries each
letter in this repository.

Read this top to bottom for the architecture; read the alphabet for one system at a time.
Nothing here is aspirational: each entry names the file that does the work. Where something
still needs a device run, it says so.

---

## 1. The one-paragraph version

Rox is a **two-layer assistant**: a presentation layer (orb, type mode, overlay bubble) that
the owner actually sees, and a **native engine** (foreground service, wake word, speech in and
out, OS automation) that survives the app being closed. A **dual-brain router** sits between
them: a deterministic fast path answers the commands a phone can do offline in milliseconds,
and a cloud model with **function calling** handles anything that needs judgement — but it can
only *ask* the phone to act through a fixed tool schema, and it only speaks after the phone has
reported what really happened.

---

## 2. Layer map

```
 owner speaks / types
        │
        ▼
┌──────────────────────────────────────────────────────────────┐
│ PRESENTATION   orb (WebGL) · type mode · overlay bubble      │
│                public/nexa-app.html · NexaBubble.java        │
│                host bridge: window.nexaUI.*                  │
└───────────────────────────┬──────────────────────────────────┘
                            │  Capacitor plugin  NexaNative (72 methods)
                            ▼
┌──────────────────────────────────────────────────────────────┐
│ NATIVE ENGINE  NexaWakeService (foreground, microphone)      │
│                NexaWakeWord (Vosk) · NexaVoiceService        │
│                NexaLiveSocket (Gemini Live, full duplex)     │
├──────────────────────────────────────────────────────────────┤
│ ROUTER         NexaLocalRouter  ── fast path, 0 ms, offline  │
│                NexaAi          ── smart path, tools + speech │
├──────────────────────────────────────────────────────────────┤
│ EXECUTOR       NexaTools (15 tools) · NexaAccessibilityService│
├──────────────────────────────────────────────────────────────┤
│ STATE          NexaMemory (SQLite, on device) · NexaBridge   │
└──────────────────────────────────────────────────────────────┘
```

---

## 3. Stack

| Concern | Rox-grade choice | In this repo |
| --- | --- | --- |
| Shell | native container over a web UI | Capacitor `WebView`, `public/nexa-app.html` |
| Orb | GPU canvas, state-reactive | WebGL canvas, 20 themes, auto shift, custom picker |
| Bridge | typed JS↔native contract | `NexaNativePlugin.java` (72 `@PluginMethod`s) |
| Background | foreground service with microphone type | `NexaWakeService`, `foregroundServiceType="microphone"` |
| Wake word | offline, always-on | `NexaWakeWord` (Vosk) + recogniser fallback |
| STT | partial results, low latency | `SpeechRecognizer` + `NexaLiveSocket` |
| LLM | function calling, not prompt tricks | `NexaAi` + `NexaTools.schema()` |
| TTS | streaming, interruptible | `NexaSpeech` sentence chunks |
| OS automation | intents, system managers, accessibility | `NexaTools`, `NexaAccessibilityService` |
| Memory | local, private, queryable | `NexaMemory` (SQLite) |
| Release | signed APK + AAB, verified | `.github/workflows/android-release.yml` |

---

## 4. Latency budget

| Stage | Target | How it is met |
| --- | --- | --- |
| Wake → listening | < 400 ms | Vosk runs continuously in the service; no app launch |
| Fast path answer | < 100 ms | `NexaLocalRouter` + shell `deviceIntent`, no network |
| Model first token | 0.6–1.2 s | Gemini Flash, system prompt kept short |
| Model → action | < 250 ms | tool executes on a worker thread, result returned inline |
| First spoken word | < 300 ms after text exists | `NexaSpeech` speaks sentence 1 immediately |
| Barge-in | < 200 ms | queue generation bump + `stopSpeaking()` |

---

## 5. A to Z

### A — Always-on wake word
`NexaWakeService` holds a `microphone` foreground service and runs the Vosk model in
`NexaWakeWord`. It claims the mic only while listening, releases it during speech, and posts
the required ongoing notification. Opening the bubble does not start a new process: the
service already has the session. *Device verification pending.*

### B — Barge-in
Two paths, one rule: a new turn wins. The Live socket watches RMS and cuts playback after a
350 ms grace window so NEXA never interrupts itself; `NexaSpeech.stop()` bumps a generation
counter so every queued sentence becomes stale and is dropped instead of spoken over the owner.

### C — Chunked streaming speech
`NexaSpeech` splits on `. ! ? 。 । ॥` (so Hindi and Assamese are chunked like English), speaks
the first chunk the moment it exists, then chains the rest through `speakWait`. Long single
sentences are split at 160 characters on a word boundary. Speaking a whole paragraph in one
utterance is the classic 2–4 s of dead air this avoids.

### D — Dual-brain router
`NexaLocalRouter` (background) and `deviceIntent` (in-app) answer the deterministic commands —
open app, torch, volume, alarm, timer, call, settings — with zero model calls. Everything else
goes to `NexaAi`. The router runs **before** the model, so a command is never answered with a
description of what NEXA could do.

### E — EXECUTING state
The orb has four states, not three: idle, listening, thinking, speaking, and **executing** —
an emerald flash while a real device action runs. It exists so the owner can tell "NEXA is
talking" from "the phone is doing something", which matters when the action takes a second
(WhatsApp send, YouTube first result).

### F — Function calling
`NexaAi.callWithTools` sends `NexaTools.schema()` to Gemini, receives a `functionCall`, runs it
natively, and returns the **real** result as a `functionResponse` before the model is allowed
to speak. Three rounds maximum. A refused permission is spoken as a refusal; there is no path
where a failed action becomes a confident sentence.

### G — Gemini Live socket
`NexaLiveSocket` carries full-duplex audio for the conversational mode, with its own model
negotiation and fallback list. When the socket cannot be reached, the same turn falls back to
`SpeechRecognizer` + `NexaAi`, so a dead socket degrades quality, never availability.

### H — Hybrid bridge
Native → shell is `window.nexaUI.setState/setAudioLevel/appendMessage/flash`. Shell → native is
the `NexaNative` plugin, including v1.0.0's `executeTool`, `listTools`, `memoryStatus`,
`memoryClearTurns`, `memoryForgetAll`, `memoryRemember`, `stopSpeechQueue`. `npm run
check:native-contract` fails the build if either side drifts.

### I — Intents layer
`NexaTools` is the only place a decision becomes a phone action: `AlarmClock`, `ACTION_CALL`,
`Settings`, `ACTION_SEARCH` for YouTube, `api.whatsapp.com` deep links, `CameraManager`,
`AudioManager`, media key events. Every branch has a fallback and every fallback has a sentence.

### J — JSON tool schema
One source of truth: `NexaTools.schema()` builds the Gemini declarations and `NexaTools.names()`
exposes the same list to the shell, so the UI can never offer a chip for a tool that does not
exist.

### K — Knowledge that stays on the phone
`NexaMemory` keeps the last 400 turns, owner facts ("office is in Guwahati") and contact
aliases in the app's private SQLite file. Only the last 8 turns travel, as a short context
block inside the owner's own request. **Contact numbers never leave the device** — the phone
resolves the name, the model only ever sees the name.

### L — Language handling
NEXA answers in the language it was spoken to: English, Hindi (Devanagari), Bengali, Assamese,
and Hinglish input. The shell's action gate accepts the same imperatives in all of them
(`kholo`, `khol`, `चालू`, `खोल`, `খোল`, `ওপেন`), which is why "facebook kholo" and "यूट्यूब खोलो"
both act instead of being explained.

### M — Memory and privacy boundary
Turns, facts and aliases are local. There is no account, no sync, no server-side history. The
Privacy center can clear turns only, or forget everything. A model request contains the
prompt, the last few turns and nothing else.

### N — Notification listener
`NexaNotificationListener` feeds the call assistant and "read my notifications", and is
declared but only bound when the owner enables it in the wizard.

### O — Overlay bubble
`NexaBubble` is a `SYSTEM_ALERT_WINDOW` overlay that appears when the app is backgrounded
mid-session, mirrors the orb state, and can be tapped for barge-in. It is the reason NEXA can
be talked to without reopening the app.

### P — Permissions
Manifest: RECORD_AUDIO, FOREGROUND_SERVICE(+MICROPHONE), SYSTEM_ALERT_WINDOW, CALL_PHONE,
READ_CONTACTS, SEND_SMS, CAMERA, QUERY_ALL_PACKAGES, INTERNET, WAKE_LOCK,
REQUEST_IGNORE_BATTERY_OPTIMIZATIONS. Accessibility and notification access are services the
owner enables in onboarding; each row shows why it is needed and what breaks without it.

### Q — Query routing
One entry point (`reply`), three guards: the deterministic device gate, the model, and a
refusal guard that re-runs the real action when a model claims it cannot do something the
phone can. Translation mode, driving mode, routines and expense capture are separate
deterministic handlers that run before the model for the same reason.

### R — Release discipline
`.github/workflows/android-release.yml` is manual-dispatch only, uses the four keystore
secrets, and uploads APK + AAB + a signature verification report. Signed production releases
are owner-gated: no dispatch without the owner's exact `DEPLOY-PRODUCTION`.

### S — Signing
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` are set as repository
secrets and have produced verified signed builds (v0.9.6 → v0.9.8). The package id
`ai.nexa.personal` and the key are unchanged in v1.0.0, so the release upgrades in place and
keeps user data.

### T — Tools
Fifteen, all in `NexaTools`: `open_app`, `torch`, `set_volume`, `send_whatsapp`,
`play_youtube`, `call_contact`, `set_alarm`, `set_timer`, `open_settings`, `media_control`,
`device_status`, `screen_action`, `remember`, `recall`, `save_contact`.

### U — UI that is NEXA's own
The orb's colour system (20 themes, auto shift, custom picker) and Type Mode are the two
deliberate differences from Rox. Everything else — architecture, engine, tools, memory,
release flow — matches.

### V — Voice packs
Pre-recorded clips are tried before the device `TextToSpeech` engine, so the assistant's voice
is consistent where a pack exists and still works where it does not. Neural Voice Pack Pro and
Assamese neural TTS remain open workstreams.

### W — Wake service lifecycle and battery
The service starts on boot intent, survives swiping the app away, and is meant to be exempted
from OEM battery optimisation during onboarding. The honest status: continuous wake listening
is the largest battery cost in the design and a duty-cycled wake schedule needs on-device
measurement before it ships.

### X — eXecution safety
`NexaBridge.BLOCKED` refuses money, credential and keyboard packages; OTP-like values are
stripped before anything is spoken or stored; a password field is never read. Destructive
actions (send, call) are reported with their real outcome, so the owner never believes
something happened that did not.

### Y — Yielding the microphone
Audio focus is requested before speaking and abandoned after, so music ducks rather than
fighting, and the recogniser is stopped before TTS starts to prevent the assistant hearing
itself.

### Z — Zero-trust by default
No key on a server, no history in a cloud account, no contact number in a model request, no
telemetry. The Gemini key lives in the phone's own preferences; the app works offline for
every deterministic command; the network is used only when judgement is needed.

---

## 6. End-to-end walkthroughs

**"Torch on"** — wake word → service listens → `NexaLocalRouter` matches → `CameraManager`
torch → one sentence → TTS. No network, no model, ~120 ms.

**"WhatsApp Rahul I'm coming in 10 mins"** — gate sees no local match → `NexaAi` → Gemini
returns `send_whatsapp{contact:"Rahul", message:"I'm coming in 10 mins"}` → contacts lookup on
the phone → chat opens with the text → `clickSendButton()` taps Send → result returns to the
model → "Rahul ko WhatsApp message bhej diya." If accessibility is off: "message typed hai,
Send tap karna hai" — never a false success.

**"What is the capital of Assam?"** — gate returns null → model answers → `NexaSpeech` speaks
sentence one immediately → turn and answer are stored in `NexaMemory`.

---

## 7. Verification status (v1.0.0)

| Check | Result |
| --- | --- |
| `npm run typecheck` | pass |
| `npm run validate:nexa-shell` | pass |
| `npm run check:native-contract` | pass (34 calls, 72 plugin methods) |
| `npm run build` | pass |
| `npm run smoke:all` | 122/122 on both mounts |
| NEXA CI | success (`ef2cb74`) |
| Build NEXA Android APK | success — "18 java files, version 1.0.0", BUILD SUCCESSFUL |
| Deploy to Pages | success |
| Signed v1.0.0 release | **not yet built** — owner gate `DEPLOY-PRODUCTION` |
| Device acceptance (wake, background answers, WhatsApp/YouTube, battery) | **pending** on the Infinix Android 16 phone |

CI, the compile and the smoke suite are source evidence. They are not device evidence, and
this document does not claim otherwise.

---

## 8. Related documents

- [ROX-PARITY.md](ROX-PARITY.md) — blueprint row → code → status, section by section
- [COMMANDS.md](COMMANDS.md) — every command and the tool behind it
- [PRODUCTION-ROADMAP.md](PRODUCTION-ROADMAP.md) — phases and what is still open
- [HANDOVER.md](HANDOVER.md) — current build state, secrets and release flow
