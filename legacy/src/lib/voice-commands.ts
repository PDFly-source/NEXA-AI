/**
 * Voice command routing.
 *
 * The "Hey NEXA" service hands a transcript to the app; this module decides what the
 * phone should actually do with it and returns the sentence NEXA speaks back. Every
 * branch calls a real native method, so an unsupported phone reports that instead of
 * pretending. Pure routing (no React) so it can be exercised in the smoke harness.
 */

export type NativeBridge = Record<string, (args?: Record<string, unknown>) => Promise<Record<string, unknown>>>;

export function nativeBridge(): NativeBridge | null {
  try {
    const capacitor = (window as unknown as { Capacitor?: { Plugins?: { NexaNative?: NativeBridge } } }).Capacitor;
    if (capacitor?.Plugins?.NexaNative) return capacitor.Plugins.NexaNative;
    const fallback = (window as unknown as { NexaNative?: NativeBridge }).NexaNative;
    return fallback ?? null;
  } catch {
    return null;
  }
}

export type VoiceOutcome = { intent: string; reply: string; ok: boolean; data?: unknown };

export const VOICE_LANGUAGES = [
  { id: "en-IN", label: "English (India)" },
  { id: "hi-IN", label: "हिन्दी" },
  { id: "as-IN", label: "অসমীয়া" },
];

const LANG_KEY = "nexa.voice-lang";

export function readVoiceLanguage(): string {
  try {
    return localStorage.getItem(LANG_KEY) || "en-IN";
  } catch {
    return "en-IN";
  }
}

export function writeVoiceLanguage(lang: string): void {
  try {
    localStorage.setItem(LANG_KEY, lang);
  } catch {
    /* storage can be unavailable; the choice still applies to this session */
  }
  const bridge = nativeBridge();
  try {
    bridge?.setVoiceLanguage?.({ lang });
  } catch {
    /* older builds have no such method */
  }
}

/* ===== one voice preference, shared with the embedded NEXA shell =====
   The shell and the workspace page both read nexa-ai.capabilities.v1, so the voice the
   owner picks in either place is the voice the phone actually uses. */
const CAP_KEY = "nexa-ai.capabilities.v1";
export type VoiceGender = "" | "male" | "female";

/** "" means "use the device voice" - it must never quietly become a male voice. */
export function normaliseGender(value: unknown): VoiceGender {
  const text = String(value ?? "").trim().toLowerCase();
  if (!text || ["system", "default", "auto", "device", "none"].includes(text)) return "";
  if (text.startsWith("fem") || text.includes("female") || text.includes("woman") || text.includes("girl")) return "female";
  if (text.startsWith("male") || text.includes("male") || text.includes("man") || text.includes("boy")) return "male";
  return "";
}

export function readVoicePreferences(): { gender: VoiceGender; lang: string } {
  let gender: VoiceGender = "";
  let lang = "";
  try {
    const raw = localStorage.getItem(CAP_KEY);
    const parsed = raw ? JSON.parse(raw) : {};
    gender = normaliseGender(parsed?.voice);
    if (typeof parsed?.language === "string") lang = parsed.language;
  } catch {
    /* storage can be unavailable; fall back to the shell language */
  }
  if (lang === "en-IN-hinglish") lang = "en-IN";
  return { gender, lang: lang || readVoiceLanguage() };
}

const FEMALE_VOICE = /female|woman|girl|#f|_f_|sfg|zira|samantha|aria|priya|neerja|swara|kalpana|veena|heera|hazel|susan|karen|tessa|fiona|moira/i;
const MALE_VOICE = /(^|[^a-z])male|(^|[^a-z])man|#m|_m_|sfm|david|mark|daniel|james|ravi|hemant|prabhat|madhur|rishi|alex|fred|oliver/i;
const looksFemale = (name: string) => FEMALE_VOICE.test(name || "");
const looksMale = (name: string) => !looksFemale(name) && MALE_VOICE.test(name || "");

/** A browser voice that really is the requested gender, or null (the caller then uses pitch). */
export function pickDeviceVoice(gender: VoiceGender, lang: string): SpeechSynthesisVoice | null {
  if (!gender || typeof speechSynthesis === "undefined") return null;
  const voices = speechSynthesis.getVoices();
  if (!voices.length) return null;
  const base = (lang || "en").toLowerCase().slice(0, 2);
  const pool = voices.filter((voice) => voice.lang.toLowerCase().startsWith(base));
  const list = pool.length ? pool : voices.filter((voice) => /^en/i.test(voice.lang));
  return list.find((voice) => (gender === "female" ? looksFemale(voice.name) : looksMale(voice.name))) ?? null;
}

/** Speaks with the phone's own voice when the native bridge exists, else the browser voice. */
export async function speakWithDeviceVoice(text: string, options?: { lang?: string; gender?: VoiceGender }): Promise<void> {
  const prefs = readVoicePreferences();
  const lang = options?.lang ?? prefs.lang;
  const gender = options?.gender ?? prefs.gender;
  const bridge = nativeBridge();
  const native = bridge?.speakWait || bridge?.speak;
  if (native) {
    try {
      await native({ text, lang, gender });
      return;
    } catch {
      /* fall through to the browser voice */
    }
  }
  if (typeof speechSynthesis === "undefined") return;
  await new Promise<void>((resolve) => {
    speechSynthesis.cancel();
    const utterance = new SpeechSynthesisUtterance(text);
    utterance.lang = lang;
    const voice = pickDeviceVoice(gender, lang);
    if (voice) {
      utterance.voice = voice;
      utterance.lang = voice.lang;
      utterance.pitch = 1;
    } else {
      utterance.pitch = gender === "female" ? 1.18 : gender === "male" ? 0.82 : 1;
    }
    utterance.onend = utterance.onerror = () => resolve();
    speechSynthesis.speak(utterance);
  });
}

const normalise = (value: string) =>
  value
    .toLowerCase()
    .replace(/[?!.,;:]/g, " ")
    .replace(/\s+/g, " ")
    .trim();

async function speak(bridge: NativeBridge | null, text: string, lang: string): Promise<void> {
  try {
    await bridge?.speak?.({ text, lang });
  } catch {
    /* speaking is best effort; the text is still returned */
  }
}

function trimForSpeech(text: string, limit = 320): string {
  const flat = text.replace(/\s+/g, " ").trim();
  if (flat.length <= limit) return flat;
  return flat.slice(0, limit).replace(/\s+\S*$/, "") + "…";
}

/* ===== launching apps by name =====
   Command words must never become part of the app name: "Instagram open kardo" used to
   search for an app literally called "instagram open". */
const APP_ALIAS: Record<string, string> = {
  yt: "youtube", ytb: "youtube", wa: "whatsapp", wapp: "whatsapp", insta: "instagram", ig: "instagram",
  fb: "facebook", mail: "gmail", gmaps: "google maps", playstore: "play store", ps: "play store",
  ytmusic: "youtube music", twitter: "x",
};
const APP_WEB: Record<string, string> = {
  youtube: "https://youtube.com", instagram: "https://instagram.com", facebook: "https://facebook.com",
  whatsapp: "https://web.whatsapp.com", x: "https://x.com", telegram: "https://web.telegram.org",
  spotify: "https://open.spotify.com", netflix: "https://netflix.com", gmail: "https://mail.google.com",
  maps: "https://maps.google.com", "google maps": "https://maps.google.com",
  "play store": "https://play.google.com", "youtube music": "https://music.youtube.com",
  snapchat: "https://web.snapchat.com", linkedin: "https://linkedin.com",
};
const OPEN_VERB = "open|launch|start|run|khol|kholo|kholu|khulo|kholi|kardo|kar\\s*do|karo|koro|kore\\s*dao|খোল|খোলো|ওপেন|ओपन|खोलो|चालू";
const OPEN_WORD = new RegExp("(^|\\s)(?:" + OPEN_VERB + ")(\\s|$)", "i");
const LEAD_VERB = new RegExp("^(?:please\\s+|pls\\s+|kindly\\s+|hey\\s+nexa[,\\s]+|nexa[,\\s]+)?(?:" + OPEN_VERB + ")\\s+(?:the\\s+|my\\s+|an?\\s+)?", "i");
const TAIL_VERB = new RegExp("\\s+(?:" + OPEN_VERB + ")(?:\\s+(?:please|now|for\\s+me|na|de|dao))?$", "i");
const APP_FILLER = /^(?:the|a|an|my|app|application|please|now|for me)\s+/i;

export function isOpenCommand(text: string): boolean {
  return OPEN_WORD.test(String(text || ""));
}

/** "Instagram open kardo" -> "instagram". */
export function cleanAppTarget(value: string): string {
  let target = String(value || "").toLowerCase().replace(/[.,!?;:"'`]+/g, " ").replace(/\s+/g, " ").trim();
  for (let i = 0; i < 8; i++) {
    const before = target;
    target = target.replace(LEAD_VERB, "").replace(TAIL_VERB, "").replace(APP_FILLER, "").trim();
    target = target.replace(/\b(app|application)\b/g, "").replace(/\s+/g, " ").trim();
    if (target === before) break;
  }
  return target;
}

async function launchApp(bridge: NativeBridge | null, raw: string): Promise<{ reply: string; ok: boolean; app: string; data?: unknown } | null> {
  const cleaned = cleanAppTarget(raw);
  if (!cleaned) return null;
  if (cleaned.split(" ").length > 3) return null; // a sentence, not an app name
  const app = APP_ALIAS[cleaned] || cleaned;
  const result = await bridge?.openApp?.({ name: app });
  if (result && result.ok === true) {
    return { reply: `Opening ${String(result.app || app)}.`, ok: true, app, data: result };
  }
  const error = String(result?.error ?? "");
  if (error === "no-native") {
    return { reply: "Opening apps works in the NEXA Android app, not in the browser version.", ok: false, app, data: result };
  }
  const web = APP_WEB[app];
  if (web && bridge?.openUrl) {
    try {
      const opened = await bridge.openUrl({ url: web });
      if (opened?.ok === true) {
        return { reply: `The ${app} app is not installed, so I opened ${web.replace(/^https?:\/\//, "")} instead.`, ok: true, app, data: result };
      }
    } catch {
      /* fall through to the honest message */
    }
  }
  if (error === "not-installed") {
    return { reply: `I could not find an app called ${app} on this phone.`, ok: false, app, data: result };
  }
  return { reply: `I could not open ${app} on this phone.`, ok: false, app, data: result };
}

export async function runVoiceCommand(
  raw: string,
  lang: string = readVoiceLanguage(),
  bridge: NativeBridge | null = nativeBridge()
): Promise<VoiceOutcome> {
  const original = (raw || "").trim();
  const text = normalise(original);
  if (!text) {
    const reply = "I did not catch that. Try again.";
    await speak(bridge, reply, lang);
    return { intent: "empty", reply, ok: false };
  }

  const done = async (intent: string, reply: string, ok = true, data?: unknown): Promise<VoiceOutcome> => {
    await speak(bridge, reply, lang);
    return { intent, reply, ok, data };
  };

  // The mounted shell owns the full command router (alarms, timers, torch, calendar,
  // screen control...). Delegate to it so there is exactly one implementation, then
  // speak whatever it returned.
  const shell = (window as unknown as { NexaShell?: { run?: (t: string) => Promise<string | null> } }).NexaShell;
  if (shell && typeof shell.run === "function") {
    try {
      const reply = await shell.run(original);
      if (typeof reply === "string" && reply.trim()) return done("shell", reply, true);
    } catch {
      /* fall through to the local handlers below */
    }
  }

  if (/\b(what|which)\b.*\btime\b|\btime (is it|now)\b|\bcurrent time\b/.test(text)) {
    const now = new Date().toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
    return done("time", `It is ${now}.`);
  }

  if (/notification/.test(text)) {
    const result = await bridge?.readNotifications?.({ limit: 5 });
    if (!result || result.ok !== true) {
      return done("notifications", String(result?.message ?? "Turn on NEXA notification access first."), false, result);
    }
    const items = (result.items as Array<Record<string, string>>) ?? [];
    if (!items.length) return done("notifications", "No notifications right now.", true, result);
    const top = items
      .slice(0, 3)
      .map((item) => `${item.app || "App"}: ${item.title || item.text || ""}`)
      .join(". ");
    return done("notifications", `You have ${items.length} notifications. ${trimForSpeech(top)}`, true, result);
  }

  const mediaMatch = text.match(/\b(play|pause|resume|next|previous|skip|stop)\b/);
  if (mediaMatch && !/\b(screen|notification|music app)\b/.test(text)) {
    const map: Record<string, string> = {
      play: "play",
      resume: "play",
      pause: "pause",
      stop: "pause",
      next: "next",
      skip: "next",
      previous: "previous",
    };
    const action = map[mediaMatch[1]];
    const result = await bridge?.mediaControl?.({ action });
    const ok = result?.ok === true;
    return done("media", ok ? `Sent ${action} to the player.` : String(result?.message ?? "No player is active."), ok, result);
  }

  const scrollMatch = text.match(/scroll (down|up)/);
  if (scrollMatch) {
    const direction = scrollMatch[1];
    const result = await bridge?.screenAction?.({ action: "scroll", direction });
    const ok = result?.ok === true;
    return done("scroll", ok ? `Scrolled ${direction}.` : String(result?.message ?? "This screen does not scroll."), ok, result);
  }

  if (/\b(go|come) back\b|\bpress back\b|\bback button\b/.test(text)) {
    const result = await bridge?.screenAction?.({ action: "back" });
    const ok = result?.ok === true;
    return done("back", ok ? "Went back." : String(result?.message ?? "Could not go back."), ok, result);
  }

  // "open instagram" launches the app; "tap instagram" taps the screen. Launching wins,
  // otherwise every "open <app>" was treated as a screen tap.
  if (isOpenCommand(original)) {
    const launched = await launchApp(bridge, original);
    if (launched) return done("app", launched.reply, launched.ok, launched.data);
  }

  // Targets are read from the original words so the on-screen label keeps its casing.
  const tapMatch = original.match(/^(?:tap|click|press|open)\s+(?:on\s+|the\s+)?(.+?)[\s?!.,]*$/i);
  if (tapMatch) {
    const target = tapMatch[1].trim();
    const result = await bridge?.screenAction?.({ action: "click", text: target });
    const ok = result?.ok === true;
    return done("tap", ok ? `Tapped ${target}.` : `I could not find ${target} on this screen.`, ok, result);
  }

  const typeMatch = original.match(/^(?:type|write|enter)\s+(.+?)[\s?!.,]*$/i);
  if (typeMatch) {
    const value = typeMatch[1].trim();
    const result = await bridge?.screenAction?.({ action: "type", text: value });
    const ok = result?.ok === true;
    return done("type", ok ? "Typed that into the field." : "No field was focused to type into.", ok, result);
  }

  if (/(read|what|tell|describe|summar|see).*(screen|display)|^screen$/.test(text)) {
    const result = await bridge?.readScreen?.();
    /* The native layer refuses banking, payment and password screens. Say that plainly
       instead of telling the owner to switch on a service that is already running. */
    if (result?.blocked === true) {
      return done("screen", "This looks like a banking or password screen, so I stay out of it.", false, result);
    }
    if (!result || result.ok !== true) {
      return done("screen", String(result?.message ?? "Turn on the NEXA screen service first."), false, result);
    }
    const content = String(result.text ?? "").trim();
    if (!content) return done("screen", "This screen has no readable text.", true, result);
    return done("screen", trimForSpeech(content), true, result);
  }

  if (/^(hi|hello|hey|namaste)\b/.test(text) || /\bhow are you\b/.test(text)) {
    return done("greeting", "I am here. Ask me to read the screen, tap something, or control your music.");
  }

  const reply =
    "On this phone I can read the screen, tap, type, scroll, go back, read notifications, control music, and tell the time. Say it as a command.";
  return done("help", reply, false);
}

/** Picks up a command the wake-word service captured while the app was closed. */
export async function takePendingCommand(): Promise<{ text: string; at: number } | null> {
  const bridge = nativeBridge();
  if (!bridge?.getPendingCommand) return null;
  try {
    const result = await bridge.getPendingCommand();
    const text = String(result?.text ?? "").trim();
    if (!text) return null;
    return { text, at: Number(result?.at ?? 0) };
  } catch {
    return null;
  }
}
