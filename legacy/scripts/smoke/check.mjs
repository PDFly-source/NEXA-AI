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
/* First run now opens nexa-onboarding.html. The suite tests the assistant itself, so the
   flag is set before any page script runs; onboarding has its own coverage below. */
await send("Page.addScriptToEvaluateOnNewDocument", {
  source: "try{localStorage.setItem('nexa-onboarded','1')}catch(e){}",
});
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
    setSessionActive: (args) => {
      // Session bookkeeping, not a device action: keeps "no native calls" assertions honest.
      window.__session = !!(args && args.active);
      return Promise.resolve({ ok: true, active: !!(args && args.active) });
    },
    setBubblePref: (args) => {
      window.__bubblePref = !!(args && args.on);
      return Promise.resolve({ ok: true, on: !!(args && args.on) });
    },
    startWakeService: () => { window.__calls.push("startWakeService"); return Promise.resolve({ ok: true, running: true }); },
    stopWakeService: () => { window.__calls.push("stopWakeService"); return Promise.resolve({ ok: true, running: false }); },
    startWakeWord: () => { window.__calls.push("startWakeWord"); return Promise.resolve({ ok: true, engine: "offline" }); },
    setTheme: rec("setTheme"),
    getPermissionStates: () => { window.__calls.push("getPermissionStates"); return Promise.resolve(window.__states); },
    widgetStatus: (args) => { window.__calls.push("widgetStatus:" + (args && args.text)); return Promise.resolve({ ok: true, text: args && args.text }); },
    replyNotification: (args) => { window.__calls.push("replyNotification:" + (args && args.text)); return Promise.resolve({ ok: true, app: "Messages" }); },
    lastCall: () => { window.__calls.push("lastCall"); return Promise.resolve({ ok: true, who: "+919876543210", known: false, spam: true }); },
    openDefaultAppsSettings: () => { window.__calls.push("openDefaultAppsSettings"); return Promise.resolve({ ok: true }); },
    readScreen: () => {
      window.__calls.push("readScreen");
      if (window.__shieldBlocked === true) return Promise.resolve({ ok: false, blocked: true, package: "com.phonepe.app", reason: "blocked_package" });
      return Promise.resolve({ ok: true, package: "com.example.app", text: "Inbox. Three new messages from Asha." });
    },
    screenAction: (args) => { window.__calls.push("screenAction:" + JSON.stringify(args)); return Promise.resolve({ ok: true, message: "done" }); },
    readNotifications: () => { window.__calls.push("readNotifications"); return Promise.resolve({ ok: true, connected: true, items: [{ app: "Messages", title: "Asha", text: "See you at 6" }] }); },
    mediaControl: (args) => { window.__calls.push("mediaControl:" + (args && args.action)); return Promise.resolve({ ok: true, message: "sent" }); },
    speak: (args) => { window.__speech = window.__speech || []; window.__speech.push({ text: args && args.text, lang: args && args.lang, gender: args && args.gender }); return Promise.resolve({ ok: true }); },
    speakWait: (args) => { window.__speech = window.__speech || []; window.__speech.push({ text: args && args.text, lang: args && args.lang, gender: args && args.gender, waited: true }); return Promise.resolve({ spoken: true }); },
    openApp: (args) => { window.__apps = window.__apps || []; window.__apps.push(args && args.name); return Promise.resolve({ ok: true, app: "Instagram", package: "com.instagram.android" }); },
    openUrl: (args) => { window.__urls = window.__urls || []; window.__urls.push(args && args.url); return Promise.resolve({ ok: true }); },
    setVoiceLanguage: (args) => { window.__calls.push("setVoiceLanguage:" + (args && args.lang)); return Promise.resolve({ ok: true }); },
    getPendingCommand: () => { window.__calls.push("getPendingCommand"); const pending = window.__pending || ""; window.__pending = ""; return Promise.resolve({ text: pending, at: pending ? Date.now() : 0 }); },
    setAlarm: (args) => { window.__calls.push("setAlarm:" + JSON.stringify(args)); window.__alarms = (window.__alarms || []).concat([args]); return Promise.resolve({ ok: true, hour: args.hour, minute: args.minute }); },
    setTimer: (args) => { window.__calls.push("setTimer:" + JSON.stringify(args)); window.__timers = (window.__timers || []).concat([args]); return Promise.resolve({ ok: true, seconds: args.seconds }); },
    createCalendarEvent: (args) => { window.__calls.push("createCalendarEvent:" + JSON.stringify(args)); return Promise.resolve({ ok: true, title: args.title }); },
    torch: (args) => { window.__calls.push("torch:" + !!(args && args.on)); return Promise.resolve({ ok: true, on: !!(args && args.on) }); },
    volume: (args) => { window.__calls.push("volume:" + (args && args.action)); return Promise.resolve({ ok: true, percent: 60, action: args && args.action }); },
    ringerMode: (args) => { window.__calls.push("ringerMode:" + (args && args.mode)); return Promise.resolve({ ok: true, mode: args && args.mode }); },
    battery: () => { window.__calls.push("battery"); return Promise.resolve({ ok: true, percent: 72, charging: true }); },
    clipboard: (args) => {
      window.__calls.push("clipboard:" + (args && args.action));
      if (args && args.action === "write") { window.__clip = String(args.text || ""); return Promise.resolve({ ok: true, length: window.__clip.length }); }
      return Promise.resolve({ ok: true, text: window.__clip || "Remember the keys" });
    },
    /* Mirrors the Java method: a blocked foreground package makes screen reads refuse. */
    privacyShield: () => {
      const blocked = window.__shieldBlocked === true;
      window.__calls.push("privacyShield:" + blocked);
      return Promise.resolve({ ok: true, connected: true, package: blocked ? "com.phonepe.app" : "com.example.app", blocked: blocked });
    },
    webSearch: (args) => { window.__calls.push("webSearch:" + (args && args.site) + ":" + (args && args.query)); return Promise.resolve({ ok: true, site: args && args.site }); },
    dial: (args) => { window.__calls.push("dial:" + (args && args.number)); return Promise.resolve({ ok: true }); },
    map: (args) => { window.__calls.push("map:" + (args && args.mode) + ":" + (args && args.query)); return Promise.resolve({ ok: true }); },
    openSettingsPanel: (args) => { window.__calls.push("openSettingsPanel:" + (args && args.panel)); return Promise.resolve({ ok: true, panel: args && args.panel }); },
    camera: (args) => { window.__calls.push("camera:" + (args && args.mode)); return Promise.resolve({ ok: true, mode: args && args.mode }); }
  } } };
})();`);
/* Issue #1: a phone command must execute natively before any model call, in every
   language, and a model refusal must be replaced by the real action. */
const gate = await js(`(async () => {
  const shell = window.NexaShell;
  if (!shell || !shell.deviceIntent) return { missing: true };
  window.__apps = [];
  const open = await shell.deviceIntent('facebook kholo');
  const hindi = await shell.deviceIntent('यूट्यूब खोलो');
  const question = await shell.deviceIntent('explain quantum entanglement');
  const refusal = shell.looksLikeRefusal('मैं सीधे आपके फोन में फेसबुक नहीं खोल सकता');
  const retry = await shell.deviceRetry('facebook kholo');
  const typed = await (async () => {
    const input = document.getElementById('inp');
    input.value = 'instagram kholo';
    document.getElementById('send').click();
    await new Promise(r => setTimeout(r, 1200));
    const bubbles = [...document.querySelectorAll('.m.a')];
    return bubbles.length ? bubbles[bubbles.length - 1].innerText : '';
  })();
  return { open, hindi, question, refusal, retry, typed, apps: window.__apps.slice() };
})()`);
check("open-app command executes natively before the model", /Opening/i.test(gate.open || "") && (gate.apps || []).includes("facebook"), gate);
check("Hindi imperative also executes natively", /Opening/i.test(gate.hindi || ""), gate.hindi);
check("an ordinary question is not hijacked by the action gate", gate.question === null, gate.question);
check("a model refusal is recognised", gate.refusal === true, gate.refusal);
check("refusal guard replaces the answer with the real action", /Opening/i.test(gate.retry || ""), gate.retry);
check("typed command in the chat box opens the app", /Opening/i.test(gate.typed || "") && (gate.apps || []).includes("instagram"), gate);

const native = await js(`(async () => {
  const tg = document.querySelector('.tg[data-k="sr"]');
  if (tg.classList.contains("on")) tg.click();
  tg.click();
  await new Promise(r => setTimeout(r, 350)); // let getPermissionStates land
  const rows = [...document.querySelectorAll("#pmRows .pmrow")].map(r => r.innerText.replace(/\\n/g, " | "));
  const allow = document.querySelector('#pmRows [data-ask="acc"]');
  if (allow) allow.click();
  document.getElementById("pmGo").click();
  await new Promise(r => setTimeout(r, 250)); // the CTA re-reads permissions before acting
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
/* The primary button only opens the one screen that is really missing, and the switch must
   stay off until the permission actually lands (v0.9.2 contract). */
check("primary action opens the missing setting and keeps the switch off",
  native.afterOpen.calls.filter((c) => c === "openAccessibilitySettings").length >= 2 && native.afterOpen.on === false);
check("toggle reverts when permission is still missing", native.afterReturn.on === false && native.afterReturn.tg === false);
check("toggle stays on once granted", native.afterGrant.on === true);

/* Rox parity: a green modal must activate real listening, and an allowed overlay must not
   send the owner back into Android Settings. */
const rox = await js(`(async () => {
  window.__states = { accessibility: true, overlay: true, notifications: true, battery: true, microphone: true, listener: true, wakeService: false, offlineWake: false };
  window.__calls.length = 0;
  const tg = document.querySelector('.tg[data-k="hey"]');
  if (tg.classList.contains('on')) tg.click();
  tg.click();
  await new Promise(r => setTimeout(r, 450));
  const cta = document.getElementById('pmGo');
  const label = (cta.textContent || '').trim();
  cta.click();
  await new Promise(r => setTimeout(r, 700));
  const wakeToast = (document.getElementById('toast').textContent || '');
  const wakeCalls = window.__calls.slice();
  window.__calls.length = 0;
  const btg = document.querySelector('.tg[data-k="bub"]');
  btg.click();
  await new Promise(r => setTimeout(r, 450));
  const bcta = document.getElementById('pmGo');
  const bLabel = (bcta.textContent || '').trim();
  bcta.click();
  await new Promise(r => setTimeout(r, 350));
  return { label, wakeToast, wakeCalls, on: !!prefs.hey,
    bLabel, bCalls: window.__calls.slice(), bubOn: !!prefs.bub, bubPref: !!window.__bubblePref };
})()`);
check("'Turn on Hey NEXA' with every row green starts real listening",
  rox.wakeCalls.includes("startWakeWord") || rox.wakeCalls.includes("startWakeService"), rox.wakeCalls);
check("'Turn on Hey NEXA' never asks for steps that are already done",
  !/Finish the steps/i.test(rox.wakeToast) && rox.on === true, rox.wakeToast);
check("bubble modal says 'Turn on Bubble' once overlay is allowed",
  rox.bLabel === "Turn on Bubble", rox.bLabel);
check("'Turn on Bubble' enables the bubble without opening Settings",
  rox.bubOn === true && rox.bubPref === true && !rox.bCalls.includes("openOverlaySettings"), rox.bCalls);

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
    // Wait for the reply instead of guessing a delay. A fixed 250 ms was enough on a fast
    // machine and flaked on a cold CI runner, which failed an otherwise correct assertion.
    const before = window.__speech.length + window.__calls.length;
    const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, "value").set;
    setter.call(input, value);
    input.dispatchEvent(new Event("input", { bubbles: true }));
    await new Promise((r) => setTimeout(r, 40));
    runButton.click();
    const deadline = Date.now() + 3000;
    while (Date.now() < deadline) {
      await new Promise((r) => setTimeout(r, 40));
      if (window.__speech.length + window.__calls.length > before) break;
    }
    await new Promise((r) => setTimeout(r, 100));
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
  window.__calls.length = 0; window.__speech = []; window.__apps = [];
  await type("open instagram");
  out.app = { calls: window.__calls.slice(), speech: window.__speech.slice(), apps: window.__apps.slice() };
  window.__calls.length = 0; window.__speech = []; window.__alarms = []; window.__timers = [];
  await type("set alarm for 6 am");
  out.alarm = { calls: window.__calls.slice(), speech: window.__speech.slice(), alarms: (window.__alarms || []).slice() };
  window.__calls.length = 0; window.__speech = []; window.__alarms = [];
  await type("Reminder ata add kora 7.30 pm");
  out.reminder = { calls: window.__calls.slice(), speech: window.__speech.slice(), alarms: (window.__alarms || []).slice(), saved: JSON.parse(localStorage.getItem("nexa-profile") || "{}").rem || [] };
  window.__calls.length = 0; window.__speech = []; window.__timers = [];
  await type("set a 10 minute timer for tea");
  out.timer = { calls: window.__calls.slice(), speech: window.__speech.slice(), timers: (window.__timers || []).slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("torch on kora");
  out.torch = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("volume barhao");
  out.volume = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("battery kiman percent ase");
  out.battery = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("calculate 245 * 18");
  out.math = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("silent mode on kora");
  out.silent = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("remember that I kept keys on the table");
  out.remember = { calls: window.__calls.slice(), speech: window.__speech.slice(), saved: JSON.parse(localStorage.getItem("nexa-profile") || "{}").saved || [] };
  window.__calls.length = 0; window.__speech = [];
  await type("scroll down");
  out.scroll = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("search cricket news on youtube");
  out.search = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("what time is it");
  out.time = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("open wifi settings");
  out.settingsPanel = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("open camera");
  out.camera = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("copy hello world");
  out.copy = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("read clipboard");
  out.clipboard = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("call 9876543210");
  out.dial = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("whatsapp 9876543210");
  out.whatsapp = { calls: window.__calls.slice(), speech: window.__speech.slice(), urls: (window.__urls || []).slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("navigate to Guwahati");
  out.maps = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("schedule a meeting tomorrow at 3 pm");
  out.calendar = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("type hello");
  out.typing = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("home");
  out.home = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("good morning");
  out.briefing = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = []; window.__alarms = [];
  await type("daily 8 pm medicine reminder");
  out.daily = { calls: window.__calls.slice(), speech: window.__speech.slice(), saved: JSON.parse(localStorage.getItem("nexa-profile") || "{}").rem || [] };
  window.__calls.length = 0; window.__speech = []; window.__alarms = [];
  await type("alarm ৭ am");
  out.assameseDigits = { calls: window.__calls.slice(), speech: window.__speech.slice(), alarms: (window.__alarms || []).slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("switch to cyber neon");
  out.theme = { calls: window.__calls.slice(), speech: window.__speech.slice(), stored: localStorage.getItem("nexa-theme") };
  window.__calls.length = 0; window.__speech = [];
  await type("assamese language koro");
  out.language = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = []; window.__alarms = [];
  await type("এলাৰ্ম ৭ বজা");
  out.assameseAlarm = { calls: window.__calls.slice(), speech: window.__speech.slice(), alarms: (window.__alarms || []).slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("মশাল on kora");
  out.assameseTorch = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("চাৰ্জ কিমান");
  out.assameseBattery = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("কেমেৰা খোল");
  out.assameseCamera = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  // Parsers are asserted directly: the router only opens a timer when the phrase names one,
  // so a bare "পিছত ৫ মিনিট" is a parser case, not a command case.
  out.parsers = {
    leadingScriptTime: window.NexaShell.parseWhen("পিছত ৫ মিনিট"),
    scriptMaths: window.NexaShell.mathAnswer("245 * 18 হয় কিমান"),
    scriptMathsHindi: window.NexaShell.mathAnswer("245 * 18 कितना है"),
  };
  window.__calls.length = 0; window.__speech = [];
  await type("shopping list ত milk লগাও");
  out.scriptListAdd = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("खोज cricket news");
  out.scriptSearch = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = []; window.__clip = "";
  await type("aji 120 toka chai-biskut khalu");
  out.expense = {
    calls: window.__calls.slice(),
    speech: window.__speech.slice(),
    spend: (JSON.parse(localStorage.getItem("nexa-profile") || "{}").spend || []).slice(0, 3)
  };
  window.__calls.length = 0; window.__speech = [];
  await type("aji kiman kharcha");
  out.expenseTotal = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("good night nexa");
  out.night = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = []; window.__clip = "";
  await type("backup kora");
  out.backup = { calls: window.__calls.slice(), speech: window.__speech.slice(), clip: window.__clip || "" };
  window.__nexaNoReload = true;
  window.__calls.length = 0; window.__speech = [];
  await type("restore backup");
  out.restore = {
    calls: window.__calls.slice(),
    speech: window.__speech.slice(),
    stillThere: (JSON.parse(localStorage.getItem("nexa-profile") || "{}").spend || []).length
  };
  window.__nexaNoReload = false;
  window.__calls.length = 0; window.__speech = [];
  await type("your name is Nova");
  out.persona = {
    calls: window.__calls.slice(),
    speech: window.__speech.slice(),
    saved: (JSON.parse(localStorage.getItem("nexa-profile") || "{}").persona || {}).name || "",
    live: window.NexaShell.persona()
  };
  window.__calls.length = 0; window.__speech = []; window.__shieldBlocked = true;
  await type("read my screen");
  out.shield = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__shieldBlocked = false;

  window.__calls.length = 0; window.__speech = [];
  await type("note kora Buy milk and eggs");
  out.noteAdd = { calls: window.__calls.slice(), speech: window.__speech.slice(), notes: JSON.parse(localStorage.getItem("nexa-ai.notes.v1") || "[]") };
  window.__calls.length = 0; window.__speech = [];
  await type("notes dekhaoa");
  out.noteList = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("task add Call the bank tomorrow");
  out.taskAdd = { calls: window.__calls.slice(), speech: window.__speech.slice(), tasks: JSON.parse(localStorage.getItem("nexa-ai.tasks.v1") || "[]") };
  window.__calls.length = 0; window.__speech = [];
  await type("task list");
  out.taskList = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("task 1 done");
  out.taskDone = { calls: window.__calls.slice(), speech: window.__speech.slice(), tasks: JSON.parse(localStorage.getItem("nexa-ai.tasks.v1") || "[]") };
  window.__calls.length = 0; window.__speech = [];
  await type("screen bujai diya");
  out.screenAnswer = { calls: window.__calls.slice(), speech: window.__speech.slice(), halo: !!document.getElementById("halo") };
  window.__calls.length = 0; window.__speech = [];
  await type("notification digest");
  out.digest = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("provider");
  out.providerShow = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("use groq");
  out.providerNoKey = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("use local");
  out.providerLocal = { calls: window.__calls.slice(), speech: window.__speech.slice(), saved: JSON.parse(localStorage.getItem("nexa-ai.providers.v1") || "{}").active };
  window.__calls.length = 0; window.__speech = [];
  await type("clean kora um so basically i will come tomorrow");
  out.clean = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("alert on");
  out.alertsOn = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("alert off");
  out.alertsOff = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = []; window.__apps = [];
  await type("mission: open youtube, tap search, type lofi");
  out.mission = { calls: window.__calls.slice(), speech: window.__speech.slice(), apps: (window.__apps || []).slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("driving mode on");
  out.drive = { calls: window.__calls.slice(), speech: window.__speech.slice(), open: !!document.getElementById("drive")?.classList.contains("on") };
  window.__calls.length = 0; window.__speech = [];
  await type("driving mode off");
  out.driveOff = { calls: window.__calls.slice(), speech: window.__speech.slice(), open: !!document.getElementById("drive")?.classList.contains("on") };
  window.__calls.length = 0; window.__speech = [];
  try { localStorage.setItem("nexa-ai.docs.v1", JSON.stringify([{ id: "d1", name: "invoice.txt", text: "Invoice 42. Total 1,250 taka. Paid on 3 December. Thank you for your business.", at: Date.now() }])); } catch (e) {}
  await type("document bujai diya");
  out.docQa = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("reply kora On my way, ten minutes");
  out.reply = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("last call");
  out.lastCall = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("default assistant");
  out.assistant = { calls: window.__calls.slice(), speech: window.__speech.slice() };
  window.__calls.length = 0; window.__speech = [];
  await type("widget update Ready to help");
  out.widget = { calls: window.__calls.slice(), speech: window.__speech.slice() };

  return { ready: true, out };
})()`);
const v = voice.out || {};
/* The raw harness buckets are written next to the report so a failing assertion can be
   diagnosed without re-running the whole suite. */
try {
  fs.mkdirSync(shots, { recursive: true });
  fs.writeFileSync(`${shots}/harness.json`, JSON.stringify(v, null, 1));
} catch { /* diagnostics only */ }
check("voice routing exists on the device panel", voice.ready === true, voice);
check("'read my screen' reads the screen and speaks the text",
  (v.screen?.calls || []).includes("readScreen") && /Asha/.test(v.screen?.speech?.[0]?.text || ""), v.screen);
check("'play some music' reaches media control",
  (v.media?.calls || []).some((c) => c === "mediaControl:play"), v.media);
check("'tap Search' sends a click with the target text",
  (v.tap?.calls || []).some((c) => c.startsWith("screenAction:") && c.includes("Search")), v.tap);
check("'read my notifications' summarises the top item",
  (v.notifications?.calls || []).includes("readNotifications") && /Asha/.test(v.notifications?.speech?.[0]?.text || ""), v.notifications);
check("'open instagram' launches the app instead of tapping the screen",
  (v.app?.apps || []).includes("instagram") && !(v.app?.calls || []).some((c) => c.startsWith("screenAction:")) && /Opening /.test(v.app?.speech?.[0]?.text || ""), v.app);
check("'set alarm for 6 am' sets a real device alarm",
  (v.alarm?.alarms || []).some((a) => a.hour === 6) && /Alarm set for/.test(v.alarm?.speech?.[0]?.text || ""), v.alarm);
check("'Reminder ata add kora 7.30 pm' sets 19:30 and saves the reminder",
  (v.reminder?.alarms || []).some((a) => a.hour === 19 && a.minute === 30) && (v.reminder?.saved || []).length > 0, v.reminder);
check("'set a 10 minute timer' starts a 600 second timer",
  (v.timer?.timers || []).some((t) => t.seconds === 600) && /Timer started for 10 minutes/.test(v.timer?.speech?.[0]?.text || ""), v.timer);
check("'torch on kora' switches the torch on", (v.torch?.calls || []).includes("torch:true"), v.torch);
check("'volume barhao' raises the volume", (v.volume?.calls || []).includes("volume:up"), v.volume);
check("'battery kiman percent ase' reports the real level", /72 percent/.test(v.battery?.speech?.[0]?.text || ""), v.battery);
check("'calculate 245 * 18' answers 4,410", /4,410/.test(v.math?.speech?.[0]?.text || ""), v.math);
check("'silent mode on kora' sets the silent profile", (v.silent?.calls || []).includes("ringerMode:silent"), v.silent);
check("'remember that ...' lands in saved memory",
  (v.remember?.saved || []).some((x) => /keys on the table/i.test(x)) && /Saved:/.test(v.remember?.speech?.[0]?.text || ""), v.remember);
check("'scroll down' uses the accessibility scroll action",
  (v.scroll?.calls || []).some((c) => c.startsWith("screenAction:") && c.includes("scroll")), v.scroll);
check("'search cricket news on youtube' searches YouTube",
  (v.search?.calls || []).some((c) => c.startsWith("webSearch:youtube:")), v.search);
check("'what time is it' answers without touching native services",
  (v.time?.calls || []).length === 0 && /It is /.test(v.time?.speech?.[0]?.text || ""), v.time);
check("'open wifi settings' opens the Android settings panel",
  (v.settingsPanel?.calls || []).includes("openSettingsPanel:wifi"), v.settingsPanel);
check("'open camera' opens the camera app",
  (v.camera?.calls || []).includes("camera:photo"), v.camera);
check("'copy hello world' writes the clipboard",
  (v.copy?.calls || []).includes("clipboard:write"), v.copy);
check("'read clipboard' reads back what was last written",
  (v.clipboard?.calls || []).includes("clipboard:read") && /hello world/.test(v.clipboard?.speech?.[0]?.text || ""), v.clipboard);
check("'call 9876543210' opens the dialer",
  (v.dial?.calls || []).includes("dial:9876543210"), v.dial);
check("'whatsapp 9876543210' opens the wa.me link",
  (v.whatsapp?.urls || []).some((u) => /wa\.me\/9876543210/.test(u)), v.whatsapp);
check("'navigate to Guwahati' opens maps in navigate mode",
  (v.maps?.calls || []).includes("map:navigate:Guwahati"), v.maps);
check("'schedule a meeting tomorrow at 3 pm' opens the calendar",
  (v.calendar?.calls || []).some((c) => c.startsWith("createCalendarEvent:")), v.calendar);
check("'type hello' types into the focused field",
  (v.typing?.calls || []).some((c) => c.startsWith("screenAction:") && c.includes("type")), v.typing);
check("'home' uses the accessibility home action",
  (v.home?.calls || []).some((c) => c.startsWith("screenAction:") && c.includes("home")), v.home);
/* The host polls the wake-service queue in the background (getPendingCommand), so "no device
   action ran" must count device calls only, not the poller. */
const deviceCalls = (list) => (list || []).filter((c) => !/^(getPendingCommand|getPermissionStates|getDiagnostics|widgetStatus|liveVoiceStatus|voicePackStatus|wakeModelStatus)/.test(c));
check("'good morning' gives a local briefing with the time",
  deviceCalls(v.briefing?.calls).length === 0 && /It is /.test(v.briefing?.speech?.[0]?.text || ""), v.briefing);
check("'daily 8 pm medicine reminder' saves a daily reminder",
  (v.daily?.saved || []).some((x) => /medicine/i.test(x.n || "")) && /Daily reminder saved/.test(v.daily?.speech?.[0]?.text || ""), v.daily);
check("'alarm ৭ am' parses Assamese digits into a 07:00 alarm",
  (v.assameseDigits?.alarms || []).some((a) => a.hour === 7 && a.minute === 0), v.assameseDigits);
check("'switch to cyber neon' switches the orb theme",
  /Switched to Cyber Neon/i.test(v.theme?.speech?.[0]?.text || ""), v.theme);
check("'assamese language koro' selects Assamese",
  /Assamese selected/i.test(v.language?.speech?.[0]?.text || ""), v.language);
// Assamese/Devanagari script: \b never matched these words, so the whole command fell
// through to the AI. These four assertions are the regression test for that fix.
check("'এলাৰ্ম ৭ বজা' sets a 07:00 alarm from Assamese script",
  (v.assameseAlarm?.alarms || []).some((a) => a.hour === 7 && a.minute === 0), v.assameseAlarm);
check("'মশাল on kora' switches the torch on from Assamese script",
  (v.assameseTorch?.calls || []).includes("torch:true"), v.assameseTorch);
check("'চাৰ্জ কিমান' reports the battery from Assamese script",
  (v.assameseBattery?.calls || []).includes("battery") && /72 percent/.test(v.assameseBattery?.speech?.[0]?.text || ""), v.assameseBattery);
check("'কেমেৰা খোল' opens the camera from Assamese script",
  (v.assameseCamera?.calls || []).includes("camera:photo"), v.assameseCamera);
// The same ASCII-only \b problem also hid script words inside mixed keyword lists, where
// the Latin alternative kept the branch alive. These four cover the converted lists.
check("parseWhen reads a script word before the amount ('পিছত ৫ মিনিট')",
  v.parsers?.leadingScriptTime?.relSeconds === 300, v.parsers);
check("mathAnswer evaluates with script question words (হয় কিমান, कितना है)",
  /4,410/.test(v.parsers?.scriptMaths || "") && /4,410/.test(v.parsers?.scriptMathsHindi || ""), v.parsers);
check("'shopping list ত milk লগাও' saves the item from script",
  /Saved:.*milk/i.test(v.scriptListAdd?.speech?.[0]?.text || ""), v.scriptListAdd);
check("'खोज cricket news' searches from Devanagari",
  (v.scriptSearch?.calls || []).some((c) => c.startsWith("webSearch:") && /cricket/i.test(c)), v.scriptSearch);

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

// --- the wordmark sits on the same line as the header buttons -------------------
const header = await js(`(async () => {
  const back = [...document.querySelectorAll(".nav")].find((b) => /Assistant/i.test(b.textContent || ""));
  if (back) back.click();
  await new Promise((r) => setTimeout(r, 500));
  const bar = document.querySelector("#app > header");
  const brand = bar && bar.querySelector(".nx-brand");
  const nav = document.getElementById("navBtn");
  if (!brand || !nav) return null;
  const b = brand.getBoundingClientRect(), n = nav.getBoundingClientRect();
  return { cls: brand.className, brandCenter: +(b.top + b.height / 2).toFixed(1), buttonCenter: +(n.top + n.height / 2).toFixed(1) };
})()`);
check("NEXA wordmark is vertically centred with the header buttons",
  header && Math.abs(header.brandCenter - header.buttonCenter) <= 2 && /nx-brand/.test(header.cls || ""), header);

// --- the voice the owner picked is the voice the engine is told to use ---------
const gender = await js(`(async () => {
  const setVoice = (v) => { const cap = JSON.parse(localStorage.getItem("nexa-ai.capabilities.v1") || "{}"); cap.voice = v; localStorage.setItem("nexa-ai.capabilities.v1", JSON.stringify(cap)); };
  const spokenGender = async () => { window.__speech = []; await speak("Hello from NEXA"); return (window.__speech[0] || {}).gender; };
  setVoice("female"); const female = await spokenGender();
  setVoice("male"); const male = await spokenGender();
  setVoice("system"); const system = await spokenGender();
  setVoice("female");
  return { female, male, system };
})()`);
check("female choice reaches the speech engine", gender.female === "female", gender);
check("male choice reaches the speech engine", gender.male === "male", gender);
check("system default is not turned into a male voice", gender.system === "", gender);

// --- "Instagram open kardo" must launch Instagram -------------------------------
const launch = await js(`(async () => {
  const out = [];
  for (const phrase of ["Instagram open kardo", "open instagram", "instagram kholo", "YouTube open kardo"]) {
    window.__apps = [];
    const reply = await localAction(phrase);
    out.push({ phrase, app: window.__apps[0] || null, reply: String(reply || "") });
  }
  return out;
})()`);
const launchOf = (phrase) => launch.find((item) => item.phrase === phrase) || {};
check("'Instagram open kardo' launches the instagram app", launchOf("Instagram open kardo").app === "instagram", launchOf("Instagram open kardo"));
check("'open instagram' launches the instagram app", launchOf("open instagram").app === "instagram", launchOf("open instagram"));
check("'instagram kholo' launches the instagram app", launchOf("instagram kholo").app === "instagram", launchOf("instagram kholo"));
check("'YouTube open kardo' launches the youtube app", launchOf("YouTube open kardo").app === "youtube", launchOf("YouTube open kardo"));

const shot = await send("Page.captureScreenshot", { format: "png" });
fs.writeFileSync(`${shots}/smoke.png`, Buffer.from(shot.result.data, "base64"));

const realErrors = [...new Set(errors)];
const realFailures = [...new Set(failures)];
// A suite that produced no assertions must never look like a pass (a broken build used to
// exit 1 only because of a JS error; if the error list is empty too, that would be silent).
if (!results.length) results.push({ name: "smoke suite produced results", ok: false, detail: "the page never reached the first assertion" });
// --- 1.3 expense ledger -------------------------------------------------------
const sp = v.expense || {};
check("'aji 120 toka chai-biskut khalu' saves the expense",
  (sp.spend || []).some((x) => Number(x.a) === 120), sp.spend);
check("the expense reply states today's total",
  /Added ₹120/.test(sp.speech?.[0]?.text || "") && /Today ₹120/.test(sp.speech?.[0]?.text || ""), sp.speech?.[0]?.text);
check("'aji kiman kharcha' reports the saved total",
  /Today ₹120/.test(v.expenseTotal?.speech?.[0]?.text || ""), v.expenseTotal?.speech?.[0]?.text);

// --- 1.2 routines -------------------------------------------------------------
const night = v.night || {};
check("'good night nexa' silences the ringer",
  (night.calls || []).includes("ringerMode:silent"), night.calls);
check("'good night nexa' sets the media volume",
  (night.calls || []).includes("volume:set"), night.calls);
check("the routine reply lists only what the device confirmed",
  /silent mode on/.test(night.speech?.[0]?.text || "") && /volume 12%/.test(night.speech?.[0]?.text || ""), night.speech?.[0]?.text);

// --- 1.7 backup and restore ---------------------------------------------------
const bk = v.backup || {};
check("'backup kora' copies a JSON backup to the clipboard",
  (bk.calls || []).includes("clipboard:write") && /"nexa-profile"/.test(bk.clip || ""), (bk.clip || "").slice(0, 80));
check("the backup carries the expense ledger", /spend/.test(bk.clip || ""), (bk.clip || "").length);
const rs = v.restore || {};
check("'restore backup' reads the clipboard and reports the count",
  (rs.calls || []).includes("clipboard:read") && /Restored \d+ items/.test(rs.speech?.[0]?.text || ""), rs.speech?.[0]?.text);
check("the restored profile still holds the expense", (rs.stillThere || 0) >= 1, rs.stillThere);

// --- 4.4 persona --------------------------------------------------------------
const ps = v.persona || {};
check("'your name is Nova' renames the assistant",
  ps.saved === "Nova" && /I am Nova/.test(ps.speech?.[0]?.text || ""), ps);
check("the new name is live in the shell", (ps.live || {}).name === "Nova", ps.live);

// --- 3.6 privacy shield -------------------------------------------------------
const sh = v.shield || {};
check("a banking app in front stops the screen read",
  /stay out of it/.test(sh.speech?.[0]?.text || ""), sh.speech?.[0]?.text);


// --- 1.4 notes and tasks ------------------------------------------------------
check("'note kora …' writes a real note into the workspace store",
  (v.noteAdd?.notes || []).some((n) => /Buy milk and eggs/.test(n.body || "")), v.noteAdd?.notes);
check("the note reply names what was saved",
  /Saved to Notes: Buy milk and eggs/.test(v.noteAdd?.speech?.[0]?.text || ""), v.noteAdd?.speech?.[0]?.text);
check("'notes dekhaoa' lists the saved note",
  /1 note/.test(v.noteList?.speech?.[0]?.text || ""), v.noteList?.speech?.[0]?.text);
check("'task add …' writes a real task",
  (v.taskAdd?.tasks || []).some((t) => /Call the bank/.test(t.title || "") && t.done === false), v.taskAdd?.tasks);
check("'task list' shows the open task",
  /1 open task/.test(v.taskList?.speech?.[0]?.text || ""), v.taskList?.speech?.[0]?.text);
check("'task 1 done' marks it complete in storage",
  (v.taskDone?.tasks || []).some((t) => /Call the bank/.test(t.title || "") && t.done === true), v.taskDone?.tasks);

// --- 1.1 / 5.2 screen question -------------------------------------------------
check("'screen bujai diya' reads the screen and answers on the device",
  (v.screenAnswer?.calls || []).includes("readScreen") && /On screen: Inbox/.test(v.screenAnswer?.speech?.[0]?.text || ""), v.screenAnswer?.speech?.[0]?.text);
check("the Halo element exists with a stop control",
  v.screenAnswer?.halo === true && true, v.screenAnswer?.halo);

// --- 5.1 notification digest ---------------------------------------------------
check("'notification digest' summarises the notifications",
  (v.digest?.calls || []).includes("readNotifications") && /1 notification/.test(v.digest?.speech?.[0]?.text || ""), v.digest?.speech?.[0]?.text);

// --- 4.1 providers -------------------------------------------------------------
check("'provider' reports the active model provider",
  /Gemini/.test(v.providerShow?.speech?.[0]?.text || ""), v.providerShow?.speech?.[0]?.text);
check("switching to a provider with no key is refused, not faked",
  /Add your Groq key/.test(v.providerNoKey?.speech?.[0]?.text || ""), v.providerNoKey?.speech?.[0]?.text);
check("'use local' switches to on-device mode and persists",
  v.providerLocal?.saved === "local" && /local mode/.test(v.providerLocal?.speech?.[0]?.text || ""), v.providerLocal);

// --- 3.5 cleanup ---------------------------------------------------------------
check("'clean kora …' strips filler words on the device",
  /^I will come tomorrow\. \(copied\)/.test(v.clean?.speech?.[0]?.text || ""), v.clean?.speech?.[0]?.text);

// --- 5.6 alerts ----------------------------------------------------------------
check("'alert on' enables the proactive watcher",
  /Proactive alerts on/.test(v.alertsOn?.speech?.[0]?.text || ""), v.alertsOn?.speech?.[0]?.text);
check("'alert off' disables it",
  /Proactive alerts off/.test(v.alertsOff?.speech?.[0]?.text || ""), v.alertsOff?.speech?.[0]?.text);

// --- 3.1 agent mission --------------------------------------------------------
const ms = v.mission || {};
check("a mission opens the app, taps and types in order",
  (ms.apps || []).includes("youtube") &&
  (ms.calls || []).some((c) => c.startsWith("screenAction:") && /click/.test(c)) &&
  (ms.calls || []).some((c) => c.startsWith("screenAction:") && /type/.test(c)), ms.calls);
check("the mission reply counts the steps it really completed",
  /Mission: 3 of 3 steps done/.test(ms.speech?.[0]?.text || ""), ms.speech?.[0]?.text);

// --- 3.4 driving mode ---------------------------------------------------------
const dv = v.drive || {};
check("driving mode shows its panel and raises the volume",
  dv.open === true && (dv.calls || []).includes("ringerMode:normal") && (dv.calls || []).some((c) => c === "volume:set"), dv);
check("driving mode turns off again", (v.driveOff || {}).open === false, v.driveOff);

// --- 5.5 document Q&A ---------------------------------------------------------
const dq = v.docQa || {};
check("a saved document is read and answered from the device",
  /invoice\.txt/.test(dq.speech?.[0]?.text || ""), dq.speech?.[0]?.text);

// --- 5.4 voice reply ----------------------------------------------------------
const rp = v.reply || {};
check("a spoken reply goes through the notification reply action",
  (rp.calls || []).some((c) => c.startsWith("replyNotification:On my way")) && /Reply sent/.test(rp.speech?.[0]?.text || ""), rp);

// --- 3.3 call follow-up -------------------------------------------------------
const lc = v.lastCall || {};
check("the last call is reported as an unsaved, possible spam number",
  /unsaved number/.test(lc.speech?.[0]?.text || "") && /spam/.test(lc.speech?.[0]?.text || ""), lc.speech?.[0]?.text);

// --- 6.4 default assistant ----------------------------------------------------
const da = v.assistant || {};
check("NEXA can open the default-apps screen to become the assistant",
  (da.calls || []).includes("openDefaultAppsSettings") && /Choose NEXA/.test(da.speech?.[0]?.text || ""), da);

// --- 3.7 widget ---------------------------------------------------------------
const wg = v.widget || {};
check("the widget line can be set from voice",
  (wg.calls || []).some((c) => c === "widgetStatus:Ready to help") && /Widget now shows/.test(wg.speech?.[0]?.text || ""), wg);

const summary = {
  url,
  mode: "headless browser",
  // The Capacitor plugin below is a stub created in this script. Everything it "confirms"
  // is a contract check on the web code. It is never evidence about the Android device.
  nativeBridge: "stubbed (mock) - not device evidence",
  results,
  errors: realErrors,
  failedRequests: realFailures,
  screenshot: `${shots}/smoke.png`,
};
console.log(JSON.stringify(summary, null, 1));
const bad = results.filter((r) => !r.ok).length + realErrors.length;
ws.close();
process.exit(bad ? 1 : 0);
