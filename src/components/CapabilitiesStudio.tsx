import { useEffect, useRef, useState } from "react";
import { Camera, Check, CircleAlert, Eye, EyeOff, Mic, Monitor, Palette, Phone, ShieldCheck, Smartphone, Volume2, Waves } from "lucide-react";

type Preferences = {
  theme: "dark" | "light" | "system";
  accent: "violet" | "blue" | "mint" | "rose";
  language: "as-IN" | "hi-IN" | "en-IN" | "en-IN-hinglish";
  voice: "male" | "female" | "system";
  customWakeName: string;
  speakReplies: boolean;
  screenReading: boolean;
  screenControl: boolean;
  heyNexa: boolean;
  bubble: boolean;
  callAssistant: boolean;
  notificationAccess: boolean;
};
const KEY = "nexa-ai.capabilities.v1";
const defaults: Preferences = { theme: "dark", accent: "violet", language: "as-IN", voice: "female", customWakeName: "Hey NEXA", speakReplies: false, screenReading: false, screenControl: false, heyNexa: false, bubble: false, callAssistant: false, notificationAccess: false };
function load(): Preferences { try { return { ...defaults, ...JSON.parse(localStorage.getItem(KEY) || "{}") }; } catch { return defaults; } }
function applyTheme(p: Preferences) {
  const root = document.documentElement;
  root.dataset.theme = p.theme;
  root.dataset.accent = p.accent;
}
async function askGemini(apiKey: string, model: string, prompt: string, image?: { mimeType: string; data: string }) {
  const parts: Array<Record<string, unknown>> = [{ text: prompt }];
  if (image) parts.push({ inlineData: { mimeType: image.mimeType, data: image.data } });
  const response = await fetch("https://generativelanguage.googleapis.com/v1beta/models/" + encodeURIComponent(model) + ":generateContent", {
    method: "POST", headers: { "Content-Type": "application/json", "x-goog-api-key": apiKey },
    body: JSON.stringify({ contents: [{ role: "user", parts }], generationConfig: { maxOutputTokens: 1200, temperature: 0.3 } })
  });
  const data = await response.json();
  if (!response.ok) throw new Error(data.error?.message || "Gemini request failed: HTTP " + response.status);
  return (data.candidates?.[0]?.content?.parts || []).map((p: { text?: string }) => p.text || "").join("").trim();
}
export default function CapabilitiesStudio({ apiKey, model }: { apiKey: string; model: string }) {
  const [prefs, setPrefs] = useState<Preferences>(load);
  const [screenText, setScreenText] = useState("");
  const [imagePrompt, setImagePrompt] = useState("Describe this image in Assamese. Explain important details.");
  const [imageResult, setImageResult] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [screenBusy, setScreenBusy] = useState(false);
  const fileRef = useRef<HTMLInputElement>(null);
  useEffect(() => { localStorage.setItem(KEY, JSON.stringify(prefs)); applyTheme(prefs); }, [prefs]);
  function update<K extends keyof Preferences>(key: K, value: Preferences[K]) { setPrefs(p => ({ ...p, [key]: value })); }
  async function analysePhoto(file?: File) {
    if (!file) return;
    if (!apiKey.trim()) { setError("Connect your own Gemini API key in AI connections first."); return; }
    if (!file.type.startsWith("image/")) { setError("Please choose an image file."); return; }
    if (file.size > 8 * 1024 * 1024) { setError("Choose an image smaller than 8 MB."); return; }
    setBusy(true); setError(""); setImageResult("");
    try {
      const data = await new Promise<string>((resolve, reject) => {
        const reader = new FileReader(); reader.onerror = () => reject(new Error("Could not read image."));
        reader.onload = () => resolve(String(reader.result).split(",")[1] || ""); reader.readAsDataURL(file);
      });
      setImageResult(await askGemini(apiKey.trim(), model, imagePrompt, { mimeType: file.type, data }));
    } catch (e) { setError(e instanceof Error ? e.message : "Image analysis failed."); }
    finally { setBusy(false); if (fileRef.current) fileRef.current.value = ""; }
  }
  async function readSharedScreen() {
    if (!apiKey.trim()) { setError("Connect your own Gemini API key first."); return; }
    if (!navigator.mediaDevices?.getDisplayMedia) { setError("Screen sharing is not supported in this browser. Try a supported desktop browser."); return; }
    setScreenBusy(true); setError(""); setScreenText("");
    let stream: MediaStream | undefined;
    try {
      stream = await navigator.mediaDevices.getDisplayMedia({ video: { frameRate: 1 }, audio: false });
      const track = stream.getVideoTracks()[0];
      const video = document.createElement("video"); video.srcObject = stream; video.muted = true;
      await video.play();
      await new Promise(resolve => setTimeout(resolve, 350));
      const canvas = document.createElement("canvas"); canvas.width = video.videoWidth; canvas.height = video.videoHeight;
      canvas.getContext("2d")?.drawImage(video, 0, 0);
      const encoded = canvas.toDataURL("image/jpeg", 0.72).split(",")[1];
      track.stop();
      setScreenText(await askGemini(apiKey.trim(), model, "Describe what is visible on this user-shared screen. Only report visible content. Do not infer hidden information.", { mimeType: "image/jpeg", data: encoded }));
    } catch (e) { setError(e instanceof Error ? e.message : "Screen reading was cancelled or failed."); }
    finally { stream?.getTracks().forEach(track => track.stop()); setScreenBusy(false); }
  }
  function speakTest() {
    if (!("speechSynthesis" in window)) { setError("Speech output is not supported in this browser."); return; }
    const utterance = new SpeechSynthesisUtterance(prefs.language === "as-IN" ? "নমস্কাৰ, মই নেক্সা। আপোনাক কেনেকৈ সহায় কৰিব পাৰোঁ?" : prefs.language === "hi-IN" ? "नमस्ते, मैं नेक्सा हूँ। मैं आपकी कैसे मदद कर सकती हूँ?" : "Hello, I am NEXA. How can I help you?");
    utterance.lang = prefs.language === "en-IN-hinglish" ? "en-IN" : prefs.language;
    const voices = speechSynthesis.getVoices().filter(v => v.lang.toLowerCase().startsWith(utterance.lang.slice(0,2).toLowerCase()));
    const preferred = voices.find(v => prefs.voice === "female" ? /female|woman|zira|samantha|google.*female/i.test(v.name) : /male|man|david|alex|google.*male/i.test(v.name));
    if (preferred) utterance.voice = preferred;
    speechSynthesis.cancel(); speechSynthesis.speak(utterance);
  }
  const nativeItems = [
    { key: "screenControl" as const, title: "Screen control", desc: "Tap, type and scroll in other apps through Android Accessibility Service.", icon: Monitor },
    { key: "heyNexa" as const, title: "Hey NEXA wake word", desc: "Always-on wake-word detection needs a native foreground service and microphone permission.", icon: Waves },
    { key: "bubble" as const, title: "Bubble on wake word", desc: "Floating overlay needs Android display-over-other-apps permission.", icon: Smartphone },
    { key: "callAssistant" as const, title: "Call assistant", desc: "Caller identification and call controls need native phone-role and call permissions.", icon: Phone },
    { key: "notificationAccess" as const, title: "Notification access", desc: "Read notifications and media controls need Android Notification Listener permission.", icon: Volume2 }
  ];
  return <section className="workspace-page capabilities-page">
    <div className="page-heading"><div><div className="eyebrow left">PERSONAL ASSISTANT SETTINGS</div><h1>Make NEXA <em>yours.</em></h1><p>Appearance, voice, screen tools and phone capabilities.</p></div></div>
    <div className="cap-section"><div className="cap-section-title"><Palette/><div><b>Colour & appearance</b><small>Choose how your NEXA workspace looks.</small></div></div>
      <div className="cap-options"><label>Theme<select value={prefs.theme} onChange={e=>update("theme",e.target.value as Preferences["theme"])}><option value="dark">Dark</option><option value="light">Light</option><option value="system">System default</option></select></label><label>Accent colour<select value={prefs.accent} onChange={e=>update("accent",e.target.value as Preferences["accent"])}><option value="violet">Violet</option><option value="blue">Ocean blue</option><option value="mint">Mint</option><option value="rose">Rose</option></select></label></div>
    </div>
    <div className="cap-section"><div className="cap-section-title"><Mic/><div><b>Voice & language</b><small>Assamese, Hindi, English and Hinglish preferences.</small></div></div>
      <div className="cap-options"><label>Spoken language<select value={prefs.language} onChange={e=>update("language",e.target.value as Preferences["language"])}><option value="as-IN">Assamese</option><option value="hi-IN">Hindi</option><option value="en-IN">English (India)</option><option value="en-IN-hinglish">Hinglish</option></select></label><label>Voice<select value={prefs.voice} onChange={e=>update("voice",e.target.value as Preferences["voice"])}><option value="female">Female</option><option value="male">Male</option><option value="system">System default</option></select></label></div>
      <div className="cap-toggle-row"><span><b>Speak NEXA replies</b><small>Read assistant answers aloud using your device voice.</small></span><button className={prefs.speakReplies?"cap-toggle on":"cap-toggle"} role="switch" aria-checked={prefs.speakReplies} onClick={()=>update("speakReplies",!prefs.speakReplies)}><i/></button></div>
      <button className="cap-secondary" onClick={speakTest}><Volume2 size={15}/> Preview voice</button>
      <label className="cap-field">Custom wake phrase<input value={prefs.customWakeName} onChange={e=>update("customWakeName",e.target.value.slice(0,32))} placeholder="Hey NEXA"/></label>
      <p className="cap-note">Wake phrase is saved as a preference only. Background wake-word detection is not active until the Android native service is built and permission is granted.</p>
    </div>
    <div className="cap-section"><div className="cap-section-title"><Eye/><div><b>Screen reading</b><small>Read a screen you explicitly share with NEXA.</small></div></div>
      <div className="cap-toggle-row"><span><b>Screen reading</b><small>One-time screen share, only after you tap the button.</small></span><button className={prefs.screenReading?"cap-toggle on":"cap-toggle"} role="switch" aria-checked={prefs.screenReading} onClick={()=>update("screenReading",!prefs.screenReading)}><i/></button></div>
      <button className="cap-secondary" disabled={!prefs.screenReading||screenBusy} onClick={readSharedScreen}><Eye size={15}/>{screenBusy?"Reading shared screen…":"Share screen and ask NEXA to read"}</button>
      {screenText&&<div className="cap-output">{screenText}</div>}
    </div>
    <div className="cap-section"><div className="cap-section-title"><Camera/><div><b>Show NEXA anything</b><small>Ask about a photo or camera image with Gemini vision.</small></div></div>
      <label className="cap-field">What should NEXA look for?<input value={imagePrompt} onChange={e=>setImagePrompt(e.target.value)} /></label>
      <input ref={fileRef} className="cap-file" type="file" accept="image/*" capture="environment" onChange={e=>analysePhoto(e.target.files?.[0])}/>
      <button className="cap-secondary" disabled={busy||!apiKey.trim()} onClick={()=>fileRef.current?.click()}><Camera size={15}/>{busy?"Analysing image…":"Take photo or choose image"}</button>
      {imageResult&&<div className="cap-output">{imageResult}</div>}
    </div>
    <div className="cap-section"><div className="cap-section-title"><Smartphone/><div><b>Hands-free phone controls</b><small>Android-specific controls require native integrations.</small></div></div>
      {nativeItems.map(item=>{const Icon=item.icon;return <div className="cap-native-row" key={item.key}><span className="cap-native-icon"><Icon size={17}/></span><span><b>{item.title}</b><small>{item.desc}</small><em>Not available yet · Android native work required</em></span><button className="cap-toggle" role="switch" aria-checked={false} disabled title="This feature is not implemented yet"><i/></button></div>;})}
      <div className="cap-native-row"><span className="cap-native-icon"><EyeOff size={17}/></span><span><b>Screen reading service</b><small>Continuous on-device screen inspection via Android accessibility is not enabled.</small><em>Use the one-time screen share above instead</em></span><button className="cap-toggle" role="switch" aria-checked={false} disabled><i/></button></div>
    </div>
    <div className="cap-safety"><ShieldCheck size={17}/><div><b>Privacy & safety</b><p>NEXA only reads a screen after you start a screen share. Photos and shared screen images are sent to Google Gemini only when you request analysis and use your own API key. Your API key is kept in this browser tab's memory. Android call, notification and accessibility controls are not active in this build. No ads or analytics are included in this app build.</p></div></div>
    {error&&<p className="error-note">{error}</p>}
  </section>;
}
