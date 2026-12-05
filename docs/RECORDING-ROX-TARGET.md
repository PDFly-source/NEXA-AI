# Rox reference recording — target behaviour (what NEXA must match)

**Reference:** `173876.mp4` (~34 s, Rox Assistant)
**Purpose:** the exact zero-friction flow NEXA is measured against. Nothing here is a
suggestion; each row is a behaviour NEXA must reproduce.

| Time | Rox behaviour | Why it feels premium | NEXA status |
| --- | --- | --- | --- |
| 00:00–00:05 | Launches straight to the glowing orb, "Tap the mic to start". | No broken popups, no settings maze. | Implemented (orb + splash) |
| 00:07–00:10 | 3-dot menu → `Bubble on Hey Rox` flips ON in place; no redirect to Android Settings. | A granted permission is never asked for twice. | Fixed in 0.9.2 |
| 00:11–00:12 | `Turn on Hey Rox` modal: all four rows green, CTA closes the modal and activates the engine instantly. | One tap, instant confirmation. | Fixed in 0.9.2 |
| 00:13–00:18 | Straight into listening; no second permission pass. | The engine was already warm. | Fixed in 0.9.2 |
| 00:19–00:27 | Voice command executed, spoken reply, session stays ready. | Session continuity. | Implemented (command router) |
| 00:28–00:33 | Persistent notification + floating bubble controls while the app is backgrounded. | The assistant keeps working outside the app. | Fixed in 0.9.2 (bubble on minimize) |
| 00:34–00:42 | Home press during a live session → glowing orb bubble with Mute / Unmute (amber ring), Stop (red), Open Rox (accent). | Session never dies because the app lost focus. | Fixed in 0.9.2 |

## Rules this recording encodes

1. A permission that is already granted is never requested again.
2. A primary CTA in a permission modal either does the work or opens exactly the one screen
   that is still missing. It never loops the owner through Settings.
3. The live session survives losing focus: leaving the app hands control to the bubble.
4. Bubble state is visible: amber ring = muted, red = stop, accent = open app.
5. Returning to the app removes the bubble so it never covers the in-app orb.

Device verification for these rows is **PENDING** on the owner's Infinix Android 16 phone.
