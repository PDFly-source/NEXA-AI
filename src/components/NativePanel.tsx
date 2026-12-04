import { useCallback, useEffect, useState } from "react";
import { runVoiceCommand, readVoiceLanguage, writeVoiceLanguage, VOICE_LANGUAGES, takePendingCommand } from "../lib/voice-commands";

/**
 * Native capabilities panel.
 *
 * This is the honest surface for the Android services: every button calls the real
 * service and shows what the device actually answered. In a browser it says so instead
 * of pretending.
 */

type Bridge = Record<string, (args?: Record<string, unknown>) => Promise<Record<string, unknown>>>;

function bridge(): Bridge | null {
  try {
    const capacitor = (window as unknown as { Capacitor?: { Plugins?: { NexaNative?: Bridge } } }).Capacitor;
    if (capacitor?.Plugins?.NexaNative) return capacitor.Plugins.NexaNative;
    const fallback = (window as unknown as { NexaNative?: Bridge }).NexaNative;
    return fallback ?? null;
  } catch {
    return null;
  }
}

type State = Record<string, unknown>;

const card: React.CSSProperties = {
  background: "#0b0d17",
  border: "1px solid #1d2033",
  borderRadius: 16,
  padding: "16px 18px",
  marginBottom: 14,
};
const rowStyle: React.CSSProperties = { display: "flex", gap: 8, flexWrap: "wrap", marginTop: 10 };
const button: React.CSSProperties = {
  padding: "9px 15px",
  borderRadius: 999,
  border: "1px solid #2a2d44",
  background: "#131629",
  color: "#e6e7f2",
  font: "600 13px system-ui,sans-serif",
  cursor: "pointer",
};
const input: React.CSSProperties = {
  flex: "1 1 140px",
  minWidth: 120,
  padding: "9px 12px",
  borderRadius: 10,
  border: "1px solid #2a2d44",
  background: "#080a14",
  color: "#e6e7f2",
  font: "400 13px system-ui,sans-serif",
};
const h3: React.CSSProperties = { margin: "0 0 4px", fontSize: 15, fontWeight: 600 };
const small: React.CSSProperties = { margin: 0, color: "#8b8b9b", fontSize: 12.5, lineHeight: 1.6 };

export default function NativePanel() {
  const [states, setStates] = useState<State>({});
  const [output, setOutput] = useState("Nothing run yet.");
  const [tapQuery, setTapQuery] = useState("");
  const [typeValue, setTypeValue] = useState("");
  const [speech, setSpeech] = useState("Hello from NEXA.");
  const [voiceLang, setVoiceLang] = useState(readVoiceLanguage());
  const [command, setCommand] = useState("read my screen");
  const [outcome, setOutcome] = useState("");
  const native = Boolean(bridge());

  const call = useCallback(async (method: string, args: Record<string, unknown> = {}) => {
    const api = bridge();
    if (!api || typeof api[method] !== "function") {
      setOutput(`${method}: this needs the NEXA Android app. The browser cannot do it.`);
      return null;
    }
    try {
      const result = await api[method](args);
      setOutput(`${method}\n${JSON.stringify(result, null, 2)}`);
      return result;
    } catch (error) {
      setOutput(`${method} failed\n${error instanceof Error ? error.message : String(error)}`);
      return null;
    }
  }, []);

  const refresh = useCallback(async () => {
    const api = bridge();
    if (!api) return;
    try {
      const result = await api.getPermissionStates();
      setStates(result ?? {});
    } catch {
      /* the panel just shows nothing */
    }
  }, []);

  useEffect(() => {
    refresh();
    const onVisible = () => { if (document.visibilityState === "visible") refresh(); };
    document.addEventListener("visibilitychange", onVisible);
    return () => document.removeEventListener("visibilitychange", onVisible);
  }, [refresh]);

  const yes = (key: string) => (states[key] ? "on" : "off");
  const badge = (key: string, label: string) => (
    <span
      style={{
        display: "inline-flex",
        alignItems: "center",
        gap: 6,
        padding: "5px 11px",
        borderRadius: 999,
        fontSize: 12,
        fontWeight: 600,
        background: states[key] ? "rgba(34,211,238,0.12)" : "rgba(255,255,255,0.05)",
        color: states[key] ? "#67e8f9" : "#8b8b9b",
        border: `1px solid ${states[key] ? "rgba(34,211,238,0.35)" : "#242741"}`,
      }}
    >
      {label}: {yes(key)}
    </span>
  );

  return (
    <section style={{ padding: "22px 20px 120px", maxWidth: 860, margin: "0 auto", color: "#f3f3f8" }}>
      <div style={{ marginBottom: 18 }}>
        <div style={{ fontSize: 11, letterSpacing: 2, color: "#7c8aa5", fontWeight: 700 }}>ON THIS DEVICE</div>
        <h1 style={{ margin: "6px 0 6px", fontSize: 26 }}>
          Native <em style={{ color: "#a855f7", fontStyle: "normal" }}>capabilities.</em>
        </h1>
        <p style={small}>
          Everything below runs on your phone. Nothing is uploaded, no audio leaves the device, and each answer
          comes from the real Android service rather than a mock.
        </p>
        {!native && (
          <p style={{ ...small, marginTop: 10, color: "#fbbf24" }}>
            Browser preview: these buttons only work inside the NEXA Android app.
          </p>
        )}
      </div>

      <div style={{ ...card, display: "flex", gap: 8, flexWrap: "wrap" }}>
        {badge("accessibilityService", "Screen service")}
        {badge("listenerService", "Notifications")}
        {badge("overlay", "Overlay")}
        {badge("microphone", "Microphone")}
        {badge("wakeService", "Hey NEXA")}
        {badge("callScreening", "Call screening")}
        <button style={button} onClick={refresh}>Refresh</button>
        <button style={button} onClick={() => call("getDiagnostics")}>Diagnostics</button>
      </div>

      <div style={card}>
        <h3 style={h3}>Screen reading</h3>
        <p style={small}>Reads the visible text of the current app. Banking, payment, password and keyboard screens are refused.</p>
        <div style={rowStyle}>
          <button style={button} onClick={() => call("readScreen")}>Read my screen</button>
        </div>
      </div>

      <div style={card}>
        <h3 style={h3}>Screen control</h3>
        <p style={small}>Taps, types and scrolls in the app in front of you. Only while you are watching.</p>
        <div style={rowStyle}>
          <input style={input} value={tapQuery} onChange={(event) => setTapQuery(event.target.value)} placeholder="Tap element with text…" />
          <button style={button} onClick={() => call("screenAction", { action: "click", text: tapQuery })}>Tap</button>
        </div>
        <div style={rowStyle}>
          <input style={input} value={typeValue} onChange={(event) => setTypeValue(event.target.value)} placeholder="Text to type into the focused field" />
          <button style={button} onClick={() => call("screenAction", { action: "type", text: typeValue })}>Type</button>
        </div>
        <div style={rowStyle}>
          <button style={button} onClick={() => call("screenAction", { action: "scroll", direction: "down" })}>Scroll down</button>
          <button style={button} onClick={() => call("screenAction", { action: "scroll", direction: "up" })}>Scroll up</button>
          <button style={button} onClick={() => call("screenAction", { action: "back" })}>Back</button>
        </div>
      </div>

      <div style={card}>
        <h3 style={h3}>Notifications and media</h3>
        <p style={small}>Recent notifications without one-time codes, plus play/pause/skip on the active player.</p>
        <div style={rowStyle}>
          <button style={button} onClick={() => call("readNotifications", { limit: 15 })}>Read notifications</button>
          <button style={button} onClick={() => call("mediaControl", { action: "play" })}>Play</button>
          <button style={button} onClick={() => call("mediaControl", { action: "pause" })}>Pause</button>
          <button style={button} onClick={() => call("mediaControl", { action: "next" })}>Next</button>
          <button style={button} onClick={() => call("mediaControl", { action: "previous" })}>Previous</button>
        </div>
      </div>

      <div style={card}>
        <h3 style={h3}>Voice</h3>
        <p style={small}>Android text to speech, and the on-device “Hey NEXA” listener with its floating bubble.</p>
        <div style={rowStyle}>
          <input style={input} value={speech} onChange={(event) => setSpeech(event.target.value)} placeholder="Text to speak" />
          <button style={button} onClick={() => call("speak", { text: speech, lang: "en-IN" })}>Speak</button>
          <button style={button} onClick={() => call("stopSpeaking")}>Stop</button>
        </div>
        <div style={rowStyle}>
          <button style={button} onClick={() => call("requestMicrophone")}>Allow microphone</button>
          <button style={button} onClick={() => call("startWakeService")}>Start Hey NEXA</button>
          <button style={button} onClick={() => call("stopWakeService")}>Stop Hey NEXA</button>
        </div>
      </div>

      <div style={card}>
        <h3 style={h3}>Call assistant</h3>
        <p style={small}>Announces who is calling. It never blocks a call and never records one.</p>
        <div style={rowStyle}>
          <button style={button} onClick={() => call("requestCallScreeningRole")}>Enable call announcement</button>
          <button style={button} onClick={() => call("openNotificationSettings")}>Open notification access</button>
        </div>
      </div>

      <div style={card}>
        <h3 style={h3}>Voice commands</h3>
        <p style={small}>
          The same routing the phone uses after “Hey NEXA”. One language choice drives the recogniser and the
          spoken reply.
        </p>
        <div style={rowStyle}>
          <select
            style={{ ...input, flex: "0 1 170px" }}
            value={voiceLang}
            onChange={(event) => {
              setVoiceLang(event.target.value);
              writeVoiceLanguage(event.target.value);
            }}
          >
            {VOICE_LANGUAGES.map((language) => (
              <option key={language.id} value={language.id}>{language.label}</option>
            ))}
          </select>
          <input style={input} value={command} onChange={(event) => setCommand(event.target.value)} placeholder="Say a command, e.g. read my screen" />
          <button
            style={button}
            onClick={async () => {
              const result = await runVoiceCommand(command, voiceLang);
              setOutcome(`${result.intent} · ${result.ok ? "done" : "not done"}\n${result.reply}`);
            }}
          >
            Run
          </button>
        </div>
        <div style={{ ...rowStyle, marginTop: 10 }}>
          {[
            "Set alarm for 6 am",
            "Remind me at 7:30 pm",
            "10 minute timer",
            "Torch on",
            "Battery",
            "Calculate 245 * 18",
            "Silent mode",
            "Read my screen",
            "Daily 8 pm medicine reminder",
            "Navigate to Guwahati",
          ].map((example) => (
            <button
              key={example}
              style={{ ...button, padding: "7px 12px", fontSize: 12, fontWeight: 500 }}
              onClick={() => setCommand(example)}
            >
              {example}
            </button>
          ))}
        </div>
        <div style={rowStyle}>
          <button
            style={button}
            onClick={async () => {
              const pending = await takePendingCommand();
              setOutcome(pending ? `captured: ${pending.text}` : "No captured command waiting.");
            }}
          >
            Check captured command
          </button>
        </div>
        {outcome && (
          <p style={{ ...small, marginTop: 10, color: "#67e8f9", whiteSpace: "pre-wrap" }}>{outcome}</p>
        )}
      </div>

      <div style={card}>
        <h3 style={h3}>Result</h3>
        <pre
          style={{
            margin: "8px 0 0",
            padding: 12,
            borderRadius: 12,
            background: "#06070f",
            border: "1px solid #1b1e30",
            color: "#cfd0e0",
            font: "400 12px/1.65 ui-monospace,SFMono-Regular,Menlo,monospace",
            whiteSpace: "pre-wrap",
            wordBreak: "break-word",
            maxHeight: 320,
            overflow: "auto",
          }}
        >
          {output}
        </pre>
      </div>
    </section>
  );
}
