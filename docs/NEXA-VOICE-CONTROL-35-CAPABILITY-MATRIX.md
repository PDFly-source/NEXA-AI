# NEXA — 35 voice-control capabilities: implementation and acceptance matrix

This matrix is the source of truth for the owner's requested 35 capabilities. A voice command is not considered complete merely because a prompt or button exists: the Android API/role must be available, permission state must be checked, the action must execute, and the result must be reported honestly.

## Status vocabulary

- **Existing partial** — a related native path exists, but the full requested behavior is not yet covered.
- **System hand-off** — NEXA opens the supported Android settings/confirmation UI; Android or the user completes the protected operation.
- **Not implemented / device gate** — no complete native adapter or physical-device acceptance evidence yet.
- No item below is represented as fully complete unless the full acceptance criteria are met.

## 35 capability matrix

| # | Requested capability | Current native evidence / gap | Required safe implementation and acceptance |
|---:|---|---|---|
| 1 | Open any installed app | Existing app-name resolver and launch intent; exact aliases and Android package visibility need tests | Resolve installed app unambiguously; open only; test common apps and missing apps |
| 2 | Force-stop another app | Not supported for ordinary third-party apps by Android | Do not promise force-stop; offer app info/settings hand-off. No root or hidden API |
| 3 | Wi-Fi on/off and connect | Settings panel hand-off exists; direct toggling restricted on modern Android | Open Wi-Fi panel; user selects network; verify resulting connection |
| 4 | Mobile data on/off | Settings hand-off; direct toggle is protected | Open Internet/SIM settings; Shizuku only as separately opted-in, explicitly installed/authorized extension |
| 5 | Bluetooth and connect earbuds | Settings hand-off; pairing UI required | Open Bluetooth panel and system pairing flow; never silently pair |
| 6 | Flashlight | CameraManager torch path exists | Permission/hardware preflight, explicit on/off, test OEM camera conflicts |
| 7 | Hotspot | Not complete | Open tethering settings; direct toggle only if supported privileged role |
| 8 | Airplane mode | Protected system setting | Open system settings; never write hidden global settings |
| 9 | Location/GPS | Settings hand-off exists | Open location settings and verify Android-reported state after return |
| 10 | Auto-rotate | Not complete | Use supported settings hand-off; verify system setting |
| 11 | Brightness/auto brightness | Brightness adapter exists partially | Check WRITE_SETTINGS authorization; clamp values; auto mode via settings |
| 12 | Separate media/ringtone/alarm/notification volume | Current direct volume path primarily media | Add stream-specific adapters and query actual values |
| 13 | Silent/vibrate/ring | Not complete | Notification policy access/Do Not Disturb role as applicable; system-confirmed result |
| 14 | DND | Existing DND adapter | Check notification policy access; open settings if absent; verify state |
| 15 | Lock screen | Not complete | Device-admin/device-lock policy or supported accessibility action; explicit enablement and OEM test |
| 16 | Screenshot | Accessibility screen-action schema exists | Exact service enabled; user-requested action; report capture result |
| 17 | Screen recording | Not complete | MediaProjection consent every session; persistent foreground notification; visible stop control |
| 18 | Read current screen | Accessibility service exists with password/OTP redaction and package exclusions | Explicit user request, enabled service, bounded tree, private output; never read protected fields |
| 19 | Tap visible button | Accessibility text action exists | Confirm target text and foreground package; never interact with payment, credential or system-protected screens |
| 20 | Auto-scroll | Accessibility scroll action exists | Explicit start/stop and bounded duration; stop immediately on new command |
| 21 | Type/search | Accessibility typing and app search paths exist partially | Confirm target field/app and text; avoid password/OTP fields; user confirms external submission |
| 22 | Skip/close ads | No robust ad detector; not implemented | Do not guess or tap arbitrary X; only act on a clearly labelled visible control after explicit request |
| 23 | Call contact | Dial/call intent paths exist | Resolve contact with permission; show exact target; open dialer or use supported Telecom role |
| 24 | Answer/reject/end call/speaker | Requires Telecom/InCallService role; ordinary accessibility is not a safe substitute | Implement only after role opt-in and Android 16/OEM device validation; emergency calls excluded |
| 25 | WhatsApp/SMS message | Draft/share flow exists; silent sending intentionally disabled | Resolve recipient, show exact message, open review UI; owner taps Send |
| 26 | Smart auto-reply | Not implemented | Draft-only by default; explicit per-app allowlist and per-message approval before any send |
| 27 | Notification summary/clear | Notification listener service exists | Permission check, privacy exclusions, summary on request; clearing requires explicit confirmation |
| 28 | Music controls | MediaSession adapter exists partially | Play/pause/next/previous against active session; test Spotify/YouTube Music/OEM player |
| 29 | Camera photo/selfie with timer | Not complete | Launch camera intent or CameraX with visible preview/countdown and capture confirmation |
| 30 | Find/delete Downloads files | Not complete | SAF/MediaStore scoped access; list and preview exact file; deletion requires confirmation |
| 31 | Clipboard translate/save | Not complete | Read clipboard only on explicit request; Android clipboard privacy restrictions; confirm before saving |
| 32 | Alarm/timer | Clock intents exist | Validate time/length and let Clock UI confirm; test locale/time edge cases |
| 33 | Location-based routines | Not complete | Geofence permission, background-location disclosure, battery limits, dry-run and per-action approval |
| 34 | Battery 15% routine | Battery read exists; automation action incomplete | Battery receiver/work scheduling, OEM limits, explicit opt-in, supported saver settings hand-off |
| 35 | 11 PM night routine | Not complete | WorkManager/time-zone aware schedule, user opt-in, brightness/audio settings permissions and visible schedule |

## Local Brain, Ollama and voice

- Ollama is a text-generation server, not a speech synthesizer.
- The app's seven Profile Preview voices are generated by Gemini TTS (gemini-2.5-flash-preview-tts) and require the owner's Google AI Studio key and network access.
- Gemini Live is a separate cloud speech-to-speech session.
- Ollama and embedded GGUF produce text. The existing NexaTts uses Android's installed TextToSpeech engine; its actual voice quality, Assamese/Hindi voice availability and offline behavior depend on the installed engine and voice data.
- Ollama /api/chat now streams response deltas, keeps the selected model warm for five minutes, and uses a bounded conversational generation profile (temperature 0.7, top-p 0.9, repeat penalty 1.12, 4096 context, 320-token response cap). Local Ollama/GGUF replies are wired to sentence-buffered Android TTS, so speech can begin before the full answer is generated. The service preserves the normal non-streaming path for Gemini and deterministic phone actions.
- Local Brain system prompting was updated for warm, concise call-style conversation and Assamese, Hindi and English code-switching. This changes response style; it does not upgrade the underlying model's reasoning capability.
- This is local/offline speech only when the selected Android TTS engine and its voice data are installed and offline-capable. It is not Piper neural TTS and must not be marketed as Gemini-quality or guaranteed natural.
- A Piper/other neural offline TTS engine remains a separate optional integration requiring an approved model/voice catalogue, license review, ABI/native runtime, download/storage budget and handset performance tests. Do not silently bundle a large voice model.

## Acceptance gates

1. Unit tests for Ollama NDJSON parsing and Gemini voice mapping are added; latest CI execution is still required to establish PASS.
2. Android compile and all unit/native-guard jobs pass on the latest PR head.
3. Test streaming TTS with short sentences, no punctuation, long output, interruption/barge-in, network failure, empty output, and a new turn during playback.
4. Confirm selected Android TTS engine and voice-data availability for Assamese, Hindi and English; record actual offline capability.
5. Test the 35 capabilities against Android API 36 on the owner's handset; distinguish system hand-off, permission denied, OEM restriction and successful execution.
6. Test all destructive/external actions with preview, explicit confirmation, cancellation and activity log.
7. Never bypass Android protected settings, Accessibility scam safeguards, role requirements or user confirmation.
8. Source continuation commits: Ollama streaming client `795d2ef`; streamed token callback `b2d5238`; multilingual call-style system prompt `24f9635`; sentence-buffered TTS `aadb534`; no-overlap queue fix `7b6311b`; stream-drain fix `b25833a`; Ollama/GGUF speech integration `db6ac01`; Ollama stream tests `b76b60a`; this capability matrix `72ec487`; interruption-state reset `1650416`; preserve partial streamed answer `9c0900c`; TTS readiness queue drain `44e807a`.
9. No APK build, PR merge, production deployment or secret changes without the owner's explicit approval.
