#!/usr/bin/env node
// NEXA smoke check: mounts the built app in headless Chrome and verifies the voice
// shell, the six permission sheets and the native bridge contract.
//
//   node scripts/smoke/check.mjs http://127.0.0.1:8125/            # APK-style (web root)
//   node scripts/smoke/check.mjs http://127.0.0.1:8123/NEXA-AI/    # Pages-style
//
// Needs a Chrome started with --remote-debugging-port (default 9222, override with
// CHROME_PORT). Exits non-zero when a check fails.
import fs from "node:fs";

const url = process.argv[2];
if (!url) {
  console.error("usage: node scripts/smoke/check.mjs <url>");
  process.exit(2);
}
const port = process.env.CHROME_PORT || "9222";
const shots = process.env.SMOKE_SHOTS || ".";

const list = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
const target = list.find((t) => t.type === "page");
if (!target) throw new Error("no Chrome page target; start Chrome with --remote-debugging-port");
const ws = new WebSocket(target.webSocketDebuggerUrl);
let id = 0;
const pending = new Map();
const errors = [];
const failures = [];
ws.addEventListener("message", (ev) => {
  const m = JSON.parse(ev.data);
  if (m.id && pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id); return; }
  if (m.method === "Runtime.exceptionThrown") errors.push((m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text || "").split("\n")[0]);
  if (m.method === "Network.loadingFailed") failures.push(m.params.errorText);
  if (m.method === "Network.responseReceived" && m.params.response.status >= 400) failures.push(m.params.response.status + " " + m.params.response.url);
});
const send = (method, params = {}) => new Promise((r) => { const mid = ++id; pending.set(mid, r); ws.send(JSON.stringify({ id: mid, method, params })); });
const js = async (expression) => (await send("Runtime.evaluate", { expression, returnByValue: true, awaitPromise: true })).result?.result?.value;
const wait = (ms) => new Promise((r) => setTimeout(r, ms));

await new Promise((r) => ws.addEventListener("open", r));
await send("Runtime.enable");
await send("Page.enable");
await send("Network.enable");
await send("Emulation.setDeviceMetricsOverride", { width: 412, height: 892, deviceScaleFactor: 2, mobile: true });
await send("Page.navigate", { url });
await wait(6000);

const results = [];
const check = (name, ok, detail) => results.push({ name, ok: !!ok, detail });

const mounted = await js(`({
  boot: !!document.getElementById("boot"),
  toggles: document.querySelectorAll(".tg").length,
  orb: !!document.getElementById("gl"),
  ring: !!document.getElementById("ov"),
  eq: !!document.getElementById("eq"),
  sheet: !!document.getElementById("permModal"),
  bg: getComputedStyle(document.body).backgroundColor
})`);
check("shell mounted with six toggles", mounted.toggles === 6, mounted.toggles);
check("orb, ring and equalizer present", mounted.orb && mounted.ring && mounted.eq, mounted);
check("permission sheet in the DOM", mounted.sheet);
check("dark first paint, no white screen", mounted.bg !== "rgb(255, 255, 255)", mounted.bg);
check("boot placeholder cleared", mounted.boot === false);

// every toggle opens its own sheet, cancel leaves it off
const perKey = await js(`(() => {
  const out = {};
  for (const k of ["sr","sc","hey","bub","call","notif"]) {
    const tg = document.querySelector('.tg[data-k="' + k + '"]');
    if (tg.classList.contains("on")) tg.click();
    tg.click();
    out[k] = {
      open: document.getElementById("permModal").classList.contains("show"),
      title: document.getElementById("pmTitle").textContent,
      rows: document.querySelectorAll("#pmRows .pmrow").length,
      steps: document.querySelectorAll("#pmSteps li").length,
      go: document.getElementById("pmGo").textContent,
      onAfterCancel: (document.getElementById("pmCancel").click(), !!prefs[k])
    };
  }
  return out;
})()`);
for (const [k, v] of Object.entries(perKey)) {
  check(`toggle ${k}: sheet opens with rows + steps`, v.open && v.rows > 0 && v.steps > 0, v.title);
  check(`toggle ${k}: cancel keeps it off`, v.onAfterCancel === false);
}

// native contract with a stubbed Capacitor plugin
await js(`(() => {
  window.__calls = [];
  window.__states = { accessibility: false, overlay: true, notifications: true, battery: false, listener: false };
  const rec = (n) => () => { window.__calls.push(n); return Promise.resolve({}); };
  window.Capacitor = { Plugins: { NexaNative: {
    openAccessibilitySettings: rec("openAccessibilitySettings"),
    openOverlaySettings: rec("openOverlaySettings"),
    openNotificationSettings: rec("openNotificationSettings"),
    openAppInfo: rec("openAppInfo"),
    openBatterySettings: rec("openBatterySettings"),
    requestNotifications: rec("requestNotifications"),
    setTheme: rec("setTheme"),
    getPermissionStates: () => { window.__calls.push("getPermissionStates"); return Promise.resolve(window.__states); },
    readScreen: () => { window.__calls.push("readScreen"); return Promise.resolve({ ok: true, package: "com.example.app", text: "Inbox. Three new messages from Asha." }); },
    screenAction: (args) => { window.__calls.push("screenAction:" + JSON.stringify(args)); return Promise.resolve({ ok: true, message: "done" }); },
    readNotifications: () => { window.__calls.push("readNotifications"); return Promise.resolve({ ok: true, connected: true, items: [{ app: "Messages", title: "Asha", text: "See you at 6" }] }); },
    mediaControl: (args) => { window.__calls.push("mediaControl:" + (args && args.action)); return Promise.resolve({ ok: true, message: "sent" }); },
    speak: (args) => { window.__speech = window.__speech || []; window.__speech.push({ text: args && args.text, lang: args && args.lang }); return Promise.resolve({ ok: true }); },
    setVoiceLanguage: (args) => { window.__calls.push("setVoiceLanguage:" + (args && args.lang)); return Promise.resolve({ ok: true }); },
    getPendingCommand: () => { window.__calls.push("getPendingCommand"); const pending = window.__pending || ""; window.__pending = ""; return Promise.resolve({ text: pending, at: pending ? Date.now() : 0 }); }
  } } };
})();`);
const native = await js(`(async () => {
  const tg = document.querySelector('.tg[data-k="sr"]');
  if (tg.classList.contains("on")) tg.click();
  tg.click();
  await new Promise(r => setTimeout(r, 350)); // let getPermissionStates land
  const rows = [...document.querySelectorAll("#pmRows .pmrow")].map(r => r.innerText.replace(/\\n/g, " | "));
  const allow = document.querySelector('#pmRows [data-ask="acc"]');
  if (allow) allow.click();
  document.getElementById("pmGo").click();
  const afterOpen = { calls: window.__calls.slice(), on: !!prefs.sr };
  window.__states.accessibility = false;
  document.dispatchEvent(new Event("visibilitychange"));
  await new Promise(r => setTimeout(r, 400));
  const afterReturn = { on: !!prefs.sr, tg: tg.classList.contains("on") };
  window.__states.accessibility = true;
  tg.click();
  document.getElementById("pmGo").click();
  document.dispatchEvent(new Event("visibilitychange"));
  await new Promise(r => setTimeout(r, 500));
  return { rows, afterOpen, afterReturn, afterGrant: { on: !!prefs.sr } };
})()`);
check("native rows show Allowed / Allow from real state",
  native.rows.some((r) => r.includes("Allowed")) && native.rows.some((r) => r.endsWith("Allow")), native.rows);
check("row Allow fires the settings intent", native.afterOpen.calls.includes("openAccessibilitySettings"));
check("primary action opens settings and enables", native.afterOpen.calls.filter((c) => c === "openAccessibilitySettings").length >= 2 && native.afterOpen.on);
check("toggle reverts when permission is still missing", native.afterReturn.on === false && native.afterReturn.tg === false);
check("toggle stays on once granted", native.afterGrant.on === true);

const device = await js(`(async () => {
  const target = [...document.querySelectorAll(".nav")].find((b) => /Device powers/i.test(b.textContent || ""));
  if (target) target.click();
  await new Promise((r) => setTimeout(r, 600));
  return {
    opened: !!target,
    heading: document.body.innerText.includes("Native capabilities."),
    actions: [...document.querySelectorAll("button")].filter((b) => /Read my screen|Start Hey NEXA|Enable call announcement/i.test(b.textContent || "")).length,
    bootError: !!document.getElementById("nexa-boot-error")
  };
})()`);
check("device powers panel opens with the native actions", device.opened && device.heading && device.actions >= 3, device);
check("no boot-failure panel on a healthy start", device.bootError === false, device.bootError);

const voice = await js(`(async () => {
  window.__calls.length = 0;
  window.__speech = [];
  const card = [...document.querySelectorAll("h3")].find((h) => /Voice commands/.test(h.textContent || ""));
  const section = card && card.parentElement;
  const input = section && section.querySelector('input[placeholder^="Say a command"]');
  const runButton = section && [...section.querySelectorAll("button")].find((b) => /^Run$/.test((b.textContent || "").trim()));
  const type = async (value) => {
    const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, "value").set;
    setter.call(input, value);
    input.dispatchEvent(new Event("input", { bubbles: true }));
    await new Promise((r) => setTimeout(r, 60));
    runButton.click();
    await new Promise((r) => setTimeout(r, 250));
  };
  const out = {};
  if (!input || !runButton) return { ready: false };
  await type("read my screen");
  out.screen = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("play some music");
  out.media = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("tap Search");
  out.tap = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("read my notifications");
  out.notifications = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("what time is it");
  out.time = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  return { ready: true, out };
})()`);
const v = voice.out || {};
check("voice routing exists on the device panel", voice.ready === true, voice);
check("'read my screen' reads the screen and speaks the text",
  (v.screen?.calls || []).includes("readScreen") && /Asha/.test(v.screen?.speech?.[0]?.text || ""), v.screen);
check("'play some music' reaches media control",
  (v.media?.calls || []).some((c) => c === "mediaControl:play"), v.media);
check("'tap Search' sends a click with the target text",
  (v.tap?.calls || []).some((c) => c.startsWith("screenAction:") && c.includes("Search")), v.tap);
check("'read my notifications' summarises the top item",
  (v.notifications?.calls || []).includes("readNotifications") && /Asha/.test(v.notifications?.speech?.[0]?.text || ""), v.notifications);
check("'what time is it' answers without touching native services",
  (v.time?.calls || []).length === 0 && /It is /.test(v.time?.speech?.[0]?.text || ""), v.time);

const captured = await js(`(async () => {
  window.__calls.length = 0;
  window.__speech = [];
  window.__pending = "read my screen";
  document.dispatchEvent(new Event("visibilitychange"));
  await new Promise((r) => setTimeout(r, 700));
  const toast = [...document.querySelectorAll('[role="status"]')].map((n) => n.textContent || "").join(" | ");
  return { calls: window.__calls.slice(), speech: window.__speech.slice(), toast };
})()`);
check("a command captured by the wake service is run and spoken",
  captured.calls.includes("getPendingCommand") && captured.calls.includes("readScreen") && (captured.speech || []).length > 0, captured);
check("the captured command is shown to the user", /read my screen/.test(captured.toast || ""), captured.toast);

const shot = await send("Page.captureScreenshot", { format: "png" });
fs.writeFileSync(`${shots}/smoke.png`, Buffer.from(shot.result.data, "base64"));

const realErrors = [...new Set(errors)];
const realFailures = [...new Set(failures)];
console.log(JSON.stringify({ url, results, errors: realErrors, failedRequests: realFailures, screenshot: `${shots}/smoke.png` }, null, 1));
const bad = results.filter((r) => !r.ok).length + realErrors.length;
ws.close();
process.exit(bad ? 1 : 0);
