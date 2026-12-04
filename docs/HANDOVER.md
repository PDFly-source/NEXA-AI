# NEXA AI — Handover

Everything the next agent needs: what the product is, how the pieces fit, what is
verified working, what is only scaffolded, and the rules that keep it from breaking.

Last updated: 2026-12-04 (commit `481fd5b`). Release signing fix + APK installation
investigation added; see section 10.

---

## 1. Product and links

NEXA AI is a privacy-first personal assistant that runs as a web app, a PWA and an
Android APK. Workspace data is local to the device. There is no app-owned chat backend:
the user connects their own Gemini key.

| Thing | Where |
| --- | --- |
| Repo | `PDFly-source/NEXA-AI` (public, branch `main`, admin access) |
| Live web | https://pdfly-source.github.io/NEXA-AI/ |
| Latest debug APK | GitHub → Actions → "Build NEXA Android APK" → run → Artifacts → `NEXA-AI-debug-apk` |
| Latest signed release APK | Actions → "Build NEXA Release" → run → Artifacts → `NEXA-AI-release-apk` |
| Latest signed release AAB | same run → Artifacts → `NEXA-AI-release-aab` |
| APK verification report | same run → Artifacts → `NEXA-AI-apk-verification` (`apksigner.txt`, `zipalign.txt`, `badging.txt`) |
| Pages deploy | `.github/workflows/deploy.yml` (builds `dist/`, publishes to Pages) |

The user works in Assamese/English and tests on a real Android phone. They install the
APK manually from the Actions artifact and report what they see.

---

## 2. Architecture in one page

Two layers, one build:

```
index.html  →  src/main.tsx  →  src/App.tsx (React shell: sidebar, workspace, settings)
                                     │
                                     │ fetch(`${import.meta.env.BASE_URL}nexa-app.html?build=...`)
                                     ▼
                          public/nexa-app.html  (the real voice UI)
                          · WebGL orb (#gl), dashed ring (#ov), equalizer (#eq)
                          · 3-dot menu with six feature toggles
                          · #permModal permission/setup sheets
                          · injected into the page as #nexa-original-app
```

`App.tsx` parses the fetched HTML, moves its `<style>` blocks into `<head>`, appends its
body nodes into the reference root, then executes the single inline `<script>` so the
voice UI runs in the same document. Host ↔ shell talk through `postMessage` events:
`NEXA_HOST_CONFIG`, `NEXA_GEMINI_REQUEST/RESPONSE`, `NEXA_GEMINI_MODELS_REQUEST/RESPONSE`,
`NEXA_LEGACY_KEY_IMPORT`, `NEXA_OPEN_AI_SETTINGS`, `NEXA_OPEN_PRIVACY`,
`NEXA_NAVIGATE`, `NEXA_CLEAR_CHATS`.

`public/NEXA-reference.html` is a standalone copy of the same voice UI. It is kept in
sync by the injection script and is useful for testing the shell without React.

### Android

Capacitor 7. **The `android/` project is not committed** — the APK workflow generates it
fresh with `npx cap add android`, then installs our native layer:

```
native/android/*.java                  → Capacitor plugin + the Android services
native/android/res/**                  → accessibility config, strings, orb icon, splash mark
scripts/apply-android-native.mjs       → copies all of it into the generated project,
                                         patches the manifest, the dark launch theme,
                                         minSdk (24) and versionCode/versionName
```

Plugin methods (all called from the shell through `window.Capacitor.Plugins.NexaNative`):

| Method | What it does |
| --- | --- |
| `openAccessibilitySettings`, `openOverlaySettings`, `openNotificationSettings`, `openAppInfo`, `openBatterySettings` | open the real Android settings screens |
| `requestNotifications`, `requestMicrophone`, `requestCallScreeningRole` | runtime permission / role requests |
| `getPermissionStates` | settings flags **and** connected service state (`accessibilityService`, `listenerService`, `wakeService`, `microphone`, `callScreening`) |
| `readScreen` | active window text, password fields skipped, OTP-like values stripped, banking/payment/keyboard/settings packages refused |
| `screenAction` | `click` by text, `type` into the focused field, `scroll` up/down, `back` |
| `readNotifications`, `mediaControl` | last 40 notifications (OTP filtered), media play/pause/next/previous |
| `speak`, `stopSpeaking` | native `TextToSpeech` with language fallback |
| `startWakeService`, `stopWakeService` | the microphone foreground service with the on-device wake phrase and bubble |
| `logWebError`, `getDiagnostics` | the boot watchdog's report, Android/WebView versions, service states |
| `setTheme` | status/navigation bar colour from the active orb theme |

Service classes: `NexaAccessibilityService`, `NexaNotificationListener`, `NexaVoiceService`,
`NexaCallScreeningService`, with `NexaBridge` holding the blocked-package list, the OTP
filter, TTS and the settings helpers.

The **Device powers** screen (`src/components/NativePanel.tsx`, sidebar → Device powers)
calls every one of them and prints the raw JSON answer, so a phone test needs no adb.

## 3. The 3-dot toggle flow (recent, important)

The six toggles in the 3-dot menu are `sr` (Screen reading), `sc` (Screen control),
`hey` (Hey NEXA), `bub` (Bubble), `call` (Call assistant), `notif` (Notification access).

Tapping one when it is off does **not** switch it on. It opens `#permModal`:

- privacy summary ("NEXA will not read passwords or OTPs…"),
- requirement rows with `✓ Allowed` or an `Allow` button that fires the native intent,
- numbered OEM-aware setup steps (Realme/Oppo/Xiaomi restricted settings, auto-start,
  battery),
- shortcut buttons (`Open app info`, `Open battery & auto-start settings`),
- sticky footer with `Cancel` and the primary action.

The switch only stays on when the requirement is really granted: the primary action opens
the setting, marks the toggle optimistically, and on return to the app
(`visibilitychange`) re-reads `getPermissionStates` and switches the toggle back off with
a toast if the permission is still missing. In a browser the sheet is fully rendered with
`Android only` pills and a capability note, so every flow can be demoed on web.

Source of truth: `scripts/perm-modal/perm-modal.css` and `scripts/perm-modal/perm-modal.js`.
They are inlined into both HTML copies by:

```sh
node scripts/inject-perm-modal.mjs   # idempotent: strips the old block, inserts the new one
```

**Never hand-edit the injected block** — the next injection overwrites it.

---

## 4. Build, validate, deploy

```sh
npm install
npm run build                 # tsc -b && vite build  → dist/
npm run validate:nexa-shell   # guards the shell (see gotchas)
npm run typecheck
```

CI on every push to `main`:

| Workflow | What it does |
| --- | --- |
| `ci.yml` | install, typecheck, build |
| `validate.yml` | `validate:nexa-shell` |
| `deploy.yml` | builds and publishes `dist/` to GitHub Pages |
| `android-apk.yml` | builds the debug APK (path-filtered: `src/**`, `public/**`, `package.json`, `capacitor.config.ts`, the workflow itself) |
| `android-release.yml` | signed release APK + AAB, `workflow_dispatch` or a `v*` tag; now fails the run unless `apksigner` verifies v1+v2+v3 and `zipalign -c 4` passes |

**CI does not run `npm run smoke`.** The headless smoke suite (`scripts/smoke/check.mjs`,
24 assertions) is a local/manual tool; it needs a Chrome started with
`--remote-debugging-port` and is not wired into `ci.yml`, `validate.yml` or either APK
workflow. Treat a green CI run as "typechecks, builds, shell validated" only.

Check runs with the GitHub connector, or:

```sh
curl -s -H "Authorization: Bearer $GITHUB_ACCESS_TOKEN" \
  "https://api.github.com/repos/PDFly-source/NEXA-AI/actions/runs?per_page=5"
```

---

## 5. Verified working (checked, not assumed)

- Live Pages site renders the full voice stage: orb canvas `#gl`, ring `#ov`,
  equalizer `#eq`, six toggles, `#permModal` present. Checked in a headless Chrome at
  412×892 with zero JS exceptions and zero failed requests.
- The same `dist/` renders identically when served from the web root (how the APK loads
  it) and from `/NEXA-AI/` (how Pages serves it).
- Permission sheets: every toggle opens its own sheet; `Cancel` leaves the toggle off;
  the primary action turns it on; the native path was exercised with a stubbed
  `Capacitor.Plugins.NexaNative` — `openAccessibilitySettings` fires on row click and on
  confirm, `getPermissionStates` is re-read on return, and the toggle reverts to off when
  the permission is still missing.
- APK debug build is green with the plugin registered (commit `9d99151`, run
  `47325077661`, artifact ~4.4 MB), which proves the Java compiles and `MainActivity`
  registers `NexaNative` before `super.onCreate`.
- Orb/ring/equalizer rendering fix, premium glass equalizer, build-stamped shell loading.

## 6. Not verified / not built (do not claim these)

- **Nothing has been run on a physical phone in this environment.** The APK white-screen
  fix is verified by reproducing the failure mode (serving `dist/` at the web root) and
  by a green build, not by installing the artifact.
- The native Android services **do exist** in `native/android/` and are compiled into both
  APKs: `NexaAccessibilityService` (screen read + click/type/scroll), `NexaNotificationListener`
  (last 40 notifications, OTP filtered, media controls), `NexaVoiceService` (microphone
  foreground service, wake phrase, bubble), `NexaCallScreeningService` and `NexaBridge`
  (TTS, settings intents, blocked-package list). What is missing is not source code, it is
  **on-device evidence**: none of them has been exercised on the owner's phone yet.
  Anything in this file that says "the services do not exist" is stale.
- Call assistant scope: `NexaCallScreeningService` only **announces** an incoming call with
  native TTS. It never answers, never rejects, never records, and it has no automatic
  answer/end capability. Do not describe it as a call assistant that handles calls.
- Release APK installation: **resolved.** The 0.3.0 release builds made the phone's package
  installer crash; the compat build (no AGP resource obfuscation, PNG adaptive-icon
  foreground, v2+v3) installed and opened on the owner's Android 16 Infinix. The two changes
  went in together, so which one mattered is not isolated — re-test on the phone before
  re-enabling resource obfuscation.
- Voice on the device is **not verified**. 0.3.1 routes the mic and the spoken reply through
  the native bridge (`startListening`, `speakWait`) because Android WebView has no Web
  Speech API; that is compiled and syntax-checked, not heard on hardware.
- Browser speech recognition only listens while the page is open and only in
  Chrome-family browsers.
- Gemini needs the user's own API key; without it the assistant answers locally/limited.

---

## 7. Gotchas — these break the app if ignored

0. **The launch theme must never be white again.** `splash.png` in the Capacitor template
   is pure white and the launch theme used it as `android:background`, so a slow or failed
   start showed an unexplained white screen. `scripts/apply-android-native.mjs` replaces
   that theme with `#04040A` plus the orb mark, sets a dark `windowBackground`, and
   `capacitor.config.ts` sets a dark WebView `backgroundColor`. The ES5 watchdog in
   `index.html` paints the real error if the app still cannot start.

1. **`base: "./"` in `vite.config.ts` is load-bearing.** Absolute `/NEXA-AI/...` URLs made
   the APK a blank white screen because Capacitor serves the bundle from
   `https://localhost/`. Never reintroduce absolute paths in `index.html`,
   `manifest.webmanifest`, `sw.js` or source code. Test with `dist/` served at the root.
2. **`public/nexa-app.html` must keep exactly one inline `<script>`** and stay above
   60 KB — `scripts/validate-nexa-shell.mjs` asserts both, plus required element ids,
   host bridge event names, WebGL/SpeechRecognition/AudioContext usage, and that the
   API-key field is read-only in the embedded shell.
3. **No service worker inside the native shell.** `src/main.tsx` skips registration when
   `Capacitor.isNativePlatform()` is true; a worker there only caches a stale shell.
4. **Android native code goes in `native/android/`**, not in a committed `android/`
   folder. The workflow regenerates the project every build; anything else is lost.
5. `package-lock.json` and `tsconfig.tsbuildinfo` stay out of the repo (see `.gitignore`).
6. The APK workflow is path-filtered on `src/`, `public/`, `native/`, `scripts/`,
   `package.json`, `capacitor.config.ts` and the workflow itself. Touching only docs or
   other `.github` files will not rebuild the APK; use `workflow_dispatch` if you need one.
   `native/**` and `scripts/**` are in the list because the Java layer and the manifest
   installer live there: a native fix that does not rebuild the APK is not shipped.
7. Keep `public/NEXA-reference.html` in sync — the injection script updates both copies,
   so run it rather than editing one by hand.
8. **The shell is mounted inside the React workspace, so class names are shared.**
   `src/styles.css` also ships `.brand` (`padding:0 7px 30px`), `.send` and
   `.listening` (`!important` pink). Those rules landed on the shell: the NEXA wordmark
   was pushed 15 dp above the header row and the whole app turned pink while listening.
   Shell-only classes now carry the `nx-` prefix (`nx-brand`, `nx-send`, `nx-listening`)
   and `scripts/validate-nexa-shell.mjs` fails if the bare names come back. Any new shell
   class must be checked against `src/styles.css` first.
9. **One voice preference, one store.** The workspace page writes
   `nexa-ai.capabilities.v1` (`voice`: male/female/system, `language`), and the shell reads
   the same key at speak time (`voiceGender()` / `voiceLang()`). `nexa-prefs` is only a
   mirror for older builds. Two stores is what made the settings screen say Female while
   the phone spoke male. `normaliseGender()` keeps "system" neutral: it must never fall
   through to a male voice.
10. **Android 15 draws edge to edge.** `MainActivity` insets the web view by the system
    bars and the keyboard, otherwise the header sits under the clock and the battery icons.
11. **"Open <app>" is not "tap <app>".** App launching runs before the screen-tap branch in
    `src/lib/voice-commands.ts`, and the app name is stripped of command words
    (`cleanAppTarget`, `normaliseAppQuery`). Without that, "Instagram open kardo" searched
    for an app literally called "instagram open". `openApp` also resolves known packages
    first and falls back to the app's website when it is not installed.

---

## 7b. Brand assets, splash and the command router

- **Icons** are generated, never hand-edited: `python3 scripts/brand/generate-icons.py`
  reads `assets/brand/nexa-emblem.png` and writes every web icon (`public/icons/*`),
  `public/icon.svg`, all five Android densities (`ic_launcher`, `ic_launcher_round`,
  `ic_launcher_foreground`) and `drawable-nodpi/nexa_splash_logo.png`. The adaptive
  foreground keeps the mark inside the 66dp safe zone (measured: 60%).
- **Splash, web:** `index.html` ships static markup plus CSS, so the brand is painted
  before the bundle parses; the canvas particle wordmark is optional and the progress bar
  only moves on real milestones (script ran → module loaded → interface mounted). Classes
  are `nxsp-` prefixed for the same reason the shell uses `nx-` (gotcha 8).
- **Splash, app:** the Android launch theme points at `@drawable/nexa_splash_logo` on
  `#03031A`; the WebView then shows the same HTML splash, so there is no white frame and
  no second, different logo.
- **Commands** all live in one router: `commandAction()` in `public/nexa-app.html`,
  published as `window.NexaShell.run`. `src/lib/voice-commands.ts` delegates to it when the
  shell is mounted, so the mic, the wake word and the Device-powers box cannot drift apart.
  Native side: `setAlarm`, `setTimer`, `createCalendarEvent`, `torch`, `volume`,
  `ringerMode`, `battery`, `openSettingsPanel`, `clipboard`, `camera`, `dial`, `map`,
  `webSearch`, plus `screenAction` home/recents/screenshot/notifications. See
  `docs/COMMANDS.md` for the full list and the honest browser limits.

---

## 8. Local test recipes

```sh
# Pages-style mount
ln -sfn "$PWD/dist" /tmp/serve/NEXA-AI
python3 -m http.server 8123 --directory /tmp/serve      # → http://127.0.0.1:8123/NEXA-AI/

# APK-style mount (web root, this is what the WebView sees)
cp -r dist/. /tmp/nativeroot/
python3 -m http.server 8125 --directory /tmp/nativeroot # → http://127.0.0.1:8125/
```

Headless checks used during this work live in `scripts/smoke/` (see its README): they
assert the shell mounts, the orb/ring/equalizer exist, every toggle opens a sheet, and the
native bridge calls fire. They need a Chrome started with `--remote-debugging-port`.

---

## 9. Where to look first for a bug report

| Symptom | First place |
| --- | --- |
| White/blank screen | `vite base`, failed `fetch` of `nexa-app.html`, JS exception in the shell |
| Orb/ring/equalizer missing | the `requestAnimationFrame(loop)` chain in `nexa-app.html`, and the `persistKey` declaration (must be `let`, it is reassigned) |
| Stale UI after a deploy | service worker cache version in `public/sw.js`; hard reload with `?v=…` |
| Toggle flips but nothing happens | expected: the sheet is the gate, the Android service is not built |
| Permission sheet does not open settings | plugin not registered in `MainActivity`, or the APK predates `scripts/apply-android-native.mjs` |
| Wordmark above the header row, or pink screen while listening | a `src/styles.css` class colliding with the shell; see gotcha 8 |
| Header under the clock/battery on Android 15 | `keepHeaderBelowSystemBars()` in `MainActivity` |
| "Open Instagram" says it cannot find the app | `cleanAppTarget` / `normaliseAppQuery` / `KNOWN_APPS`, and the `<queries>` block in `apply-android-native.mjs` |
| Male and Female sound the same | `pickVoice` in `NexaBridge` and `voiceGender()` in the shell (gotcha 9) |
