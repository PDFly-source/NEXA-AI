# NEXA Profile & Memory — HTML parity checklist

Reference: the owner-supplied `NEXA – Profile & Memory.html`.

This is a native Jetpack Compose implementation. The HTML is the visual/interaction contract; Android system permissions, secure storage, and report hand-off must remain real native actions rather than browser-demo simulations.

## Exact reference sections

- Profile & Memory — account status, profile photo picker, First Name, Last Name, voice selector and preview, required Google AI Studio API key, private backup preference, always-remembered memory, save status, creator credit.
- Permissions — “Allow what NEXA needs” and a real OS-backed Permission checkup.
- Self test — API key, Memory & profile, Permission checkup.
- Settings — Account (Coming soon), API Key, Memory & Profile storage status, Saved by NEXA, Reminders, Show what NEXA heard (RAM only), Bubble auto-close.
- Report — title (3–100) and description (10–2000) with live counters and a real share/send hand-off.

## Implemented in the current draft

- Native profile photo picker with persisted URI.
- First Name and Last Name preference fields.
- Seven voice choices and Gemini TTS preview path; selected prebuilt voice is passed explicitly.
- Voice ID mapping is shared with the Live voice setup.
- Report dialog with title/description validation and character counters.
- Backup wording is honest: account backup remains unavailable and the control is disabled; no fake “saved to account” status is shown.

## Still required before claiming 100% parity

- Build dedicated Permissions screen instead of routing the Permissions shortcut to Self test.
- Rebuild Self test to match the reference's two status rows and permission checkup list, with real API-key and profile/memory diagnostics.
- Build the dedicated Settings screen with Saved by NEXA, Reminders, recognized-speech RAM-only toggle, and 1/3/10-minute/Never bubble auto-close controls.
- Wire the settings controls to the actual bubble service and recognized-speech display state.
- Add the HTML's “Saved to your account” behavior only after an authenticated account backup service exists; until then clearly show local-only storage.
- Validate all seven Gemini voices against a real API key and device audio output. CI cannot prove the acoustic gender/timbre on a physical handset.

## Safety and release boundaries

- No WebView, no JavaScript bridge.
- No fake permission grants; each permission state must come from Android.
- No claim that a report was delivered until the user completes the chosen send/share target.
- Shared Learning Backend remains deferred until the owner supplies its specification.
- No production deployment or secret changes.
