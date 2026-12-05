- Production release (owner phrase `DEPLOY-PRODUCTION` required first): dispatch
  `Build NEXA Release` on `main`, download the `NEXA-AI-release-apk`, `NEXA-AI-release-aab` and
  `NEXA-AI-apk-verification` artifacts, then create the tag/release and upload the APK, AAB and
  verification report. v0.9.8 used exactly this flow.
## Checking the live voice path on a device

```sh
# which model the socket negotiated, and whether echo cancellation attached
adb logcat -s NexaLive NexaWakeVoice
# expected on a good run: "echo canceller enabled" then no "live model ... after:" lines
# expected when a model is retired: "live model models/gemini-4-live after: ..."
```

> **Source/release note (2026-12-05):** Main source/package is v0.9.7 at `b6ab0aa`; CI #47512239763, Pages #47512239715 and Android debug APK #47512239758 passed. Owner confirms signing verification and supplied screenshot showing installed app version 0.9.7. Exact versionCode, APK checksum, signature scheme and certificate fingerprint must come from the release verification report, not the screenshot. Feature-level device tests remain pending. Never dispatch production without exact owner approval `DEPLOY-PRODUCTION`. See [HANDOVER](HANDOVER.md).

# NEXA command reference

Every command below runs through one router (`commandAction` in
`public/nexa-app.html`, exposed as `window.NexaShell.run`). The router runs before the AI:
if the phone can really do the thing, NEXA does it and reports what the device confirmed.
If nothing matches, the text goes to the AI. Nothing is ever claimed that the device did
not return.

The same router serves the mic inside the app, the wake word, and the **Voice commands**
box in Device powers.

Every phrase below is covered by `npm run smoke:all`, which asserts the bridge call the router
makes. Script languages work: English, romanised Hinglish and Assamese (`kora`, `kholo`,
`barhao`), Assamese script (`মশাল on kora`, `এলাৰ্ম ৭ বজা`), Devanagari (`५ बजे`), and
Assamese/Devanagari/ASCII digits. `ratipua` and `ৰাতিপুৱা` mean **morning**; `সন্ধিয়া`, `ৰাতি`
and `raat` mean night.

## Reminders, alarms, timers, calendar

| Say | What happens |
| --- | --- |
| "Set alarm for 6 am", "7.30 pm alarm lagao", "Ratipua 5 baje alarm dia" | Real alarm in the phone's clock app (`AlarmClock.ACTION_SET_ALARM`, `SET_ALARM` permission) |
| "Set a 10 minute timer for tea", "5 minute timer lagao" | Real countdown in the clock app (`ACTION_SET_TIMER`) |
| "Remind me at 7:30 pm", "Kal 4 baje meeting reminder dia", "2 ghonta pisot reminder" | Saved in Reminders **and** a real alarm at that minute |
| "Daily 8 pm medicine reminder", "Protidin ratipua 7 baje walk reminder" | Saved as a daily reminder; the alarm covers the next occurrence |
| "Schedule a meeting tomorrow at 3 pm", "10 December-ot dentist appointment" | Opens the calendar with the event filled in (`ACTION_INSERT` + 10 minute reminder) |
| "Give me my morning briefing", "Aji ki ki kaam ase" | Reads the time, date, reminders and saved notes aloud |

Time understanding covers `7.30 pm`, `19:30`, `7 baje`, `kal 4 baje`, `tomorrow at 10 am`,
`in 15 minutes`, `2 ghonta pisot`, `10 minute baad`, and Assamese/Bengali/Devanagari digits.
A time that already passed today means the next occurrence.

**Browser limit, stated plainly:** a web page has no alarm API. In the browser the reminder
is saved, a timer runs while the tab is open, and NEXA says exactly that instead of
pretending a system alarm was set.

## Device controls

| Say | Native call |
| --- | --- |
| "Torch on kora", "Flashlight off karo" | `CameraManager.setTorchMode` |
| "Volume barhao", "Volume komao", "Volume 40" | `AudioManager` music stream |
| "Silent mode on kora", "Vibrate mode lagao", "Ring mode kor" | `AudioManager.setRingerMode` (silent needs notification-policy access) |
| "Battery kiman percent ase?" | `BatteryManager` level and charging state |
| "Open Wi-Fi settings", "Bluetooth settings kholo", "Hotspot settings", "Location settings", "Display settings", "App settings" | `Settings.Panel` / `Settings.ACTION_*_SETTINGS` |
| "Open camera", "কেমেৰা খোল", "Open video camera" | Camera app intent (`MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA` / `VIDEO_CAMERA`) |
| "Read clipboard", "Copy <text>" | Clipboard read/write |

## Screen, navigation and search

| Say | Native call |
| --- | --- |
| "Read my screen", "Screen-ot ki likha ase" | Accessibility `readScreenText` |
| "Scroll down / up", "Go back", "Home", "Recent apps", "Screenshot" | `performGlobalAction` |
| "Tap <label>", "Type <text>" | `clickText` / `typeText` on the accessibility tree |
| "Open YouTube", "Instagram kholo", "Open google.com" | `PackageManager` launch, website fallback |
| "Search cricket news on YouTube", "Search ... on Google" | Search intent inside the app, browser fallback |
| "Navigate to Guwahati", "Nearest pharmacy dekhau" | `google.navigation:` / `geo:` intent |
| "Call 98765 43210", "WhatsApp 98765 43210" | `ACTION_DIAL`, `wa.me` link |

Screen actions need the NEXA accessibility service switched on. When it is off, NEXA says
so instead of failing silently.

## Notes, memory, utilities

| Say | What happens |
| --- | --- |
| "Remember that I kept keys on the table" | Saved in the profile memory list |
| "Shopping list-ot milk add kora" | Saved to the list |
| "Calculate 245 * 18" | Local arithmetic (no network) |
| "Switch to Ultra Violet", "Male voice", "Female voice", "Assamese language" | Theme, voice gender and language, stored in `nexa-ai.capabilities.v1` |
| "Stop", "Chup kora" | Cancels speech immediately |

## Deliberately not implemented

These need data or permissions NEXA does not hold, so they are absent rather than faked:
reading SMS, contacting a person by name from the address book, posting to social apps,
and controlling other apps' internals. "Call <name>" resolves numbers only.

## Routines, money, backup and persona (0.8.0 phase 1)

| Say | What happens |
| --- | --- |
| "Good night NEXA" / "শুভ ৰাত্ৰি" | Silent mode, media volume 12%, and an alarm if you gave a time |
| "Meeting mode" / "মিটিং মোড" | Silent mode and volume 8% |
| "Focus mode" / "পঢ়াৰ মোড" | Silent mode and volume 35% |
| "Morning routine" | Ringer back to normal, volume 70% |
| "Aji 120 toka chai-biskut khalu" | Saves ₹120 to today's expenses and reads back today and month totals |
| "Aji kiman kharcha" / "expense total" | Today's and this month's totals with the entry count |
| "Backup kora" | Copies one JSON backup of every NEXA key to the clipboard |
| "Restore backup" | Reads that JSON from the clipboard, restores it and reloads |
| "Your name is Nova" | Renames the assistant; the new name is used from then on |
| "Formal tone" / "friendly tone" / "casual tone" | Sets the reply tone |

Every reply lists only the actions the phone confirmed. A routine that the device refused
(for example silent mode without Do Not Disturb access) names what failed.

## v1.0.0 — Rox-grade commands (native tools)

These run through the model's tool calls (`NexaTools`) in the background service and the
bubble, and through the shell's device gate when the app is open. Both surfaces report the
same result string.

| Command (any language the owner speaks) | Tool | What really happens |
| --- | --- | --- |
| "WhatsApp Rahul I'm coming in 10 mins" | `send_whatsapp` | Number resolved from contacts or a saved alias, chat opened with the text, Send tapped through accessibility |
| "Play Arijit Singh songs on YouTube" | `play_youtube` | YouTube search intent, first result clicked through accessibility |
| "Call Maa" | `call_contact` | Contacts lookup, `ACTION_CALL`, dialer fallback without permission |
| "Set alarm 6:30" / "6:30 baje alarm lagao" | `set_alarm` | `AlarmClock.ACTION_SET_ALARM` with skip-UI |
| "10 minute ka timer" | `set_timer` | `AlarmClock.ACTION_SET_TIMER` |
| "Torch on" / "Battery kiman" | `torch`, `device_status` | CameraManager torch, battery/time/screen read |
| "Next song" / "Pause" | `media_control` | Media key events |
| "Wi-Fi settings kholo" | `open_settings` | The exact Settings panel |
| "Go back" / "Home" / "Screenshot" | `screen_action` | Accessibility global actions |
| "Remember my office is in Guwahati" | `remember` | Saved in the on-device SQLite memory |
| "Where is my office" | `recall` | Read back from local memory |
| "Rahul ko 98765xxxxx se save karo" | `save_contact` | Local alias, never sent to a model |

Fallbacks are honest by design: with accessibility off, the WhatsApp answer says the message
is typed and one tap is needed; with no contact match, it says the number was not found.
