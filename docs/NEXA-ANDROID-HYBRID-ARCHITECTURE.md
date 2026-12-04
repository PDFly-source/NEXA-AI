# NEXA AI — Native Android Hybrid Architecture

Status: approved product scope and implementation specification. This document does not claim that native services are already implemented.

## 1. Architecture decision

NEXA already uses React + Vite + Capacitor 7. The Android app must therefore be implemented as a Capacitor Android application with registered native Capacitor plugins, not as a second unrelated AppCompatActivity WebView project. The existing public/nexa-app.html remains the primary NEXA voice UI and the React host remains responsible for Gemini, conversations, settings and workspace features.

- Web/PWA: existing React + HTML shell; works without Android permissions.
- Android shell: Capacitor Android project, Kotlin services and native plugins.
- Bridge: typed Capacitor plugin methods/events. No arbitrary JavaScript evaluation or untrusted code execution.
- Storage: local-first. Native secrets use Android Keystore-backed encryption; ordinary app data remains local. No app-owned backend.
- Optional model assets: download/import only with user consent, verify checksum and available storage, show model size, and allow deletion.

## 2. Native modules and intended capabilities

| Module | Android implementation | User-visible behavior |
|---|---|---|
| Wake phrase | Foreground microphone service + Vosk/Kaldi (optional model pack) | Offline “Hey NEXA” detection while the user has explicitly started the listener |
| Command speech | Android SpeechRecognizer, with offline Vosk fallback where configured | Convert a spoken command to text after wake |
| Native TTS | Android TextToSpeech | Speak replies; choose an installed voice/locale, pitch and rate |
| Floating orb | WindowManager overlay service | Optional movable NEXA bubble after special overlay access |
| Screen context | AccessibilityService | Read accessible UI text only while enabled by the user |
| Screen actions | AccessibilityService gestures/node actions | Execute an explicitly requested action; confirm destructive or external actions |
| Notifications | NotificationListenerService | Read selected incoming notifications after special access |
| Call awareness | Telecom/CallScreening APIs where eligible | Caller announcements only when legally and technically supported |
| Audio feedback | AudioManager focus + Web Audio/native tone | Wake chime and audio ducking while listening/speaking |

## 3. Permission and platform rules

Permissions are requested just in time, with a clear explanation and an independent off switch. The app must never silently enable a privileged service.

- Microphone: runtime RECORD_AUDIO. A microphone foreground service must be started from a user-visible, eligible app state. Android background-start and while-in-use restrictions apply; do not promise an always-on listener after reboot or from arbitrary background states.
- Foreground service: declare the microphone service type and matching permission for supported target SDKs; show a persistent notification with a stop action. Handle denial, revocation, process death and OEM battery restrictions.
- Overlay: ask the user to grant SYSTEM_ALERT_WINDOW through Settings; check Settings.canDrawOverlays before showing a bubble. Do not repeatedly reopen Settings.
- Accessibility: user must enable NEXA manually in Android Accessibility Settings. Provide a prominent disclosure, scope the service to the minimum events/flags, avoid password/secure fields, and never capture or transmit screen content without a separate user action.
- Notifications: user grants notification-listener access in Settings. Do not persist notification bodies by default; redact previews on lock screen and provide clear/delete controls.
- Calls: READ_PHONE_STATE/READ_CALL_LOG/READ_CONTACTS do not automatically grant call-answer or call-reject capability. Modern call screening uses CallScreeningService and role/eligibility rules; answering calls is restricted and may require default-dialer status or privileged eligibility. Initial release is caller announcement only where available. Do not claim universal call control.
- Android versions: declare only permissions required by implemented features and test Android 8 through current supported versions. Runtime behavior and foreground-service declarations vary by OS version.

## 4. Capacitor bridge contract

Create a native plugin (for example NexaNative) with narrow, typed methods and events:

- getCapabilities() — return actual OS support, permission state and implementation state.
- requestMicrophonePermission() / startWakeListener() / stopWakeListener().
- requestOverlayPermission() / showBubble() / hideBubble().
- openAccessibilitySettings() / getScreenText() / performScreenAction().
- openNotificationAccessSettings() / getRecentNotifications() / clearNotificationPreview().
- speak({text, locale, voiceId, pitch, rate}) / stopSpeaking().
- Events: wakeDetected, partialCommand, commandResult, listenerState, speakingState, permissionChanged, nativeError.

All methods return structured success/error data. The HTML/React UI must show a toggle as active only after the native layer confirms the service and permission are active. Web/PWA mode reports native capabilities as unavailable and continues to use browser APIs.

## 5. Wake-word lifecycle

1. User opens NEXA and reads the microphone disclosure.
2. User grants microphone permission and taps Enable wake phrase.
3. NEXA starts a microphone foreground service while allowed by Android policy and displays its ongoing notification.
4. The optional Vosk model is loaded and the wake grammar is constrained to supported phrases.
5. On match, the native service pauses/releases its microphone before starting command recognition; this avoids competing mic clients.
6. NEXA emits wakeDetected, plays a short chime and starts command capture only after confirming the app is in a permitted state.
7. On command completion, timeout, error, permission revocation or explicit stop, clean up recognizers/audio focus and return to the configured listener state.

Do not claim a guaranteed battery percentage, zero-latency detection or reliable recognition in every environment. Provide a visible status, model download status and battery-aware controls.

## 6. Vosk and speaker verification

- Use a maintained, compatible Vosk Android artifact only after verifying current Maven coordinates, ABI coverage, licensing and Android compatibility.
- Package the small Indian-English model as an optional downloadable asset rather than silently inflating the base APK. Verify a published SHA-256 digest before extraction; reject path traversal and malformed archives.
- Keep model files in app-private storage and provide model deletion.
- Speaker embeddings are not a secure biometric authenticator. The optional speaker feature is a convenience signal only; never use it to authorize payments, unlock secrets or perform sensitive actions.
- The sample SpeakerModel API and fixed similarity threshold in the supplied proposal must be checked against the actual Vosk Android API/model before implementation. Do not assume a universal 128-dimensional vector or a reliable threshold.

## 7. Safety and privacy boundaries

- Accessibility actions must be user-initiated and visible. Require confirmation before sending messages, making purchases, deleting data, changing security settings or submitting forms.
- Do not read or act inside password fields, payment credential screens, secure windows or protected content.
- Notification text and screen text stay on-device by default. Before sending any extracted text to Gemini, show what will be shared and request confirmation.
- No call recording, covert microphone use, hidden screen capture or automatic message sending.
- Store wake-listener preference locally, but do not restart a microphone service silently after reboot. Require the user to re-enable it from an eligible visible state.
- Expose clear controls to stop listening, hide the bubble, disable accessibility, clear notification previews and delete downloaded models.

## 8. Delivery phases

1. Web foundation first: finish and validate the existing NEXA HTML/React UI, Gemini bridge, chat state, settings, voice/chat mode, PWA install/offline behavior. Keep web features independent of Android.
2. Android shell: commit/generate the Capacitor Android project as a reproducible build input; add plugin registration, manifest declarations, permission education screens and capability reporting.
3. Voice foundation: native TTS, foreground wake listener, Vosk optional model pack, command recognition, wake chime and audio focus.
4. Convenience services: floating bubble and notification access, each behind explicit settings and capability checks.
5. Accessibility: screen reading and limited actions with disclosures, allowlists and confirmation gates.
6. Call awareness: implement only supported caller announcements; evaluate call screening/answer controls separately against platform policy and Play distribution requirements.
7. Release QA: run CI, build debug and signed release APKs, then test on real Android devices across supported API levels, including permission denial/revocation, lock screen, battery saver, OEM background restrictions, offline mode and process restart.

## 9. Acceptance criteria

A module is not complete because its toggle exists or its Kotlin file compiles. It is complete only when:
- capability state matches actual permission/service state;
- enable, disable, denial, revocation and failure paths work;
- no duplicate microphone owners or leaked audio resources remain;
- UI state and native state stay synchronized;
- privacy disclosure and stop controls are present;
- automated CI passes; and
- the feature is exercised on a physical Android device with evidence recorded.

## 10. Important corrections to the supplied sample

The supplied snippets are useful design references, not production-ready drop-in code. In particular:
- NEXA uses Capacitor, so native features should be exposed as Capacitor plugins instead of adding a parallel standalone WebView activity.
- WebChromeClient PermissionRequest must not blindly grant every requested WebView resource.
- a microphone foreground service cannot be started freely from every background state on modern Android.
- startService for an overlay service may be restricted; use an explicit, policy-compliant lifecycle and permission checks.
- call broadcasts and READ_CALL_LOG/ANSWER_PHONE_CALLS do not provide universal call automation.
- gender cannot be guaranteed by pitch alone; expose installed voice choices and gracefully fall back.
- AudioContext should be reused/resumed after a user gesture and always closed; microphone streams must be released on every stop/error path.
- Vosk model names, artifact versions, speaker APIs and ABI packaging must be verified against the exact library version before coding.
