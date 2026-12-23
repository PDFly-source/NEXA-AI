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

## v0.9.8 — command gate and crash guard — 2026-12-05

### What changed

- `public/nexa-app.html`: `deviceIntent()` is the single pre-model gate (called from the
  outermost `reply()` wrap), with `hasActionVerb()`, `looksLikeRefusal()` and `deviceRetry()`
  helpers. `handle()` no longer calls `commandAction`/`localAction` directly, so an action can
  never run twice. `window.NexaShell` exposes `deviceIntent`, `deviceRetry`,
  `looksLikeRefusal`, `hasActionVerb` for the smoke suite.
- `native/android/NexaLocalRouter.java`: installed-app resolution through `PackageManager`
  (`queryIntentActivities` + label scoring), strict verb detection (`OPEN_VERBS`), question
  rejection, and Play Store fallback only for an explicit "open <name>". Extra settings screens:
  display, sound, accessibility, apps, mobile data.
- `native/android/NexaCrashGuard.java` (new) + `MainActivity`: process-wide handler, `NexaCrash`
  log tag, background containment, `last` failure recorded.
- `scripts/smoke/check.mjs`: six new assertions for the gate (English, Hindi, question not
  hijacked, refusal detection, refusal replacement, typed chat) and the briefing assertion now
  ignores the host's `getPendingCommand` poller.

### Why

The device screenshot showed the assistant answering "मैं सीधे आपके फोन में फेसबुक नहीं खोल
सकता" — the command had reached the model instead of Android. The typed path in particular
never touched the local router, and only the wake service used `NexaLocalRouter`.

### Verified build

Release run 47516656710 on commit `1147f1e` produced versionName 0.9.8 / versionCode 908:
APK SHA-256 `598e053ea0bcc465ab7d03dd437d01fe5585b6a001e3d6e4afc58c689acbfa5f`, v2 + v3
signatures verified, zipalign OK, signer cert SHA-256
`36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de` (unchanged production
identity). No GitHub Release was published; that still needs the owner's `DEPLOY-PRODUCTION`.

### Still open

Device verification of every command on the Infinix Android 16 phone; crash containment is
source-level until a long session on the device proves it.

# NEXA AI — Current maintainer handover

- Repository: https://github.com/PDFly-source/NEXA-AI
- Branch: `main`; package: `ai.nexa.personal`.
- Source package version: v0.9.7; audited code commit: `b6ab0aa9c6b1313aa23b62e063c696533f466873`; documentation commits follow it.
- Owner confirms v0.9.7 signing verification is complete. Supplied Android App info screenshot shows NEXA AI 0.9.7 installed. Do not infer versionCode, checksum, signature scheme or certificate fingerprint from screenshot.
- Target device: Infinix Android 16. App install/version display is confirmed; feature-level acceptance remains pending.
- First action: re-fetch main, package version, PR heads/checks, Actions runs, release tag/assets and signing verification report.
- Record device tests PASS / FAIL / NOT TESTED. CI and debug APK builds do not prove native runtime.
- Preserve package ID and production signing identity. Never commit keys or credentials.
- Never dispatch production without exact owner approval `DEPLOY-PRODUCTION`.

## Owner-confirmed v0.9.7 status — 2026-12-05 11:24 UTC

- Owner supplied an Android App info screenshot showing **NEXA AI 0.9.7 installed** and explicitly confirmed **signing verification is complete**.
- Signing status is **OWNER-CONFIRMED**. The screenshot proves the installed version display only; it does not expose versionCode, APK SHA-256, signature scheme, signer certificate fingerprint or verification workflow. Do not invent those values; attach the actual verification report/artifact metadata when available.
- Main source/package version: v0.9.7; audited code commit [b6ab0aa](https://github.com/PDFly-source/NEXA-AI/commit/b6ab0aa9c6b1313aa23b62e063c696533f466873). Documentation commits follow this code commit.
- Source CI #47512239763, Pages #47512239715 and Android debug APK #47512239758 passed for b6ab0aa.
- Screenshot confirms app installation/version display, not wake-word, background service, microphone, Gemini Live, permissions, voice, battery or other feature runtime. Feature-level device acceptance remains pending unless separately demonstrated.
- Seven open PRs: #20 Voice Pack Pro (draft), #18 native Android foundation (draft), #16 Profile & Memory, #13 PDF/DOCX imports, #10 Gemini model discovery, #6 encrypted vault import, #5 Gradle dependency resilience. #13/#6 overlap and need reconciliation.
- Voice Pack Pro neural runtime/model integration remains incomplete; device TTS is the free-form fallback. Assamese neural TTS is not shipped.
- Never dispatch another production release without exact owner approval `DEPLOY-PRODUCTION`. Preserve package `ai.nexa.personal` and production signing identity.


## Latest source audit — 2026-12-05 11:00 UTC

- **Main source:** v0.9.7, commit [b6ab0aa](https://github.com/PDFly-source/NEXA-AI/commit/b6ab0aa9c6b1313aa23b62e063c696533f466873). Package version confirmed from `package.json`.
- **Latest signed release verified in repository docs:** [v0.9.5](https://github.com/PDFly-source/NEXA-AI/releases/tag/v0.9.5), Android versionCode 905. v0.9.7 is source-only in this audit; no signed v0.9.7 release is verified.
- **Latest commit workflows all PASS:** [Pages #47512239715](https://github.com/PDFly-source/NEXA-AI/actions/runs/47512239715), [Android debug APK #47512239758](https://github.com/PDFly-source/NEXA-AI/actions/runs/47512239758), [CI #47512239763](https://github.com/PDFly-source/NEXA-AI/actions/runs/47512239763). Jobs: Pages build/deploy, Android debug, CI validate/smoke — all completed successfully.
- **v0.9.7 changes:** wake service only reports active after Android accepts its foreground claim; the Hey NEXA switch reverts to OFF and stops partial startup when activation fails; generated service manifest explicitly enables `NexaWakeService`. The banking-shield audit found the null/empty/system UI/HOME/self-package handling already present in the prior source.
- **Physical Android 16 / Infinix validation:** PENDING OWNER DEVICE TEST. No CI result proves wake reliability, microphone ownership, background survival, audio quality, permission flow or OEM battery behaviour.
- **Open PRs (7):** #20 Voice Pack Pro (draft), #18 native Android foundation (draft), #16 Profile & Memory, #13 PDF/DOCX import, #10 Gemini model discovery, #6 encrypted vault import, #5 Gradle dependency resolution. #13 and #6 overlap and must be reconciled before merging.
- **Voice Pack Pro:** neural runtime/model integration remains incomplete; current free-form voice uses device TTS. Assamese neural TTS is not shipped.
- **Release gate:** never create another production release without the owner's exact `DEPLOY-PRODUCTION` approval. Preserve package ID `ai.nexa.personal` and the production signing certificate.

# NEXA AI — Current maintainer handover

- Repository: https://github.com/PDFly-source/NEXA-AI
- Branch: `main`; package: `ai.nexa.personal`.
- Latest source: v0.9.7, commit `b6ab0aa`.
- Latest release: v0.9.7; owner confirms signing verification. Screenshot confirms installed version only; attach full signature report for cryptographic metadata.
- Target device: Infinix Android 16. Physical acceptance for v0.9.7 is pending.
- First action for every handover: recheck `main`, package version, latest commits, open PR heads/checks, Actions runs and release metadata.
- Do not use CI/debug APK success as proof of physical-device behaviour. Record device checks as PASS / FAIL / NOT TESTED.
- Do not commit keys, keystores or signing credentials. Preserve package ID and production certificate.
- Do not dispatch production release without exact owner approval `DEPLOY-PRODUCTION`.

# NEXA AI — Current maintainer snapshot (2026-12-05)

**Historical signed production release:** v0.9.1 (versionCode 901). Latest main source and owner-confirmed installed release: v0.9.7. Package `ai.nexa.personal`; source commit `5bb1bc963b56fd26d5e2a5cd3983ffa7bd0a3470`. Release is published and signed: https://github.com/PDFly-source/NEXA-AI/releases/tag/v0.9.1

- Release workflow #47497099816: success. APK/AAB built; signature v2/v3 and zipalign verified; certificate continuity preserved.
- APK: 43,606,501 bytes; SHA-256 `03a789b6e98b40f41f67d42f7898aadc4f86fd4b0f1b4755454f89997f9230df`.
- Release artifacts: APK `15922794222`, AAB `15922524338`, verification `15922808841` (90-day retention, expires 2027-03-05).
- Source CI #47496339296, Pages #47496339282 and Android APK build #47496339273: all passed.
- **v0.9.7 install/version display is owner-confirmed; feature-level Android 16 validation remains pending.** The prior owner confirmation was for v0.7.0 only.
- First device gates: fresh install and v0.8.0 upgrade; splash/first launch; cold-background and offline wake; Gemini key sync/model negotiation; AEC/barge-in; bubble and battery reliability.
- v0.9.1 includes Live model configuration/fallback, native key mirroring and echo-aware barge-in. These are CI/build-verified, not device-proven.
- Voice Pack Pro neural runtime/model binaries and Assamese neural TTS remain incomplete. Existing device TTS is fallback.
- Seven PRs are still open at this audit (#20, #18, #16, #13, #10, #6, #5); #13/#6 overlap and need reconciliation.

Start every handover by rechecking `main`, open PR heads/checks, latest workflows and release metadata. Do not infer device success from CI. Do not create another production release without the exact owner approval phrase `DEPLOY-PRODUCTION`.

---

## 2026-12-05 v0.9.1 signed production release — PUBLISHED

Owner sent `DEPLOY-PRODUCTION`; the manual release workflow was dispatched on `main`
(`b95db17`, code commit `5bb1bc9`) and finished green (run 47497099816).

| Fact | Value |
| --- | --- |
| Release | https://github.com/PDFly-source/NEXA-AI/releases/tag/v0.9.1 |
| Package | `ai.nexa.personal`, versionCode **901**, versionName **0.9.1** |
| APK | 43,606,501 bytes, SHA-256 `03a789b6e98b40f41f67d42f7898aadc4f86fd4b0f1b4755454f89997f9230df` |
| Signature | v2 true, v3 true, v1 false (minSdk 24) |
| Certificate | SHA-256 `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de` — the existing production key, unchanged |
| zipalign | verification successful |
| SDK | minSdk 24, targetSdk 35 |
| AAB | built and attached to the workflow run (`NEXA-AI-release-aab`), not published to Play |

The APK is signed with the same production certificate and is expected to upgrade over v0.8.0. The release build and source checks passed; this does not prove feature runtime. **Physical-device testing remains PENDING DEVICE TEST** on the owner's Android 16 Infinix.

## 2026-12-05 v0.9.1 real-device traps — IMPLEMENTED, CI-verified, PENDING DEVICE TEST

Three traps would have made the v0.9.0 live voice look broken on the phone. All three are
fixed on `main` and compile-verified by the APK workflow; none is device-verified yet.

| Trap | What actually happened | Fix |
| --- | --- | --- |
| Retired Live model | the socket opened on `gemini-2.0-flash-exp` and was rejected, so every turn silently dropped to device TTS | endpoint moved to `v1beta` `GenerativeService.BidiGenerateContent`; default `models/gemini-3.8-live`; a rejected handshake retries `gemini-4-live` then `gemini-2.0-flash-exp` before the recogniser fallback |
| Key never reached the phone | `setAiConfig` only stored the key when Remember was ticked, so cold-background AI had no key | the active key is always mirrored; Remember defaults to on; only an explicit clear, or Remember off on save, wipes it; the Hey NEXA footer says `AI key synced` or `AI key missing` |
| NEXA interrupted itself | speaker output crossed the 0.34 RMS barge-in gate | mic uses `VOICE_COMMUNICATION` with `AcousticEchoCanceler` + `NoiseSuppressor`; 350 ms grace after a turn starts; 5 consecutive 20 ms frames above 0.42 RMS required; `MODE_IN_COMMUNICATION` kept for the whole session |

New owner-facing control: `Live voice model (Gemini Live)` in AI connections, default
`gemini-3.8-live`, stored in native preferences, so a model retirement no longer needs an APK
rebuild. Version is now 0.9.1 (versionCode 901).

Verification on this commit: `validate:nexa-shell` PASS, native contract PASS (every bridge
call matched), build PASS, smoke 112/112 on both mount styles, GitHub CI PASS, Pages PASS,
Build NEXA Android APK PASS. `AcousticEchoCanceler` attachment, the model the socket actually
negotiates, and barge-in feel are all **PENDING DEVICE TEST**; check logcat for
`NexaLive: echo canceller enabled` and `live model models/... after: ...` when a model is
rejected.

## Historical v0.9.0 cold-background session, Gemini Live and local actions — superseded by v0.9.1

Owner report: saying "Hey NEXA" in the background played "Yes?" and then went back to passive
listening, so a command could only be given with the app open. That gap is closed in source.

State machine in `NexaWakeService` (one class owns the whole session):

| State | What actually happens |
| --- | --- |
| PASSIVE_WAKE | Vosk offline engine, low-importance notification with Stop |
| ACK_SPEAKING | wake engine paused, wake lock taken, audio focus ducked, bubble + CallStyle shown, "Haan, boliye?" spoken |
| CAPTURING | Gemini Live socket if a key + network exist, else the device SpeechRecognizer; 7 s ceiling, live level into the bubble |
| EXECUTING | `NexaLocalRouter` first (apps, alarm, timer, torch, volume, dial, settings) then Gemini REST |
| REPLY_SPEAKING | device voice in the owner's male/female profile |
| FOLLOW_UP | 4 s window for "aur batao", then session ends and the wake engine resumes |

Files: `NexaWakeService.java` (rewritten), `NexaLocalRouter.java` (new), `NexaLiveSocket.java`
(new, OkHttp WebSocket + 16 kHz up / 24 kHz down + barge-in flush), `NexaBubble.java`,
`NexaBridge.java` (key mirroring, wakelock-free helpers, `isOnline`, Assamese voice fallback,
0.88/0.96 male and 1.06/0.99 female prosody), `NexaNativePlugin.java` (`setAiConfig`,
`liveVoiceStatus`), `public/nexa-app.html` (mirrors key/language/gender/live into native prefs),
`scripts/apply-android-native.mjs` (okhttp dependency, NexaWakeService manifest entry).

Evidence: `npm run validate:nexa-shell` PASS, `check-native-contract` PASS (61 methods exposed,
every call matched), `npm run build` PASS, smoke 112/112 on both mounts, GitHub CI PASS, Pages
PASS, **Build NEXA Android APK PASS** on `17f844d` (attempt 2; attempt 1 died on a Maven Central
429, not on code). Version is 0.9.0 / versionCode 900 from `package.json`.

Honest limits:

- Nothing here is device evidence. The whole session path is PENDING DEVICE TEST.
- Gemini Live uses `models/gemini-2.0-flash-exp`; if Google retires that model the socket fails
  and the fallback path (recogniser + device voice) runs, so the feature degrades instead of
  breaking, but the model name in `NexaLiveSocket.DEFAULT_MODEL` must be updated.
- Barge-in uses an RMS threshold (0.34) on the mic while the track is playing. It is a heuristic,
  not echo-cancelled double talk, and needs a real-device tuning pass.
- The Gemini key is mirrored into native preferences only when "remember" is ticked; when it is
  not, the cold-background session falls back to the recogniser + device voice.
- `NexaLocalRouter` deliberately refuses what the phone will not allow (no WRITE_SETTINGS
  brightness, no DND without policy access) and says so instead of pretending.

### v0.9.0 device checklist (record PASS / FAIL / NOT TESTED, never assume PASS)

1. Fresh install, first launch, splash until the shell is ready, no white screen.
2. Turn on Hey NEXA, close the app, lock the screen, say "Hey NEXA" -> ack, then "YouTube open kardo" -> app opens and NEXA confirms.
3. Same with mobile data off and the Vosk model installed -> offline wake still triggers.
4. Live voice: with a remembered key, "Hey NEXA" then "weather bolo" -> neural reply, then speak over it mid-sentence -> playback stops.
5. Assamese: language as-IN, ask a question -> audible reply (bn-IN or hi-IN voice), male and female both checked.
6. Bubble: drag to both edges, tap -> Mute/Stop/Open NEXA all work, ring colour matches the orb theme.
7. Follow-up: after a reply say "aur batao" within 4 s -> it answers; stay silent -> back to passive within ~4 s.
8. Battery: 30 min passive wake, check Android battery usage and that the notification survives swipe-away.
9. Hang up from the CallStyle notification -> session ends, wake engine resumes.

## 2026-12-05 wake word and voice repair — implemented, CI-verified, device testing pending

Owner report: the offline wake model showed `✓ Ready` but "Hey NEXA" never triggered, the
voice pack showed `✓ Ready · 444 clips` but played nothing, and the listener stopped as soon
as the app left the screen. Source audit found one cause per symptom.

| Symptom | Real cause found in source | Fix on `main` |
| --- | --- | --- |
| Wake word never fires | grammar-only expectation of "hey nexa"; "nexa" is not in the small Vosk vocabulary, so the phrase could never match | phonetic pattern (`hey next`, `hey nexus`, `hey neck`, `a next`, `ok nexa`) plus a bare "nexa" rule; partial results trigger, 2.5 s cooldown |
| Listener dies in the background | the Vosk engine ran inside the WebView process, which Android pauses off-screen | new `NexaWakeService` foreground service, `FOREGROUND_SERVICE_TYPE_MICROPHONE`, low-importance notification "NEXA is listening for “Hey NEXA”" with a Stop action, `START_STICKY`, survives task removal |
| Model "downloaded" but never loads | model folder lookup assumed exactly one nested level | `voskModelDir` walks down to depth 4 to find `am/final.mdl` |
| Voice pack silent | a clip was trusted on file existence alone, and a missing clip produced silence instead of a fallback | clips under 2 KB are treated as broken; playback uses `USAGE_ASSISTANT` speech attributes with an error listener; `saySmart` falls back to the device voice |
| NEXA hears its own "Yes?" | mic stayed open while TTS spoke | `NexaWakeWord.pauseEngine()` before the acknowledgement, `resumeEngine()` in the speech-completion callback |
| No way to prove the pack works | nothing played a sample | `testVoice` bridge method plus **Test voice** in the Hey NEXA sheet and the 3-dot menu; it reports clip vs device voice vs failure |

Also landed in the same pass (Prompt 1 items that are real, not configuration):

| Item | State |
| --- | --- |
| Call-style live session notification with timer, Hang up and Mute | implemented (`NexaVoiceService.buildSessionNotification`, `CallStyle.forOngoingCall` on Android 12+, same actions on an ongoing notification below 12) |
| Audio focus handoff | implemented (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`, `MODE_IN_COMMUNICATION`, released on hang up) |
| Floating bubble with orb-accent ring, 5 live bars, drag + snap to edge | implemented (`native/android/NexaBubble.java`), bars driven by real `onRmsChanged` amplitude |
| Bubble quick menu Mute / Stop / Open NEXA | implemented |
| Bubble ring follows the theme colour with the WebView closed | implemented (`setTheme` stores the accent, `NexaBridge.themeAccent`) |
| Gemini Live WebSocket speech-to-speech | NOT IMPLEMENTED — there is no `bidiGenerateContent` socket in the shell. Free-form replies use Gemini text + device TTS; do not describe this as neural real-time voice |

Evidence: CI green, GitHub Pages green, `Build NEXA Android APK` green for `d6959fd`
(compile proof for every Java change above), `npm run smoke` 112/112 on both mount styles.
Physical-device acceptance for all of it is still PENDING DEVICE TEST.

## v0.8.0 phase 1 — implemented, CI-verified, device testing pending

These phase features were delivered before the v0.8.0 version bump. The signed v0.8.0 release is now built; the phase feature tables below remain source/CI evidence, not proof of physical-device acceptance.

Shipped in this phase (source + tests on `main`):

| Feature | Where | Evidence |
| --- | --- | --- |
| 1.2 voice routines (`good night nexa`, `meeting mode`, `focus mode`, `morning routine`) | `runRoutine()` in `public/nexa-app.html` | smoke: ringer + volume calls asserted, reply lists only confirmed actions |
| 1.3 expense ledger (`aji 120 toka chai-biskut khalu`, `aji kiman kharcha`) | `spendParse/spendAdd/spendTotals`, entries in `nexa-profile.spend` | smoke: entry saved, today/month totals spoken |
| 1.7 backup and restore (`backup kora`, `restore backup`) | `nexaBackup/nexaRestore`, every `nexa*` key as one JSON | smoke: clipboard round trip, item count, ledger survives restore |
| 3.6 privacy shield | `privacyShield` bridge method + `shieldState()` guard on the mic | smoke: blocked package refuses the screen read with the shield message |
| 4.4 persona (`your name is Nova`, `formal/friendly/casual` tone) | `prof.persona`, `nxName()` | smoke: name saved, live in the shell |

Design rules kept: no new Android permission, no server call, nothing is reported as done
unless the bridge confirmed it. A routine that the phone refuses (for example silent mode
without Do Not Disturb access) says so in the reply instead of pretending.

The privacy shield is two-sided on purpose. `NexaBridge.isBlockedPackage()` already refused
banking, payment and password packages for screen reads; `privacyShield` now lets the web
layer ask before it opens the microphone, and `shieldStart()` stops listening within three
seconds of one of those apps coming to the front.

Still pending for these five: physical-device runs (routine DND grant, shield against a real
banking app, expense and backup round trip on the phone). CI cannot prove any of that.

## v0.8.0 phase 2 — implemented, CI-verified, device testing pending

Ten more owner-requested features landed on `main` after phase 1; these are included in signed v0.8.0:

| Item | Where | State |
|---|---|---|
| 1.4 Notes and tasks by voice | `nexa-app.html` writes `nexa-ai.notes.v1` / `nexa-ai.tasks.v1`, the same keys the workspace reads | implemented, smoke-tested |
| 1.1 / 5.2 Screen question | `screenAnswer()` reads the screen, answers on the device with `localSummary()`, asks the model only when a question needs it | implemented, smoke-tested (stub bridge) |
| 1.1 Camera vision | `cameraVision()` captures a frame with getUserMedia and sends it to Gemini vision | implemented, needs a key and camera permission; device test pending |
| 1.5 Translator | `translateTo()` / translation mode; local mode refuses honestly instead of pretending | implemented, needs a model |
| 1.6 Orb gestures | double-tap mic, long-press screen read, swipe to dismiss | implemented on the web orb; the native bubble still needs the same handling |
| 3.2 NEXA Halo | `#halo` pill with a working Stop that cancels speech and listening | implemented, in the DOM |
| 3.5 Voice cleanup | `localClean()` / `localBullets()` strip fillers, fix casing, copy to clipboard | implemented, smoke-tested |
| 4.1 Multi-provider | Gemini / Groq / OpenRouter / local mode in `nexa-ai.providers.v1`, `askModel()` | implemented; a provider without a key is refused, not faked |
| 5.1 Notification digest | `notifDigest()` groups by app, one-line summary | implemented, smoke-tested (stub bridge) |
| 5.3 On-device brain | `localClean`, `localSummary`, `localBullets` are the zero-cost path; cloud only on demand | implemented |
| 5.6 Proactive alerts | `checkAlerts()` every minute: battery at or below 15%, reminders ten minutes ahead | implemented, smoke-tested for the toggles |

Smoke is **103 assertions** (75 at v0.7.0, 88 after phase 1) and passes on both mounts.

Still open from the owner's list: cross-app agent missions (3.1), call summary and spam alert
(3.3), driving mode (3.4), banking shield for the microphone on a real device (3.6 native
half), home-screen widget and lock-screen shortcut (3.7), voice inbox reply (5.4), PDF Q&A
over the vault (5.5), default-assistant launch (6.4), battery-friendly wake tuning (4.3).

## Current authoritative status — v0.8.0 (signed release #21)

- **Main release commit:** `6ff49f227e20f94f35ce94524081121ddb116e86` (`6ff49f2`).
- **Android package:** `ai.nexa.personal`; versionName `0.8.0`; versionCode `800`; minSdk 24; targetSdk 35.
- **Release workflow:** [Build NEXA Release #21](https://github.com/PDFly-source/NEXA-AI/actions/runs/47490434049), completed successfully from `main` at the commit above, dispatched manually after the owner's `DEPLOY-PRODUCTION`.
- **Artifacts:** `NEXA-AI-release-apk` (id `15919744794`, 17.33 MB), `NEXA-AI-release-aab` (id `15920506352`, 17.05 MB), `NEXA-AI-apk-verification` (id `15919954056`). Download from the run's Artifacts section (GitHub sign-in required); 90-day retention.
- **APK:** 43,169,855 bytes. **SHA-256** `6c4f08e9f5fb7eaf53cc355af8eefeb7b58329926c4c267c5833a994e59fd633`.
- **Signature:** v2 = true; v3 = true; one signer; RSA 2048. **zipalign:** verification successful.
- **Signing continuity:** certificate SHA-256 `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de`, unchanged since 0.4.0, so in-place upgrades keep working.
- **CI and Pages:** CI #182 and Pages #102 passed for the v0.8.0 release source; the signed release workflow #21 is separately verified.
- **Physical Android 16 testing:** the owner's install / first launch / upgrade confirmation was given for **0.7.0**. The 0.8.0 features are **not** device-verified yet; see the phase tables below for exactly what is implemented, what CI proves, and what still needs the phone.
- **Latest automation:** CI #182 (validate + smoke) and Pages #102 (build + deploy) passed for the release source; browser smoke is 112 assertions on both mount styles and uses a stub native bridge.
- **Open PR snapshot (recheck before action):** #20 Premium Voice Pack Pro (draft), #18 native Android foundation (draft), #16 Profile & Memory, #13 and #6 PDF/DOCX vault import (overlapping scope), #10 Gemini model discovery, #5 Gradle dependency resolution.
- **Next device acceptance:** install/upgrade v0.8.0; test splash/startup; routines + DND; privacy shield; wake word/background/battery; accessibility missions; notification/media/reply; widget/shortcut/driving mode; camera and document Q&A.


## v0.8.0 phase 3 — implemented, CI-verified, device testing pending

Eight more items from the owner's list landed before the v0.8.0 release; the native side was compiled
by the debug-APK workflow:

| Item | What is real now |
|---|---|
| 3.1 Agent missions | `runMission()` parses "mission: open youtube, tap search, type lofi" into steps and runs openApp / screenAction click / type / wait / read screen through the accessibility service, then reports how many steps actually completed and names the failures. |
| 3.3 Call follow-up | `lastCall` bridge method returns who rang and flags an unsaved number as possible spam; the shell keeps the name for a note. |
| 3.4 Driving mode | Full-screen panel with three thumb-sized buttons (talk, read notifications, maps), ringer normal + volume 85 on entry, new notifications spoken every 60 s. |
| 3.7 Widget + shortcut | `NexaWidgetProvider` shows the last spoken line and opens the assistant on tap; a launcher long-press shortcut offers "Talk to NEXA". Lock-screen shortcuts are drawn by the launcher, not the app, so that part is documented, not claimed. |
| 5.4 Voice reply | The notification listener keeps the free-form `RemoteInput` action of the latest message and `replyNotification` sends the owner's words through the app's own reply path. |
| 5.5 Document Q&A | Text/markdown documents are read on the device, stored locally (last 3) and answered by keyword match, or by the connected model when one is set. PDFs are extracted in the Knowledge Vault, not in the shell. |
| 6.4 Default assistant | The manifest declares `android.intent.action.ASSIST` and `VOICE_COMMAND`; `openDefaultAppsSettings` opens the screen where the owner picks NEXA. |
| 4.3 Battery-friendly wake | **Not changed.** Tuning the wake listener needs on-device battery measurement; shipping an unverified duty cycle would risk the wake word, which is implemented but still requires physical-device verification. Documented as pending with a measurement plan. |

Smoke is now **112 assertions**, green on both mounts.

## Historical v0.7.0 device confirmation

The owner confirmed v0.7.0 physical Android 16 installation, first launch and in-place upgrade on
2026-12-04. This historical confirmation must not be carried forward as evidence for v0.8.0.
For the current v0.8.0 release, use the authoritative status above and test the newer APK on
hardware before marking any v0.8.0 device capability as passed.

---

# NEXA AI - Handover

Everything the next agent needs: what the product is, how the pieces fit, what is verified
working, what is only implemented but untested, and the rules that keep it from breaking.

Current release: **v0.8.0** (versionCode 800; signed release #21). Last synchronized: 2026-12-05. Historical sections below describe earlier releases and must not override the current v0.8.0 status.

Audit commits on `main`:

| Commit | What it is |
| --- | --- |
| `f6a8d8f` | the 0.4.0 feature commit that this document was audited against |
| `2bd2f5b` | router fixes (script languages, morning/night, script time words, camera and settings routes), smoke job in CI, smoke grown to 75 assertions, these docs |
| `55d8b39` | smoke cleanup fix so a green run cannot fail while removing the temporary Chrome profile |
| `c0feef1` | smoke harness waits for the reply instead of a fixed 250 ms, after CI #139 flaked on a cold runner |
| `437ff78` | native contract check (`npm run check:native-contract`) in the validate job |
| `bdce5d0` | four more script keyword lists unblocked (relative-time prefix, maths question words, shopping-list add verbs, search verb); smoke 75 assertions |

This document was rewritten from the source during the 0.4.0 audit; where the old handover and
the code disagreed, the code won and the old claim is listed in section 15.

---

## 0.5.3 blank-startup recovery (merged and signed release built)

- Owner reported v0.5.2 installed but showed a completely blank dark screen on an Infinix Android 16 device.
- Root cause identified in `src/main.tsx`: the boot splash was removed as soon as React mounted any child under `#root`. The first React child is only the host; `src/App.tsx` then asynchronously fetches/parses/injects the actual assistant shell. A later shell failure could therefore leave a blank screen after the splash had already disappeared.
- Fix: only the explicit `NEXA_BOOT_OK` signal from the completed shell injection dismisses the splash. A 15-second watchdog now renders an on-screen diagnostic panel even when the React root contains a host node. The shell initialization error fallback also signals readiness after rendering its visible error/retry UI.
- Package version: `0.5.3`; Android versionCode `503`; package `ai.nexa.personal`; minSdk 24; targetSdk 35.
- PR #22 merged to main as `faff1c9bea7b59c93e146253f53ee50fe6bf972b`.
- CI validation and browser smoke suite passed (run #47397696157); GitHub Pages deployment passed (run #47397696242); debug APK build passed (run #47397695953).
- Signed release build passed (run #47397696177). APK signature v2 and v3 verified; zipalign passed. Signing certificate SHA-256 remains `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de`, matching the previous release signing key so Android can upgrade the installed package.
- Release APK SHA-256: `59be4433e6bf86bada7c4475d4b52c7b2f7beb6631b3b92c449fa8def40fef52`; APK size 5,466,629 bytes.
- **Physical install/startup test remains pending.** CI and signature checks cannot prove the owner's Android 16 device launches correctly. The app should now retain its branded splash until the shell is ready, and show diagnostics instead of a silent black screen if initialization still fails.
- Premium offline neural voice pack remains a separate incomplete workstream: no bundled Vosk/Sherpa inference runtime, Aura/Nova ONNX models, or Assamese acoustic models are included in v0.5.3.

## 0.5.2 permission prompt correction (merged to main)

- Removed the custom HTML permission overlay that produced the narrow, awkward permission card seen in the owner's screenshot.
- On first onboarding, the web page now calls the native Capacitor bridge method `requestOnboardingPermissions`.
- The Android plugin requests CAMERA and RECORD_AUDIO using Android's runtime permission controller. Already-granted permissions are skipped.
- Android controls the exact permission dialog appearance. It should look like the standard system prompt (as in the owner's third screenshot), not an app-created overlay. Depending on Android/OEM behavior, the two permissions may appear as separate native prompts.
- The onboarding page continues after the native request call; permission denial does not block access to the app. Camera and voice features still require their respective grants.
- Package version bumped to 0.5.2.
- GitHub PR #21 merged to main as commit `afab63f`.
- CI validation, native contract checks and browser smoke suite passed (run #47391483615).
- Android debug build passed (run #47391483084; artifact `NEXA-AI-debug-apk`).
- Signed release APK and AAB built successfully (run #47391483083). APK Signature Scheme v2 and v3 both verify; zipalign verification passed. Package is `ai.nexa.personal`, versionCode `502`, versionName `0.5.2`, targetSdk 35. APK SHA-256: `35e8917169137c6d37f646039a4ec0123f1089768819721f99c40e3c431c85ce`.
- **Physical Infinix / Android 16 test remains pending.** The native system prompt is built into the release, but exact OEM appearance and install/upgrade behavior must be confirmed on-device.

Voice pack remains the existing hosted 426,967-byte fixed-clip pack (20 clips, female and male). Free-form speech still uses Android device TTS. This change does not add an offline neural TTS/STT runtime or Assamese acoustic model.

## 0. 0.5.0 — onboarding, splash parity, permission modals and the voice fix

Everything below was changed in the repository for 0.5.0 and verified with the local gates
(`typecheck`, `build`, `validate:nexa-shell`, `check:native-contract`, `smoke:all`). Device
evidence is still separate and still missing (section 15).

| Change | File | Status |
| --- | --- | --- |
| Native and web splash now use the owner's exact `nexa-splash-8` design (canvas field, mark, gradient wordmark, tagline, progress, credit pill), layered over the existing watchdog | `public/nexa-splash.html`, `index.html` | DONE |
| First-run onboarding flow from the owner's `nexa-onboarding (2).html`, five slides, its own `nexa-onboarded` flag, then the app | `public/nexa-onboarding.html`, `index.html` | DONE |
| Two mandatory permission prompts at the start of onboarding: camera ("take pictures and record video") and microphone ("record audio") | `public/nexa-onboarding.html`, `NexaNativePlugin.requestCamera` | DONE (source) / DEVICE TEST PENDING |
| `CAMERA` declared and requested; `READ_PHONE_STATE`, `READ_CALL_LOG`, `READ_CONTACTS`, `ANSWER_PHONE_CALLS` declared for the call assistant | `scripts/apply-android-native.mjs`, `NexaNativePlugin.requestCallPermissions` | DEVICE TEST PENDING |
| `allowBackup="false"` so the vault, chats and key are not copied off the device by Android backup | `scripts/apply-android-native.mjs` | DEVICE TEST PENDING (upgrade install) |
| Hey NEXA modal: microphone row, voice-pack row, and Battery unrestricted marked optional so it can never block activation | `public/nexa-app.html` | DONE |
| Call assistant modal: four permission rows plus one "Allow call permissions" batch button | `public/nexa-app.html`, `NexaNativePlugin.requestCallPermissions` | DONE |
| Toggle guard only reverts on required rows (`require` / `optional`), never on battery or the voice pack | `public/nexa-app.html` | DONE |
| **Voice bug fixed:** tapping Male/Female in the 3-dot menu never told the native engine, so the old voice kept speaking. The menu now calls `setVoiceLanguage` and previews the choice | `public/nexa-app.html` | DONE |
| **Voice bug fixed:** `setVoice()` persists between utterances, so a Female→Male switch with no matching male voice kept the female voice loaded. A neutral device voice is now applied explicitly and the pitch is moved | `NexaBridge.applyLanguage`, `defaultVoiceFor` | DONE |
| **Voice bug fixed:** the 4-argument `speakWait` passed `null` gender, so call announcements ignored the owner's voice | `NexaBridge.speakWait` | DONE |
| STT / typo healer before every router branch: filler stripping, a mishearing dictionary (u tube, watsap, torc, britness, alram, wyfi …) and a deliberately narrow one-edit fuzzy repair that can never rewrite a real command word | `public/nexa-app.html` (`healSpeech`, `nearestCommand`) | DONE |
| `check:native-contract` now runs on Node 20 as well (no `node:fs` `globSync`) and covers `public/nexa-onboarding.html` | `scripts/check-native-contract.mjs` | DONE |
| Smoke suite sets the onboarding flag before page scripts, because the suite tests the assistant, not the first-run flow | `scripts/smoke/check.mjs` | DONE |

### Voice pack (SHIPPED in 0.5.1)

The pack is real and hosted: a public GitHub release asset
`nexa-voicepack-v1.zip` (tag `voicepack-v1`), 426,967 bytes, SHA-256
`6b7f0d69e0e3bd5095bf571892697bf03bf3ce3c427c4adff98d6ae5fbcdeb2a`. It holds 20 MP3
clips, 44.1 kHz mono, 0.68–2.04 s each, in a female (`honey`) and a male (`storm`) voice,
plus `manifest.json` (per-clip size, SHA-256, duration) and `README.txt`. Every clip was
generated with ElevenLabs `eleven_flash_v2_5` and probed with `ffprobe` before packaging.

What it covers: the fixed lines only. Wake reply ("Yes?"), "I'm listening", "Okay,
stopping", "Sorry, I didn't catch that", "I need microphone permission to listen",
"Opening it now", "I couldn't open that on this phone", "NEXA is ready", "Battery is low",
"Your timer is done".

What it does not cover, and why: free-form answers still go to the phone's own
text-to-speech. Speaking arbitrary text needs a speech engine on the device, not a clip.
Claiming otherwise would be fake, so the UI never says it.

How it works in the app:

| Step | Behaviour |
| --- | --- |
| Status | `voicePackStatus` reads the real folder, so the row shows Not downloaded, Downloading n%, Ready with the clip count, or Retry after a failure |
| Download | `downloadVoicePack` streams over HTTPS on a background thread and reports percent; the shell polls every 700 ms and draws a progress bar under the row |
| Verification | the archive's SHA-256 is compared against `PACK_SHA256` pinned in the shell, then each clip is unpacked; a mismatch or a missing manifest leaves **no** Ready folder |
| Retry | a failed download keeps the Retry button and the reason, so the owner can tap again |
| Playback | `playVoiceClip` plays the local MP3 through `MediaPlayer`; `speak()` uses a clip only when the text is one of the fixed lines, otherwise the device voice answers |
| Privacy | the download is the only network call in the pack path; nothing is uploaded and the clips stay in app storage |

### Voice pack v3: 444 clips, English and Hindi (0.7.0)

The pack held 20 clips for 10 English lines, so NEXA's own voice only covered a handful of
its replies and everything else fell back to the device voice mid-sentence. v3 rebuilds it
from one source of truth, `scripts/voicepack/lines.json`:

- **111 lines, 444 clips, 4,144,519 B**, published as `voicepack-v3/nexa-voicepack-v3.zip`
  with SHA-256 `2057ddc9b240cc0b2ceff0b902f031d2b9c68017931329d616674667121d261e`.
  English (en_US amy / ryan) and Hindi (hi_IN priyamvada / pratham) via Piper, encoded to
  32 kbps mono mp3. The download stayed well under the 100 MB limit.
- **Real audio, checked by listening**: `m_hello.mp3` transcribes as "Hello, I'm Nexa. How
  can I help?" and `hi_f_hello.mp3` as "नमस्ते, मैं नेक्सा हूँ, बताइए क्या मदद करूँ?".
- **Measured coverage**: `scripts/voicepack/coverage.mjs` extracts the 92 fixed sentences the
  shell can speak and matches them after normalisation. Coverage went **15% -> 65%**; the
  remaining 32 are permission-modal copy that is never spoken. Integrity check: 0 problems
  (every line has both genders and both languages, every listed clip exists).
- **The pack is self-describing**: `manifest.json` lists each clip's text, language and
  gender, and the new `voicePackLines` bridge method hands that to the shell, which builds its
  lookup at runtime. New lines now need a new pack, not a new APK. The ten v1 lines remain as
  a fallback, and an installed v1 pack shows **Update** instead of a dead Ready.
- **Matching** normalises case, curly quotes, trailing punctuation and spacing, and prefers a
  Hindi clip for a Hindi listener, falling back to English rather than silence.

Not done: no Assamese neural voice (no published offline model), and the pack still cannot
speak free-form answers, which stay on the device TTS. Device testing of playback remains
outstanding.

### Voice Pack Pro: offline "Hey NEXA" on the device (0.6.0)

The remaining Voice Pack Pro gap was that the wake word still went through the WebView's
SpeechRecognition, which needs a network round trip and dies offline. 0.6.0 puts a real
on-device engine behind it:

- **Vosk runtime**: `com.alphacephei:vosk-android:0.3.47` + `net.java.dev.jna:jna:5.13.0@aar`,
  added to the generated project by `scripts/apply-android-native.mjs` (both on Maven Central,
  no AAR committed).
- **`native/android/NexaWakeWord.java`**: loads the model off the main thread, decodes 16 kHz
  PCM with `SpeechService`, matches `hey nexa` (tolerating "neksa"/"nex a"), ignores repeats for
  4 s so its own reply cannot re-trigger it, restarts after a pause, and reports load or mic
  failures instead of dying silently.
- **Model download**: `NexaBridge.downloadModelPack` mirrors the voice-pack contract in its own
  folder (`voskmodel`), with progress, retry, a pinned SHA-256 and a Ready state that requires
  `am/final.mdl` to exist. Model: `vosk-model-small-en-us-0.15`, 41,205,931 B,
  SHA-256 `30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498`, 71 MB unpacked,
  downloaded straight from alphacephei.com and verified locally before the hash was pinned.
- **Shell**: the Hey NEXA sheet now has an "Offline wake word model" row (Download, x%, Retry,
  Ready) and a live status line. `wakeStart()` prefers the native engine when the model is ready
  and keeps the online recogniser as the fallback, so Hey NEXA works before the download too.
  Battery unrestricted is still optional and never gates the toggle.
- **Bridge**: `wakeModelStatus`, `downloadWakeModel`, `startWakeWord`, `stopWakeWord`, with
  `wakeWord` / `wakeWordError` / `wakeWordState` events. Contract gate: 26 calls, 52 methods,
  every call matched.

Still open, and deliberately not claimed as done: **ONNX neural voices and an Assamese neural
voice**. There is no official sherpa-onnx AAR on Maven Central and no published Assamese offline
TTS model, so shipping either would mean committing an unverifiable binary. Free-form speech
still uses the device voice; the premium pack covers NEXA's fixed lines. Device testing of the
Vosk engine (mic permission, real recognition accuracy, battery) is also outstanding.

### Security: PDF.js arbitrary-code-execution fix (0.5.5)

`npm audit --omit=dev` reported one high-severity production advisory:
**GHSA-hq66-cqwq-w95j**, arbitrary JavaScript execution when opening a malicious PDF, in
`pdfjs-dist` `>=5.6.83 <6.2.108`. The app imports user PDFs in Knowledge Vault, so this was
reachable, not theoretical. Upgraded `5.7.284 -> 6.5.438`.

pdfjs 6 removed `PDFDocumentProxy.destroy()`, so `KnowledgeVault.extractDocumentText` now keeps
the loading task and releases the worker with `task.destroy()`. Verified by parsing a generated
one-page PDF through the built bundle in headless Chrome: `{"pages":1,"text":"NEXA PDF TEST"}`,
no console errors. `npm audit --omit=dev` is now **0 vulnerabilities**.

Remaining advisory is `tar` (high, `>=7.5.22 <8.0.0`) pulled in by `@capacitor/cli`, a
**dev-only** build tool. It is not in the APK; the production audit is clean.

### Signed releases are owner-gated again (0.5.5)

`android-release.yml` had gained a `push: branches: [main]` trigger, so any push published a
signed APK and AAB without approval (0.5.4 went out that way). It is now `workflow_dispatch`
only, matching the standing rule that a production signed release needs the owner's exact
`DEPLOY-PRODUCTION`. The debug-APK workflow still builds on push for device testing.

### Blank/blue screen on first launch — root cause found and fixed (0.5.4)

The 0.5.3 blank screen was not a WebView, WebGL or splash problem. `public/nexa-onboarding.html`
opened a second `<style>` block and never closed it:

```
<style>
/* Android's native permission controller owns all runtime permission UI. */
</head><body>
```

With the style block still open, the HTML parser treats everything after it as CSS text, so the
whole `<body>` was swallowed and `document.body.innerHTML.length` was **0**. On a fresh install
`index.html` redirects to that page (`localStorage.nexa-onboarded` is not set yet), which is why
the app looked blank/blue for exactly the first run, and why the splash had already gone.

Reproduced in headless Chrome before the fix and after it:

| Probe | Before | After |
| --- | --- | --- |
| onboarding body HTML length | 0 | 303,266 |
| onboarding visible text | 0 chars | 1,280 chars |
| onboarding `.app` opacity | absent | 1 |

Three changes make this class of failure impossible to ship silently again:

1. **The tag is closed.** One missing `</style>` was the entire bug.
2. **`scripts/validate-nexa-shell.mjs` now checks every standalone page** for balanced
   `<style>`, `<script>` and `<body>` tags, a `<style>` left open across `</head>`, and a body
   with real visible text. Re-introducing the 0.5.3 bug fails the gate with
   `unbalanced <style> tags (2 open, 1 closed)`; verified by re-breaking the file on purpose.
3. **Boot recovery in the host.** The shell now sets `window.__nexaShellReady` at the end of its
   own script, and `src/App.tsx` only treats the interface as up when that flag, `#app` and a real
   painted height are all true. If the shell throws, the host shows
   "NEXA could not draw its interface" with a **Reload** button, and always dismisses the splash
   first so the panel is never hidden behind it. A fatal error after boot can also paint now,
   because `paint()` only suppresses itself while the interface is still on screen.
4. **`scripts/smoke/boot-recovery.mjs` (new CI job)** serves a healthy build and a build whose
   shell throws on purpose: the healthy one must paint the assistant, the broken one must show
   Reload. Verified locally: `boot recovery passed`.

Verified in headless Chrome with WebGL **disabled** (`--disable-3d-apis`), the worst case for the
orb: splash → onboarding (all five steps walked through) → assistant shell, 1,786 characters of
visible text, `#boot` removed, zero console errors. That is web-shell evidence, not device proof.

### Signed release 0.5.0 (run #14) and 0.5.1 (run #16) — both signed, both verified

The owner authorized the production release with the exact words `DEPLOY-PRODUCTION`.

| Fact | 0.5.0 | 0.5.1 |
| --- | --- | --- |
| Release run | #14 on `df383f2` | #16 on `c3bd162` |
| Workflow steps | every step success, including `Verify release APK` | every step success, including `Verify release APK` |
| Signature schemes | v2 true, v3 true (v1 false by design at minSdk 24) | v2 block and v3 block both present |
| Signer certificate SHA-256 | `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de` | same certificate, read out of the APK's own v2 and v3 blocks |
| Upgrade install | works over 0.4.0 (same key as run #13) | works over 0.5.0 (same key, versionCode 501 > 500) |
| APK | 5,463,705 B, sha256 `a7a22dfad4a7d44424c8210b1fc83ba3090e417cde34b5fba5a00b92d552f5d3` | 5,468,213 B, sha256 `0ee2f8b566b128ecf918416593f438bd998ad269fbe157ec3f17bdac18aaafc7` |
| AAB | 5,188,417 B (artifact `NEXA-AI-release-aab`) | 5,193,247 B (artifact `NEXA-AI-release-aab`) |
| Pack wiring inside the APK | not included | `assets/public/nexa-app.html` carries the pack URL, the pinned SHA-256 and the three bridge calls |

The 0.5.0 verification report was readable; on 0.5.1 the artifact download from GitHub
returned `ServerBusy / Egress is over the account limit`, so the certificate above was read
directly from the APK's signing block instead of from the workflow's report. Both v2 and v3
blocks parse and both name the same certificate as 0.4.0.

Still not device-tested: install, first-run onboarding, the two permission prompts, the pack
download, clip playback, and every native service. Those need the owner's phone.

### Version and the 0.5.0 build

`package.json` is `0.5.0`, so `apply-android-native.mjs` writes `versionCode 500` and
`versionName "0.5.0"`.

Commit `9eb72ce` on `main`, and the runs it triggered:

| Check | Result |
| --- | --- |
| `NEXA CI` #145 on `9eb72ce` | SUCCESS (validate + smoke, both mounts) |
| `Deploy NEXA AI to GitHub Pages` #74 on `9eb72ce` | SUCCESS |
| `Build NEXA Android APK` #82 on `9eb72ce` | SUCCESS, artifact `NEXA-AI-debug-apk` id `15862619622` |
| Local `npm run smoke:all` before the push | 75/75 at the web root, 75/75 under `/NEXA-AI/` |
| Local `validate:nexa-shell`, `check:native-contract` | pass, 27 bridge calls all present |

Debug APK 0.5.0, measured by downloading the artifact (not copied from a log):

| Fact | Value |
| --- | --- |
| Size | 6,501,315 bytes (6.20 MiB) |
| SHA-256 | `2a5f9953c90cb013e1ec3419b35b859db012eb51a81ea08702da0c5f5c4bb5a6` |
| Package | `ai.nexa.personal` present in `AndroidManifest.xml` |
| New permissions in the shipped manifest | `CAMERA`, `READ_CALL_LOG`, `ANSWER_PHONE_CALLS`, `RECORD_AUDIO` |
| Services in the APK | `NexaAccessibilityService`, `NexaVoiceService` present |
| Packaged web assets | `assets/public/nexa-onboarding.html`, `assets/public/nexa-splash.html`, `assets/public/nexa-app.html` |
| Signing | APK Signing Block present (v2/v3 container). This is a **debug** build signed with the CI runner's debug key |
| Installed on a phone | **not tested** — no device in this environment |

The debug key is generated per CI runner, so a debug APK does not upgrade-install over a
previous debug APK (Android refuses a different certificate). Use the signed release build for
upgrade installs; the release workflow still requires the owner's `DEPLOY-PRODUCTION` words.

---

## 1. Product and links

NEXA AI is a privacy-first personal assistant that runs as a web app, a PWA and an Android
APK. Workspace data stays on the device. There is no app-owned chat backend: the user
connects their own Gemini key, or uses the local router and local utilities with no key.

| Thing | Where |
| --- | --- |
| Repo | `PDFly-source/NEXA-AI` (public, branch `main`, admin access) |
| Live web | https://pdfly-source.github.io/NEXA-AI/ |
| Last verified commit before this audit | `f6a8d8f17062f65c56e731a58144c5285ff37e24` |
| Debug APK (current) | Actions run [47362700475](https://github.com/PDFly-source/NEXA-AI/actions/runs/47362700475) (#78, SUCCESS, `55d8b39`), artifact `NEXA-AI-debug-apk`, id `15855639371`, 5.76 MB |
| Debug APK (pre-audit) | run [47355518063](https://github.com/PDFly-source/NEXA-AI/actions/runs/47355518063) (#76, `f6a8d8f`), artifact id `15852291610`, 5.75 MB |
| Signed release APK | Actions run [47356320267](https://github.com/PDFly-source/NEXA-AI/actions/runs/47356320267) (#13, SUCCESS), artifact `NEXA-AI-release-apk`, id `15852747098`, 4.78 MB |
| Signed release AAB | same run, artifact `NEXA-AI-release-aab`, id `15851437684`, 4.85 MB |
| APK verification report | same run, artifact `NEXA-AI-apk-verification`, id `15851577679` (`apksigner.txt`, `zipalign.txt`, `badging.txt`, `verification.txt`) |
| Pages deploy | `.github/workflows/deploy.yml` (builds `dist/`, publishes to Pages) |
| Live run history | https://github.com/PDFly-source/NEXA-AI/actions |

Artifact integrity of the 0.4.0 release build (measured by downloading the artifacts, not
copied from a log):

| File | Size | SHA-256 |
| --- | --- | --- |
| `app-release.apk` | 5,360,745 bytes | `ce6d26635d785ff87c9d5a5fa6efcd7e6817598f32e53b16432c51826daf78e9` |
| `app-release.aab` | 5,177,528 bytes | `ef090b76ff7e1a7fe832baa7b9ea141e133c00a6952da7a826de9c2683611ce3` |

That release build is **not installed on a phone** (see section 15) and it predates the audit
commits, so it does not contain the command router fixes described in section 5. A new release
build was deliberately not started: `android-release.yml` needs the owner's authorization, and
a rebuild that nobody installs proves nothing new.

The owner works in Assamese/English and tests on a real Infinix device running Android 16.
They install the APK manually from the Actions artifact and report what they see.

---

## 2. Architecture in one page

Two layers, one build:

```
index.html  →  src/main.tsx  →  src/App.tsx (React shell: sidebar, workspace, settings)
                                     │
                                     │ fetch(`${import.meta.env.BASE_URL}nexa-app.html?build=...`)
                                     ▼
                          public/nexa-app.html  (the real voice UI, 121 KB)
                          · WebGL orb (#gl), dashed ring (#ov), equalizer (#eq)
                          · 3-dot menu with six feature toggles
                          · #permModal permission/setup sheets
                          · the unified command router (commandAction)
                          · injected into the page as #nexa-original-app
```

`App.tsx` parses the fetched HTML, moves its `<style>` blocks into `<head>`, appends its body
nodes into the reference root, then executes the single inline `<script>` so the voice UI runs
in the same document. Host and shell talk through `postMessage` events: `NEXA_HOST_CONFIG`,
`NEXA_GEMINI_REQUEST/RESPONSE`, `NEXA_GEMINI_MODELS_REQUEST/RESPONSE`,
`NEXA_LEGACY_KEY_IMPORT`, `NEXA_OPEN_AI_SETTINGS`, `NEXA_OPEN_PRIVACY`, `NEXA_NAVIGATE`,
`NEXA_CLEAR_CHATS`.

`public/NEXA-reference.html` is an **older standalone snapshot** of the same voice UI (89 KB
against 121 KB). Only the injected permission-modal block is kept in sync by
`scripts/inject-perm-modal.mjs`; the router and the styling in that file are stale. It is not
loaded by the app or by the APK runtime path, but it is packaged into the APK
(`assets/public/NEXA-reference.html`). Treat `public/nexa-app.html` as the only source of
truth. See section 15.

### Android

Capacitor 7. **The `android/` project is not committed**: the workflows generate it with
`npx cap add android`, then install the native layer.

```
native/android/*.java                  → Capacitor plugin + the Android services
native/android/res/**                  → accessibility config, strings, launcher icons, splash mark
scripts/apply-android-native.mjs       → copies all of it into the generated project, patches the
                                         manifest (permissions, <queries>, 4 services), the dark
                                         launch theme, minSdk 24, versionCode/versionName
```

Everything the bridge exposes is called from the shell through
`window.Capacitor.Plugins.NexaNative`. The full method list is in section 6.

Service classes: `NexaAccessibilityService`, `NexaNotificationListener`, `NexaVoiceService`,
`NexaCallScreeningService`, with `NexaBridge` holding the blocked-package list, the OTP
filter, TTS voice selection and the settings helpers.

Confirmed present in the shipped 0.4.0 release APK by extracting `classes.dex` and reading
the strings: all five classes (`NexaNativePlugin`, `NexaAccessibilityService`,
`NexaNotificationListener`, `NexaVoiceService`, `NexaCallScreeningService`). The APK also
carries `res/drawable-nodpi-v4/nexa_splash_logo.png`, `res/xml/nexa_accessibility_service.xml`
and `assets/public/nexa-app.html`.

The **Device powers** screen (`src/components/NativePanel.tsx`, sidebar → Device powers) calls
the bridge and prints the raw JSON answer, so a phone test needs no adb.

---

## 3. Logo and icon generation

Icons are generated, never hand-edited:

```sh
python3 scripts/brand/generate-icons.py
```

Inputs: `assets/brand/nexa-emblem.png` (emblem only) and `assets/brand/nexa-logo-1024.png`
(full lockup). Outputs:

| Target | Files |
| --- | --- |
| Web | `public/icons/icon-192.png`, `icon-512.png`, `icon-maskable-192.png`, `icon-maskable-512.png`, `apple-touch-icon-180.png`, `favicon-16.png`, `favicon-32.png`, `nexa-share-1200x630.png`, `public/icon.svg` |
| Android | `mipmap-{m,h,xh,xxh,xxxh}dpi/ic_launcher.png`, `ic_launcher_round.png`, `ic_launcher_foreground.png` (PNG, not a `<shape>`), plus `mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml` |
| Splash mark | `native/android/res/drawable-nodpi/nexa_splash_logo.png` |

The adaptive foreground keeps the mark inside the 66dp safe zone (measured 60%). The
background colour resource is `#03031A` (`ic_launcher_background.xml`).

The foreground being a **PNG** is load-bearing, not cosmetic: the release APK that used a
`<shape>` gradient as the adaptive foreground made the owner's package installer crash. Do
not switch it back without a device install test (section 13).

---

## 4. Splash: static HTML/CSS plus the Android launch theme

Two splashes, one brand, no white frame:

- **Web/PWA:** `index.html` ships static markup and CSS, so the brand is painted before the
  bundle parses. The progress bar only moves on real milestones (script ran, module loaded,
  interface mounted). Classes are `nxsp-` prefixed so they cannot collide with
  `src/styles.css`. An ES5 boot watchdog replaces a blank screen with the real error, the
  WebView version, the screen size and a `Copy details` button, and reports the same text to
  `NexaNative.logWebError` so it reaches logcat.
- **Android:** `scripts/apply-android-native.mjs` rewrites `AppTheme.NoActionBarLaunch` to
  `Theme.SplashScreen` with `windowSplashScreenBackground` `#03031A`,
  `windowSplashScreenAnimatedIcon` `@drawable/nexa_splash_logo`, `postSplashScreenTheme`
  `AppTheme.NoActionBar`, and sets a dark `windowBackground`, status bar and navigation bar
  (`#04040A`). `capacitor.config.ts` sets the same dark `backgroundColor` for the WebView.
  Result: the WebView shows the same HTML splash, so there is no white frame and no second,
  different logo.

---

## 5. The unified command router

One router, three entry points (mic, wake word, Device powers box):

- `commandAction(text)` in `public/nexa-app.html`, published as `window.NexaShell.run`.
- `src/lib/voice-commands.ts` delegates to the shell when it is mounted, so the mic, the wake
  word and the Device-powers box cannot drift apart.
- `localAction(text)` runs app launching and URL opening before any chat answer.

Rules the router follows:

1. A real device action runs before the AI. If the phone can do it, the router does it and
   reports what the bridge returned.
2. A bridge that is missing, or an Android API that refuses, produces an honest sentence
   ("works in the NEXA Android app, not in the browser", "turn on the NEXA accessibility
   service first"). No simulated success.
3. In a browser, an alarm or timer is saved locally and NEXA says exactly that, because a web
   page has no alarm API.

Coverage, verified by the smoke suite (section 15 has the numbers):

| Area | Phrases exercised |
| --- | --- |
| Alarm | "set alarm for 6 am", "7.30 pm alarm lagao", "ratipua 5 baje alarm dia", "এলাৰ্ম ৭ বজা", "alarm ৭ am" |
| Timer | "set a 10 minute timer for tea", "2 ghonta pisot", "৫ মিনিট পিছত" |
| Reminder | "remind me at 7:30 pm", "Reminder ata add kora 7.30 pm", "daily 8 pm medicine reminder" |
| Calendar | "schedule a meeting tomorrow at 3 pm", "10 December-ot dentist appointment" |
| Torch | "torch on kora", "flashlight off karo", "মশাল on kora" |
| Volume and ringer | "volume barhao", "volume 40", "silent mode on kora", "vibrate mode lagao" |
| Battery | "battery kiman percent ase", "চাৰ্জ কিমান" |
| Settings panels | "open wifi settings", "bluetooth settings kholo", "hotspot settings" |
| Clipboard | "read clipboard", "copy hello world" |
| Camera | "open camera", "কেমেৰা খোল" |
| Dial and WhatsApp | "call 9876543210", "whatsapp 9876543210" |
| Maps and search | "navigate to Guwahati", "search cricket news on youtube" |
| App launching | "open instagram", "Instagram open kardo", "instagram kholo", "YouTube open kardo" |
| Screen | "read my screen", "scroll down", "tap Search", "type hello", "home", "recent apps", "screenshot", "go back" |
| Notes and memory | "remember that I kept keys on the table", "shopping list-ot milk add kora", "good morning" |
| Maths | "calculate 245 * 18" (local, no network) |
| Language, theme, voice | "assamese language koro", "switch to cyber neon", "female voice" |
| Media | "play some music", "pause", "next" |

**Fixed in this audit (0.4.0):**

1. **Script-language keywords never matched.** A keyword list written as
   `\b(alarm|এলাৰ্ম)\b` can never match the Assamese word, because `\b` is ASCII-only and
   Assamese/Devanagari characters are not ASCII word characters. Every command said in
   Assamese or Hindi script fell through to the AI. A `hit(text, words)` helper now keeps
   word boundaries for Latin keywords and matches other scripts literally, and the affected
   branches (stop, battery, torch, volume, alarm, timer, reminder, calendar, remember, daily,
   voice, language, camera, settings panels) use it. Four smoke assertions cover it.
2. **"Ratipua" meant night.** `ratipua` (morning in Assamese) sat in the *night* branch, so
   "ratipua 5 baje" set a 17:00 alarm. Morning and night are now separate lists, and Latin
   words carry boundaries so `rati` cannot match inside `ratipua`.
3. **Assamese/Hindi time words did not parse.** `৭ বজা` and `५ बजे` returned no time. The
   trailing `\b` after the time-word alternation is gone, and `বজাত` / `बजे` were added.
4. **Four more mixed keyword lists were half-broken.** The relative-time prefix, the maths
   question words, the shopping-list add verbs and the search verb each began with `\b`, so
   the script alternative inside them could never match: `পিছত ৫ মিনিট`, `হয় কিমান`, `লগাও`
   and `खोज` were dead even though the branch existed. All four now use lookaround boundaries,
   and the maths normaliser strips script question words (`কিমান`, `कितना`, `है`).
5. **Two native powers were unreachable.** `openSettingsPanel` and `camera` existed in
   `NexaNativePlugin` but no route or UI called them. Both now have router branches, so
   "open wifi settings" and "open camera" work from voice.

Assamese, Devanagari and ASCII digits are normalised (`asciiDigits`) before any parsing, so
`৭.৩০ pm`, `৫ मिनट पछि` and `৭ বজা` all resolve.

---

## 6. Native bridge methods

Every method below is a `@PluginMethod` in `native/android/NexaNativePlugin.java` and is
reachable from the shell. "Reports" describes what the returned JSON proves.

| Method | What it does | Reports |
| --- | --- | --- |
| `openAccessibilitySettings`, `openOverlaySettings`, `openNotificationSettings`, `openAppInfo`, `openBatterySettings` | open the real Android settings screens | intent started |
| `requestNotifications`, `requestMicrophone`, `requestCallScreeningRole` | runtime permission / role requests | granted flag |
| `getPermissionStates` | settings flags plus connected service state (`accessibilityService`, `listenerService`, `wakeService`, `microphone`, `callScreening`) | live service state |
| `readScreen` | active window text, password fields skipped, OTP-like values stripped, banking/payment/keyboard/settings packages refused | `{ok, package, text}` |
| `screenAction` | `click` by text, `type` into the focused field, `scroll` up/down, `back`, `home`, `recents`, `screenshot` | `{ok, message}` |
| `readNotifications`, `mediaControl` | last 40 notifications (OTP filtered), media play/pause/next/previous | `{ok, connected, items}` |
| `speak`, `speakWait`, `stopSpeaking` | native `TextToSpeech`; `speakWait` resolves when the sentence finishes | `{ok, spoken}` |
| `startListening`, `stopListening`, `cancelListening`, `isRecognitionAvailable` | native `SpeechRecognizer` | `{ok, text}` / error code |
| `setVoiceLanguage` | language plus gender for the TTS engine | `{ok}` |
| `startWakeService`, `stopWakeService`, `getPendingCommand` | microphone foreground service, wake phrase, bubble, captured command hand-off | service state / `{text, at}` |
| `openApp`, `openUrl` | launch an installed app by name (known packages first), or `ACTION_VIEW` | `{ok, app, package}` / `not-installed` |
| `setAlarm`, `setTimer`, `createCalendarEvent` | `AlarmClock.ACTION_SET_ALARM`, `ACTION_SET_TIMER`, `ACTION_INSERT` | `{ok, hour, minute}` / `{ok, seconds}` |
| `torch`, `volume`, `ringerMode`, `battery` | `CameraManager.setTorchMode`, `AudioManager` streams and ringer, `BatteryManager` | measured value |
| `openSettingsPanel` | `Settings.Panel` / `ACTION_*_SETTINGS` for wifi, bluetooth, data, hotspot, location, display, sound, dnd, apps | `{ok, panel}` |

Contract: `npm run check:native-contract` compares the two sides from source, because the
smoke suite stubs Capacitor and cannot notice a shell call to a method the plugin lacks. It
currently reports 25 methods called, all present, plus two exposed but never called
(`isRecognitionAvailable`, `stopListening`; the shell uses `cancelListening`). It runs in the
`validate` job of `ci.yml`.
| `clipboard`, `camera`, `dial`, `map`, `webSearch` | clipboard read/write, camera intent, `ACTION_DIAL`, `google.navigation:`/`geo:`, search intent | `{ok}` plus the resolved target |
| `logWebError`, `getDiagnostics` | boot watchdog report, Android/WebView versions, service states | diagnostics JSON |
| `setTheme` | status/navigation bar colour from the active orb theme | `{ok}` |

---

## 7. Voice recognition and native TTS

Android WebView does not implement the Web Speech API (`window.SpeechRecognition` and
`webkitSpeechRecognition` are both undefined there), and `speechSynthesis` has no voices. So
the Android build never uses the browser path:

- **Recognition:** `startListening` (Android `SpeechRecognizer`, `EXTRA_PREFER_OFFLINE` by
  default, 15 s cap, real error codes). Online recognition is opt-in: after one offline
  failure the mic shows "tap again for online speech" and the choice is remembered.
- **Speaking:** `speakWait` resolves only when the device TTS engine finishes the sentence, so
  the shell does not re-open the mic over its own voice.
- **Browser/PWA:** the Web Speech API path stays, and only listens while the page is open.

The wake service speaks with the same voice settings because the gender is stored under
`ttsGender` in `NexaBridge` and read by `NexaVoiceService`.

---

## 8. Male, female and system voice selection

One preference, one store: `nexa-ai.capabilities.v1` (`voice`: `male` / `female` / `system`,
`language`). The workspace page writes it, the shell reads it at speak time
(`voiceGender()` / `voiceLang()`), and `nexa-prefs` is only a mirror for older builds.

- `normaliseGender()` maps `system`, `default`, `auto`, `device`, `none` and empty to `""`,
  which means "use the device voice". It must never fall through to a male voice.
- `NexaBridge.pickVoice` prefers an installed, non-network voice whose name matches the gender
  for the chosen language, and falls back to pitch (0.84 male, 1.16 female) when the engine has
  no named voice.
- The web path does the same with `pickDeviceVoice()` over `speechSynthesis.getVoices()`.
- Smoke asserts that female and male choices reach the speech engine and that `system` is
  passed through as `""`.

---

## 9. Screen reading and screen control

`NexaAccessibilityService` (config in `native/android/res/xml/nexa_accessibility_service.xml`,
`typeWindowContentChanged`, `flagRetrieveInteractiveWindows`, `canRetrieveWindowContent`):

- Read: walks the active window (400 node / depth 28 caps), skips fields where `isPassword()`
  is true, strips OTP-like values, and refuses packages matching the blocked list
  (`bank`, `paisa`, `paytm`, `phonepe`, `one97`, `upi`, `wallet`, `cred`, and the keyboard,
  password-manager and settings packages).
- Act: `ACTION_CLICK` on a node matched by text or label, `ACTION_SET_TEXT` into the focused
  editable, `ACTION_SCROLL_FORWARD/BACK`, plus the global actions `back`, `home`, `recents`,
  `screenshot`.
- The toggle is the gate: with the service off, the router says so instead of failing
  silently, and the permission sheet reverts the toggle when the service is not connected.

---

## 10. Notifications and media

`NexaNotificationListener` keeps the last 40 notifications **in memory only** (app, title,
text, time), filters OTP patterns, and exposes media play/pause/next/previous through the
active `MediaSession`. Nothing is written to disk. Turning the toggle off disconnects the
listener, so the buffer dies with the process.

---

## 11. Hey NEXA and the floating bubble

`NexaVoiceService` is a microphone foreground service (`FOREGROUND_SERVICE_MICROPHONE`,
persistent notification with a stop action) that runs continuous on-device phrase detection
through the system recogniser with `EXTRA_PREFER_OFFLINE`. Audio is not streamed off the
device. A captured phrase is stored, shown in the notification, and picked up by the app
through `getPendingCommand`; the app then runs it through the router and shows it in a toast.
`SYSTEM_ALERT_WINDOW` drives the floating bubble.

The service is killed by aggressive OEM battery managers; the permission sheet lists the
auto-start and battery steps for Realme, Oppo and Xiaomi.

---

## 12. Alarm, timer and calendar

| Action | Native path | Honest limit |
| --- | --- | --- |
| Alarm | `AlarmClock.ACTION_SET_ALARM` with `SET_ALARM` | Needs the phone's clock app; the user still sees the alarm screen |
| Timer | `AlarmClock.ACTION_SET_TIMER` | same |
| Reminder | saved in the profile list **and** a real alarm at that minute | A daily reminder's alarm covers the next occurrence only |
| Calendar | `ACTION_INSERT` with title, start, end and a 10 minute reminder | Opens the calendar filled in; the user saves it |
| Browser | local reminder list, timer only while the tab is open | NEXA says exactly this instead of pretending |

Time parsing covers `7.30 pm`, `19:30`, `7 baje`, `kal 4 baje`, `tomorrow at 10 am`,
`in 15 minutes`, `2 ghonta pisot`, `10 minute baad`, `ৰাতিপুৱা ৫ বজা`, `सন্ধিয়া ৭ বজা`,
`५ बजे`, and Assamese/Devanagari digits. A time that already passed today means the next
occurrence.

---

## 13. Android installation history

| Build | Result |
| --- | --- |
| 0.3.0 release (v2 only, resource obfuscation on, `<shape>` icon foreground) | package installer crashed on the owner's Android 16 Infinix |
| `481fd5b` added the v3 signature block | crash unchanged, so the signature scheme was not the cause |
| `a000187` compat build (release signed, v2+v3, `android.enableResourceOptimizations=false`, PNG adaptive foreground) | **installed and opened on the device.** First real device evidence in this project |
| 0.3.1 | voice on the device: native recognition and TTS added after the WebView turned out to have no Web Speech API |
| 0.3.2 | voice gender, real app launching, rendering lag fixes |
| 0.3.3 | header row, app launching, chosen voice |
| 0.4.0 (`f6a8d8f`) | new logo everywhere, one splash, full command router; debug APK #76 green, release #13 green, **release artifact not installed on the phone** |

Two changes went in together in `a000187`, so the exact trigger of the installer crash is not
isolated. If resource obfuscation is ever turned back on, re-test an install before shipping.

---

## 14. Security and privacy implementation

What is actually implemented, and what each control does and does not protect against.

| Control | Implementation | Honest scope |
| --- | --- | --- |
| API key, session only | React state; cleared on reload | default mode |
| API key, remember mode | AES-256-GCM with a **non-extractable** device key generated by `crypto.subtle.generateKey`, stored in IndexedDB (`nexa-ai-secrets`) with the IV and ciphertext | protects against plaintext at rest and casual inspection. It does not protect against code running in the same origin, because the key lives in the same profile |
| Clear saved key | "Clear saved key" in AI connections deletes the secret record | immediate |
| Private vault | PBKDF2-SHA-256, 310,000 iterations, 16-byte salt, AES-256-GCM per item, passphrase verifier record, 10-character minimum, `deleteVault()` for erase | passphrase strength is the only gate; there is no key escrow, so a forgotten passphrase means unrecoverable data |
| OTP and password protection | `isPassword()` skipped, OTP regex strip, banking/UPI/wallet/keyboard packages refused in `NexaBridge` | applies to `readScreen` and the notification buffer, not to a screenshot the user takes |
| Notification retention | last 40, memory only, OTP filtered, dies with the process | a connected listener still sees new notifications while it is on |
| Screen data | processed on device, capped node walk, only sent anywhere if the user asks the AI about it | the shell sends the text to Gemini only on a user request that reaches the AI path |
| No silent uploads | no analytics, no ad scripts, no app backend; Gemini calls are the user's own key and only on a prompt | Google receives the prompt and any attached frame |
| Permissions | INTERNET, POST_NOTIFICATIONS, RECORD_AUDIO, SYSTEM_ALERT_WINDOW, FOREGROUND_SERVICE, FOREGROUND_SERVICE_MICROPHONE, MODIFY_AUDIO_SETTINGS, SET_ALARM, ACCESS_NOTIFICATION_POLICY, VIBRATE | verified in the shipped APK's `badging.txt`. No SMS, contacts, storage or camera permission; the camera opens through an intent |

Open security findings are listed in section 15 and in `docs/PRODUCTION-ROADMAP.md`.

---

## 15. Verification status (automated versus physical device)

### Automated, run in this audit

| Check | Result |
| --- | --- |
| `npm run typecheck` | pass |
| `npm run build` | pass (1921 modules, `dist/` built) |
| `npm run validate:nexa-shell` | pass |
| `npm run smoke:all` at the web root (`http://127.0.0.1:8125/`) | **75/75 assertions**, 0 JS exceptions, 0 failed requests |
| `npm run smoke:all` under `/NEXA-AI/` (`http://127.0.0.1:8123/NEXA-AI/`) | **75/75 assertions**, 0 JS exceptions, 0 failed requests |
| Negative control (bundle deliberately broken) | runner exits 1, so the gate is real |
| `NEXA CI` #143 on `bdce5d0`, job `smoke` | green: 75/75 at the web root and 75/75 under `/NEXA-AI/` |
| `Deploy NEXA AI to GitHub Pages` #72 on `bdce5d0` | SUCCESS, live site then passes 75/75 |
| `Build NEXA Android APK` #81 on `bdce5d0` | SUCCESS |
| `NEXA CI` #142 on `437ff78`, job `validate` | native contract check ran: 25 bridge calls, all present |
| `NEXA CI` #140 on `c0feef1`, job `smoke` | green on both mounts (71 assertions at the time) |
| `Deploy NEXA AI to GitHub Pages` #69 on `c0feef1` | SUCCESS |
| `Build NEXA Android APK` #79 on `c0feef1` | SUCCESS |
| `NEXA CI` #138 on `55d8b39`, job `smoke` | green on both mounts (71 assertions at the time), `exitCode: 0` for both targets |
| `Deploy NEXA AI to GitHub Pages` #67 on `55d8b39` | SUCCESS |
| `Build NEXA Android APK` #78 on `55d8b39` | SUCCESS, artifact `NEXA-AI-debug-apk` 5.76 MB |
| `NEXA CI` #137 on `2bd2f5b` | the suite was green on both mounts (71 assertions at the time) but the job failed on `ENOTEMPTY` while removing the temporary Chrome profile; fixed in `55d8b39` |
| `NEXA CI` #139 on `01fca2c` | one assertion flaked on the root target (fixed 250 ms wait on a cold runner); fixed in `c0feef1` |

`npm run smoke:all` is new: it serves `dist/` at both mount styles, starts a headless Chrome,
runs `scripts/smoke/check.mjs` against each, and writes `smoke-report/`. CI now runs it in the
`smoke` job of `.github/workflows/ci.yml` and fails the run on any failed assertion, uploading
`smoke-report/` on failure.

**The Capacitor plugin inside the smoke suite is a stub created by the script.** A green run
proves the web shell mounts, the six permission sheets behave, and the command router calls the
right bridge method with the right arguments. It is not evidence about the Android device, and
it must never be described as device verification.

### Physical device, owner's Android 16 Infinix

| Item | Status |
| --- | --- |
| Fresh install, upgrade, launcher icon, splash, no white screen | verified on the `a000187` build only (0.3.0 compat) |
| Native microphone, speech recognition, TTS, voice gender | **not verified** on 0.3.2 / 0.3.3 / 0.4.0 |
| App launching, alarm, timer, camera, torch | **not verified** |
| Accessibility service, notification filtering, media controls | **not verified** |
| Hey NEXA, floating bubble, incoming call announcement | **not verified** |
| Offline behaviour, local persistence, key encryption and recovery | **not verified** |
| 0.4.0 release APK installation | **not verified** (artifact only inspected: v2+v3, aligned, correct package metadata) |

Nothing in this repository may be described as device-verified unless it is in the first row
above or the owner has reported it.

### Old claims corrected by this audit

- "CI does not run `npm run smoke`" was true and is now false: the `smoke` job runs it.
- "The smoke suite has 24 assertions" was stale: it had 52, and with this audit it has 75.
- "The native Android capability status is a product target, not a working feature" (README)
  was stale: the services exist, are compiled into both APKs, and are reachable from the
  Device powers screen. What is missing is device evidence, not source code.
- "`public/NEXA-reference.html` is kept in sync by the injection script" was inaccurate: only
  the injected modal block is synced; the rest has drifted.
- "Assamese and Hindi commands are supported" was true for romanised Hinglish and for digits,
  but not for Assamese or Devanagari script keywords. Fixed in this audit.
- "The release APK does not build" was stale: `Build NEXA Release` #13 is green and produces
  signed APK + AAB + verification report. It is unverified on the device, which is different.

---

## 16. Build and troubleshooting

### Build

```sh
npm install
npm run typecheck             # tsc -b
npm run build                 # tsc -b && vite build  → dist/
npm run validate:nexa-shell   # guards the shell (see gotchas)
npm run check:native-contract # every bridge call exists as a @PluginMethod
npm run smoke:all             # both mounts, headless Chrome, 75 assertions
```

`smoke:all` needs a Chrome/Chromium. It uses `CHROME_BIN` if set, otherwise `google-chrome`,
`google-chrome-stable`, `chromium` or `chromium-browser` on `PATH`.

### CI

| Workflow | What it does |
| --- | --- |
| `ci.yml` (`NEXA CI`) | job `validate`: install, typecheck, build, shell validation, native contract check. job `smoke`: install, build, install Chrome for Testing, `npm run smoke:all` against both mounts, upload `smoke-report/` on failure. Green on #138 |
| `validate.yml` (`NEXA pull request validation`) | PR build gate |
| `deploy.yml` | builds `dist/` and publishes to GitHub Pages |
| `android-apk.yml` | debug APK, path-filtered on `src/**`, `public/**`, `native/**`, `scripts/**`, `package.json`, `capacitor.config.ts`, the workflow itself |
| `android-release.yml` | signed release APK + AAB on `workflow_dispatch` or a `v*` tag; fails unless `apksigner` verifies v2+v3 and `zipalign -c 4` passes, and uploads the verification report |

### Troubleshooting

| Symptom | First place |
| --- | --- |
| White or blank screen | `vite base`, failed `fetch` of `nexa-app.html`, JS exception in the shell, the boot watchdog text in `index.html` |
| Orb/ring/equalizer missing | the `requestAnimationFrame(loop)` chain in `nexa-app.html`, and the `persistKey` declaration (must be `let`, it is reassigned) |
| Stale UI after a deploy | service worker cache version in `public/sw.js`; hard reload with `?v=...` |
| Toggle flips but nothing happens | expected: the sheet is the gate; the Android service must be connected |
| Permission sheet does not open settings | plugin not registered in `MainActivity`, or the APK predates `scripts/apply-android-native.mjs` |
| Wordmark above the header row, or pink screen while listening | a `src/styles.css` class colliding with the shell; see gotcha 8 |
| Header under the clock/battery | `keepHeaderBelowSystemBars()` in `MainActivity` |
| "Open Instagram" says it cannot find the app | `cleanAppTarget` / `normaliseAppQuery` / `KNOWN_APPS`, and the `<queries>` block in `apply-android-native.mjs` |
| Male and Female sound the same | `pickVoice` in `NexaBridge` and `voiceGender()` in the shell (gotcha 9) |
| A command in Assamese script goes to the AI | a keyword branch that does not use `hit()`, or a missing script alternative in that branch |
| Smoke fails in CI but passes locally | Chrome version, or the `smoke-report/` artifact: it carries the per-check JSON, the screenshot and the Chrome log |

---

## 17. Gotchas that break the app if ignored

0. **The launch theme must never be white again.** `splash.png` in the Capacitor template is
   pure white and was used as `android:background`, so a slow or failed start showed a white
   screen. `scripts/apply-android-native.mjs` replaces the theme with `#03031A` plus the orb
   mark, sets a dark `windowBackground`, and `capacitor.config.ts` sets a dark WebView
   background.
1. **`base: "./"` in `vite.config.ts` is load-bearing.** Absolute `/NEXA-AI/...` URLs made the
   APK a blank white screen because Capacitor serves the bundle from `https://localhost/`.
   Never reintroduce absolute paths in `index.html`, `manifest.webmanifest`, `sw.js` or source
   code. The smoke suite tests both mounts precisely because of this.
2. **`public/nexa-app.html` must keep exactly one inline `<script>`** and stay above 60 KB.
   `scripts/validate-nexa-shell.mjs` asserts that plus required element ids, host bridge event
   names, WebGL/SpeechRecognition/AudioContext usage, and that the API-key field is read-only
   in the embedded shell.
3. **No service worker inside the native shell.** `src/main.tsx` skips registration when
   `Capacitor.isNativePlatform()` is true.
4. **Android native code goes in `native/android/`**, never in a committed `android/` folder.
   The workflow regenerates the project every build.
5. `package-lock.json` and `tsconfig.tsbuildinfo` stay out of the repo (see `.gitignore`).
6. The APK workflow is path-filtered. Touching only docs or other `.github` files will not
   rebuild the APK; use `workflow_dispatch`.
7. **`public/NEXA-reference.html` is a stale snapshot.** The injection script only syncs the
   permission-modal block. Do not treat it as a second source of truth, and do not test
   against it.
8. **The shell is mounted inside the React workspace, so class names are shared.**
   `src/styles.css` also ships `.brand`, `.send` and `.listening`. Shell-only classes carry the
   `nx-` prefix (`nx-brand`, `nx-send`, `nx-listening`) and the validator fails if the bare
   names come back.
9. **One voice preference, one store** (`nexa-ai.capabilities.v1`). Two stores is what made the
   settings screen say Female while the phone spoke male.
10. **Android 15 draws edge to edge.** `MainActivity` insets the web view by the system bars
    and the keyboard.
11. **"Open <app>" is not "tap <app>".** App launching runs before the screen-tap branch, and
    the app name is stripped of command words (`cleanAppTarget`, `normaliseAppQuery`).
12. **`\b` is ASCII-only.** A keyword regex written as `\b(alarm|এলাৰ্ম)\b` silently never
    matches the Assamese word. Use `hit(text, [...])` for any keyword list that contains a
    non-Latin script.
13. **Never hand-edit the injected permission-modal block** in either HTML copy; the next
    `node scripts/inject-perm-modal.mjs` overwrites it. Edit `scripts/perm-modal/*` and
    re-inject.

---

## 18. Local test recipes

```sh
# one command, both mounts, headless Chrome (what CI runs)
npm run smoke:all

# manual, one mount at a time
ln -sfn "$PWD/dist" /tmp/serve/NEXA-AI
python3 -m http.server 8123 --directory /tmp/serve      # → http://127.0.0.1:8123/NEXA-AI/
cp -r dist/. /tmp/nativeroot/
python3 -m http.server 8125 --directory /tmp/nativeroot # → http://127.0.0.1:8125/
google-chrome --headless=new --remote-debugging-port=9222 --user-data-dir=/tmp/cdp --no-sandbox about:blank &
CHROME_PORT=9222 node scripts/smoke/check.mjs http://127.0.0.1:8125/
```

Run it against the live site too: `node scripts/smoke/check.mjs https://pdfly-source.github.io/NEXA-AI/`.

Check CI runs with the GitHub connector, or:

```sh
curl -s -H "Authorization: Bearer $GITHUB_ACCESS_TOKEN" \
  "https://api.github.com/repos/PDFly-source/NEXA-AI/actions/runs?per_page=5"
```

---

## 0.9.2 — the three recording bugs (read before touching the wake/bubble flow)

- **The permission modal's primary button is the only place that decides to activate a
  feature.** `$('pmGo').onclick` in `public/nexa-app.html` re-reads `getPermissionStates()`
  first and only opens a settings screen for a row that is genuinely missing. Do not
  reintroduce an unconditional settings redirect or the "Finish the steps, then come back to
  NEXA" toast: it made a fully-granted device look broken.
- **The CTA label is computed in `renderPerm()`** from `pstate` (`Turn on Bubble` vs
  `Allow overlay`, `Turn on Hey NEXA` vs the settings label). Keep it state-driven.
- **Minimize-to-bubble needs both halves.** The shell calls `setSessionActive` from
  `setState()`; `MainActivity.onUserLeaveHint()` shows `NexaBubble` when
  `NexaBridge.sessionActive()` + `bubbleEnabled()` + `overlayAllowed()` are true, and
  `onResume()` hides it. The bubble's Mute/Stop reach the live session through
  `window.NexaBubbleAction('mute'|'unmute'|'stop')` evaluated in the WebView.
- Smoke contract change: the primary CTA no longer flips a toggle on when a permission is
  missing, so `scripts/smoke/check.mjs` asserts the switch stays off until the grant lands.
