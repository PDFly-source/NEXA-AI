# Smoke checks

One headless run that proves the app actually mounts and the permission flow behaves.

```sh
npm run build

# APK-style: the WebView loads dist/ from the web root
mkdir -p /tmp/nativeroot && cp -r dist/. /tmp/nativeroot/
python3 -m http.server 8125 --directory /tmp/nativeroot &

# Pages-style: the site lives under /NEXA-AI/
ln -sfn "$PWD/dist" /tmp/serve/NEXA-AI && python3 -m http.server 8123 --directory /tmp/serve &

# headless Chrome with a debugging port
google-chrome --headless=new --remote-debugging-port=9222 --user-data-dir=/tmp/cdp --no-sandbox about:blank &

CHROME_PORT=9222 node scripts/smoke/check.mjs http://127.0.0.1:8125/
CHROME_PORT=9222 node scripts/smoke/check.mjs http://127.0.0.1:8123/NEXA-AI/
```

It fails (exit 1) on: a blank/white mount, missing orb/ring/equalizer, a toggle that does
not open its sheet, a toggle that turns on before permission, a missing native intent call,
or any JS exception / failed request.

Run it against the live site too:
`node scripts/smoke/check.mjs https://pdfly-source.github.io/NEXA-AI/`
