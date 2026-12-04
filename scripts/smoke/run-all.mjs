#!/usr/bin/env node
// Runs the NEXA smoke suite against BOTH mount styles in one command, so CI and a
// laptop use exactly the same path:
//
//   npm run smoke:all            # builds nothing, expects dist/
//
//   web root   http://127.0.0.1:8125/          (what the Capacitor APK WebView loads)
//   Pages      http://127.0.0.1:8123/NEXA-AI/  (what GitHub Pages serves)
//
// It serves dist/ itself (no python, no symlink games), starts a headless Chrome with
// a debugging port, runs scripts/smoke/check.mjs against each URL, and writes
// <SMOKE_OUT>/<target>.json plus <SMOKE_OUT>/<target>/smoke.png.
//
// The native bridge inside the suite is a STUB. A green run proves the web shell, the
// permission sheets and the command router's bridge contract. It is NOT device evidence.
import { createServer } from "node:http";
import { spawn } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";

const ROOT = process.cwd();
const DIST = path.join(ROOT, "dist");
const OUT = path.resolve(process.env.SMOKE_OUT || path.join(ROOT, "smoke-report"));
const ROOT_PORT = Number(process.env.SMOKE_ROOT_PORT || 8125);
const PAGES_PORT = Number(process.env.SMOKE_PAGES_PORT || 8123);
const CDP_PORT = Number(process.env.CHROME_PORT || 9222);
const MOUNT = "/NEXA-AI/";
const CHECK = path.join(ROOT, "scripts", "smoke", "check.mjs");

const MIME = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".mjs": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".webmanifest": "application/manifest+json; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".jpg": "image/jpeg",
  ".jpeg": "image/jpeg",
  ".webp": "image/webp",
  ".ico": "image/x-icon",
  ".woff2": "font/woff2",
  ".txt": "text/plain; charset=utf-8",
};

const log = (...parts) => console.log("[smoke]", ...parts);
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

if (!fs.existsSync(path.join(DIST, "index.html"))) {
  console.error("[smoke] dist/index.html is missing. Run `npm run build` first.");
  process.exit(2);
}

/** Serves dist/ at a URL prefix. prefix "/" means "web root", "/NEXA-AI/" is the Pages mount. */
function staticServer(prefix) {
  return createServer((req, res) => {
    let urlPath;
    try {
      urlPath = decodeURIComponent(new URL(req.url || "/", "http://127.0.0.1").pathname);
    } catch {
      res.writeHead(400).end("bad request");
      return;
    }
    if (prefix !== "/") {
      if (urlPath === prefix.slice(0, -1)) {
        res.writeHead(302, { Location: prefix }).end();
        return;
      }
      if (!urlPath.startsWith(prefix)) {
        res.writeHead(404, { "Content-Type": "text/plain" }).end("not under " + prefix);
        return;
      }
      urlPath = urlPath.slice(prefix.length - 1);
    }
    let filePath = path.join(DIST, path.normalize(urlPath));
    if (!filePath.startsWith(DIST)) {
      res.writeHead(403).end("forbidden");
      return;
    }
    if (urlPath.endsWith("/")) filePath = path.join(filePath, "index.html");
    fs.stat(filePath, (error, stat) => {
      if (error || !stat.isFile()) {
        res.writeHead(404, { "Content-Type": "text/plain" }).end("not found: " + urlPath);
        return;
      }
      res.writeHead(200, {
        "Content-Type": MIME[path.extname(filePath).toLowerCase()] || "application/octet-stream",
        "Cache-Control": "no-store",
        "Content-Length": stat.size,
      });
      fs.createReadStream(filePath).pipe(res);
    });
  });
}

function listen(server, port) {
  return new Promise((resolve, reject) => {
    server.once("error", reject);
    server.listen(port, "127.0.0.1", () => resolve(server));
  });
}

function chromeBinary() {
  const candidates = [
    process.env.CHROME_BIN,
    "google-chrome",
    "google-chrome-stable",
    "chromium",
    "chromium-browser",
    "/usr/bin/google-chrome",
    "/usr/bin/chromium",
    "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
  ].filter(Boolean);
  for (const candidate of candidates) {
    if (candidate.includes(path.sep)) {
      if (fs.existsSync(candidate)) return candidate;
      continue;
    }
    for (const dir of (process.env.PATH || "").split(path.delimiter)) {
      const full = path.join(dir, candidate);
      if (fs.existsSync(full)) return full;
    }
  }
  return null;
}

async function waitForCdp(port, timeoutMs = 30000) {
  const started = Date.now();
  while (Date.now() - started < timeoutMs) {
    try {
      const response = await fetch(`http://127.0.0.1:${port}/json/version`);
      if (response.ok) return await response.json();
    } catch {
      /* not up yet */
    }
    await sleep(300);
  }
  throw new Error(`Chrome did not open a debugging port on ${port} within ${timeoutMs}ms`);
}

function runCheck(url, shotsDir) {
  return new Promise((resolve) => {
    const child = spawn(process.execPath, [CHECK, url], {
      cwd: ROOT,
      env: { ...process.env, CHROME_PORT: String(CDP_PORT), SMOKE_SHOTS: shotsDir },
      stdio: ["ignore", "pipe", "pipe"],
    });
    let stdout = "";
    let stderr = "";
    child.stdout.on("data", (chunk) => (stdout += chunk));
    child.stderr.on("data", (chunk) => (stderr += chunk));
    child.on("close", (code) => resolve({ code, stdout, stderr }));
  });
}

const chromePath = chromeBinary();
if (!chromePath) {
  console.error("[smoke] No Chrome/Chromium found. Set CHROME_BIN to the browser executable.");
  process.exit(2);
}

fs.rmSync(OUT, { recursive: true, force: true });
fs.mkdirSync(OUT, { recursive: true });
const profileDir = fs.mkdtempSync(path.join(os.tmpdir(), "nexa-smoke-chrome-"));

const rootServer = staticServer("/");
const pagesServer = staticServer(MOUNT);
const targets = [
  { name: "root", url: `http://127.0.0.1:${ROOT_PORT}/`, label: "APK-style web root" },
  { name: "pages", url: `http://127.0.0.1:${PAGES_PORT}${MOUNT}`, label: "GitHub Pages mount" },
];

let chrome;
let exitCode = 0;
const summary = [];

try {
  await listen(rootServer, ROOT_PORT);
  await listen(pagesServer, PAGES_PORT);
  log(`serving dist/ at http://127.0.0.1:${ROOT_PORT}/ and http://127.0.0.1:${PAGES_PORT}${MOUNT}`);

  chrome = spawn(
    chromePath,
    [
      "--headless=new",
      `--remote-debugging-port=${CDP_PORT}`,
      `--user-data-dir=${profileDir}`,
      "--no-sandbox",
      "--disable-gpu",
      "--disable-dev-shm-usage",
      "--hide-scrollbars",
      "--disable-extensions",
      "--no-first-run",
      "--no-default-browser-check",
      "about:blank",
    ],
    { stdio: ["ignore", "pipe", "pipe"] }
  );
  let chromeLog = "";
  chrome.stdout.on("data", (chunk) => (chromeLog += chunk));
  chrome.stderr.on("data", (chunk) => (chromeLog += chunk));

  const version = await waitForCdp(CDP_PORT);
  log(`chrome ${version.Browser || "unknown"} via ${chromePath}`);

  for (const target of targets) {
    const shotsDir = path.join(OUT, target.name);
    fs.mkdirSync(shotsDir, { recursive: true });
    log(`running ${target.label}: ${target.url}`);
    const result = await runCheck(target.url, shotsDir);
    fs.writeFileSync(path.join(OUT, `${target.name}.json`), result.stdout || JSON.stringify({ error: "no output" }));
    if (result.stderr) fs.writeFileSync(path.join(OUT, `${target.name}.stderr.log`), result.stderr);

    let parsed = null;
    try {
      parsed = JSON.parse(result.stdout);
    } catch {
      /* keep the raw file for the artifact */
    }
    const results = parsed?.results || [];
    const failed = results.filter((item) => !item.ok);
    const errors = parsed?.errors || [];
    const failedRequests = parsed?.failedRequests || [];
    summary.push({
      target: target.name,
      url: target.url,
      exitCode: result.code,
      checks: results.length,
      passed: results.length - failed.length,
      failed: failed.map((item) => item.name),
      jsErrors: errors,
      failedRequests,
      nativeBridge: "stubbed (mock) - not device evidence",
    });
    if (result.code !== 0) exitCode = 1;
    log(
      `${target.name}: ${results.length - failed.length}/${results.length} checks passed` +
        (failed.length ? `, failing: ${failed.map((item) => item.name).join("; ")}` : "")
    );
  }

  fs.writeFileSync(path.join(OUT, "summary.json"), JSON.stringify(summary, null, 2));
  fs.writeFileSync(path.join(OUT, "chrome.log"), chromeLog);
} catch (error) {
  console.error("[smoke] failed:", error instanceof Error ? error.message : error);
  exitCode = 2;
} finally {
  // Cleanup must never change the result of the run. Chrome keeps writing to its profile for
  // a moment after the signal, which used to surface as ENOTEMPTY from rmSync and failed an
  // otherwise green CI job, so the profile directory is removed only after the process exits.
  try {
    chrome?.kill("SIGKILL");
  } catch {
    /* already gone */
  }
  if (chrome) await Promise.race([new Promise((resolve) => chrome.once("exit", resolve)), sleep(3000)]);
  rootServer.close();
  pagesServer.close();
  try {
    fs.rmSync(profileDir, { recursive: true, force: true, maxRetries: 10, retryDelay: 250 });
  } catch (error) {
    log("could not remove the temporary Chrome profile (ignored):", error instanceof Error ? error.code || error.message : error);
  }
}

console.log(JSON.stringify({ report: OUT, targets: summary }, null, 2));
process.exit(exitCode);
