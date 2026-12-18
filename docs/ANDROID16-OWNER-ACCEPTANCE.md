# NEXA Android 16 Owner Acceptance

This is the final physical-device test record for the Phase 1 Gemini gateway candidate. CI and APK compilation do not substitute for these checks.

## Safety before installing

- Use a spare Android 16 device or a separate test device.
- The CI Debug APK is signed with the GitHub debug key. It is not signed with the production owner key and cannot be installed as an in-place update over an APK signed by a different certificate.
- Do not uninstall the production app or clear its data to make the Debug APK install. That can destroy local preferences, encrypted Gemini key material, memory, reminders and settings.
- Do not share the Gemini API key or signing credentials in a chat, issue, log, screenshot or bug report.

## Test setup

- Install the exact Debug APK artifact from the latest successful Android workflow.
- Confirm package `ai.nexa.personal`, version `1.0.9`, versionCode `10009`.
- Confirm the device is Android 16 and record manufacturer/model, Android build number and app artifact SHA-256.
- Open Profile & Settings, enter the owner's own Gemini API key, select whether it should be remembered, and use **Test Key**. Never capture or share the key itself.
- If encrypted storage is unavailable, verify the app explicitly reports session-only storage and that the key is not written to ordinary SharedPreferences.

## Acceptance checklist

1. Fresh install and first launch complete without crash.
2. Grant microphone permission; deny it once and verify a clear explanation/retry path.
3. Test Gemini REST text generation with the personal key.
4. Test a function/tool call and verify the tool response is returned to the model.
5. Test Gemini Live connection, setup completion and microphone audio input.
6. Verify audible 24 kHz response audio, output transcription and turn completion.
7. Interrupt playback by speaking; verify the old output stops and the new turn is accepted.
8. Turn network off/on during a Live session; verify clear disconnect state and manual reconnect without a stuck spinner.
9. Verify no-key REST and Live requests fail closed with an actionable message.
10. Verify key clearing removes both persisted and in-memory copies; restart and confirm it is not restored.
11. Test screen-off/background microphone behavior only after explicitly granting Android's required microphone foreground-service and notification permissions. Verify persistent notification and a clear stop action.
12. Reboot and verify wake behavior only if the user enabled it and granted the required permissions/battery exemptions.
13. Check logcat and app diagnostics for API key values, authorization headers, audio payloads or other secrets; none may be logged.
14. Force-stop/relaunch and verify settings and key persistence behavior match the selected secure-storage option.
15. Record battery/thermal behavior during a 10-minute Live session.

## Result record

Record PASS / FAIL / NOT TESTED for each numbered item, plus concise redacted evidence. Never attach keys, passwords, private signing material, full authorization headers, or raw microphone recordings.

## Release gate

- Physical Android 16 acceptance must be complete on the intended device.
- Authenticated Gemini REST/function-calling and Live audio tests must pass with the owner's own key.
- Owner-signed candidate must pass exact package/version, zipalign, v1/v2/v3 signature verification, trusted signer fingerprint continuity and extracted-APK secret scanning.
- A Debug APK is test-only. Do not treat it as a production update.
- Keep production v1.0.9 / 10009 unchanged and PR #26 draft until all evidence is reviewed and the owner explicitly authorizes a release.
