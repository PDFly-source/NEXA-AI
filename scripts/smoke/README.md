# Smoke checks

The smoke suite exercises the built NEXA web shell in headless Chrome at both supported mount
styles. It is an automated browser/contract test, **not** a physical Android device test.

## Run the complete suite

From the repository root:

```sh
npm ci
npm run build
npm run smoke:all
```

Requirements:

- Node.js 22 (matches the release workflow).
- Google Chrome / Chromium available as `google-chrome`, `google-chrome-stable`,
  `chromium` or `chromium-browser`; otherwise set `CHROME_BIN`.
- The runner starts a local static server and headless Chrome itself. Set `CHROME_PORT` only
  when running the single-target checker manually.

## What `npm run smoke:all` does

Implemented by `scripts/smoke/run-all.mjs`:

1. Builds/serves the already-built `dist/` output at the web root
   (`http://127.0.0.1:8125/`, matching the Capacitor WebView mount).
2. Serves the same output under the GitHub Pages base path
   (`http://127.0.0.1:8123/NEXA-AI/`).
3. Starts headless Chrome, then runs `scripts/smoke/check.mjs` against both URLs.
4. Writes separate root and Pages JSON reports, screenshots and the Chrome log under
   `smoke-report/`.
5. Exits non-zero if an assertion fails, a JavaScript exception occurs, a request returns
   HTTP 4xx/5xx, or a target produces no assertions.

CI invokes `npm run smoke:all` from the `smoke` job in
`.github/workflows/ci.yml` and retains the smoke report as a failure artifact.

## Coverage

The current checker verifies these areas (the exact assertion list is defined by
`scripts/smoke/check.mjs`):

- **Boot and shell:** assistant shell mounts, six capability toggles, orb/ring/equalizer,
  permission sheet, dark first paint and removal of the boot placeholder.
- **Permission sheets:** each toggle opens its own explanation sheet; cancel keeps it off;
  permission state is reflected in the UI; settings intents are invoked; missing permissions
  cause the toggle to revert.
- **Device panel:** the Device powers panel renders its native-action controls without a
  boot-failure panel.
- **Command routing:** representative English, Hinglish, Hindi/Devanagari and Assamese
  commands for screen reading/actions, notifications, app launch, alarms, reminders, timers,
  torch, volume, battery, maths, clipboard, dialler, WhatsApp, maps, calendar, settings,
  camera, theme, language and local briefing.
- **Wake-service handoff:** a pending command is retrieved, routed, spoken and shown to the
  user.
- **Voice selection:** female, male and system choices are passed through to the speech
  engine.
- **Header layout and app launching:** wordmark alignment and common Instagram / YouTube
  launch phrases.

The checker is the source of truth for the live assertion count. Documentation intentionally
does not hard-code a count that can become stale when coverage changes.

## Native bridge: mocked, not device evidence

`scripts/smoke/check.mjs` installs a fake
`window.Capacitor.Plugins.NexaNative`. Its methods record calls and return canned responses.
The report labels this explicitly:

```text
nativeBridge: "stubbed (mock) - not device evidence"
```

Therefore, a passing smoke run proves that the web shell and command router interact with the
expected bridge contract under the test stub. It does **not** prove that Android permissions
were granted, native services work, microphone capture succeeds, wake-word recognition works,
or that the APK installs and launches on a real device.

Physical Android 16 verification must be recorded separately in
`docs/PRODUCTION-ROADMAP.md`.

## Run one target manually

First build the app and start Chrome with remote debugging:

```sh
npm run build
google-chrome --headless=new --remote-debugging-port=9222 \
  --user-data-dir=/tmp/nexa-smoke-chrome --no-sandbox about:blank &
```

In another terminal, serve `dist/` at the desired mount. Then run:

```sh
# Capacitor-style web root
node scripts/smoke/check.mjs http://127.0.0.1:8125/

# GitHub Pages base path
node scripts/smoke/check.mjs http://127.0.0.1:8123/NEXA-AI/

# Live GitHub Pages site (network access required)
node scripts/smoke/check.mjs https://pdfly-source.github.io/NEXA-AI/
```

For a custom Chrome debugging port, set `CHROME_PORT`. To choose a screenshot output directory,
set `SMOKE_SHOTS`. The checker exits non-zero on failed assertions, browser exceptions or failed
network requests.
