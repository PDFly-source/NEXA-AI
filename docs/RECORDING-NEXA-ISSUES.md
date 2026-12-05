# NEXA v0.9.1 recording — issues, root causes and the 0.9.2 fix

**Reference:** `173877.mp4` (~44 s, NEXA v0.9.1, Android 16 Infinix)

| Time | Observed | Verdict |
| --- | --- | --- |
| 00:00–00:04 | Clean orb screen, splash, no white flash. | OK |
| 00:05–00:10 | `Bubble on Hey NEXA` shows `Display over other apps ✓ Allowed`, yet the CTA still reads `Allow overlay`. | BUG #2 |
| 00:11–00:21 | `Allow overlay` throws the owner into Android Settings for a permission that is already ON. | BUG #2 |
| 00:22–00:27 | All six rows green + `AI key synced`. | OK |
| 00:28–00:30 | `Turn on Hey NEXA` shows "Finish the steps, then come back to NEXA" and the wake service never starts. | BUG #1 |
| 00:34–00:42 | Mic active, Home pressed → no floating bubble on the Home screen. | BUG #3 |

## Root causes (read from the source, not guessed)

**BUG #1 — wake never started.**
`public/nexa-app.html`, permission modal primary button:

```js
if(isNative()){ ...; pending=k; setToggle(k,true); closePerm();
  toast('Finish the steps, then come back to NEXA') }
```

The handler never looked at `pstate`. It always ran the settings flow and always printed the
"finish the steps" toast, so a fully granted device was told to finish steps it had already
finished, and `startWakeService()` was buried under that path.

**BUG #2 — overlay CTA was static.**
`PM.bub` declared `go:'Allow overlay'` and `open:'openOverlaySettings'` as constants. The
label and the intent never consulted `pstate.ovl`, so an allowed overlay still produced
"Allow overlay" → Android Settings.

**BUG #3 — the in-app session had no native owner.**
`NexaBubble.show()` was only called from `NexaWakeService` (wake-word sessions). A session
started from the in-app mic lives in the WebView, so the native layer never knew it was
active and `MainActivity` had no `onUserLeaveHint()` hook to hand it to the bubble.

## Fix in 0.9.2 (commit `dc5719c`, follow-up `fc51514`)

1. The modal CTA now re-reads `getPermissionStates()` on tap. If every required row is
   granted it activates immediately — `wakeNativeStart()` when the on-device wake model is
   ready, otherwise `startWakeService()` — closes the modal and toasts
   "NEXA is listening for Hey NEXA". Settings open only for a row that is really missing,
   and the toast names how many steps are left. `batteryUnrestricted` stays optional.
2. The CTA label is state-driven: `Turn on Bubble` when `pstate.ovl` is true (enables
   `prefs.bub` + native `bubbleOnHey`, no redirect), `Allow overlay` only when it is false.
   The same rule gives `Turn on Hey NEXA` for the wake modal.
3. The shell reports its session to native (`setSessionActive`) on every state change.
   `MainActivity.onUserLeaveHint()` shows `NexaBubble` with Mute/Unmute, Stop and Open NEXA
   when the session is active, the bubble switch is on and overlay is allowed. The menu
   drives the live session through `window.NexaBubbleAction`, Mute turns the ring amber, and
   `onWindowFocusChanged()` hides the bubble when the owner returns.

## Status

- IMPLEMENTED: all three fixes (source).
- CI VERIFIED: NEXA CI + Android debug build pass on `fc51514`; smoke suite 112/112.
- DEVICE VERIFIED: **PENDING** — needs a physical install of v0.9.2 on the Infinix Android 16.
