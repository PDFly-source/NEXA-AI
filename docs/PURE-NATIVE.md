# NEXA v1.0.1 — pure native architecture

No WebView. No Capacitor. No JavaScript bridge. The app is Kotlin + Jetpack Compose, the
session lives in a foreground service, and every surface (activity, bubble, notification)
reads the same `StateFlow` bus.

## File map

| Concern | File |
| --- | --- |
| Application, channels, crash guard | `NexaApp.kt` |
| State machine + shared flows | `core/NexaBus.kt` |
| Encrypted settings | `core/NexaPrefs.kt` |
| SQLite memory (turns, facts, aliases) | `core/NexaMemory.kt` |
| Permission truth + settings intents | `core/NexaPerms.kt` |
| Microphone (AEC + NS + RMS) | `audio/NexaAudio.kt` |
| Sentence-chunked speech, barge-in | `audio/NexaTts.kt` |
| Offline "Hey NEXA" (Vosk) + model download | `audio/NexaWakeWord.kt` |
| 15 native tools | `ai/NexaTools.kt` |
| Offline fast path | `ai/NexaRouter.kt` |
| Gemini function calling | `ai/NexaAiClient.kt` |
| Session state machine, mic ownership | `service/NexaWakeService.kt` |
| Call-style audio + notification | `service/NexaCallSession.kt` |
| Live floating controller | `service/NexaBubble.kt` |
| Boot restart | `service/NexaBootReceiver.kt` |
| Notification access | `service/NexaNotificationListener.kt` |
| Screen reading/control | `a11y/NexaAccessibilityService.kt` |
| Compose screen, orb, panels | `ui/MainActivity.kt`, `ui/NexaAppUi.kt`, `ui/Orb.kt`, `ui/Theme.kt` |

## State machine

`PASSIVE_WAKE → WAKE_DETECTED → HANDOFF_150MS → ACTIVE_LISTENING → THINKING_OR_EXECUTING →
SPEAKING_WITH_BARGE_IN → FOLLOWUP_4S → TEARDOWN_TO_WAKE`

Exactly one stage holds the microphone: the Vosk listener while passive, the recogniser while
listening, and a separate AEC-protected capture while NEXA speaks so barge-in works without the
assistant hearing itself.

## Call-style session

`NexaCallSession.begin()` requests `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`, sets
`AudioManager.MODE_IN_COMMUNICATION` and routes to the speaker unless a headset is connected.
`NexaCallSession.update()` posts a `Notification.CallStyle.forOngoingCall` notification with a
chronometer and a working Mute action; Hang Up is the CallStyle hang-up intent. Both actions are
service `PendingIntent`s (`ACTION_TOGGLE_MUTE`, `ACTION_HANGUP`), so they work from the shade and
the lock screen. `end()` restores `MODE_NORMAL`, abandons focus and cancels the notification.

The microphone service keeps its own low-importance foreground notification ("NEXA is ready"),
so the CallStyle notification never fights the foreground-service type.

## Floating bubble

`NexaBubble` is a `TYPE_APPLICATION_OVERLAY` window with a custom `View`:

- 58dp dark glass circle, ring colour from the real state (accent listening/speaking, green
  executing, amber muted), 5 white bars driven by actual RMS.
- Drag anywhere, snaps to the nearest edge on release.
- Tap opens the pill: **Mute / Unmute**, **Stop** (red), **Open NEXA** (accent) — all real
  service calls, not visual toggles.

## Voice path

`SpeechRecognizer` (partial results) → `NexaRouter` fast path → `NexaAiClient` (Gemini REST with
function calling, 3 tool rounds) → `NexaTools` executes natively → `NexaTts` speaks sentence by
sentence with barge-in. The spoken-first system prompt forbids markdown, lists, URLs, emoji and
error strings.

## Checklist against the v1.0.1 brief

| Requirement | Status |
| --- | --- |
| Zero WebView / Capacitor / JS bridge | CI guard fails the build on any `android.webkit`, `WebView(`, `loadUrl(`, `addJavascriptInterface`, `com.getcapacitor`; `MainActivity` is a `ComponentActivity` with `setContent` |
| CallStyle + `MODE_IN_COMMUNICATION` + hardware AEC wired to bubble sessions | `NexaCallSession` + `NexaAudio`; CI asserts the calls exist |
| Bubble bars animate from real amplitude; Mute / Stop / Open work | `NexaBubble` custom view + service actions |
| Commands and spoken replies work with the app closed | All of it runs in `NexaWakeService`; the activity is only a window |
| `v1.0.1` / `versionCode 10001`, same `applicationId` and keystore | Verified in the built APK: `package: ai.nexa.personal versionCode=10001 versionName=1.0.1` |
| Manifest permissions + `FOREGROUND_SERVICE_TYPE_MICROPHONE` | Declared; CI checks each one |

## Honest limits in 1.0.1

1. **No device run yet.** Wake reliability, barge-in feel, CallStyle behaviour on Infinix XOS and
   battery drain are unverified. CI proves it compiles and packages, not that it feels right.
2. **Voice path is Gemini REST + sentence-chunked device TTS**, not the Live WebSocket. The brief
   allowed either; the socket is the next step for full duplex.
3. **Wake word needs the model download** (about 40 MB) before "Hey NEXA" works; the app reports
   "Wake model missing" until it lands.
4. **Legacy hybrid kept in `legacy/`** for reference. It is not part of the app and no workflow
   builds it.

---

## v1.0.2 — live neural voice (speech-to-speech)

The voice path is no longer "record, transcribe, answer, read aloud". It is one duplex
socket, so NEXA talks like a person on a call.

| Piece | What it is |
| --- | --- |
| Endpoint | `wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=…` |
| Model | `models/gemini-2.5-flash-native-audio-preview-09-2025`, one retry on `models/gemini-2.0-flash-live-001` |
| Mic up | 16 kHz mono PCM, 320-sample (20 ms) frames, `realtimeInput.mediaChunks` as `audio/pcm;rate=16000`, `AudioSource.VOICE_COMMUNICATION` |
| Voice down | 24 kHz mono PCM from `serverContent.modelTurn.parts[].inlineData`, played by `NexaPlayback` (`USAGE_VOICE_COMMUNICATION`, `CONTENT_TYPE_SPEECH`, `MODE_STREAM`) |
| Voices | `Female` → **Aoede**, `Male` → **Fenrir**, sent as `setup.generationConfig.speechConfig.voiceConfig.prebuiltVoiceConfig.voiceName` |
| Tools | All 15 `NexaTools` in `setup.tools[0].functionDeclarations`; `toolCall` → EXECUTING → `NexaTools.execute` → `toolResponse` on the same socket |
| Barge-in | `serverContent.interrupted` **and** local mic RMS both call `NexaPlayback.flushNow()` (pause, flush, play) |
| Fallback | If the socket cannot set up within 4 s, or drops, the service silently uses `SpeechRecognizer` + `NexaTts`. No error text is ever spoken. |
| Follow-up | `FOLLOWUP_4S` unchanged: 4 s after `turnComplete` with no mic energy, the session closes and the wake listener resumes |

Deliberate limits, stated plainly: the live session has not been heard on a device, so latency
and voice quality are unverified; the native-audio preview model can be retired (that is what
the fallback model is for); and the 4 s follow-up counts mic energy, not recognised words.
