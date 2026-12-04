# Smoke checks

One command that proves the built app mounts, the permission flow behaves, and the command
router calls the native bridge with the right arguments, at **both** mount styles:

```sh
npm run build      # smoke needs dist/
npm run smoke:all  # serves dist/, starts headless Chrome, runs both targets
```

`smoke:all` (`scripts/smoke/run-all.mjs`):

1. serves `dist/` at `http://127.0.0.1:8125/` (the web root, which is what the Capacitor
   WebView loads) and at `http://127.0.0.1:8123/NEXA-AI/` (the GitHub Pages mount),
2. starts a headless Chrome with a debugging port (`CHROME_BIN`, else `google-chrome`,
   `google-chrome-stable`, `chromium` or `chromium-browser`),
3. runs `scripts/smoke/check.mjs` against each URL,
4. writes `smoke-report/root.json`, `smoke-report/pages.json`, the per-target screenshots and
   the Chrome log, and exits non-zero if any assertion fails.

CI runs exactly this in the `smoke` job of `.github/workflows/ci.yml` and uploads
`smoke-report/` when the job fails.

## What it asserts

71 assertions per target, grouped as:

- the shell mounts: six toggles, orb, ring, equalizer, permission sheet in the DOM, dark first
  paint (no white screen), boot placeholder cleared;
- every toggle opens its own sheet with requirement rows and steps, and `Cancel` leaves it off;
- the permission sheet reads real state (`✓ Allowed` / `Allow`), the row button fires the
  settings intent, and the toggle reverts when the permission is still missing;
- the Device powers panel opens and shows no boot-failure panel;
- the command router, one assertion per phrase: screen read, media, tap, notifications, app
  launch, alarm, Hinglish reminder, timer, torch, volume, battery, maths, silent mode, saved
  memory, scroll, YouTube search, time, settings panel, camera, clipboard write and read,
  dial, WhatsApp, maps, calendar, typing, home, briefing, daily reminder, Assamese digits,
  theme, language, and four Assamese-script commands (`এলাৰ্ম ৭ বজা`, `মশাল on kora`,
  `চাৰ্জ কিমান`, `কেমেৰা খোল`);
- a command captured by the wake service is run, spoken and shown to the user;
- the wordmark is vertically centred with the header buttons;
- the female, male and system voice choices reach the speech engine;
- `Instagram open kardo`, `open instagram`, `instagram kholo` and `YouTube open kardo` all
  launch an app instead of tapping the screen.

It fails on any failed assertion, any JS exception, any request that returns 4xx/5xx, or a
suite that produced no assertions at all.

## The mock, stated plainly

The native side is a **stub**: `check.mjs` installs a fake
`window.Capacitor.Plugins.NexaNative` whose methods only record that they were called and
return a canned answer. The report says so in every run (`"nativeBridge": "stubbed (mock) -
not device evidence"`).

So a green smoke run proves the web shell, the permission sheets and the router's contract with
the bridge. It is **not** device verification, and nothing in this repository may call it that.

## Single target, manual

```sh
ln -sfn "$PWD/dist" /tmp/serve/NEXA-AI
python3 -m http.server 8123 --directory /tmp/serve &
google-chrome --headless=new --remote-debugging-port=9222 --user-data-dir=/tmp/cdp --no-sandbox about:blank &
CHROME_PORT=9222 node scripts/smoke/check.mjs http://127.0.0.1:8123/NEXA-AI/
```

Run it against the live site too:
`node scripts/smoke/check.mjs https://pdfly-source.github.io/NEXA-AI/`
