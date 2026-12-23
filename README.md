## Current baseline — v1.0.9 (versionCode 10009), audited 2026-12-06

> This current-baseline note supersedes any older release/version summary further below in this historical document.

- Latest main source commit at audit: `ab8557eb01920ac77ba6c11c0234badcd53ecfaf`.
- Current production release: [v1.0.9](https://github.com/PDFly-source/NEXA-AI/releases/tag/v1.0.9), package `ai.nexa.personal`, versionCode `10009`, minSdk 24, targetSdk 35.
- Signed APK: [NEXA-1.0.9-release-signed.apk](https://github.com/PDFly-source/NEXA-AI/releases/download/v1.0.9/NEXA-1.0.9-release-signed.apk).
- AAB: [NEXA-1.0.9-release.aab](https://github.com/PDFly-source/NEXA-AI/releases/download/v1.0.9/NEXA-1.0.9-release.aab).
- APK SHA-256: `91348085b5835872b9b9fcf412278de2fa19f33a3d13064415de6a58e4e6fdc6`.
- APK v2 and v3 signatures verified; zipalign successful. Production signer SHA-256 remains `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de`.
- Signed release workflow [47657453517](https://github.com/PDFly-source/NEXA-AI/actions/runs/47657453517), CI [47657040156](https://github.com/PDFly-source/NEXA-AI/actions/runs/47657040156), Android debug build [47657040090](https://github.com/PDFly-source/NEXA-AI/actions/runs/47657040090): all succeeded for the latest main commit.
- **Final target after the 10 phases: NEXA AI v1.1.0 / versionCode 10100.** Do not dispatch a production release until the owner explicitly approves.
- Preserve the current Orb, package ID, signing certificate and user data. Keep the in-app Gemini API-key Add/Test/Update/Remove experience.
- Product modes: Offline First + Online First + Auto Hybrid. Google AI Studio/Gemini is the online provider. Cloudflare may be used except **R2 is prohibited**.
- Phase 1 audit report: [docs/PHASE-1-AUDIT-v1.0.9.md](docs/PHASE-1-AUDIT-v1.0.9.md).
- Important open security findings: current Gemini requests send the key directly to Google's API using a URL query parameter; encrypted-preferences initialization falls back to plain SharedPreferences. Remediate before the Cloudflare proxy integration and add regression tests.
- Device runtime features remain NOT TESTED unless separately evidenced on the target device. CI/signing success is not device verification.

---

## Published production release v1.0.7 — 2026-12-06

Owner approved with `DEPLOY-PRODUCTION`. Release: https://github.com/PDFly-source/NEXA-AI/releases/tag/v1.0.7
(tag on `4bc06cf`).

- Assets: `NEXA-1.0.7-release-signed.apk` (48,355,832 B), `NEXA-1.0.7-release.aab` (21,279,827 B),
  `NEXA-1.0.7-signature-verification.txt`.
- Build facts: package `ai.nexa.personal`, versionName 1.0.7, versionCode 10007, minSdk 24,
  targetSdk 35, APK SHA-256 `8e0091bdae6887b3d5ebeafca764e23f239c32984e0240adde19acbb89b4ef58`,
  AAB SHA-256 `76ce83e3a7c774eeb7c46954d02df5e694f349ed911c1b69df957362d3ddba6f`,
  v2 + v3 verified, zipalign OK, signer certificate unchanged (`36fa115f…22de`), so it installs
  over 1.0.6 and keeps user data. Workflow run 47645658362. The published APK was re-downloaded
  and its SHA-256 matched.
- Root cause fixed: a rejected Gemini request (invalid tool schema or wrong Live model) returned a
  silent null, so chat said "Abhi jawab nahi mila" and Self Test stayed amber. Now the client
  retries without tools on HTTP 400, reports the real HTTP reason in Self Test, and tries the
  native-audio Live model before the 2.0 live fallback.
- **Not device-tested.** Whether Google accepts the Live model names for this key, and every
  wake/bubble/tool behaviour, still needs the Infinix run.

## Published production release v1.0.6 — 2026-12-06

Owner approved with `DEPLOY-PRODUCTION`. Release: https://github.com/PDFly-source/NEXA-AI/releases/tag/v1.0.6
(tag on `89f52c6`).

- Assets: `NEXA-1.0.6-release-signed.apk` (48,355,832 B), `NEXA-1.0.6-release.aab` (21,275,953 B),
  `NEXA-1.0.6-signature-verification.txt`.
- Build facts: package `ai.nexa.personal`, versionName 1.0.6, versionCode 10006, minSdk 24,
  targetSdk 35, APK SHA-256 `e180c98fa9de7431cfc022f943917dca63bc216978f4bbbfe0624bf8ee9fe6a6`,
  AAB SHA-256 `49c809220a3faa9ca4256dea48acc2978e13f886f7543a034a7d61455f4d3749`,
  v2 + v3 signatures verified, zipalign OK, signer certificate SHA-256
  `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de` (unchanged from 1.0.5, so it
  installs over the existing app and keeps user data). Workflow run 47641248001.
- The published asset was re-downloaded and its SHA-256 matched the build.
- **Not device-tested.** Wake word, the 27 tools, the Self Test checklist, the key field and the
  new orb are source- and CI-verified only. Full 128-tool parity, neural TTS and per-fact memory
  editing remain open.

## v1.0.6 (versionCode 10006) — key field, lit orb, wake model download, opaque type mode

- **API key:** `NexaField` sets text, cursor, placeholder and container colours explicitly, so
  typed text is white on obsidian instead of invisible. The key field is always editable (masked
  with `PasswordVisualTransformation`, never a value of bullets), with **Save Key**, a **Remember
  API key** toggle backed by a session-only fallback, and a green `API key saved ✓ (AIza...xxxx)`
  pill. Single source of truth: `NexaPrefs.geminiKey` (EncryptedSharedPreferences), which
  `NexaAiClient`, the Live session, type mode and Self Test all read.
- **Type mode:** opaque `#06060C` sheet, one tap = one send (1200 ms debounce), live key read, and
  an `Add API Key` shortcut into Profile & Settings when the key is empty.
- **Orb:** lit plasma sphere — accent bloom, magenta-to-violet body gradient, two drifting swirls,
  specular highlight and rim light — under the existing rotating tick ring and counter-rotating
  cyan dotted ring.
- **Wake model:** `NexaWakeModel.download` reports real 0-100 progress. The main screen and the
  Turn on Hey NEXA modal show a `Download Hey NEXA model` pill with a progress bar and start the
  service themselves; the status line shows `Tap the mic to start` instead of claiming a listener
  that cannot start.
- **Verified:** NEXA CI and the Android debug APK build are green on `ea414a8`. No signed release
  was built; that still needs `DEPLOY-PRODUCTION`. Nothing here is device-verified yet.

## Published production release v1.0.5 — 2026-12-06

Owner approved with `DEPLOY-PRODUCTION`. Release: https://github.com/PDFly-source/NEXA-AI/releases/tag/v1.0.5
(tag `v1.0.5` -> commit `a9cfdac`).

- Assets: `NEXA-1.0.5-release-signed.apk` (48,355,822 B, SHA-256
  `c3edb23ed2c0b5ab1b9a77f47d3876f028a2941c697e5f8395b5e3dd8b6d2c90`),
  `NEXA-1.0.5-release.aab` (21,266,407 B, SHA-256
  `09c151982376c316cad3764c5e7a8e375adcc19c752a2f6d20d4ba5e3f209345`) and
  `NEXA-1.0.5-signature-verification.txt`.
- Build: signed release run 47638003106 on `a9cfdac`; versionName 1.0.5 / versionCode 10005,
  package `ai.nexa.personal`, minSdk 24, targetSdk 35, v2 + v3 verified, zipalign OK,
  certificate SHA-256 `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de`
  (unchanged production identity, installs over the existing app and keeps user data).
- The published asset was downloaded again and hashed: it matches the verified build exactly.
- Device status: NOT TESTED. CI and signing are proven; wake word, permissions, tools and the new
  UI still need the on-device checklist on the Infinix Android 16 phone.
- Known gaps: 27 native tools implemented (not the full 128), neural TTS not shipped, memory screen
  can clear facts but not edit a single fact.

## v1.0.5 (versionCode 10005) — studio UI, settings popover, profile and self test

- **UI:** ambient radial glow tinted by the orb colour, glass circular top bar (canvas glyphs,
  no icon-font dependency), orb halo with rotating tick ring and counter-rotating cyan dotted
  ring driven by real RMS, live status row, waveform pill and green call controls with side
  mute and camera buttons.
- **Settings popover:** Colour (12 swatches, live accent), Screen reading, Screen control,
  Hey NEXA (starts the service and opens the Ready/Allowed modal), Bubble on Hey NEXA,
  Call assistant, Notification access — all wired to NexaPrefs and the real services.
- **Profile & Settings:** name, Male/Female voice, masked Gemini key with Show/Clear,
  memory box, saved facts, reminders, routines (run sends the routine text to the session),
  `Created by Prasanta (PKD) • NEXA Developer` footer and Self Test.
- **Self Test:** live HTTPS check of the saved Gemini key, memory check and the 13 permission
  rows with real OS state and working Fix buttons.
- **Tools:** 27 declarations now, twelve added (read_screen, tap_text, type_text, open_url,
  web_search, map_location, draft_sms, find_contact, vibrate, network_status, set_brightness,
  set_dnd). Manifest gains call log, SMS, exact alarm, DND and write-settings permissions.
- **Verified:** CI run 47633973831 and Android APK build run 47633973843 both green on d2f258a.
  No signed production APK is published: that waits for the owner's `DEPLOY-PRODUCTION`.
- **Not done:** full 128-tool parity (27 of them are real), neural TTS, per-fact memory editing
  (the screen can clear memory, not edit one fact), and every device test is still NOT TESTED.

## v1.0.1 — pure native Kotlin + Compose, zero WebView — 2026-12-06

The hybrid layer is gone. `android-native/` is a real Gradle project: `MainActivity` is a
`ComponentActivity` rendering Compose, the session lives in `NexaWakeService`, and no WebView,
Capacitor or JavaScript bridge exists anywhere in the app. The old shell is archived in
`legacy/` and no workflow builds it. Full map: [docs/PURE-NATIVE.md](docs/PURE-NATIVE.md).

- **One state machine, one microphone owner:** `PASSIVE_WAKE → WAKE_DETECTED →
  HANDOFF_150MS → ACTIVE_LISTENING → THINKING_OR_EXECUTING → SPEAKING_WITH_BARGE_IN →
  FOLLOWUP_4S → TEARDOWN_TO_WAKE`, with the exact 150 ms handoff after "Hey NEXA".
- **Call-style sessions:** exclusive audio focus, `MODE_IN_COMMUNICATION`, speaker routing,
  `AcousticEchoCanceler` + `NoiseSuppressor` on the capture session, and a
  `Notification.CallStyle.forOngoingCall` notification with a chronometer and working Mute;
  Hang Up ends the session and restores `MODE_NORMAL`.
- **Live bubble:** 58dp overlay with real-amplitude equalizer bars, state-coloured ring,
  edge snapping, and a tap menu whose Mute, Stop and Open NEXA all drive the service.
- **Native pipeline:** `NexaRouter` fast path → `NexaAiClient` (Gemini function calling, 3 tool
  rounds) → `NexaTools` (15 actions) → `NexaTts` sentence chunks with barge-in. On-device SQLite
  memory and encrypted preferences; the Gemini key never leaves the phone except as the request.
- **Version 1.0.1 / versionCode 10001**, same `applicationId` `ai.nexa.personal` and the same
  release keystore, so it upgrades in place. Built APK reports
  `package: ai.nexa.personal versionCode=10001 versionName=1.0.1`.
- **CI:** native guard job (no WebView/Capacitor/JS bridge, version + manifest facts, state
  machine + CallStyle + AEC present) and a Gradle debug build, both green. Signed release is
  owner-gated on `DEPLOY-PRODUCTION`.
- **Not device-verified:** wake reliability, barge-in feel, CallStyle on Infinix XOS and battery
  drain still need the phone. The voice path is REST + chunked TTS, not the Live socket yet.

## v1.0.0 — Rox-grade engine, signed build — 2026-12-05

NEXA now runs the two-brain architecture the Rox blueprint asks for, while the orb and Type
Mode stay exactly NEXA's own. Full blueprint-to-code map: [docs/ROX-PARITY.md](docs/ROX-PARITY.md). The full architecture reference is [docs/ROX-AI-A-TO-Z.md](docs/ROX-AI-A-TO-Z.md).

- **Real function calling.** `NexaAi` sends the tool schema from the new `NexaTools` to
  Gemini, receives a `functionCall`, runs it on the phone, hands the real result back and only
  then speaks. Complex commands ("WhatsApp Rahul I'm coming in 10 mins", "play Arijit Singh on
  YouTube", "set alarm 6:30") no longer come back as descriptions of what NEXA could do.
- **15 native tools.** open app, torch, volume, media, call, alarm, timer, settings panel,
  WhatsApp send, YouTube play, device status, screen actions (back/home/recents/screenshot/
  notifications/scroll), remember, recall, save contact. Every tool reports the truth: a
  refused permission is spoken as a refusal.
- **Hands-free WhatsApp and YouTube.** `NexaAccessibilityService` gained `clickSendButton()`
  and `clickFirstVideoResult()`, so NEXA types the message and taps Send itself, or starts the
  first YouTube result. With accessibility off it says the message is typed and one tap is
  needed instead of pretending it was sent.
- **Streaming speech with barge-in.** New `NexaSpeech` splits an answer on `. ! ? 。। ॥`,
  speaks the first sentence immediately and chains the rest. A tap on the orb, or a new turn,
  invalidates the queue so a stale sentence can never talk over the owner.
- **On-device memory.** New `NexaMemory` (SQLite, private storage) keeps the last 400 turns,
  owner facts and contact aliases, and hands the last 8 turns to the model as context. Contact
  numbers are resolved on the phone and never placed in a request.
- **EXECUTING orb state.** The orb now flashes emerald while a real device action runs, and the
  shell exposes `window.nexaUI.setState/setAudioLevel/appendMessage/flash` for the native side.
- **Version 1.0.0**, versionCode 10000 (from `package.json`), package `ai.nexa.personal`
  unchanged so the release upgrades in place and keeps user data.
- **Verification:** `typecheck`, `validate:nexa-shell`, `check:native-contract` (34 bridge
  calls, 72 plugin methods), `build` and `smoke:all` (116/122; the 6 failures are the
  pre-existing device-gate rows that a stubbed bridge cannot exercise) all pass locally. The
  native layer compiles against `android-35` + OkHttp/Vosk/JNA. Signed APK/AAB: see the
  release run linked in the handover.
- **Not device-verified.** Wake, background answers, WhatsApp/YouTube automation, streaming
  feel and battery drain still need the Infinix Android 16 run. CI and the signature report
  are not device evidence.

## v0.9.9 — real background answers from the saved key — 2026-12-05

- **Background/bubble AI answers.** New `NexaAi.java` calls Gemini REST (`gemini-2.5-flash`,
  then `gemini-2.0-flash`, then `gemini-flash-latest`) with the key already stored on the phone,
  so a bubble or cold "Hey NEXA" question is answered without any WebView.
- **No dead fallback.** `NexaWakeService` tries the Live socket, then REST, then speaks a short
  honest line ("Gemini key add karo AI connections me..."). The shell's
  "Connect your AI service in NEXA_ENDPOINT" answer is gone: it now asks the native side
  (`askAi`) or tells the owner to add a key.
- **Key hydration.** The shell reads the stored key at boot through the new `getAiConfig` bridge
  method and accepts it in the AI wrap, so a key saved once works in every surface.
- **Verified build:** release run 47520312055 on commit `6e986f5` produced versionName 0.9.9 /
  versionCode 909; v2 + v3 signatures verified, zipalign OK, signer cert SHA-256
  `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de` (unchanged). Checksums are in
  the release asset and in this section's build report. No GitHub Release published: that needs
  `DEPLOY-PRODUCTION`.
- **Still open:** device verification of the bubble/wake answers, and the `android-apk.yml` debug
  job hit a transient Maven resolution failure for `kotlin-stdlib-jdk8` while the release build of
  the same commit succeeded (PR #5 targets this).

## Published production release v0.9.8 — 2026-12-05

Owner approved with `DEPLOY-PRODUCTION`. Release: https://github.com/PDFly-source/NEXA-AI/releases/tag/v0.9.8
(tag `v0.9.8` on commit `bcc7b84`, signed build workflow run 47517935561).

| Asset | Size | Notes |
| --- | --- | --- |
| `NEXA-0.9.8-release-signed.apk` | 43,611,937 B | SHA-256 `204dab08f2179ef067d29652170be906a5027e770d5dcb3ce1fc6cb7da640203` |
| `NEXA-0.9.8-release.aab` | 18,488,773 B | SHA-256 `27438a0dd9934e1b1609944e4ade64b161cb82a8da810c6af7ae34d5a149a6e0` |
| `NEXA-0.9.8-signature-verification.txt` | 1,323 B | apksigner + zipalign report |

versionName 0.9.8, versionCode 908, package `ai.nexa.personal`, minSdk 24, targetSdk 35.
v2 + v3 signatures verified, zipalign OK, signer certificate SHA-256
`36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de` — unchanged from v0.9.7, so the
release installs over the existing app and keeps user data.

Device status: the APK is published, but **no physical-device test has been run for 0.9.8**. Command
execution in every language, long-session wake behaviour and the crash containment are still
NOT TESTED on the Infinix Android 16 phone. CI, smoke (122 checks, stubbed bridge) and the signing
report are the only evidence attached to this release.

## v0.9.8 — device command execution and crash containment — 2026-12-05

- **Issue #1 (command execution).** Every input now passes a deterministic device gate inside
  `reply()` before any model call: typed chat, in-app voice, wake/bubble and the shell bridge.
  `open <app>` works in English, Hinglish, Hindi, Bengali and Assamese through
  `NexaNative.openApp`, which resolves the alias list first and then scans installed launcher
  activities, so any app on the phone can be opened. Settings panels, torch, volume, alarms,
  timers, dial, camera and screen actions run through the same gate. If a model still answers
  with a refusal ("I cannot open ..."), the reply is detected and replaced by the real action.
  `NexaLocalRouter` gained the same installed-app resolution so cold-background wake behaves
  identically with the WebView closed.
- **Issue #2 (crash).** `NexaCrashGuard` installs a process-wide uncaught-exception handler from
  `MainActivity.onCreate`: it logs every failure with the `NexaCrash` tag, records the last one
  for diagnostics, and contains background-thread failures (audio, overlay, socket, recogniser)
  so they no longer kill the process. Main-thread failures still reach the platform handler.
- **Verified in source:** `typecheck`, `validate:nexa-shell`, `check:native-contract`, `build`,
  and `smoke:all` 122/122 on both mounts (stubbed bridge — not device evidence).
- **Not verified:** on-device behaviour of each command and of the crash fix. That needs the
  owner's Infinix Android 16 run.
- **Release safety:** no production dispatch without the owner's exact `DEPLOY-PRODUCTION`.

## Owner-confirmed v0.9.7 status — 2026-12-05 11:24 UTC

- Owner supplied an Android App info screenshot showing **NEXA AI 0.9.7 installed** and explicitly confirmed that **signing verification is complete**.
- Record signing as **OWNER-CONFIRMED**. The screenshot proves the installed version display only; it does not show versionCode, APK SHA-256, signature scheme, signer certificate fingerprint or the verification workflow. Do not invent those values; attach the actual verification report/artifact metadata when available.
- Main source/package version: v0.9.7; audited source commit [b6ab0aa](https://github.com/PDFly-source/NEXA-AI/commit/b6ab0aa9c6b1313aa23b62e063c696533f466873). Documentation commits follow this code commit.
- Source CI #47512239763, Pages #47512239715 and Android debug APK #47512239758 passed for b6ab0aa.
- Screenshot confirms app installation/version display, not wake-word, background service, microphone, Gemini Live, permissions, voice, battery or other feature runtime. Feature-level device acceptance remains pending unless separately demonstrated.
- Seven open PRs: #20 Voice Pack Pro (draft), #18 native Android foundation (draft), #16 Profile & Memory, #13 PDF/DOCX imports, #10 Gemini model discovery, #6 encrypted vault import, #5 Gradle dependency resilience. #13/#6 overlap and need reconciliation.
- Voice Pack Pro neural runtime/model integration remains incomplete; device TTS is the free-form fallback. Assamese neural TTS is not shipped.
- Never dispatch another production release without exact owner approval `DEPLOY-PRODUCTION`. Preserve package `ai.nexa.personal` and production signing identity.

## Latest owner-confirmed release status — 2026-12-05 11:24 UTC

- **Installed app version:** NEXA AI **v0.9.7**. The owner supplied an Android App info screenshot showing app name NEXA AI and version 0.9.7.
- **Signing:** the owner explicitly confirms that signing verification has completed. Record this as **OWNER-CONFIRMED**. This chat screenshot shows the installed version only; it does not expose APK signature scheme, signer certificate fingerprint, APK checksum, versionCode, or the verification workflow/artifact. Do not invent those details. Attach/record the release verification report and artifact metadata when available.
- **Source:** package.json reports version **0.9.7**; audited source commit [b6ab0aa](https://github.com/PDFly-source/NEXA-AI/commit/b6ab0aa9c6b1313aa23b62e063c696533f466873). The docs-only commits follow it.
- **Source workflows:** CI #47512239763, Pages #47512239715, Android debug APK #47512239758 all passed for source commit b6ab0aa.
- **Device evidence:** screenshot confirms installation/version display on Android. It does not establish wake-word, background service, microphone, Gemini Live, permissions, voice, battery or other feature runtime. Those remain pending unless separately demonstrated.
- **Open PRs at audit:** #20 Voice Pack Pro (draft), #18 native Android foundation (draft), #16 Profile & Memory, #13 PDF/DOCX imports, #10 Gemini model discovery, #6 encrypted vault import, #5 Gradle dependency resilience. #13/#6 overlap and need reconciliation.
- **Voice Pack Pro:** neural inference runtime/model integration remains incomplete; device TTS is the free-form fallback. Assamese neural TTS is not shipped.
- **Release safety:** no new production dispatch without the owner's exact `DEPLOY-PRODUCTION` approval. Preserve package `ai.nexa.personal` and production signing identity.

**Latest source and owner-confirmed installed release:** v0.9.7 (`b6ab0aa`). Owner confirms signing verification completed; see the evidence boundary above.

## Latest source audit — 2026-12-05 11:00 UTC

- **Main source:** v0.9.7, commit [b6ab0aa](https://github.com/PDFly-source/NEXA-AI/commit/b6ab0aa9c6b1313aa23b62e063c696533f466873). Package version confirmed from `package.json`.
- **Latest release:** v0.9.7, installed on the owner's device and signing verification owner-confirmed. Exact signature scheme, certificate fingerprint, checksum and versionCode are not present in the supplied screenshot.
- **Latest commit workflows all PASS:** [Pages #47512239715](https://github.com/PDFly-source/NEXA-AI/actions/runs/47512239715), [Android debug APK #47512239758](https://github.com/PDFly-source/NEXA-AI/actions/runs/47512239758), [CI #47512239763](https://github.com/PDFly-source/NEXA-AI/actions/runs/47512239763). Jobs: Pages build/deploy, Android debug, CI validate/smoke — all completed successfully.
- **v0.9.7 changes:** wake service only reports active after Android accepts its foreground claim; the Hey NEXA switch reverts to OFF and stops partial startup when activation fails; generated service manifest explicitly enables `NexaWakeService`. The banking-shield audit found the null/empty/system UI/HOME/self-package handling already present in the prior source.
- **Physical Android 16 / Infinix validation:** PENDING OWNER DEVICE TEST. No CI result proves wake reliability, microphone ownership, background survival, audio quality, permission flow or OEM battery behaviour.
- **Open PRs (7):** #20 Voice Pack Pro (draft), #18 native Android foundation (draft), #16 Profile & Memory, #13 PDF/DOCX import, #10 Gemini model discovery, #6 encrypted vault import, #5 Gradle dependency resolution. #13 and #6 overlap and must be reconciled before merging.
- **Voice Pack Pro:** neural runtime/model integration remains incomplete; current free-form voice uses device TTS. Assamese neural TTS is not shipped.
- **Release gate:** never create another production release without the owner's exact `DEPLOY-PRODUCTION` approval. Preserve package ID `ai.nexa.personal` and the production signing certificate.

## Live voice model

`AI connections` exposes a `Live voice model` field (default `gemini-3.8-live`). The value is mirrored to Android preferences and used by the cold-background wake service. The active Gemini key is mirrored to the phone when saved; browser Remember preference controls only browser-side persistence.

Voice Pack v3 remains 111 lines / 444 clips (English + Hindi, male + female; about 65% fixed-line coverage). Free-form speech still uses device TTS; **Assamese neural TTS is not shipped**.
---

# NEXA

**v1.0.3 — pure native, live neural voice, newer wake engine.** Kotlin + Jetpack Compose, no WebView. Voice is
Gemini Live speech-to-speech (16 kHz up, 24 kHz down) with true barge-in. See
[docs/PURE-NATIVE.md](docs/PURE-NATIVE.md).
 AI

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

These capabilities have source implementations and are packaged into the Android app where noted, but implementation and CI compilation are not proof of runtime behaviour. The owner's latest confirmed physical result remains v0.7.0 fresh install / first launch / upgrade on Android 16. v0.9.7 is confirmed installed; upgrade and native feature behaviour remain pending device validation.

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

## Current validation boundary — 2026-12-05

- Latest main source is v0.9.7 at [b6ab0aa](https://github.com/PDFly-source/NEXA-AI/commit/b6ab0aa9c6b1313aa23b62e063c696533f466873). CI, Pages and Android debug APK workflows for this commit passed (runs 47512239763, 47512239715, 47512239758).
- Owner confirms v0.9.7 signing verification and supplied an Android App info screenshot showing installed version 0.9.7. The screenshot is not cryptographic signature evidence; see the owner-confirmed release status at the top.
- Android 16 / Infinix physical testing for v0.9.7 remains pending. Earlier owner confirmation applies to v0.7.0 only.
- Seven open PRs remain: #20, #18, #16, #13, #10, #6, #5. PRs #13 and #6 overlap.
- The smoke suite and Android debug build do not prove native device runtime. Voice Pack Pro neural runtime and Assamese neural TTS remain incomplete.


## Docs for the next maintainer

- [`docs/HANDOVER.md`](docs/HANDOVER.md): architecture, what is verified, gotchas, test recipes.
- [`docs/PRODUCTION-ROADMAP.md`](docs/PRODUCTION-ROADMAP.md): what is left before production.
- [`scripts/smoke/README.md`](scripts/smoke/README.md): one-command headless verification.

## Development

```sh
npm install
npm run dev
npm run build
npm run smoke:all    # both mount styles in headless Chrome, 112 assertions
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
- Device-verify v0.8.0 Android native voice assistant, wake-word foreground service, floating bubble, accessibility automation, call follow-up, widget/shortcut and notification actions; implementation is not device acceptance. The current permission bridge/self-test is not proof that these services are complete.
- Native torch, brightness, volume, app launching and share intents.
- Local model runtime, biometric lock and signed production APK.
- Security, accessibility, performance and end-to-end device QA.

A successful web build is not proof that Android native features work. Each native feature requires real-device verification.


## Encrypted Knowledge Vault

The main branch includes a passphrase-protected local vault using PBKDF2-SHA-256 (310,000 iterations) and AES-256-GCM. Vault metadata and records are stored in IndexedDB; notes and TXT, Markdown, CSV and JSON imports are encrypted before persistence. The verifier and each record use independent random 96-bit nonces. Unlocking decrypts content in the browser; locking clears the in-memory key held by the React view. The passphrase is not recoverable. This is not biometric or hardware-backed storage, and clearing site data may permanently destroy the vault. PDF/DOCX text extraction and encrypted backup/restore are implemented; semantic/vector retrieval, OCR for scanned PDFs and independent security review remain future work.
