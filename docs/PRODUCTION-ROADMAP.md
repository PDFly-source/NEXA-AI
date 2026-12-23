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

## v1.0.0 — Rox-parity engine — 2026-12-05

- **Dual-brain with real tool calling** (`NexaAi` + `NexaTools`): 15 native tools, three tool
  rounds maximum, honest failure sentences, no invented success.
- **Hands-free WhatsApp / YouTube** through new accessibility primitives
  (`clickSendButton`, `clickFirstVideoResult`) with a typed-message fallback when accessibility
  is off.
- **Streaming TTS** (`NexaSpeech`): sentence chunking with barge-in and queue invalidation.
- **SQLite memory** (`NexaMemory`): turns, facts, contact aliases; 8 turns of context per call.
- **EXECUTING orb state** plus the `window.nexaUI` host bridge.
- **Version 1.0.0**, versionCode 10000. Package and signing identity unchanged.
- **Still open:** device acceptance on the Infinix Android 16 phone, Voice Pack Pro neural
  runtime, Assamese neural TTS, battery-tuned wake duty cycle.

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

## v0.9.8 status — 2026-12-05

- **Command execution [done in source]**: deterministic gate before every model call, installed
  app resolution, refusal replacement. Device PASS still pending.
- **Crash containment [done in source]**: `NexaCrashGuard` + background containment. Device PASS
  still pending.
- **Voice Pack Pro [scaffold]**: unchanged.
- **Physical-device matrix**: unchanged, still NOT TESTED for v0.9.8.

## Owner-confirmed v0.9.7 status — 2026-12-05 11:24 UTC

- Owner supplied an Android App info screenshot showing **NEXA AI 0.9.7 installed** and explicitly confirmed **signing verification is complete**.
- Signing status is **OWNER-CONFIRMED**. The screenshot proves the installed version display only; it does not expose versionCode, APK SHA-256, signature scheme, signer certificate fingerprint or verification workflow. Do not invent those values; attach the actual verification report/artifact metadata when available.
- Main source/package version: v0.9.7; audited code commit [b6ab0aa](https://github.com/PDFly-source/NEXA-AI/commit/b6ab0aa9c6b1313aa23b62e063c696533f466873). Documentation commits follow this code commit.
- Source CI #47512239763, Pages #47512239715 and Android debug APK #47512239758 passed for b6ab0aa.
- Screenshot confirms app installation/version display, not wake-word, background service, microphone, Gemini Live, permissions, voice, battery or other feature runtime. Feature-level device acceptance remains pending unless separately demonstrated.
- Seven open PRs: #20 Voice Pack Pro (draft), #18 native Android foundation (draft), #16 Profile & Memory, #13 PDF/DOCX imports, #10 Gemini model discovery, #6 encrypted vault import, #5 Gradle dependency resilience. #13/#6 overlap and need reconciliation.
- Voice Pack Pro neural runtime/model integration remains incomplete; device TTS is the free-form fallback. Assamese neural TTS is not shipped.
- Never dispatch another production release without exact owner approval `DEPLOY-PRODUCTION`. Preserve package `ai.nexa.personal` and production signing identity.

## Immediate production priorities

1. Capture and archive v0.9.7 signing verification report: APK asset URL, versionCode, SHA-256, v2/v3 signature results, signer certificate SHA-256, zipalign result and workflow run ID. Compare signer fingerprint against established production identity.
2. Complete Android 16 / Infinix acceptance: fresh install and upgrade; splash/first launch; foreground-service claim and failed-start rollback; offline, screen-off and cold-background wake; microphone handoff; command capture; Gemini Live negotiation/fallback; AEC/barge-in; bubble; battery restrictions; permission denial/recovery; data preservation.
3. Diagnose device failures with logcat and reproduce them in source tests.
4. Complete Voice Pack Pro licensed neural inference runtime, secure model download/checksum/install/uninstall, offline inference, language/voice selection and resource benchmarks. Assamese neural TTS remains unshipped until verified model/runtime evidence exists.
5. Reconcile overlapping PRs #13 and #6. Review #16, #10, #5, #18 and #20 individually; merge only after current checks and conflict review.
6. Keep README, roadmap, handover and command reference synchronized.
7. Never dispatch another production release without exact owner approval: `DEPLOY-PRODUCTION`.

---

## Latest source audit — 2026-12-05 11:00 UTC

- **Main source:** v0.9.7, commit [b6ab0aa](https://github.com/PDFly-source/NEXA-AI/commit/b6ab0aa9c6b1313aa23b62e063c696533f466873). Package version confirmed from `package.json`.
- **Latest signed release verified in repository docs:** [v0.9.5](https://github.com/PDFly-source/NEXA-AI/releases/tag/v0.9.5), Android versionCode 905. Owner confirms v0.9.7 signing verification; supplied screenshot confirms installed version 0.9.7, but does not expose signature metadata.
- **Latest commit workflows all PASS:** [Pages #47512239715](https://github.com/PDFly-source/NEXA-AI/actions/runs/47512239715), [Android debug APK #47512239758](https://github.com/PDFly-source/NEXA-AI/actions/runs/47512239758), [CI #47512239763](https://github.com/PDFly-source/NEXA-AI/actions/runs/47512239763). Jobs: Pages build/deploy, Android debug, CI validate/smoke — all completed successfully.
- **v0.9.7 changes:** wake service only reports active after Android accepts its foreground claim; the Hey NEXA switch reverts to OFF and stops partial startup when activation fails; generated service manifest explicitly enables `NexaWakeService`. The banking-shield audit found the null/empty/system UI/HOME/self-package handling already present in the prior source.
- **Physical Android 16 / Infinix validation:** PENDING OWNER DEVICE TEST. No CI result proves wake reliability, microphone ownership, background survival, audio quality, permission flow or OEM battery behaviour.
- **Open PRs (7):** #20 Voice Pack Pro (draft), #18 native Android foundation (draft), #16 Profile & Memory, #13 PDF/DOCX import, #10 Gemini model discovery, #6 encrypted vault import, #5 Gradle dependency resolution. #13 and #6 overlap and must be reconciled before merging.
- **Voice Pack Pro:** neural runtime/model integration remains incomplete; current free-form voice uses device TTS. Assamese neural TTS is not shipped.
- **Release gate:** never create another production release without the owner's exact `DEPLOY-PRODUCTION` approval. Preserve package ID `ai.nexa.personal` and the production signing certificate.

## Production roadmap — immediate priorities

1. Install and test v0.9.7 on the owner's Android 16 Infinix: fresh install, upgrade from v0.9.5, splash/first launch, wake service foreground claim, wake toggle rollback on denial, cold-background/screen-off/offline wake, mic handoff, command capture, Gemini Live negotiation/fallback, AEC/barge-in, bubble, battery and permission recovery. Record PASS/FAIL/NOT TESTED.
2. Diagnose any physical-device failure with logcat and reproduce it in source tests before patching.
3. Complete Voice Pack Pro's actual licensed inference runtime, model download/checksum/install/uninstall lifecycle and offline speech inference; benchmark resource use and test fallback. Do not claim Assamese neural TTS before model/runtime evidence.
4. Reconcile overlapping PRs #13 and #6, then review #16, #10, #5, #18 and #20 individually; merge only after current checks and conflict review.
5. Update all docs and workflows after every meaningful source/release change.
6. Prepare a signed release only after owner approval using exact phrase `DEPLOY-PRODUCTION`.

---

## Update 2026-12-05 — signed v0.9.1 published

Release workflow dispatched by the owner's `DEPLOY-PRODUCTION` and green (run 47497099816):
signed APK + AAB built, v2/v3 verified, zipalign passed, certificate unchanged, APK published
at https://github.com/PDFly-source/NEXA-AI/releases/tag/v0.9.1.

Still open: the whole PENDING DEVICE TEST list (wake word cold background, AEC attach, which
Live model negotiates, barge-in feel, bubble, upgrade over v0.8.0 on the Infinix).

## Update 2026-12-05 (v0.9.1) — Live model, key sync, barge-in

- Live endpoint and model chain: IMPLEMENTED, PENDING DEVICE TEST. Confirm in logcat which
  model the socket negotiates and that a rejected model retries instead of going silent.
- Gemini key mirroring: IMPLEMENTED. Cold-background AI now has the key even with Remember
  off; verify `AI key synced` in the Hey NEXA footer after saving a key.
- Echo-safe barge-in: IMPLEMENTED. Tune `BARGE_RMS` (0.42) and `BARGE_GRACE_MS` (350) only
  after a real speaker test on the Infinix device.
- Still open from earlier phases: physical-device acceptance of v0.8.0/v0.9.x, real Assamese
  voice quality, and the open PR reconciliation (#20, #18, #16, #13, #10, #6, #5).

## Historical update 2026-12-05 — v0.9.0 cold background session (superseded by v0.9.1)

Implemented on `main` (`17f844d`), APK workflow PASS: cold-background command capture, native
local action router, Gemini Live WebSocket with device fallback, Assamese -> Bengali -> Hindi
voice fallback, wake lock and prefs mirroring. Still PENDING DEVICE TEST, and the Live model name
needs re-checking against Google's current Live model list before the next release.

## Historical update 2026-12-05 — wake word and voice

Closed on `main` (compile-verified by the APK workflow, device test still required):

- Offline wake word runs in `NexaWakeService` (foreground, microphone type, Stop action).
- Phonetic wake matching, partial-result triggering, 2.5 s cooldown, bare "nexa" rule.
- Recursive Vosk model folder lookup, so a nested unzip loads.
- Mic handoff: engine pauses for the acknowledgement and resumes after it.
- Voice pack: stub clips rejected, `USAGE_ASSISTANT` playback, `saySmart` clip-to-device-voice
  fallback, and a **Test voice** button that reports the path it used.
- Call-style live session notification with Hang up and Mute; audio focus ducking.
- Floating bubble (`NexaBubble`) with orb-accent ring, live bars, drag with edge snap and a
  Mute / Stop / Open NEXA card.

Still open, in priority order:

1. **PENDING DEVICE TEST** — every item above on the owner's Android 16 Infinix: wake from a
   cold background, wake with the screen off, voice pack audibility in both genders, session
   timer, bubble drag/snap and menu, and return to listening after a command.
2. **NOT IMPLEMENTED** — Gemini Live WebSocket speech-to-speech with barge-in. Needs a real
   `bidiGenerateContent` session, an audio track writer, and interruption handling; until then
   free-form replies stay on Gemini text plus device TTS.
3. **NOT IMPLEMENTED** — wake-triggered command capture from a cold background. Today the
   service acknowledges, resumes listening, and the command runs when the app opens.
4. **Assamese neural TTS** — still no model, runtime or licence on disk; device TTS covers
   `as-IN` only where the phone ships it. Do not claim neural Assamese.

# NEXA AI — Historical signed production status (v0.9.1; latest source is v0.9.5)

> **Historical release snapshot.** The latest source status is recorded at the top of this document. This v0.9.1 release record is retained for signed artifact traceability.

## v0.9.1 — signed production release

| Item | Status | Evidence / remaining work |
| --- | --- | --- |
| App version | **0.9.1** | `package.json`; Android versionCode `901` |
| Release source commit | **5bb1bc9** | `5bb1bc963b56fd26d5e2a5cd3983ffa7bd0a3470` |
| Signed APK + AAB | **PASS / PUBLISHED** | [Release v0.9.1](https://github.com/PDFly-source/NEXA-AI/releases/tag/v0.9.1); [workflow #47497099816](https://github.com/PDFly-source/NEXA-AI/actions/runs/47497099816) |
| APK identity | **VERIFIED** | `ai.nexa.personal`; minSdk 24; targetSdk 35 |
| APK size / SHA-256 | **VERIFIED** | 43,606,501 bytes; `03a789b6e98b40f41f67d42f7898aadc4f86fd4b0f1b4755454f89997f9230df` |
| Signature / alignment | **VERIFIED** | v2 + v3; zipalign passed |
| Signing certificate continuity | **VERIFIED** | `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de`; unchanged |
| Release artifacts | **UPLOADED** | APK `15922794222`; AAB `15922524338`; verification `15922808841`; expires 2027-03-05 |
| CI / Pages / Android debug APK | **PASS** | runs `47496339296`, `47496339282`, `47496339273` for source commit `5bb1bc9` |
| Physical Android 16 v0.9.1 install / upgrade | **PENDING OWNER TEST** | v0.7.0 owner confirmation does not validate v0.9.1 |

## v0.9.1 delivered changes and verification boundary

| Area | Source status | Required device evidence |
| --- | --- | --- |
| Gemini Live endpoint and configurable model chain | Implemented; CI/build verified | Confirm socket handshake, selected model and fallback using logcat |
| Active Gemini key mirroring to native preferences | Implemented | Save key, verify `AI key synced` and cold-background session works |
| Echo-aware barge-in | Implemented using `VOICE_COMMUNICATION`, AEC/NS and tuned RMS gate | Confirm AEC attaches and speaking over playback reliably interrupts without self-trigger |
| v0.9.0 cold-background capture, local action router, wake service and bubble | Implemented in source; Android build passed | Cold-start, locked-screen, offline, bubble controls, return-to-listening and battery tests |
| Assamese voice | Device TTS fallback only | No Assamese neural TTS model/runtime is shipped |

## Current remaining work — priority order

1. **Owner device acceptance:** install v0.9.1 fresh and upgrade over v0.8.0 on Android 16 Infinix; verify splash, first launch, no white/blank screen and retained app data.
2. **Wake/session:** test Hey NEXA from cold background and screen-off; verify command capture after acknowledgement; repeat offline with Vosk model present.
3. **Gemini Live:** save a valid key, verify native key sync, capture actual negotiated model from logcat, confirm model retry/fallback and real response audio.
4. **Barge-in/audio:** verify `AcousticEchoCanceler` attachment, interruption while NEXA speaks, audio focus handoff, male/female playback and no self-trigger.
5. **Bubble/service:** test drag, edge snap, Mute/Stop/Open, notification Stop/Hang up, OEM battery restrictions, process death and 30-minute battery usage.
6. **Existing native features:** re-test accessibility missions, notification access/reply, media controls, widget/shortcut, call follow-up, driving mode, camera and document Q&A. Record PASS / FAIL / NOT TESTED.
7. **Voice quality:** premium neural voice runtime/model licensing, downloadable model lifecycle and Assamese neural TTS remain unfinished. Do not label Voice Pack Pro or Assamese neural speech complete.
8. **PR reconciliation:** recheck latest heads/checks before merge. #20 (Voice Pack Pro, draft), #18 (native foundation, draft), #16 (Profile & Memory), #13 and #6 (overlapping PDF/DOCX imports), #10 (Gemini model discovery), #5 (Gradle mirror). Resolve overlap and stale branches before merge.

## Release security rules

- Preserve package ID `ai.nexa.personal` and the existing production signing certificate.
- Production signing stays manually gated. Do not dispatch another production release unless the owner explicitly supplies `DEPLOY-PRODUCTION` for that release.
- Never commit keystores, signing passwords, API keys or other secrets.
- A green CI run, signed artifact and physical-device acceptance are three separate evidence classes.

## v0.8.0 feature delivery

| Phase | Delivered source features | Verification boundary |
| --- | --- | --- |
| Phase 1 | Voice routines, expense ledger, JSON backup/restore, banking/OTP privacy shield, assistant persona | Implemented; smoke/CI checks; physical-device workflows still need testing |
| Phase 2 | Voice notes/tasks, screen answers, camera vision, translator, orb gestures, NEXA Halo, voice cleanup, Gemini/Groq/OpenRouter/local provider selection, notification digest, proactive alerts | Implemented; smoke/CI checks; camera/model and native notification paths require device/provider testing |
| Phase 3 | Agent missions, call follow-up/spam flag, driving mode, home-screen widget/launcher shortcut, notification voice reply, document Q&A, default-assistant intent | Implemented and native code compiled; actual permission/service behaviour requires physical-device validation |
| Wake listener tuning | No change | Deliberately pending; measure battery and wake reliability on device before changing duty cycle |

## Known remaining work / acceptance gates

1. Install v0.8.0 on the owner's Android 16 device; verify fresh install, in-place upgrade from v0.7.0, first launch, branded splash and no white/blank screen.
2. Test voice routines including Do Not Disturb permission and report refused actions accurately.
3. Test privacy shield against real banking/payment/password apps; verify microphone stops when a protected app is foregrounded.
4. Test offline Hey NEXA with network disabled, app backgrounded and screen off; measure false accepts, missed detections and battery drain.
5. Test microphone foreground-service behaviour, OEM battery/autostart restrictions and recovery after process death.
6. Test accessibility screen reading and missions (open/tap/type/wait/read), with explicit owner approval and safe failure reporting.
7. Test notification access, privacy filtering, media controls and free-form notification reply on supported apps.
8. Test widget, launcher shortcut, driving mode and call follow-up; do not claim automatic call answer/end.
9. Test camera vision and document Q&A with a user-provided key / supported files.
10. Audit and resolve the open PRs after checking their latest heads and CI: #20 (Premium Voice Pack Pro, draft), #18 (native Android foundation, draft), #16 (Profile & Memory), #13 and #6 (PDF/DOCX vault import overlap), #10 (Gemini model discovery), #5 (Gradle resolution). Avoid merging overlapping PRs without reconciling their diffs.

## Voice / offline boundaries

- Voice Pack v3: 111 lines / 444 clips; English + Hindi; male + female; fixed-line coverage approximately 65%.
- Free-form responses still use Android device TTS. No Assamese neural voice model is shipped.
- Vosk Android 0.3.47 with pinned English small model is implemented; real-device recognition and background behaviour remain unconfirmed.
- PR #20 describes a modular Voice Pack Pro manager, but explicitly says it is not yet a working neural TTS/STT pack: model binaries, inference dependencies, UI wiring and physical-device validation remain outstanding.

## Release security rules

- Preserve package ID `ai.nexa.personal` and the existing production signing certificate for upgrades.
- Production signing stays manually gated. Do not dispatch another production release unless the owner explicitly supplies `DEPLOY-PRODUCTION` for that release.
- Never commit keystores, signing passwords, API keys or other secrets.
- A green CI run, signed artifact and physical-device acceptance are three separate evidence classes.


---

# NEXA AI - Production roadmap

Updated on 2026-12-04 for merged version 0.5.3 and verified signed release (base commit `f6a8d8f`, plus
the 0.4.0 audit commit). Every status below was checked against the code, the workflows or the
built artifacts. Nothing here is inherited from the previous roadmap, which mixed "the source
exists" with "it works on the phone".

Pair this with `docs/HANDOVER.md` (architecture, gotchas, test recipes).

## Status legend

| Status | Meaning |
| --- | --- |
| **DONE** | Implemented and its required verification is complete |
| **IMPLEMENTED** | Source exists and is wired, device testing pending |
| **PARTIAL** | Incomplete functionality, with the missing part named |
| **BLOCKED** | A dependency or technical blocker, with the blocker named |
| **NOT STARTED** | Not implemented |

"Verification" means the specific evidence named in the row: CI, a local automated run, an
artifact inspection, or the owner's report from the phone. A green CI run is never device
evidence.


## 0.5.3 — blank-startup recovery (merged; signed APK built)

| Item | Status | Evidence / gap |
| --- | --- | --- |
| Prevent React host mount from prematurely removing splash | **DONE (CI)** | `src/main.tsx` no longer clears splash based on any root child |
| Dismiss splash only after full assistant shell injection | **DONE (CI)** | `NEXA_BOOT_OK` explicit ready signal from `src/App.tsx` |
| Visible diagnostic fallback instead of silent blank screen | **DONE (CI)** | 15-second watchdog and shell initialization error/retry panel |
| Typecheck, production build, shell/native contract | **PASS** | CI run #47397696157 |
| Browser smoke tests | **PASS** | CI run #47397696157, web-root and `/NEXA-AI/` mounts |
| GitHub Pages deploy | **PASS** | run #47397696242 |
| Android debug build | **PASS** | run #47397695953 |
| Signed APK / AAB | **PASS** | release run #47397696177; APK v2+v3 signatures and zipalign verified |
| APK identity | **0.5.3 / code 503** | `ai.nexa.personal`, minSdk 24, targetSdk 35 |
| Signing-key continuity | **PASS** | cert SHA-256 `36fa115f458fd44bf3a957a39ff0a6749b636b2416b900a9184ce871e67822de`, same as previous release |
| Physical Infinix Android 16 startup/upgrade test | **PENDING** | automated CI cannot install/run on owner's phone |

APK SHA-256: `59be4433e6bf86bada7c4475d4b52c7b2f7beb6631b3b92c449fa8def40fef52`.

The Pro neural voice pack is not part of this release. Vosk/Sherpa runtime, Aura/Nova ONNX voice models and Assamese acoustic models remain unimplemented/unpackaged; the existing 20-clip pack and Android device TTS remain the shipped voice path.

## 0.5.2 — native Android permission prompts (merged; signed release built)

| Item | Status | Evidence / gap |
| --- | --- | --- |
| Remove custom HTML permission overlay | **IMPLEMENTED** | `public/nexa-onboarding.html` no longer renders the app-created permission card |
| Request camera + microphone through Android | **IMPLEMENTED (source)** | `NexaNativePlugin.requestOnboardingPermissions` requests CAMERA and RECORD_AUDIO through Android's permission controller |
| Already-granted permissions | **IMPLEMENTED (source)** | Native method skips permission request when both are already granted |
| Standard Android permission appearance | **DEVICE TEST PENDING** | Android owns the dialog appearance; OEM may display camera and microphone separately |
| Continue onboarding after request | **IMPLEMENTED (source)** | onboarding proceeds without a custom overlay; individual features remain permission-gated |
| Package version | **0.5.2** | package.json bumped |
| CI / Android build | **DONE** | PR validation, smoke suite and debug APK build passed (runs #47391072654, #47391483084, #47391483615) |
| Signed production APK | **DONE (artifact)** | run #47391483083; v2+v3 signature verification and zipalign passed; APK SHA-256 `35e8917169137c6d37f646039a4ec0123f1089768819721f99c40e3c431c85ce` |
| Infinix Android 16 test | **PENDING** | must confirm the native prompt visually and confirm both permissions work |

Voice pack remains the existing hosted 20-clip fixed-response pack. Arbitrary responses still use Android's installed TTS. Full offline neural TTS/STT and Assamese acoustic models are not included in this permission fix. Physical Infinix / Android 16 validation remains pending.

## 0. 0.5.0 status

| Item | Status | Evidence / gap |
| --- | --- | --- |
| Splash parity with the owner's design | **DONE** | `public/nexa-splash.html` is the owner's file; `index.html` layers it over the boot watchdog |
| First-run onboarding | **DONE** | `public/nexa-onboarding.html`, `nexa-onboarded` flag, smoke bypasses it on purpose |
| Mandatory camera + microphone prompts | **DEVICE TEST PENDING** | native `requestCamera` / `requestMicrophone` from the onboarding sheet |
| Six toggle modals | **DONE** | per-toggle sheets, live state on `visibilitychange`, required-only gate |
| Battery unrestricted never blocks Hey NEXA | **DONE** | `optional: true` row, `require: ['mic']` |
| Call assistant four-permission batch | **DEVICE TEST PENDING** | `requestCallPermissions`, manifest permissions added |
| Male/Female voice switching | **DONE (source)** | menu writes through to `setVoiceLanguage`; native applies a neutral voice instead of keeping the old one |
| STT / typo healer | **DONE** | `healSpeech` + narrow fuzzy repair, 75/75 smoke still green |
| PDF.js RCE advisory (GHSA-hq66-cqwq-w95j) | **FIXED in 0.5.5** | pdfjs-dist 5.7.284 -> 6.5.438, worker released via task.destroy(); parsed a real PDF in the built bundle; prod audit 0 vulnerabilities |
| First-launch blank screen | **FIXED in 0.5.4** | onboarding's unclosed `<style>` swallowed the body (0 chars); closed it, added a tag-balance gate and a boot-recovery panel with Reload, plus a CI job that proves both |
| Offline wake word (Vosk on device) | **DONE in 0.6.0** | vosk-android 0.3.47, NexaWakeWord engine, 39 MB model with pinned SHA-256 and verified download, native engine preferred with the online recogniser as fallback. Needs device testing. |
| Voice pack coverage | **DONE in 0.7.0** | 111 lines / 444 clips, English + Hindi, manifest-driven lookup, measured coverage 15% -> 65% of spoken fixed lines, 4.14 MB with pinned SHA-256. |
| Voice pack download (<100 MB) | **DONE** | 426,967-byte hosted pack (20 clips, female + male), SHA-256 pinned in the app, progress bar, retry, Ready state, MediaPlayer playback; free-form text still uses the device voice |
| `android:allowBackup="false"` | **DEVICE TEST PENDING** | manifest patch; needs an upgrade install to confirm nothing depends on restore |
| Signed release of 0.5.0 | **DONE** | run #14, v2+v3 verified, cert SHA-256 `36fa115f…` (same key as 0.4.0, so upgrade installs work), APK 5,463,705 B sha256 `a7a22dfa…` |
| Signed release of 0.5.1 | pending build | needs the pack code in an APK; authorized by the owner's `DEPLOY-PRODUCTION` for this work session |

---

## Premium Voice Pack Pro v1 — separate draft workstream

| Component | Status | Notes |
| --- | --- | --- |
| Aura/Nova persona configuration | **CONFIGURED** | Persona metadata exists; it does not create a new neural voice by itself |
| Wake phrase grammar / Assamese romanization | **CONFIGURED** | Phrase/normalization rules only; not an Assamese acoustic STT model |
| Native app-private pack manager | **IMPLEMENTED ON DRAFT BRANCH** | PR #20; HTTPS download, SHA-256 verification, ZIP traversal and size limits, install/list/remove |
| Android inference runtime (Vosk/Sherpa-ONNX) | **NOT IMPLEMENTED** | No runtime load/unload integration verified |
| Aura/Nova ONNX neural models | **NOT PACKAGED** | No selected, licensed and published model binaries |
| Assamese offline neural TTS/STT | **BLOCKED** | No verified Assamese model assets |
| Model pack release archive + real checksum | **NOT PUBLISHED** | No real production pack URL/checksum |
| Downloader UI and progress/cancel/resume | **NOT WIRED** | Existing UI continues to use the current 20-clip pack |
| Studio clips / SFX expansion | **NOT COMPLETE** | Current hosted pack is 20 clips / 426,967 bytes |
| Physical Android 16 validation | **PENDING** | Both pack installation and actual offline inference must be tested |

PR #20 (`feature/premium-voice-pack-v1`) remains a draft, unmerged and separate from the v0.5.2 production release. Do not merge it as a completed neural voice pack. The native archive manager returning `runtimeLoaded: false` is intentional. Existing free-form speech continues to use Android device TTS.

## 1. v0.4.0 feature status

### Web, PWA and build

| Feature | Status | Evidence / gap |
| --- | --- | --- |
| Production web build (`tsc -b` + `vite build`) | **DONE** | typecheck and build pass locally and in CI |
| Relative-base bundle that runs at `/` and under `/NEXA-AI/` | **DONE** | smoke suite mounts both and passes 103/103 each |
| Shell validation guard (`validate:nexa-shell`) | **DONE** | in `ci.yml` |
| Smoke suite in CI (both mounts, fails the run, uploads logs and screenshot) | **DONE** | `smoke` job in `.github/workflows/ci.yml`, `npm run smoke:all` |
| Native contract check (shell calls versus `@PluginMethod`) | **DONE** | `npm run check:native-contract`, `validate` job in `ci.yml`: 25 calls, all present |
| GitHub Pages deploy | **DONE** | Pages run #65 SUCCESS on `f6a8d8f` |
| PWA manifest, icons, service worker | **DONE** | `public/manifest.webmanifest`, `public/sw.js`, generated icons |
| Static HTML/CSS splash with real progress milestones | **DONE** | `index.html`, verified in the headless run (dark first paint, no white screen) |
| Boot watchdog that reports instead of a blank screen | **DONE** | `index.html` ES5 watchdog plus `NexaNative.logWebError` |

### Brand

| Feature | Status | Evidence / gap |
| --- | --- | --- |
| Generated icon set (web plus five Android densities) | **DONE** | `scripts/brand/generate-icons.py`, files present in `public/icons` and `native/android/res` |
| Adaptive icon with PNG foreground and 66dp safe zone | **DONE** | PNG foregrounds in all densities; this is also the change that fixed the installer crash |
| Android launch theme, dark, orb splash mark | **DONE** | `apply-android-native.mjs` rewrites `AppTheme.NoActionBarLaunch` |
| New launcher icon and splash on the device | **IMPLEMENTED** | in the 0.4.0 build, not yet seen on the phone |

### Unified command router

| Area | Status | Evidence / gap |
| --- | --- | --- |
| One router for mic, wake word and Device powers box | **DONE** | `commandAction` + `window.NexaShell.run`, `src/lib/voice-commands.ts` delegates |
| Alarms | **IMPLEMENTED** | `setAlarm` route, 3 assertions; needs a phone |
| Timers | **IMPLEMENTED** | `setTimer` route, 2 assertions |
| Reminders (one-off and daily) | **IMPLEMENTED** | saved locally plus a real alarm; daily covers the next occurrence only |
| Calendar events | **IMPLEMENTED** | `createCalendarEvent` route, 1 assertion |
| Flashlight | **IMPLEMENTED** | `torch` route, 3 assertions |
| Volume, mute and ringer mode | **IMPLEMENTED** | `volume`, `ringerMode` routes |
| Battery status | **IMPLEMENTED** | `battery` route, reads the real level |
| Settings panels | **DONE (web) / IMPLEMENTED (device)** | `openSettingsPanel` route added in this audit; 1 assertion; phone pending |
| Clipboard read and write | **IMPLEMENTED** | 2 assertions |
| Camera | **DONE (web) / IMPLEMENTED (device)** | `camera` route added in this audit; 1 assertion; phone pending |
| Dial and WhatsApp | **IMPLEMENTED** | `dial` and `wa.me` routes, 2 assertions |
| Maps and search | **IMPLEMENTED** | `map`, `webSearch`, browser fallback |
| Open an installed app by name | **IMPLEMENTED** | `openApp` with `KNOWN_APPS` plus website fallback, 5 assertions |
| Screen reading | **IMPLEMENTED** | `readScreen` route, 2 assertions; needs the accessibility service |
| Screen scroll, tap, type, back, home, recents, screenshot | **IMPLEMENTED** | `screenAction` routes, 5 assertions; needs the accessibility service |
| Notes and saved memory | **DONE (web) / IMPLEMENTED (device)** | `remember` route plus the profile list, 1 assertion |
| Mathematics | **DONE** | local evaluation, no network, 1 assertion |
| Language, theme and voice commands | **DONE (web)** | 5 assertions (Assamese, Hindi, English, theme, voice gender) |
| English, Hinglish and romanised Assamese command parsing | **DONE** | 30+ assertions |
| Assamese and Devanagari script keywords | **DONE (web)** | fixed in this audit (`hit()` helper) across 18 keyword branches, 6 assertions |
| Assamese and Devanagari digits and time words | **DONE (web)** | `৭.৩০ pm`, `৭ বজা`, `সন্ধিয়া ৭ বজা`, `५ बजे`, `৫ মিনিট পিছত` all parse; unit-tested and covered in smoke |
| Every command reports the real device result | **IMPLEMENTED** | no branch fabricates success; each returns what the bridge answered. Only a phone can confirm the bridge answers truthfully |

### Native Android

| Feature | Status | Evidence / gap |
| --- | --- | --- |
| Capacitor plugin `NexaNative` with 44 methods | **IMPLEMENTED** | `NexaNativePlugin.java`; classes confirmed inside the 0.4.0 release APK's `classes.dex` |
| Accessibility service (read plus act) | **IMPLEMENTED** | `NexaAccessibilityService.java`, config XML shipped; needs the owner to enable it |
| Notification listener and media controls | **IMPLEMENTED** | `NexaNotificationListener.java`, last 40, OTP filtered |
| Hey NEXA foreground microphone service and bubble | **IMPLEMENTED** | `NexaVoiceService.java`, `FOREGROUND_SERVICE_MICROPHONE`, `SYSTEM_ALERT_WINDOW` |
| Native speech recognition | **IMPLEMENTED** | `startListening` with `EXTRA_PREFER_OFFLINE`, 15 s cap |
| Native TTS with `speakWait` | **IMPLEMENTED** | `NexaBridge`, `speakWait` resolves on utterance completion |
| Male / female / system voice selection | **IMPLEMENTED** | `pickVoice` plus the shared `nexa-ai.capabilities.v1` store, 3 assertions |
| Call announcement | **PARTIAL** | `NexaCallScreeningService` announces the caller with TTS. It never answers, rejects or records, and there is no automatic answer/end. Answer/end is **NOT STARTED** |
| Edge-to-edge insets (Android 15+) | **IMPLEMENTED** | `keepHeaderBelowSystemBars()` in `MainActivity` |
| Debug APK build | **DONE** | APK run #76 SUCCESS on `f6a8d8f`, artifact 5.75 MB |
| Signed release APK + AAB with a verification gate | **DONE (artifact level)** | Release run #13 SUCCESS; v2+v3 verified, v1 absent by design at minSdk 24, `zipalign -c 4` OK, package `ai.nexa.personal`, versionCode 400, versionName 0.4.0, targetSdk 35, cert SHA-256 `36fa115f...822de`, RSA 2048, one signer |
| Release artifact installed and upgraded on Android 16 | **BLOCKED** | needs the owner's device. Not a code blocker |

### Deliberately out of scope

| Item | Status | Why |
| --- | --- | --- |
| Reading SMS | **NOT STARTED** | needs `READ_SMS`, which the privacy model refuses |
| Controlling other apps' internals | **NOT STARTED** | accessibility can click and type what is on screen, nothing more |
| Contact lookup by name for "call <name>" | **NOT STARTED** | needs `READ_CONTACTS`; the router resolves numbers only |
| Automatic answer/end of calls | **NOT STARTED** | call screening can announce, not handle |
| Posting to social apps on the user's behalf | **NOT STARTED** | no API, and it is not a safe default |
| Any mandatory billing, ads or analytics | **NOT STARTED by design** | product principle |

---

## 2. Known limitations that must stay visible in the product copy

1. **A browser cannot create an Android system alarm.** In the browser the reminder is saved,
   a timer runs only while the tab is open, and NEXA says exactly that. The system alarm is
   Android-only.
2. **Screen actions require the accessibility permission.** With the service off, the router
   says so and the toggle reverts. It never pretends to have read or tapped anything.
3. **Background microphone requires the microphone permission plus the foreground service.**
   Aggressive OEM battery managers kill it; the permission sheet teaches the auto-start and
   battery steps. Audio is not streamed off device.
4. **Incoming call announcement exists; automatic answer and end do not.**
5. **SMS reading and control of other applications' internals are not implemented.**
6. **Physical device verification is separate from CI.** The smoke suite stubs the Capacitor
   plugin. A green CI run means "typechecks, builds, shell validated, router contract holds".
   It never means "verified on the phone".
7. **Gemini needs the user's own key.** Without it the assistant answers locally and says what
   it can do on the device.

---

## 3. Security work

### Findings from this audit

| Finding | Severity | Status | Notes |
| --- | --- | --- | --- |
| `pdfjs-dist` 5.7.284 is in the advisory range for GHSA-hq66-cqwq-w95j (arbitrary JavaScript execution when opening a malicious PDF) | high | **BLOCKED on a decision** | The fix is `pdfjs-dist >= 6.2.108` (current 6.5.438). That is a major bump whose build uses `Promise.withResolvers` (Chrome 119+), `Object.hasOwn` and `structuredClone`, which raises the WebView floor above the `es2017` target the APK was built for. The import is lazy (`KnowledgeVault` only), so the blast radius is the PDF import path, not the app. Decision needed: accept the WebView floor and upgrade, or pin and document |
| `tar` 7.5.24 is in the advisory range for the node-tar cluster (16 advisories) | high | **BLOCKED on an upstream release** | Transitive dev dependency of `@capacitor/cli`, used only at build time on the CI runner. It is not shipped in the APK or the web bundle. No app-side fix exists beyond waiting for `@capacitor/cli` to move, or an `overrides` pin that the Capacitor CLI has not tested |
| `android:allowBackup` is not disabled, so Android cloud backup can include the WebView profile (IndexedDB vault ciphertext, `nexa-ai.capabilities.v1`, chat threads) | medium | **NOT STARTED** | Recommended: `android:allowBackup="false"` plus `dataExtractionRules` for Android 12+. Needs a device test of upgrade behaviour before it ships, because it also affects restore |
| Remembered API key uses a non-extractable AES-256 key stored in the same IndexedDB profile as the ciphertext | medium, by design | **DOCUMENTED** | Protects against plaintext at rest, not against code running in the same origin. The UI copy says "encrypted on this device", which is accurate; do not upgrade that wording to "hardware-backed" |
| Private vault passphrase has no recovery path | low, by design | **DOCUMENTED** | PBKDF2 310k plus AES-256-GCM. A forgotten passphrase means unrecoverable data, which is the correct behaviour for a local-first vault but must be said in the UI |
| Vault erase depends on `deleteDatabase`, which can be blocked by other open tabs | low | **DOCUMENTED** | `deleteVault()` rejects with "Close other NEXA tabs before deleting the vault" |

Dependency hygiene: `npm audit` reports 2 high packages and 0 critical. Nothing was upgraded
blindly in this audit; both high findings are recorded above with the reason they are not
applied.

### Controls verified in the shipped APK

Permissions in the 0.4.0 release APK (`badging.txt`): INTERNET, POST_NOTIFICATIONS,
RECORD_AUDIO, SYSTEM_ALERT_WINDOW, FOREGROUND_SERVICE, FOREGROUND_SERVICE_MICROPHONE,
MODIFY_AUDIO_SETTINGS, SET_ALARM, ACCESS_NOTIFICATION_POLICY, VIBRATE. No SMS, contacts,
storage or camera permission.

Services declared with the platform bind permissions: accessibility
(`BIND_ACCESSIBILITY_SERVICE`), notification listener
(`BIND_NOTIFICATION_LISTENER_SERVICE`), call screening (`BIND_SCREENING_SERVICE`), and the
microphone foreground service (not exported).

---

## 4. Remaining work, in priority order

1. **Install the 0.4.0 release APK on the Android 16 device** and record the result
   (BLOCKED: owner's device). Then the 20-item device checklist in section 5 becomes possible.
2. **Decide the `pdfjs-dist` upgrade** (BLOCKED: owner decision, see section 3).
3. **Add `android:allowBackup="false"` and `dataExtractionRules`**, then re-test an upgrade
   install (BLOCKED: needs a device install test).
4. **`@capacitor/cli` / `tar`**: re-check on the next Capacitor release; no app-side change.
5. **Call assistant**: automatic answer/end is not started, and only worth starting if the
   owner wants the default-dialer role.
6. **Device evidence for the 0.3.1 to 0.4.0 voice stack**: recognition, TTS, voice gender,
   wake word, bubble. The code is implemented and compiled; nothing is heard on hardware yet.
7. **Play Store readiness** if a store release is ever wanted: accessibility and
   notification-listener justifications, in-app disclosure, privacy policy. Not started.

---

## 5. Device verification checklist (owner's Infinix, Android 16)

Nothing in this list has been run on the 0.4.0 build. Run it in order and record the result per
line; a line is only "verified" when the owner reports what the phone actually did.

1. Fresh install from the release artifact.
2. Upgrade install over the previously installed build.
3. New launcher icon and round icon.
4. Splash screen, no white frame.
5. No white screen after launch.
6. Native microphone prompt and capture.
7. Native speech recognition, offline first.
8. Native TTS, and the male/female/system difference.
9. App launching (Instagram, YouTube) and website opening.
10. Alarm and timer in the clock app.
11. Camera and flashlight.
12. Accessibility service: read, tap, type, scroll, back.
13. Notification filtering, OTP removal.
14. Media play/pause/next.
15. Hey NEXA with the app closed.
16. Floating bubble.
17. Incoming call announcement.
18. Offline behaviour.
19. Local persistence across restarts.
20. API key encryption, remember mode, clear saved key, recovery after restart.

---

## 6. What changed in this audit (0.4.0)

| Change | File |
| --- | --- |
| Script-safe keyword matching (`hit()`), so Assamese and Devanagari commands route | `public/nexa-app.html` |
| Morning/night fix (`ratipua` was treated as night) | `public/nexa-app.html` |
| Assamese and Hindi time words parse (`৭ বজা`, `५ बजे`, `বজাত`) | `public/nexa-app.html` |
| `openSettingsPanel` and `camera` wired into the router (were unreachable) | `public/nexa-app.html` |
| One-command smoke runner for both mounts, artifact report, honest mock label | `scripts/smoke/run-all.mjs`, `package.json` |
| Smoke suite grown from 52 to 75 assertions, and it fails when it produces nothing | `scripts/smoke/check.mjs` |
| Smoke job added to CI with Chrome setup and failure artifacts | `.github/workflows/ci.yml` |
| Native contract check, because the smoke stub cannot see a missing bridge method | `scripts/check-native-contract.mjs`, `.github/workflows/ci.yml`, `package.json` |
| This roadmap and the handover rewritten from the source | `docs/PRODUCTION-ROADMAP.md`, `docs/HANDOVER.md` |
| Smoke documentation updated | `scripts/smoke/README.md` |
| Stale Android status claims corrected | `README.md` |

---

## 0.8.0 feature programme (owner request, 2026-12-05)

The owner asked for a large feature list. Work is split into phases so each one can be
tested before the next starts. Version bump and signed APK happen only after the last phase.

| Phase | Scope | Status |
| --- | --- | --- |
| 1 | Voice routines (1.2), expense ledger (1.3), backup/restore (1.7), privacy shield (3.6), persona (4.4) | **DONE (code + CI)**, device testing pending |
| 2 | Native surface: floating bubble gestures (1.6), NEXA Halo pill (3.2), home-screen widget and lock-screen shortcut (3.7), default-assistant launch (6.4), battery-friendly wake (4.3) | NOT STARTED |
| 3 | AI-dependent: camera vision and screen Q&A (1.1), live translator (1.5), notification digest (5.1), circle-to-ask (5.2), voice inbox reply (5.4), PDF Q&A (5.5), multi-AI providers (4.1), proactive alerts (5.6) | NOT STARTED |
| 4 | Agent work: cross-app missions (3.1), call summary and spam alert (3.3), driving mode (3.4), voice-to-notes cleanup (3.5) | NOT STARTED |
| 5 | On-device hybrid brain (5.3) | **BLOCKED**: needs an on-device model with a redistributable licence and no paid service |
| 6 | Version bump and signed release | **DONE**: 0.8.0 / versionCode 800, release #21, v2+v3 verified, certificate unchanged |
| 7 | Physical device verification of phases 1 to 3 | NOT STARTED (needs the owner's phone) |

Rules for this programme: no new mandatory permission without a visible reason, no claim of
completion without a test, and the production signing gate stays manual (`DEPLOY-PRODUCTION`).

### 2026-12-05, 0.9.2 (versionCode 902): Rox-parity for the wake toggle, the bubble CTA and minimize-to-bubble

Three defects seen in the real-device recording are fixed in source:

1. **Turn on Hey NEXA never bounced to a fake error.** The permission modal's primary button
   ignored the live state and always ran the settings flow and the toast
   "Finish the steps, then come back to NEXA". It now re-reads `getPermissionStates()` on
   every tap: when the required rows are already granted it turns the feature on immediately,
   closes the modal, shows "NEXA is listening for Hey NEXA" and starts the wake service
   (on-device engine when the model is installed, online listener otherwise). The settings
   screen only opens for a row that is really missing.
2. **Bubble on Hey NEXA CTA follows the real overlay state.** With overlay allowed the button
   reads "Turn on Bubble" and enables the bubble without opening Android Settings; it reads
   "Allow overlay" only when overlay is actually denied.
3. **Minimize during a live session shows the floating bubble.** The shell reports the live
   session through `setSessionActive`; `MainActivity.onUserLeaveHint()` then shows
   `NexaBubble` (Mute / Unmute / Stop / Open NEXA) when the bubble switch is on and overlay is
   allowed, and `onResume()` hides it again. The bubble menu drives the real session through
   `window.NexaBubbleAction`, and Mute turns the ring amber.

Status: IMPLEMENTED, BUILD VERIFIED (CI + signed build), CI VERIFIED (112 smoke checks).
DEVICE VERIFIED: pending - the three acceptance cases must be repeated on the Infinix
Android 16 phone with the 0.9.2 APK.

### 2026-12-05, 0.9.3: honest wake activation and Rox parity checks

Found while auditing the wake path: `wakeNativeStart()` returned true as soon as the plugin
exposed `startWakeWord`, so a phone without the offline model downloaded called
`startWakeWord`, the call rejected ("wake model not downloaded"), and the fallback
`startWakeService()` never ran. The toggle said "Hey NEXA is on" while nothing was listening.

- One activation path (`wakeActivate`): on-device engine when its model is installed,
  foreground listener service otherwise, in-page recogniser only as the last resort, and the
  toast now states which one actually started.
- Native no longer starts the in-page recogniser at the same time as the service, so the two
  engines stop fighting for the microphone.
- Four Rox-parity smoke checks: green modal starts real listening, no "Finish the steps" when
  everything is allowed, "Turn on Bubble" label, and no Settings redirect when overlay is on.

Smoke: 116 checks, 0 failures. Version 0.9.3 (versionCode 903).

---

## 2026-12-05 — v0.9.6 blueprint pass (Rox architecture mapping)

Implemented from the Rox A-to-Z blueprint, all in source, none of it device-verified yet.

1. **Single native mic owner.** The shipped shell already prefers `NexaNative.startListening`
   and only falls back to `webkitSpeechRecognition` when the bridge is absent (web/PWA). The
   in-APK fallback is now inert rather than a competing recogniser.
2. **150 ms hardware handoff.** `NexaWakeService.startCapture()` no longer opens the active
   stream in the same tick as `NexaWakeWord.pauseEngine()`. `HANDOFF_GAP_MS = 150` lets the
   AudioRecord be released first, which is the usual cause of a dropped first word.
3. **Truthful wake state.** `NexaWakeWord.isListening()` (engine open on the mic) feeds
   `NexaWakeService.isActivelyListening()`, which is exposed as `wakeLive` /
   `listening` on the bridge. The shell's green "Hey NEXA is on" line and the dot on the
   settings button are bound to that value only, polled every 2.5 s. A tap on the toggle can
   never paint the green state.
4. **Spoken-first live prompt.** `NexaLiveSocket.systemPrompt()` now carries the Rox rules:
   warm, 1-2 short spoken sentences, no markdown/URLs/emoji, natural Assamese/Hindi/Hinglish
   code-switching, warm closings, never invent an action.
5. **Silent TTS fallback + toast fix.** The voice-test path no longer prints "Voice pack not
   downloaded — using the device voice"; fallback is silent. `.toast` now wraps
   (`max-width: calc(100vw - 32px)`, `white-space: normal`, `word-break`) instead of clipping.
6. **Menu copy.** "while this page is open (beta)" became "Say 'Hey NEXA' to open NEXA from
   anywhere".

Already present before this pass and unchanged: `NexaBubble` with 5-bar equalizer, drag +
edge snap, Mute / Stop / Open NEXA card, `CallStyle` ongoing notification, `MODE_IN_COMMUNICATION`
with AEC, and the 4 s `FOLLOW_UP_MS` window.

Local evidence on this tree: `npm run build` PASS, `validate:nexa-shell` PASS, native contract
PASS (32 calls, 63 exposed, all matched), both shells syntax-checked. **Not** run: `npm run
smoke` (needs a Chrome with remote debugging) and every physical-device item. Version is 0.9.6;
no release was dispatched.

---

## 2026-12-05 — v0.9.6 crash and privacy-shield repair (unreleased)

Two 0.9.5 defects that the 0.9.6 blueprint pass had not covered.

**1. Background/service start crash.** `NexaWakeService` and `NexaVoiceService` declared
`android:foregroundServiceType="microphone"` in the manifest and returned `START_STICKY`, but only
the plain START path called `startForeground`, and the helper swallowed every failure with a single
`Log.w`. `ACTION_MUTE` / `ACTION_HANGUP` on a fresh process therefore had no foreground claim inside
Android's 5 second window, and a rejected `startForeground` left a zombie service with no
notification. Both services now call `ensureForeground()` at the top of `onStartCommand`, retry
without the microphone type, and on a second failure log, report through `emitWakeError` and stop
themselves.

**2. False "banking app is open".** `NexaBridge.isBlockedPackage("")` returned `true`, so an empty
`activePackage()` (service just connected, launcher, system UI, or NEXA in front) paused listening
and announced a banking screen. The check now returns false for null/empty, for `ai.nexa.personal`,
for system UI and permission-controller packages, and for whatever package Android currently treats
as HOME; only a configured banking / UPI / payment / password package is blocked.

Verification status: `npm run build`, `validate:nexa-shell` and `check:native-contract` pass;
CI/Pages/Android debug builds are the source evidence. Both defects are **NOT TESTED on a physical
Android 16 device** until the owner installs the signed build.

## 2026-12-05 — v0.9.7 honesty pass (three-item audit)

Audited the three v0.9.5 complaints against the real source, not the report.

1. Foreground-service crash: the manifest permissions and the `NexaWakeService` declaration were
   already correct (`foregroundServiceType="microphone"`, channel built inside
   `buildPassiveNotification()` before `startForeground`, typed call on Q+). Two gaps closed:
   `isActivelyListening()` now also requires `foregroundClaimed` (a real accepted foreground
   claim, not just a flag), and `running` is set only after the claim succeeds. `android:enabled`
   is now explicit in the generated manifest.
2. Banking shield: `NexaBridge.isBlockedPackage(Context, String)` already ignored null, empty,
   system UI, the resolved HOME launcher and `ai.nexa.personal` since `d6324bf`; all four callers
   pass a Context. No further change was needed.
3. Hey NEXA honesty: the subtitle was already fixed and the badge already binds to real state.
   The switch itself did NOT revert: `setToggle('hey', true)` wrote `prefs.hey = true` before the
   service was asked, so a refused start left a green toggle. `heyOff()` now reverts the switch,
   stops anything half-started and reports the real reason.

Evidence: `npm run build`, `validate:nexa-shell` and `check:native-contract` pass locally on 0.9.7.
Device behaviour is still **NOT TESTED**: no phone in this environment.
