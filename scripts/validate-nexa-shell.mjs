import { readFileSync } from "node:fs";
import { Script } from "node:vm";
import assert from "node:assert/strict";

const html = readFileSync(new URL("../public/nexa-app.html", import.meta.url), "utf8");
const app = readFileSync(new URL("../src/App.tsx", import.meta.url), "utf8");
const scripts = [...html.matchAll(/<script\\b[^>]*>([\\s\\S]*?)<\\/script>/gi)];
assert.equal(scripts.length, 1, "The original NEXA shell must have exactly one inline application script.");
assert.ok(html.length > 60000, "The original full NEXA interface must be present, not a placeholder.");
new Script(scripts[0][1], { filename: "public/nexa-app.html" });

for (const id of ["app", "voice", "orb", "gl", "mic", "type", "msgs", "nav", "pfw", "aiw", "akey", "arem", "pdel"]) {
  assert.match(html, new RegExp('\\\\bid=["\\']' + id + '["\\']'), `Missing required NEXA UI element: ${id}`);
}
for (const event of ["NEXA_HOST_CONFIG", "NEXA_GEMINI_REQUEST", "NEXA_GEMINI_RESPONSE", "NEXA_GEMINI_MODELS_REQUEST", "NEXA_GEMINI_MODELS_RESPONSE", "NEXA_LEGACY_KEY_IMPORT", "NEXA_OPEN_AI_SETTINGS", "NEXA_OPEN_PRIVACY", "NEXA_CLEAR_CHATS"]) {
  assert.ok(html.includes(event), `Missing host bridge event: ${event}`);
}
assert.match(html, /getContext\\(['"]webgl['"]/i, "WebGL orb renderer is missing.");
assert.match(html, /SpeechRecognition|webkitSpeechRecognition/, "Speech recognition integration is missing.");
assert.match(html, /AudioContext|webkitAudioContext/, "Web Audio visualizer integration is missing.");
assert.match(html, /NEXA_HOST_MANAGED__/, "The original UI must switch to host-managed API-key handling.");
assert.match(html, /pkey.*readOnly\\s*=\\s*true|\\$\\('pkey'\\)\\.readOnly\\s*=\\s*true/, "Legacy API-key entry must be disabled in the embedded shell.");
assert.match(app, /fetch\\(\\`\\$\\{import\\.meta\\.env\\.BASE_URL\\}nexa-app\\.html\\`\\)/, "The app must load the NEXA shell through the configured base path.");
assert.match(app, /event\\.origin!==window\\.location\\.origin/, "Host messages must be restricted to same-origin messages.");
assert.doesNotMatch(app, /<iframe\\b/i, "The original UI must be mounted directly, not embedded in an iframe.");

console.log("NEXA shell validation passed: full HTML UI, script syntax, required controls, host bridge, privacy guard, and app mounting.");
