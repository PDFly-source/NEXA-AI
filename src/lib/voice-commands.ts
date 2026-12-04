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
