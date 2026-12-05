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

---

## v1.0.3 — wake engine and endpointing

| Item | v1.0.2 | v1.0.3 |
| --- | --- | --- |
| `com.alphacephei:vosk-android` | 0.3.47 | **0.3.75** (`libvosk.so`, NDK r28c, 10,042,800 B for arm64-v8a) |
| `net.java.dev.jna:jna` | 5.13.0 | **5.19.1** (`libjnidispatch.so`, 176,520 B for arm64-v8a) |
| Wake grammar | `["hey nexa", "hey nexa ai", "nexa", "[unk]"]` | unchanged |
| Endpointing | none exposed by 0.3.47 | `setEndpointerMode(1)` (eager) + `setEndpointerDelays(0.8, 0.35, 8.0)` |
| Follow-up silence | fixed `RMS >= 0.14` | `NexaVad`: adaptive noise floor, 3x threshold, 6-frame hangover |

Two corrections to the upgrade brief, stated plainly because they change what was built:

1. **JNA has no 7.0.4.** The newest published release on Maven Central is **5.19.1**, so that is
   what this build uses. Nothing in the project referenced 6.1.6 either; 1.0.2 was on 5.13.0.
2. **`vosk-android` 0.3.47 has no endpointer API.** 0.3.75 does, which is why the upgrade matters:
   `setEndpointerMode` and `setEndpointerDelays` exist in the wrapper and in `libvosk.so`
   (`vosk_recognizer_set_endpointer_mode` / `..._delays`). Both calls are wrapped, so a library
   without them cannot take down the wake service.

The follow-up window no longer trusts raw energy. `NexaVad` learns the room floor and only
counts speech at three times that floor, so a fan or a road no longer holds `FOLLOWUP_4S` open.
The server's `turnComplete` still starts the 4 s clock.

Binary proof in the built APK: `lib/arm64-v8a/libvosk.so` and `lib/arm64-v8a/libjnidispatch.so`
are both packaged, and Gradle resolves `vosk-android:0.3.75` and `jna:5.19.1`. What CI cannot
prove is a real `UnsatisfiedLinkError`-free load on Android 16 hardware; `NexaWakeWord.load()`
catches that case and reports it instead of crashing.

---

## Release record — v1.0.3 (versionCode 10003), 2026-12-06

Dispatched after the owner's `DEPLOY-PRODUCTION`. Actions run 47569656824, commit `f7128b0`.

| Fact | Value |
| --- | --- |
| APK | `NEXA-1.0.3-release-signed.apk`, 48,308,568 B |
| AAB | `NEXA-1.0.3-release.aab`, 21,233,275 B |
| sha256 (APK) | `9f65e45dcf13bd6021030e251ba0599fc0ae3dd4cdba433a780dc2295ad52e42` |
| Signature | APK Signature Scheme v2 **true**, v3 **true**; zipalign verified |
| Certificate | `OU=Android release, O=PDFly-source, CN=NEXA AI`, SHA-256 `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de` |
| badging | `ai.nexa.personal`, versionCode 10003, versionName 1.0.3, minSdk 24, targetSdk 35 |
| Wake libs in APK | `lib/arm64-v8a/libvosk.so` 10,042,800 B, `lib/arm64-v8a/libjnidispatch.so` 176,520 B |

GitHub release: https://github.com/PDFly-source/NEXA-AI/releases/tag/v1.0.3

---

## Release record — v1.0.4 (versionCode 10004), 2026-12-06

Re-signed after Play Protect blocked v1.0.3 with "This app can request access to sensitive
data". That block was the permission heuristic, not a signature failure: the manifest
declared `SEND_SMS` and `READ_PHONE_STATE`, neither of which the app ever used. Both are
gone, so the APK now requests only what it actually does.

| Fact | Value |
| --- | --- |
| APK | `NEXA-1.0.4-release-signed.apk`, 48,322,899 B |
| sha256 | `f76d19854ec4f18a02ed83c3ed363e459788c0fbdfbfde6f091dec5dc4d81ac1` |
| Signature | v2 **true**, v3 **true**; JAR v1 not produced at minSdk 24 and not needed by Android 7+ |
| Certificate | same production key as v1.0.3, so it upgrades in place |
| Permissions removed | `SEND_SMS`, `READ_PHONE_STATE` |
| badging | `ai.nexa.personal`, 10004, 1.0.4 |

`enableV1Signing = true` is set, but AGP does not emit a JAR signature once minSdk is 24;
the `v1: false` line in the report is expected, not a defect.

Release: https://github.com/PDFly-source/NEXA-AI/releases/tag/v1.0.4
