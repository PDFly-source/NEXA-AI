import { readFileSync } from "node:fs";
import { Script } from "node:vm";
import assert from "node:assert/strict";

const html = readFileSync(new URL("../public/nexa-app.html", import.meta.url), "utf8");
const app = readFileSync(new URL("../src/App.tsx", import.meta.url), "utf8");
const scripts = [...html.matchAll(/<script\b[^>]*>([\s\S]*?)<\/script>/gi)];
assert.equal(scripts.length, 1, "The original NEXA shell must have exactly one inline application script.");
assert.ok(html.length > 60000, "The original full NEXA interface must be present, not a placeholder.");
new Script(scripts[0][1], { filename: "public/nexa-app.html" });

// A page whose <style> block is never closed swallows its own <body>, and the phone shows a
// blank screen with no error anywhere. That is exactly what shipped in 0.5.3 onboarding, so
// every standalone page must keep its tags balanced and its body non-empty.
for (const page of ["public/nexa-onboarding.html", "public/nexa-splash.html", "public/nexa-app.html"]) {
  const html = readFileSync(new URL("../" + page, import.meta.url), "utf8");
  for (const tag of ["style", "script", "body"]) {
    const open = (html.match(new RegExp("<" + tag + "\\b", "gi")) || []).length;
    const close = (html.match(new RegExp("</" + tag + ">", "gi")) || []).length;
    assert.equal(open, close, page + ": unbalanced <" + tag + "> tags (" + open + " open, " + close + " closed)");
  }
  const body = html.slice(html.indexOf("<body"));
  assert.ok(body.replace(/<[^>]+>/g, "").trim().length > 40, page + ": the body has no visible content, so the screen would be blank");
  assert.ok(!/<style\b[^>]*>(?:(?!<\/style>)[\s\S])*<\/head>/i.test(html), page + ": a <style> block is left open across </head>");
}

for (const id of ["app", "voice", "orb", "gl", "mic", "type", "msgs", "nav", "pfw", "aiw", "akey", "arem", "pdel"]) {
  assert.ok(html.includes('id="' + id + '"') || html.includes("id='" + id + "'"), "Missing required NEXA UI element: " + id);
}
for (const event of ["NEXA_HOST_CONFIG", "NEXA_GEMINI_REQUEST", "NEXA_GEMINI_RESPONSE", "NEXA_GEMINI_MODELS_REQUEST", "NEXA_GEMINI_MODELS_RESPONSE", "NEXA_LEGACY_KEY_IMPORT", "NEXA_OPEN_AI_SETTINGS", "NEXA_OPEN_PRIVACY", "NEXA_NAVIGATE", "NEXA_CLEAR_CHATS"]) {
  assert.ok(html.includes(event), "Missing host bridge event: " + event);
}
assert.match(html, /getContext\(['"]webgl['"]/i, "WebGL orb renderer is missing.");
assert.match(html, /SpeechRecognition|webkitSpeechRecognition/, "Speech recognition integration is missing.");
assert.match(html, /AudioContext|webkitAudioContext/, "Web Audio visualizer integration is missing.");
/* The shell is mounted inside the React workspace, so its class names must not collide with
   the workspace stylesheet (.brand, .send and .listening are used there with different rules
   and one !important). A collision is what pushed the NEXA wordmark above the header row. */
assert.doesNotMatch(html, /class="brand"/, "The shell wordmark must use the nx- prefixed class.");
assert.doesNotMatch(html, /class="send"/, "The shell send button must use the nx- prefixed class.");
for (const cls of ["nx-brand", "nx-send", "nx-listening"]) {
  assert.ok(html.includes(cls), "Missing isolated shell class: " + cls);
}
assert.ok(!/\.listening\s*\.mic/.test(html), "The listening state must use nx-listening, not the workspace .listening class.");
assert.match(html, /height:44px;line-height:44px/, "The wordmark must be vertically centred in the 44px header row.");

/* One voice preference: the shell and the workspace page share nexa-ai.capabilities.v1. */
assert.ok(html.includes("nexa-ai.capabilities.v1"), "The shell must read the shared voice preference.");
assert.match(html, /function normaliseGender/, "The shell must normalise the male/female/system choice.");
assert.match(html, /function voiceGender/, "The shell must resolve one voice gender for speech.");
assert.match(html, /gender:gender/, "Speech must pass the resolved gender to the native engine.");

/* App launching: command words must never become part of the app name. */
assert.match(html, /function cleanAppTarget/, "App names must be cleaned of command words before launching.");
assert.match(html, /const APP_WEB=/, "Known apps need a web fallback when the app is not installed.");

assert.match(html, /NEXA_HOST_MANAGED__/, "The original UI must switch to host-managed API-key handling.");
assert.match(html, /\$\('pkey'\)\.readOnly\s*=\s*true/, "Legacy API-key entry must be disabled in the embedded shell.");
assert.ok(app.includes("BASE_URL") && app.includes("nexa-app.html"), "The app must load the NEXA shell through the configured base path.");
assert.match(app, /event\.origin!==window\.location\.origin/, "Host messages must be restricted to same-origin messages.");
assert.doesNotMatch(app, /<iframe\b/i, "The original UI must be mounted directly, not embedded in an iframe.");

console.log("NEXA shell validation passed: full HTML UI, script syntax, required controls, host bridge, privacy guard, and app mounting.");
