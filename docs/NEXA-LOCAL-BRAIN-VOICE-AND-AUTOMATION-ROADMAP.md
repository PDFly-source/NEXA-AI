# NEXA — Local Brain, Natural Voice and 35 Phone Automations

## Current architecture (verified in source)
- Gemini voice preview calls Google's Gemini TTS API using prebuilt voice IDs. It is cloud TTS and requires the saved AI Studio key/network.
- Gemini Live uses its own provider voice output.
- Ollama is a text-generation server using `/api/chat`; it does not synthesize speech.
- Ollama and embedded GGUF replies are spoken by Android `TextToSpeech` through `NexaTts`, which is local when the installed Android TTS engine and voice data are available. Quality/language support depends on the selected engine and downloaded voice packs.
- Embedded GGUF inference is in-process llama.cpp; Ollama is a separately configured server. Both must not silently fall back to cloud.
- NEXA has an AccessibilityService and native tool layer, but Android/OEM restrictions and permissions determine actual availability.

## Source improvements in this continuation
- Ollama `/api/chat` now requests newline-delimited streaming, keeps the model warm for five minutes, and uses bounded conversational generation options (temperature 0.7, top_p 0.9, repeat_penalty 1.12, context 4096, output 320).
- Stream deltas are passed into NEXA's live status and a sentence-buffered local TTS queue. TTS waits for sentence boundaries rather than speaking partial tokens.
- Ollama streaming parser has unit tests for content deltas, keep-alive/empty and malformed lines.
- Local brain persona prompt now asks for concise, natural call-style Assamese/English/Hindi code-switching, emotional acknowledgement and short conversational turns.
- The sentence queue uses QUEUE_ADD and an in-flight guard so later sentences do not interrupt the current sentence.
- No neural offline TTS model (Piper or other) has been bundled yet. Current local voice is Android's installed TTS engine, not Gemini's seven cloud voices.

## Local TTS target
1. Keep Android system TTS as the zero-download fallback.
2. Add an optional offline neural TTS runtime (Piper or compatible maintained Android runtime) only after checking ABI support, model licensing, voice licensing, APK size, memory/CPU and device compatibility.
3. Provide model/voice download with HTTPS, pinned catalogue metadata, SHA-256 verification, explicit user selection, storage estimate and uninstall.
4. Stream sentence audio into the existing playback path, support cancellation/barge-in, audio focus, Bluetooth route changes and language fallback.
5. Test Assamese, Hindi and English separately. Do not claim Assamese offline voice support until a real model exists and sounds acceptable on the handset.

## 35 requested automation capabilities — implementation boundaries

### 1–10 App and system control
1. Open installed apps: supported through package launch intents; improve app alias/name matching.
2. Force-stop apps: not generally permitted to ordinary apps. Offer app info/settings; never use hidden APIs/root.
3. Wi-Fi: open system panel/settings; direct toggles are restricted on modern Android.
4. Mobile data: system UI/role/OEM restricted; Shizuku only with separate explicit setup and trust warnings. No silent toggle.
5. Bluetooth: open panel/settings; pairing requires system confirmation.
6. Flashlight: supported with camera permission/hardware check.
7. Hotspot: system settings/approved system APIs; user confirmation required.
8. Airplane mode: protected setting; open settings only.
9. Location: open location settings; do not silently change protected state.
10. Auto-rotate: write-settings special access and OEM validation; offer settings handoff.

### 11–17 Display, sound and power
11. Brightness: can adjust app window; global brightness requires WRITE_SETTINGS special access and confirmation.
12. Volume: native AudioManager controls; extend to media/ringtone/alarm/notification separately.
13. Sound profile: ringer/vibrate/silent subject to DND policy access and OEM rules.
14. DND: supported only after notification-policy access; explicit user setup.
15. Screen lock: Device Admin/device-owner privileges; not silently available to an ordinary app.
16. Screenshot: supported via user-visible MediaProjection/accessibility pathways; respect secure windows.
17. Screen recording: MediaProjection consent on every session; visible foreground notification.

### 18–22 Screen reading and UI automation
18. Read screen: existing AccessibilityService, opt-in and secret/package exclusions.
19. Auto tap: existing accessibility label action; only user-requested, visible targets; confirm risky actions.
20. Auto scroll: existing accessibility scroll actions; user-controlled.
21. Type/search: existing accessibility text entry; never type passwords, OTPs or payment credentials.
22. Close ads/popups: not guaranteed; only exact visible Skip/Close labels in non-sensitive apps, never infer deceptive UI.

### 23–27 Communication
23. Call contact: contact lookup + dialler handoff; confirm target before placing call.
24. Answer/reject/end call: requires supported Telecom/InCallService role and OEM/device tests; never fake via accessibility.
25. WhatsApp/SMS: create reviewable drafts; owner taps Send.
26. Smart auto-reply: opt-in, app-specific, draft-first; automatic send only with a narrowly scoped explicit policy and reliable recipient/content review.
27. Notification summary/clear: notification-listener permission, private per-app allowlist; no blanket deletion.

### 28–31 Media, files and camera
28. Media controls: media session actions; app compatibility varies.
29. Camera photo: CameraX/system camera with visible preview and countdown; no covert capture.
30. File management: Storage Access Framework scoped picker; destructive deletion requires exact item confirmation.
31. Clipboard: read only after user gesture/OS grant where required; sensitive clipboard content not persisted automatically.

### 32–35 Time and smart triggers
32. Alarms/timers: supported Clock intents with confirmation.
33. Location routines: geofence/background location consent and battery/OEM limits; never silently switch mobile data/Wi-Fi.
34. Battery 15% routine: battery receiver/WorkManager with exact live status; Power Saver activation subject to system restrictions; brightness change only with grant.
35. Night routine: schedule exact/work alarm subject to permissions; blue-light filter is OEM-specific, volume adjustment supported with user-defined limits.

## Non-negotiable safety and truth model
- No root, hidden API, accessibility abuse, deceptive ad clicking, permission bypass, or bypassing Android's “blocked during call” protections.
- No force-stop or protected network/airplane/hotspot/location toggles where Android denies access.
- Every capability reports Available / Needs permission / System restricted / Unsupported and explains why.
- Ask confirmation for calls, sending messages, deletion, settings changes and any action with external consequences.
- Stop/cancel, visible action history and per-capability permissions are required.
- Never mark a capability enabled based on a preference toggle; read the actual Android state.

## Verification still required
- Run Android compile, unit tests and native guards on latest branch head.
- Physical Android 16 tests on the owner's handset for latency, voice quality, sentence timing, barge-in, Bluetooth, background mic, bubble and Orb.
- Verify the seven Gemini cloud TTS voices separately from local Android TTS.
- Test Ollama model response streaming with the owner's actual local server/model. No server credentials or prompts should be logged.
- Offline Assamese neural TTS requires a licensed model and physical acoustic test before it can be marked complete.
- Do not build APK, merge, deploy, or change secrets without explicit approval.
