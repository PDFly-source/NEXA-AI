# NEXA Android 16 physical QA findings — 2026-12-21

## Owner-device result

- Completed: 13/25
- PASS: installation & launch, first launch UI, settings, permission screen, self test, profile & memory, microphone access, diagnostic report, active voice listening, memory persistence, crash & recovery, battery & heat, menu navigation.
- Remaining QA 11–22 is blocked by the Hey NEXA setup path and the absence of a verified downloadable voice-pack manifest.
- Additional playback defect: NEXA TTS is repeatedly interrupted while speaking, even when the owner is not intentionally barging in.
- Profile & Memory glass background incorrectly loses the orb's changing accent colors and appears green-only.

## Confirmed code causes

1. `HeyNexaModal` currently hard-codes `modelReady = false`. The Turn on, Start and test actions are therefore gated. This is intentional fail-closed behavior because there is no reviewed multilingual KWS artifact. The Status action only writes a status string; it does not open a detailed status view.
2. `NexaVoiceModelStore` refuses downloads without a complete reviewed manifest: immutable model revision, HTTPS URL, license, exact byte count and SHA-256. No such approved manifest is currently committed. A guessed URL/hash must not be shipped.
3. `NexaWakeService.startPassive()` explicitly leaves passive listening stopped until a multilingual KWS model/runtime is integrated. Whisper ASR is not a wake-word detector.
4. `NexaGlassColorWash` currently draws cyan/blue and green glows in addition to the accent. The Profile & Memory surface should reuse the active orb accent and its dynamic palette rather than hard-coded green/cyan washes.
5. The TTS interruption path starts a second microphone capture using the default VOICE_RECOGNITION source during playback. Speaker echo can cross the RMS threshold and be misclassified as owner barge-in. The service's monitor has been changed on this branch to use VOICE_COMMUNICATION with short frames and AEC/noise suppression, and to stop its monitor before handing capture to the next listener. The follow-up threshold is now conservative: 900 ms grace, RMS 0.65 and 12 consecutive 20 ms frames (about 240 ms sustained speech) before interrupting TTS. This reduces accidental interruption from brief echo/transients, but must be tuned against real owner speech and speaker echo on the Infinix device.

## Branch change

- Branch: `fix/android16-qa-barge-in-echo-20261221`
- Commit: `32c41fc6c8aeb39bb49eaed889a6469bd83934e5`
- Changed: `NexaWakeService.startBargeMonitor()` to use VOICE_COMMUNICATION capture and stop the monitor before listener handoff.
- This is a source-level mitigation, not a physical-device proof of permanent elimination. Android OEM AEC behavior differs; repeat the same speaker-volume test and inspect logs before calling it fixed.

## Still blocked / not claimed complete

- Multilingual Assamese + Hindi + English KWS model, runtime integration, verified model pack and real audio evaluation.
- A real Whisper download manifest and in-app download flow. The secure model store exists but no approved manifest is supplied, so no valid download can start.
- A fully functional passive Hey NEXA listener and reboot-resume test.
- Profile & Memory glass color correction.
- Physical Android 16 re-test of TTS interruption fix.

## Safety and release boundaries

Do not make the three wake controls claim the listener is active when `wakeRunning=false`. Keep passive wake fail-closed until a real multilingual KWS artifact is reviewed and installed. Do not invent model URLs, hashes, sizes or licenses. Do not merge, sign/release, deploy production, change secrets or bypass owner-approved APK packaging.


## Screenshot review (uploaded to repository main)

Reviewed:
- `Screenshot_20261221-200510.jpg` — confirms the Hey NEXA modal displays the three actions (Turn on, Start, Status) but no download control; explanatory copy says the KWS pack is not downloadable yet.
- `Screenshot_20261221-200623.jpg` — confirms microphone and notifications are allowed, while Display over other apps and Battery unrestricted still show Fix actions. The screen also documents Infinix/Tecno auto-start and background restrictions.

The screenshots support two distinct blockers: (a) KWS/model-pack readiness is deliberately false, so passive wake cannot start; (b) overlay and battery exemptions remain incomplete on the device and can affect bubble/background reliability. The screenshot itself does not prove these permission controls are broken; they are still showing actionable Fix controls.

## Follow-up UI change on PR branch

- Hey NEXA Turn on / Start / Status and the wake test now set visible inline feedback explaining the exact blocker or action. This makes the controls responsive and diagnostic instead of appearing to do nothing.
- No fake listener state, fake model download, or permissive bypass was added. The model remains fail-closed until the real multilingual KWS artifact is verified.


## Barge-in false-trigger hardening — follow-up commit

- Commit: `31cd3f6026e4c8b99c196f826782da4d12bfaf97`
- Raised the grace interval to 900 ms.
- Raised the normalized RMS threshold to 0.65.
- Requires 12 consecutive 20 ms frames (about 240 ms sustained audio) before stopping TTS.
- The change intentionally prefers not to interrupt NEXA for brief echo/noise. Physical QA must verify that normal owner speech still interrupts reliably and that playback no longer self-interrupts.
