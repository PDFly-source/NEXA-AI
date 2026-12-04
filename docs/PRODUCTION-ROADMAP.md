# NEXA AI — Production roadmap

What is left between today's state and a shippable product, in priority order, with
acceptance criteria and implementation notes. Pair this with `docs/HANDOVER.md`
(architecture, gotchas, test recipes).

Status legend: **[done]** verified · **[scaffold]** UI/intent exists, feature does not ·
**[todo]** not started.

---

## P0 — blocks "production"

### 1. Verify the APK on a real phone **[scaffold]**

The white screen was caused by absolute asset paths and is fixed in `9d99151`
(`vite base: "./"`). It has not been confirmed on a device from this environment.

Acceptance criteria
- Fresh install from the Actions artifact shows the orb stage within ~3 s, no white screen.
- Orb, dashed ring, equalizer, 3-dot menu and all six sheets render identically to web.
- Orb theme change also recolours the Android status/navigation bar (`NexaNative.setTheme`).
- Mic permission prompt appears on first tap and speech recognition works.

If it is still blank, capture `chrome://inspect` (or `adb logcat | grep -i chrom`) and
look for a failed request to an absolute `/NEXA-AI/...` path — that is the regression
signal for gotcha #1 in the handover.

### 2. Real AccessibilityService (Screen reading + Screen control) **[built, device test pending]**

Today `openAccessibilitySettings` only opens the settings screen.

Scope for a first shippable version
- `NexaAccessibilityService` with `accessibilityServiceInfo` (typeWindowContentChanged,
  flagRetrieveInteractiveWindows, canRetrieveWindowContent).
- Read: dump the active window's node tree to text (label, text, contentDescription,
  bounds) behind an explicit user request; cap depth and node count.
- Act: `performAction(ACTION_CLICK)` on a node matched by text/label, `ACTION_SET_TEXT`
  into a focused editable, `ACTION_SCROLL_FORWARD/BACK`.
- Hard blocks: never read or act inside package names in a denylist (banking/UPI,
  password managers, keyboard, system settings for credentials); never read fields where
  `isPassword()` is true; strip OTP-like patterns from any returned text.
- A foreground "NEXA is helping" notification while a control session is active, and a
  one-tap stop.

Acceptance criteria
- With the switch on, "what is on my screen" returns readable text for three ordinary
  apps and an empty, explicit refusal for a banking app.
- "tap Search" opens search in a test app; "type hello" fills a text field.
- Turning the toggle off stops all reading immediately (service disconnects).

### 3. NotificationListenerService (Notification access) **[built, device test pending]**

- `NexaNotificationListener` extending `NotificationListenerService`; buffer the last N
  notifications with app, title, text, time; never store OTP patterns.
- Media control: `MediaSessionManager` for play/pause/next when the user asks.
- Wake the shell through a small local broadcast or a Capacitor plugin event.

Acceptance criteria: sheet shows `✓ Allowed` only when the listener is actually connected;
"read my notifications" returns real entries; OTP messages are filtered out.

### 4. Hey NEXA background wake word + bubble **[built, device test pending]**

- Foreground service (`FOREGROUND_SERVICE_MICROPHONE`, type `microphone`) with a
  persistent notification, plus `SYSTEM_ALERT_WINDOW` bubble.
- Wake-word detection: on-device engine (e.g. Picovoice Porcupine custom keyword, or a
  small Vosk/ONNX model). Do not stream audio off device.
- Battery: stop on screen-off if the user prefers; document the OEM auto-start steps that
  the sheet already lists.

Acceptance criteria: with the phone locked and another app open, saying "Hey NEXA" shows
the bubble and answers within ~2 s; the toggle reverts to off if the service is killed.

### 5. Call assistant **[built, device test pending]**

- `InCallService`/`CallScreeningService` (default-dialer or call-screening role) or, more
  conservatively, read caller state from the notification listener and announce it.
- Announce caller with TTS; answer/end only where the platform allows it.

Acceptance criteria: incoming call is announced with the contact name; answer/end works on
at least one test device, and the sheet explains when it cannot.

### 6. Release build and signing **[built, first signed build pending verification]**

- Keystore in GitHub secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
  `KEY_PASSWORD`), `versionCode`/`versionName` from `package.json`, signed release APK/AAB
  workflow, artifact retention longer than 14 days.
- App icon and splash (currently default Capacitor assets), `androidScheme: https`,
  `minSdk`/`targetSdk` pinned and documented.

Acceptance criteria: `Build NEXA Release` produces a signed APK/AAB that installs over the
debug build without uninstalling.

---

## P1 — product quality

- **Native TTS** with a good Assamese/Hindi voice; the web currently relies on
  `speechSynthesis`, whose voices vary wildly on Android.
- **Speech recognition language switching** (as, hi, en-IN, Hinglish) with an honest
  fallback when the WebView lacks support.
- **Settings parity**: the workspace settings in React and the shell's 3-dot sheet should
  not duplicate or contradict each other.
- **Onboarding**: first-run explanation of the six permissions, with the same privacy
  copy as the sheets.
- **Data controls**: export/erase local workspace data, "clear device key".
- **Privacy policy + in-app disclosure** required by Google Play for accessibility and
  notification-listener use.

## P2 — polish

- Decide the default theme: Ultra Violet (current) vs Cyber Neon (cyan, matches the
  reference screenshot the user supplied).
- Motion polish on sheet open/close, haptics on toggle confirm.
- Offline behaviour of the PWA (the service worker is network-first by design).

---

## Risks to flag to the owner

- Google Play restricts `AccessibilityService` and notification-listener use; a Play
  release needs a declared core-function justification and an in-app disclosure. Sideloaded
  APKs avoid the review but still need honest copy.
- Wake word + background microphone drains battery and is frequently killed by Realme,
  Oppo and Xiaomi unless auto-start and battery unrestricted are set — the sheets already
  teach this.
- Nothing in the UI may claim a native power is active before its service exists
  (README principle). Keep that rule.

---

## Status update — 2026-12-04, version 0.2.0

### The white screen, explained

The launch theme was `AppTheme.NoActionBarLaunch` (parent `Theme.SplashScreen`) with
`android:background="@drawable/splash"`, and `splash.png` is pure white (255,255,255).
The window background behind the WebView was white too. So any slow start, failed asset
or crashed renderer showed a full white screen with no text and no way to tell what
happened. That is the screenshot the owner sent.

Fixed in four places, all of them additive:

1. The launch theme is NEXA dark (`#04040A`) with the orb as the splash mark, and
   `postSplashScreenTheme` moves to a dark `AppTheme.NoActionBar` with a dark
   `windowBackground`, status bar and navigation bar.
2. `capacitor.config.ts` sets `backgroundColor: "#04040a"`, so the WebView itself paints
   dark before React has drawn anything.
3. The shell HTML now ships **inside the JS bundle** (`?raw` import in `src/App.tsx`), so
   the APK never fetches `nexa-app.html`. The web build still fetches it to stay fresh
   and falls back to the embedded copy.
4. `index.html` carries a plain ES5 boot watchdog: it shows the real error, the WebView
   version, the screen size and a `Copy details` button instead of a blank screen, and it
   reports the same text to `NexaNative.logWebError` so it is in logcat as well.

Output also targets `es2017` with the module-preload polyfill, because the APK runs on
whatever Android System WebView the phone has.

### Native capabilities that now exist

| Feature | Class | What it really does |
| --- | --- | --- |
| Screen reading | `NexaAccessibilityService` | Walks the active window (400 node / depth 28 caps), skips password fields, strips OTP-like values, refuses banking / payment / password / keyboard / settings packages |
| Screen control | `NexaAccessibilityService` | `ACTION_CLICK` on a node matched by text or label, `ACTION_SET_TEXT` into the focused editable, scroll forward/back, global back |
| Notification access | `NexaNotificationListener` | Last 40 notifications in memory only, OTP filtered, plus media play/pause/next/previous through the active `MediaSession` |
| Hey NEXA | `NexaVoiceService` | Microphone foreground service with a persistent notification and stop action, continuous on-device phrase detection through the system recogniser (`EXTRA_PREFER_OFFLINE`), floating bubble |
| Call assistant | `NexaCallScreeningService` | Announces the caller with native TTS, never blocks, never records |
| Voice output | `NexaBridge` | Native `TextToSpeech` with language fallback, used by the shell and the call service |

The bridge exposes `readScreen`, `screenAction`, `readNotifications`, `mediaControl`,
`speak`, `stopSpeaking`, `startWakeService`, `stopWakeService`,
`requestCallScreeningRole`, `requestMicrophone`, `getDiagnostics` and the extended
`getPermissionStates` (which now reports connected services, not just settings flags).

The **Device powers** screen in the app runs each of these against the real service and
prints the raw answer, so a phone test is a tap, not a guess.

### Still open

- Nothing here has been run on a physical phone from this environment. The evidence is a
  green CI build of the debug and release APKs, the APK contents inspected directly
  (services, permissions, dark theme, embedded shell), and 24/24 headless browser
  assertions on both the web-root and `/NEXA-AI/` mounts.
- ~~Voice commands are not routed~~ — done in 0.3.0: the wake service captures the phrase
  after "Hey NEXA", stores it, shows it in a notification and the app runs it through
  `src/lib/voice-commands.ts` (read screen, tap, type, scroll, back, notifications, media,
  time) and speaks the reply. Covered by 8 browser assertions with a stubbed bridge; still
  needs a real phone run.
- Play policy: accessibility and notification-listener use need an in-app disclosure
  before a Play release. The sheets already carry the privacy copy.
