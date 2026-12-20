# NEXA Profile & Memory — HTML parity checklist

Reference: the owner-supplied `NEXA – Profile & Memory.html` (uploaded again in this continuation; inspected directly, 241 lines).

This is a native Jetpack Compose implementation. The HTML is the visual/interaction contract; Android system permissions, secure storage, and report hand-off must remain real native actions rather than browser-demo simulations.

## Exact reference sections

- Profile & Memory — account status, profile photo picker, First Name, Last Name, voice selector and preview, required Google AI Studio API key, private backup preference, always-remembered memory, save status, creator credit.
- Permissions — “Allow what NEXA needs” and a real OS-backed Permission checkup.
- Self test — API key, Memory & profile, Permission checkup.
- Settings — Account (Coming soon), API Key, Memory & Profile storage status, Saved by NEXA, Reminders, Show what NEXA heard (RAM only), Bubble auto-close.
- Report — title (3–100) and description (10–2000) with live counters and a real share/send hand-off.

## Implemented in the current draft

- Native profile photo picker with persisted URI; replacement now uses `android.system.Os.rename` for atomic same-filesystem replacement. This is compatible with the app's `minSdk 24`; Java NIO `Files.move` was removed because it is only available from API 26.
- First Name and Last Name preference fields.
- Seven voice choices and Gemini TTS preview path; selected prebuilt voice is passed explicitly. The profile voice selector now follows the HTML's Male/Female segmented control, showing three male presets or four female presets, with select and preview actions.
- Voice ID mapping is shared with the Live voice setup.
- Report dialog with title/description validation and character counters.
- Backup wording is honest: account backup remains unavailable and the control is disabled; no fake “saved to account” status is shown.

## Implemented after the first draft review

- Dedicated native Permissions screen is present and reads actual Android permission state.
- Self Test has API-key and Memory/Profile status rows plus a real permission checkup list. Its network diagnosis is now keyed to explicit Run again/permission-result refreshes rather than the UI's 900 ms visual refresh loop.
- Dedicated Settings screen is present with Saved by NEXA, Reminders, RAM-only recognized-speech display, and Never/1/3/10-minute bubble auto-close controls.
- Settings and Permissions remain in the periodic UI refresh cycle; the Self Test network request is not restarted by that cycle.
- Bubble auto-close is suppressed outside PASSIVE_WAKE so active voice sessions are not hidden by the idle timer.
- Report submission keeps its draft if the native share chooser cannot be opened, and includes the entered title and description in the share text.
- Gemini voice preview uses streaming AudioTrack output and its in-flight HTTP connection can be cancelled when preview is stopped.
- Profile photos are copied to app-private storage through a temporary file, validated as image data, and atomically promoted; display decoding is downsampled to a bounded 768 px edge.
- Profile facts/reminders are read when the Profile screen is opened rather than querying SQLite on the 900 ms visual refresh loop.
- Profile now exposes a manual refresh action for Saved by NEXA facts and reminder rows, so updates made elsewhere can be re-read without closing the screen.
- The profile voice tab initializes from the saved voice preset, preventing a previously selected male preset from reopening under the Female tab when the gender preference was stale.
- Gemini voice-name selection now has one shared mapping used by Profile preview and Gemini Live, preventing preview/live voice drift. Unit tests cover all seven preset IDs and gender fallback.
- Voice preview now exposes a Stop preview action while generation/playback is active.
- API Key now has the HTML reference's Clear key action, which clears the persisted key as well as the visible field.

## Still required before claiming 100% parity or release readiness

- Visual comparison is now grounded in the re-uploaded HTML: its 241-line source specifies a dark teal glassmorphism palette (`#0d1214`, cyan `#06b6d4`, green `#34d399`), Plus Jakarta Sans, 480 px content width, 92 px avatar, 19 px header, 17 px fields, segmented Male/Female selector, responsive preset chips, and the exact section text/ordering. Native Compose remains a functional translation, not pixel-identical HTML: it uses the app's existing dark visual system and native Material/Compose controls; spacing, typography, card shapes, colors, and section composition still require screenshot-based device comparison.
- Validate profile photo persistence across process death and Android 16 storage/provider behavior.
- Exercise all seven Gemini voice IDs using a real owner-provided API key and verify audible output on the physical handset; do not expose the key in logs.
- Confirm reminder facts refresh after writes from every app entry point, not only when the settings screen recomposes.
- CI run #538 passed for commit `08c0155df31899764ab59673075ad4f68de4b279` (`:app:compileDebugKotlin`, `:app:testDebugUnitTest`, and native guards); it published no APK artifact. This result does not validate later commits.
- Current source updates in this continuation: voice selector/clear-key changes `51e5058`; saved-facts/reminder refresh `5400156`; photo replacement safety `8687566`; saved-preset gender tab `251040e`; preview stop action `ebfe97a`; API-24-safe photo replacement `314720e`; shared Gemini voice mapping `5ecc2ea`, Live integration `0217438`, Profile integration `b52601d`, and seven-preset unit tests `bfb212e`. The PR base is `fix/profile-voice-automation-20261219`, included in the base workflow's pull-request branch filter. Latest-head workflow runs and commit statuses must still be checked after the new commits; no CI PASS is claimed here.
- Perform Android 16 device tests for permissions, overlay/bubble visibility, background microphone service, voice interruption, continuous call-style conversation, and Orb reactions.
- Account backup remains unavailable until an authenticated backup service is designed and approved; keep the UI honest about local-only storage.

## Safety and release boundaries

- No WebView, no JavaScript bridge.
- No fake permission grants; each permission state must come from Android.
- No claim that a report was delivered until the user completes the chosen send/share target.
- Shared Learning Backend remains deferred until the owner supplies its specification.
- No production deployment or secret changes.
- Do not build or distribute an APK from this continuation without explicit owner approval.
