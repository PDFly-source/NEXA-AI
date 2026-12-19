# NEXA Android — permissions, automations and premium profile acceptance plan

This plan extends the current NEXA native Android implementation without changing the production baseline, signing identity, package ID, existing voice flow, Local Brain, Ollama connector, or stored user data.

## Non-regression gate

- Keep the currently working microphone → Listening → spoken Reply flow intact.
- Keep NEXA's assistant identity and PKD (Prasanta / PKD) creator identity immutable. API vendors are providers, never the assistant's identity.
- No production deploy, merge, release, signing-secret change, or production version bump as part of this work.
- Every new capability must report its actual Android/runtime availability. Never display a permission as enabled merely because a preference switch was selected.
- Preserve existing settings and data during UI refactors.

## Required navigation and profile sections

Provide four clearly separated, discoverable sections:

1. **Profile & Memory** — profile photo/name, voice persona, encrypted API-key handling, memory controls and sync/backup status.
2. **Permissions** — live device permission checkup. Each row derives its status from the relevant Android API/service state, not a saved UI boolean.
3. **Report** — validated title (3–100 chars) and description (10–2000 chars), clear submit feedback and safe failure handling.
4. **Settings** — appearance, orb themes/animation, voice, wake phrase, bubble, automation preferences and privacy controls.

Developer attribution must read exactly: **Created by Prasanta • PKD Developer**. Remove all stale “Rohan” / “Rox Developer” display strings from the active profile/footer UI, while retaining unrelated third-party/library copyright notices where legally required.

## Permission truth model

Use a single permission-status source of truth and refresh it whenever the screen resumes and after returning from Android Settings.

- Runtime permissions: check `ContextCompat.checkSelfPermission` for microphone, contacts, call log, SMS, phone and notifications as applicable.
- Overlay: check `Settings.canDrawOverlays`.
- Accessibility: inspect enabled accessibility services and match NEXA's exact `AccessibilityService` component.
- Notification listener: inspect `NotificationManagerCompat.getEnabledListenerPackages` / enabled listener components and match NEXA's service.
- Battery exemption: check `PowerManager.isIgnoringBatteryOptimizations`.
- Exact alarms: use `AlarmManager.canScheduleExactAlarms` on supported API levels.
- Notification policy / DND: check `NotificationManager.isNotificationPolicyAccessGranted`.
- Write settings: check `Settings.System.canWrite`.
- Camera/flashlight: check runtime camera permission and hardware availability separately.
- Never request broad permissions just to make a dashboard appear green. Ask only when the user enables the related capability.
- A permission is **Allowed** only after Android confirms it. Otherwise show **Fix** / **Not allowed** and open the correct system settings page. On return, re-read the system state.
- Android/OEM restrictions (including “can't complete action during call”) must be surfaced as a blocked-by-device explanation, not bypassed.

## Automation catalogue and safety

Build a capability registry with: capability ID, user-facing description, required permissions, Android API/OEM constraints, execution adapter, confirmation policy and live availability.

Candidate capabilities, only where Android supports them:

### Calls and caller context
- Identify incoming caller name/number using permitted call-state/call-log/contacts access.
- Announce caller details privately through TTS with a user-controlled privacy option.
- Answer/reject/end calls only through supported Android Telecom/InCallService or approved role-based APIs and only after the user explicitly enables the role and feature.
- Do not claim call accept/reject is implemented through ordinary Accessibility clicks or unsupported hidden APIs. If NEXA is not the active call-screening/dialer role, show the supported limitation and offer the system role setup where appropriate.
- Emergency calls and OEM-protected call flows are never automated.

### Phone and app actions
- Open installed apps, adjust media volume, flashlight, timers and alarms.
- Screen read/control only when the exact NEXA Accessibility service is enabled; report actual state and provide a safe preview/confirmation for destructive actions.
- Notification summaries/actions only after notification-listener permission, with per-app privacy controls.
- SMS/call-log/contact features only after their respective runtime permissions and with explicit send/call confirmation.
- WhatsApp/SMS messages open reviewable drafts; no silent sending.
- Calendar, reminders, navigation, web research, media controls and routines should use supported intents/provider APIs and state whether an external app or network is required.
- Add a routine builder with validated steps, permission preflight, visible execution log, cancel/stop and per-step confirmation for sensitive actions.

### Safety and audit
- No payments, purchases, message sending, call placement, deletion, or device-setting changes without explicit confirmation.
- Show a preview of the exact action and target before execution.
- Provide stop/cancel and a recent automation activity log.
- Do not store call contents, SMS contents, notification text or screen contents in memory unless the user separately opts in.

## Orb and visual system

- Expand beyond the current 12 colour choices with accessible static palettes and multi-stop blended gradients.
- Add an optional animated colour-cycle mode. Persist mode, selected palette and animation speed; static mode remains the default.
- Animate only visual properties, not voice/session state. Animation must pause when reduced-motion is requested or the app is backgrounded, and must not create a high-frequency battery drain.
- Keep contrast, text legibility and the current working orb layout.

## Verification checklist

- Regression: existing voice session completes and speaks a reply; repeated turns, interruptions, mute and stop continue working.
- Permission matrix: grant, deny, revoke in Settings, return to app, restart process; UI always matches Android's actual state.
- Accessibility and overlay: disabled state shows Fix; enabled state shows Allowed; OEM restriction is explained without false success.
- Call features: test supported role setup and incoming/outgoing call states on real Android 16 hardware; unsupported flows remain clearly unavailable.
- Automation: verify permission preflight, confirmation, cancel, logs and no silent side effects.
- Profile: saved profile/memory/API key survives app update; exact PKD attribution; report validation.
- Orb: all palettes render; animation persists and respects reduced motion/background state.
- CI: run native guards and Android debug build; physical-device acceptance is still required before any release claim.
