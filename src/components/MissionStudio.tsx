import { useEffect, useRef, useState } from "react";
import { Bot, BrainCircuit, CheckCircle2, CircleAlert, Clock3, Play, ShieldCheck, Sparkles, XCircle } from "lucide-react";
import { runMission, type AgentAdapter, type MissionResult } from "../lib/agent-orchestrator";

const HISTORY_KEY = "nexa-ai.missions.v1";
function readHistory(): MissionResult[] {
  try { const value = localStorage.getItem(HISTORY_KEY); return value ? JSON.parse(value) as MissionResult[] : []; }
  catch { return []; }
}
const roles = ["planner", "researcher", "analyst", "critic", "synthesizer"] as const;
export default function MissionStudio({ apiKey, model }: { apiKey: string; model: string }) {
  const [task, setTask] = useState("");
  const [context, setContext] = useState("");
  const [missions, setMissions] = useState<MissionResult[]>(readHistory);
  const [running, setRunning] = useState(false);
  const [error, setError] = useState("");
  const [current, setCurrent] = useState<MissionResult | null>(null);
  const controllerRef = useRef<AbortController | null>(null);
  useEffect(() => { try { localStorage.setItem(HISTORY_KEY, JSON.stringify(missions.slice(0, 20))); } catch { setError("Mission history could not be saved. Browser storage may be full."); } }, [missions]);
  async function startMission() {
    if (!task.trim() || running) return;
    if (!apiKey.trim()) { setError("Connect Gemini in AI connections before starting an agent mission."); return; }
    const controller = new AbortController();
    controllerRef.current = controller;
    setRunning(true); setError(""); setCurrent(null);
    const adapter: AgentAdapter = {
      async generate({ system, prompt, signal }) {
        const controller = new AbortController();
        const timeout = window.setTimeout(() => controller.abort(), 60000);
        const abort = () => controller.abort();
        signal?.addEventListener("abort", abort, { once: true });
        try {
          const response = await fetch("https://generativelanguage.googleapis.com/v1beta/models/" + encodeURIComponent(model) + ":generateContent", {
            method: "POST",
            headers: { "Content-Type": "application/json", "x-goog-api-key": apiKey.trim() },
            signal: controller.signal,
            body: JSON.stringify({ systemInstruction: { parts: [{ text: system }] }, contents: [{ role: "user", parts: [{ text: prompt }] }], generationConfig: { temperature: 0.35, maxOutputTokens: 1200 } })
          });
          const data = await response.json();
          if (!response.ok) throw new Error(data.error?.message || "Gemini returned HTTP " + response.status);
          return (data.candidates?.[0]?.content?.parts || []).map((part: { text?: string }) => part.text || "").join("").trim();
        } finally { window.clearTimeout(timeout); signal?.removeEventListener("abort", abort); }
      }
    };
    try {
      const result = await runMission(task.trim(), adapter, { approvedContext: context.trim() ? [context.trim()] : [], signal: controller.signal });
      setCurrent(result); setMissions(previous => [result, ...previous].slice(0, 20));
      if (result.status !== "completed") setError("Mission finished with " + result.status + " status. Review agent results below.");
    } catch (cause) { setError(cause instanceof Error ? cause.message : "Mission failed."); }
    finally { controllerRef.current = null; setRunning(false); }
  }
  return <section className="workspace-page mission-page">
    <div className="page-heading"><div><div className="eyebrow left">MULTI-AGENT INTELLIGENCE</div><h1>Mission <em>Control.</em></h1><p>Delegate a task to a bounded team of specialist agents.</p></div><span className="count-pill">{missions.length} saved</span></div>
    <div className="mission-notice"><ShieldCheck size={16}/><span><b>Human-supervised agents</b><small>Agents only process the context you provide. No external actions or web research are performed automatically.</small></span></div>
    <div className="create-panel mission-create">
      <label>MISSION OBJECTIVE<textarea rows={3} value={task} onChange={e => setTask(e.target.value)} placeholder="Example: Create a launch plan for my new productivity app..." /></label>
      <label>OPTIONAL APPROVED CONTEXT<textarea rows={3} value={context} onChange={e => setContext(e.target.value)} placeholder="Paste notes or facts you want the agents to use. Do not paste passwords or secrets." /></label>
      <div className="panel-actions"><small>5 agent stages · Gemini · key remains in this tab</small>{running ? <button className="secondary" onClick={() => controllerRef.current?.abort()}><XCircle size={14}/> Cancel mission</button> : <button className="primary" disabled={!task.trim() || !apiKey.trim()} onClick={startMission}><Play size={14}/> Start mission</button>}</div>
      {!apiKey.trim() && <small className="mission-hint">Gemini key required — open AI connections to add your key.</small>}
      {error && <p className="error-note">{error}</p>}
    </div>
    {current && <article className="mission-result">
      <div className="mission-result-head"><div><div className="eyebrow left">LATEST MISSION</div><h2>{current.status === "completed" ? "Mission complete" : "Mission " + current.status}</h2></div><span className="count-pill">{Math.round((current.completedAt-current.createdAt)/1000)} sec</span></div>
      <div className="mission-agents">{roles.map(role => { const item=current.agents.find(agent=>agent.role===role); return <div className="mission-agent" key={role}><span className={item?.status==="completed"?"agent-dot done":item?.status==="failed"?"agent-dot failed":"agent-dot"}>{item?.status==="completed"?<CheckCircle2 size={14}/>:item?.status==="failed"?<XCircle size={14}/>:<Bot size={14}/>}</span><span><b>{role}</b><small>{item?.status ?? "not started"}{item?.durationMs ? " · "+(item.durationMs/1000).toFixed(1)+"s" : ""}</small></span></div>; })}</div>
      {current.result && <div className="mission-answer"><h3>Final synthesis</h3><p>{current.result}</p></div>}
      {current.agents.filter(agent=>agent.error).map(agent=><p className="error-note" key={agent.role}>{agent.role}: {agent.error}</p>)}
    </article>}
    <div className="mission-history-heading"><h2>Mission history</h2><small>Stored on this device · latest 20</small></div>
    {missions.length ? <div className="mission-history">{missions.map(mission=><button className="mission-history-row" key={mission.id} onClick={()=>setCurrent(mission)}><span className="mission-history-icon"><BrainCircuit size={16}/></span><span className="mission-history-copy"><b>{mission.task}</b><small><Clock3 size={11}/> {new Date(mission.createdAt).toLocaleString()} · {mission.agents.filter(agent=>agent.status==="completed").length}/5 agents</small></span><span className="count-pill">{mission.status}</span></button>)}</div> : <div className="empty-state"><Sparkles/><b>No missions yet</b><span>Your completed agent missions will appear here.</span></div>}
  </section>;
}
