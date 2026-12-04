#!/usr/bin/env node
// Boot-recovery check: proves the app can never sit on a blank or blue screen.
//
//   node scripts/smoke/boot-recovery.mjs <chrome-port>
//
// It serves two copies of dist/: one healthy, one whose shell script throws on purpose.
// The healthy copy must show the assistant; the broken copy must show the recovery panel
// with a Reload button and must dismiss the splash. Needs `npm run build` first.
import { spawn } from "node:child_process";
import { cpSync, mkdirSync, rmSync, readFileSync, writeFileSync } from "node:fs";

const port = process.argv[2] || "9222";
const root = new URL("../../", import.meta.url).pathname;
const broken = root + ".smoke-broken/";
const HEALTHY = 8131, BROKEN = 8132;

rmSync(broken, { recursive: true, force: true });
mkdirSync(broken, { recursive: true });
cpSync(root + "dist", broken, { recursive: true });
const shell = broken + "nexa-app.html";
const html = readFileSync(shell, "utf8");
const at = html.indexOf("<script>") + "<script>".length;
writeFileSync(shell, html.slice(0, at) + "\nthrow new Error('simulated shell failure');\n" + html.slice(at));

const serve = (dir, p) => spawn("python3", ["-m", "http.server", String(p), "--directory", dir], { stdio: "ignore" });
const servers = [serve(root + "dist", HEALTHY), serve(broken, BROKEN)];
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
await wait(1200);

async function probe(url) {
  const list = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
  const page = list.find((t) => t.type === "page");
  const ws = new WebSocket(page.webSocketDebuggerUrl);
  let id = 0; const pending = new Map();
  ws.addEventListener("message", (ev) => { const m = JSON.parse(ev.data); if (m.id && pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id); } });
  const send = (method, params = {}) => new Promise((r) => { const mid = ++id; pending.set(mid, r); ws.send(JSON.stringify({ id: mid, method, params })); });
  const js = async (e) => (await send("Runtime.evaluate", { expression: e, returnByValue: true, awaitPromise: true })).result?.result?.value;
  await new Promise((r) => ws.addEventListener("open", r));
  await send("Runtime.enable"); await send("Page.enable");
  await send("Page.navigate", { url }); await wait(1500);
  await js("localStorage.setItem('nexa-onboarded','1')");
  await send("Page.navigate", { url }); await wait(7000);
  const state = await js(`(function(){var app=document.getElementById('app');var t=(document.body.innerText||'').trim();
    return JSON.stringify({boot:!!document.getElementById('boot'),app:!!app&&app.offsetHeight>0,text:t.slice(0,120),reload:/Reload/.test(t)});})()`);
  ws.close();
  return JSON.parse(state || "{}");
}

const healthy = await probe(`http://127.0.0.1:${HEALTHY}/`);
const failed = await probe(`http://127.0.0.1:${BROKEN}/`);
servers.forEach((s) => s.kill());
rmSync(broken, { recursive: true, force: true });

const problems = [];
if (!healthy.app) problems.push("healthy build did not paint the assistant shell");
if (healthy.boot) problems.push("healthy build left the splash covering the app");
if (!failed.reload) problems.push("a broken shell showed no Reload recovery panel");
if (failed.boot) problems.push("a broken shell left the splash covering the recovery panel");

console.log("healthy:", JSON.stringify(healthy));
console.log("broken :", JSON.stringify(failed));
if (problems.length) { console.error("boot recovery FAILED:\n - " + problems.join("\n - ")); process.exit(1); }
console.log("boot recovery passed: the assistant paints, and a broken shell shows Reload instead of a blank screen.");
