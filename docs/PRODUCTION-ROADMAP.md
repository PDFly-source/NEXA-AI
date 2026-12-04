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

## Status update — 2026-12-04, version 0.3.0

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

---

## Status update — 2026-12-04, version 0.3.0 (release APK installation)

### What is proven, and how

Three different levels of evidence, never mixed:

| Level | Meaning | Current state |
| --- | --- | --- |
| Source implementation | code exists in `main` | Native services, bridge, shell, privacy filters are in `native/android/` and `src/` at commit `e4e2347` |
| Automated / CI | builds and static checks pass | `NEXA CI` (typecheck + build + shell validation), `Deploy` (Pages), `Build NEXA Android APK` (debug), `Build NEXA Release` (signed APK + AAB) all green |
| Physical device | real install + real interaction on hardware | **not done.** No feature may be called device-verified until it is |

### Release APK: signing and build succeed, installation does not

- Release run: `https://github.com/PDFly-source/NEXA-AI/actions/runs/47331084975` (commit
  `e4e2347`), artifact `NEXA-AI-release-apk` id `15837904218`, APK `app-release.apk`
  4,086,358 bytes, SHA-256 `620f5f00d287e03e9fb650eab14d35e17cb2a7a0b38c1935d8a174e660b8681b`.
- The owner installed that APK on their Android 16 Infinix phone and the **package
  installer crashed** ("Package installer has stopped") instead of installing.
- Static inspection of that exact artifact (Android build-tools 34: `apksigner`,
  `zipalign`, `aapt2`) says the file is *not* broken:
  - ZIP integrity: 452 entries, no duplicates, no CRC errors, single `app-release.apk`.
  - `apksigner verify`: Verifies, **v2 only** — v1 (JAR) `false`, v3 `false`.
    Certificate `OU=Android release, O=PDFly-source, CN=NEXA AI`, RSA-2048,
    SHA256withRSA, valid 2026-12-03 → 2056, digest
    `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de`.
  - `zipalign -c -v 4`: successful; `resources.arsc` stored uncompressed and aligned.
  - `aapt2 dump badging`: `ai.nexa.personal`, versionCode `300`, versionName `0.3.0`,
    minSdk `24`, targetSdk `35`, compileSdk `35`, single `classes.dex` (dex 037, valid
    checksum and header), no native libraries, no ABI split.
- So "the package is broken" is disproven. The two defects worth fixing were in the
  pipeline, not the file:
  1. **v2-only signature.** No v1 JAR signature and no v3 block. Several OEM package
     installers and third-party verifiers only understand a v1 JAR signature; a v2-only
     APK is a common source of "installer stopped / invalid package" on non-stock ROMs.
     Fixed in `android-release.yml` (`enableV1Signing/V2/V3 true`) plus a CI gate that
     fails the build unless all three schemes verify and `zipalign -c 4` passes.
  2. **Debug and release share `ai.nexa.personal` and versionCode 300 but use different
     certificates** (debug: `CN=Android Debug`). Any debug build already on the phone
     makes the release APK un-installable over it (signature mismatch). The fix is
     uninstalling the debug build first, which **erases local app data** (saved API key,
     chats, vault) — the owner must be warned, and the real error text checked first.

### Open, in priority order

1. Confirm the on-device error text / whether a debug build is installed; then install the
   new v1+v2+v3 APK and record the result.
2. Physical-device pass of the 17 acceptance checks (voice, screen read/control, OTP and
   banking guards, notifications, media, Hey NEXA, bubble, Assamese/Hindi/English, TTS,
   call announcement, theme, restart/offline persistence, key storage modes).
3. Wire `npm run smoke` into CI (it is local-only today).
4. Privacy re-audit of the current source (key storage, IndexedDB encryption, notification
   retention, accessibility data, no silent uploads).
5. AAB validity and upgrade path on Play (the AAB is signed by the same key as the APK).

### 2026-12-04, second pass: the phone installs other APKs fine

Owner feedback: every other APK installs on the same phone, only NEXA AI makes the package
installer crash. So the installer is healthy and the trigger is inside our APK. Adding the
v3 signature block (commit `481fd5b`) did not change the crash.

What the installer actually does with an APK it is about to install: parse the archive,
then load the app label and the app icon for the dialog. Both resolve in our APK
(`application-label:'NEXA AI'`, `application: icon='res/BW.xml'`), so the remaining
suspects are the release-only build steps:

1. `optimizeReleaseResources` (AGP 8.7 default) renames every resource file
   (`res/BW.xml`, `res/EJ.xml`, `res/-B.png`) and rewrites `resources.arsc`. The debug APK
   has none of this, and debug is the only build that has not been tried on the phone.
2. The adaptive launcher icon used a `<shape>` gradient as its `<foreground>`. Legal, but
   it is the drawable the installer inflates for the dialog, and a bitmap foreground is the
   boring path.

Commit `a000187` does both: `android.enableResourceOptimizations=false` for release builds
and `@mipmap/ic_launcher_foreground` (PNG) as the adaptive foreground. Two diagnostic
builds exist for the owner:

- `NEXA-AI-0.3.0-compat` — release signed, v2+v3, unobfuscated resources, PNG icon.
- `NEXA-AI-0.3.0-debug` — control: same native layer, debug cert, no resource
  optimization. If compat still crashes and debug installs, the cause is a release-only
  step; if both crash, it is the manifest/native layer and the next bisect drops the four
  services and their permissions.

Nothing is "fixed" until one of them installs on the phone.

### 2026-12-04, resolved: the release APK installs

Owner installed the compat build (commit `a000187`) on the Android 16 Infinix and the app
opened, so the install failure is closed. First real device evidence in this project.

What was ruled out along the way: the file was never corrupt (ZIP, dex, alignment, arsc all
verified), v2-only signing was a real defect but not the cause (the v2+v3 build still
crashed), and the phone's installer was healthy (other APKs install).

What actually changed in the build that installs:
1. `android.enableResourceOptimizations=false` — no more renamed `res/` paths, no rewritten
   `resources.arsc`.
2. The adaptive launcher icon uses a PNG `@mipmap/ic_launcher_foreground` instead of a
   `<shape>` gradient. The installer inflates the icon for its dialog.

Both were changed together, so the exact one is not isolated. If obfuscation is ever turned
back on, re-test an install on the phone before shipping it.

### 2026-12-04, 0.3.1: voice on the device

First device run showed the voice stage dead: the shell only used the Web Speech API, and
Android WebView does not implement `SpeechRecognition` (`window.SpeechRecognition` and
`webkitSpeechRecognition` are both undefined there). Replies were spoken through
`speechSynthesis`, which the WebView also leaves without voices.

0.3.1 adds `startListening` / `stopListening` / `cancelListening` / `isRecognitionAvailable`
to `NexaNativePlugin` (Android `SpeechRecognizer`, `EXTRA_PREFER_OFFLINE` by default,
15 s cap, real error codes) and `speakWait`, which resolves only when the device TTS engine
finishes the sentence so the shell does not re-open the mic over its own voice. The shell
prefers the native path and keeps the browser path for the web/PWA build. Online speech is
opt-in: after one offline failure the mic shows "tap again for online speech" and the
choice is remembered.

Not verified yet: nothing here has been heard on the phone. It is compiled and unit-checked,
not device-verified.

### 2026-12-04, 0.3.2: voice gender, real app launching, and the lag

Device feedback on 0.3.1: the mic now works and NEXA speaks, but three things were wrong.

1. **Voice gender was ignored.** The Male/Female switch only changed the pitch of the web
   `speechSynthesis` path. `NexaBridge` now picks an installed, non-network voice whose name
   matches the gender for the chosen language and falls back to pitch (0.84 male / 1.16
   female) when the engine has no named voice. The choice is stored under `ttsGender` so the
   wake service speaks with the same voice.
2. **"Open YouTube" was answered as chat.** The reply was a Hindi sentence saying it could
   not open apps, because the sentence went straight to Gemini and no device action existed.
   `NexaNativePlugin` now has `openApp` (matches an installed launcher app by name and starts
   it) and `openUrl` (ACTION_VIEW). The shell runs `localAction()` before any chat answer, so
   open/launch/khol commands execute; a missing app is reported, and YouTube falls back to
   youtube.com. The manifest patch adds a `<queries>` launcher intent — without it Android 11+
   hides every other app from `queryIntentActivities`.
3. **Lag.** Three real causes were removed: two 75vmax layers were re-blurring every animated
   frame (`filter:blur(40px)`) over gradients that already fade to transparent; CSS colour
   variables were written every frame, forcing a full style recalc; and the orb shader
   rendered at 2x device pixels. Now: no blur on those layers, variables written only when
   the rounded colour changes, 1.5x pixels, ring and equalizer at half rate, and no work at
   all while the app is in the background.

All of it is compiled and syntax-checked. None of it is heard or measured on the phone yet.
