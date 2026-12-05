// Static contract check between the web shell and the Android plugin.
//
// The smoke suite stubs Capacitor, so it happily "succeeds" when the shell calls a method
// that does not exist in NexaNativePlugin.java. That failure mode only shows up on a phone,
// which is exactly where it is most expensive. This check compares the two sides from source.
//
// Rules:
//   1. Every method the app calls on the bridge must exist as an @PluginMethod.
//   2. Every @PluginMethod must be referenced somewhere, so dead bridge surface is visible.
//
// Receivers are the local names the codebase assigns from Capacitor.Plugins.NexaNative
// (NV(), NN(), plugin(), bridge()). A new call site that renames its local must be added to
// RECEIVERS, otherwise it is not checked. "map" is a real plugin method and also an Array
// method, so only allowlisted receivers are inspected.

import { readFileSync, readdirSync } from "node:fs";
import { join } from "node:path";

const ROOT = new URL("..", import.meta.url).pathname;

const RECEIVERS = new Set(["nv", "nv2", "native", "bridge", "api", "plugin", "nexa", "nexaNative"]);

const PLUGIN = "native/android/NexaNativePlugin.java";
/* node:fs globSync only exists on Node 22+. The gate is also run locally on Node 20, so
   the walk is written out instead of importing it. */
function sourceFiles(dir, base = dir, out = []) {
  for (const entry of readdirSync(join(ROOT, dir), { withFileTypes: true })) {
    const rel = join(dir, entry.name);
    if (entry.isDirectory()) sourceFiles(rel, base, out);
    else if (/\.(ts|tsx)$/.test(entry.name)) out.push(rel);
  }
  return out;
}

const SOURCES = [
  "index.html",
  "public/nexa-app.html",
  "public/nexa-onboarding.html",
  "scripts/perm-modal/perm-modal.js",
  ...sourceFiles("src"),
];

const java = readFileSync(join(ROOT, PLUGIN), "utf8");
const pluginMethods = new Set(
  [...java.matchAll(/@PluginMethod\s*\n\s*public void ([A-Za-z0-9_]+)\s*\(/g)].map((m) => m[1])
);

if (pluginMethods.size === 0) {
  console.error("native contract: could not read any @PluginMethod from " + PLUGIN);
  process.exit(1);
}

const calls = new Map(); // method -> [file]
const referenced = new Set();

for (const file of SOURCES) {
  let source;
  try {
    source = readFileSync(join(ROOT, file), "utf8");
  } catch {
    continue; // optional surface (a file may not exist in a trimmed checkout)
  }
  for (const method of pluginMethods) {
    if (new RegExp(`\\b${method}\\b`).test(source)) referenced.add(method);
  }
  for (const match of source.matchAll(/([A-Za-z_$][A-Za-z0-9_$]*)\??\.([A-Za-z_][A-Za-z0-9_]*)\s*\(/g)) {
    const [, receiver, method] = match;
    if (!RECEIVERS.has(receiver)) continue;
    if (!calls.has(method)) calls.set(method, new Set());
    calls.get(method).add(file);
  }
}

const missing = [...calls.entries()]
  .filter(([method]) => !pluginMethods.has(method))
  .map(([method, files]) => `${method} (called in ${[...files].join(", ")})`)
  .sort();

const unused = [...pluginMethods].filter((method) => !referenced.has(method)).sort();

console.log(`native contract: ${calls.size} bridge methods called, ${pluginMethods.size} exposed by the plugin`);

if (unused.length) {
  console.log(`native contract: exposed but never referenced by the app (informational): ${unused.join(", ")}`);
}

if (missing.length) {
  console.error("native contract: the app calls methods the Android plugin does not expose:");
  for (const line of missing) console.error("  - " + line);
  process.exit(1);
}

console.log("native contract: every bridge call has a matching @PluginMethod");
