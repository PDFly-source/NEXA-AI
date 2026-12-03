import { useEffect, useRef, useState } from "react";
import { Activity, ArrowUp, BrainCircuit, Check, FileText, LockKeyhole, Menu, Mic, Plus, Search, Settings2, ShieldCheck, Sparkles, WandSparkles, X } from "lucide-react";

type Message = { id: string; role: "user" | "assistant"; text: string; time: number };
type Thread = { id: string; title: string; updatedAt: number; messages: Message[] };
const KEY = "nexa-ai.threads.v1";
const welcome: Thread = { id: "welcome", title: "Welcome to NEXA", updatedAt: Date.now(), messages: [{ id: "hello", role: "assistant", text: "Hello. I’m NEXA — your personal intelligence workspace. Your conversations are stored in this browser on this device. Ask me to brainstorm, plan, explain, or organize an idea.", time: Date.now() }] };
function load(): Thread[] { try { const x = JSON.parse(localStorage.getItem(KEY) || "null"); if (Array.isArray(x) && x.length) return x; } catch {} return [welcome]; }
function reply(s: string) { const q=s.toLowerCase(); if (/^(hi|hello|hey)\\b/.test(q)) return "Hello! What would you like to work on today?"; if (q.includes("plan")) return "Let’s make this actionable: define the outcome, list the key steps, estimate the time, and choose the smallest first action. Share your priorities and I can help structure a plan."; if (q.includes("write")||q.includes("email")) return "I can help draft that. Tell me the audience, purpose, and tone, or paste your rough notes."; if (q.includes("privacy")) return "Your chat history is currently stored in this browser’s local storage. No AI provider is connected in this foundation build, so messages are not sent to a model."; return "Your message has been saved in this device’s NEXA workspace. The AI engine is not connected yet, so this is a local starter response — not a generated model answer. Optional AI providers and on-device model support are planned for a later phase."; }
export default function App() {
 const [threads,setThreads]=useState<Thread[]>(load);
 const [activeId,setActiveId]=useState(threads[0]?.id || "welcome");
 const [input,setInput]=useState("");
 const [menu,setMenu]=useState(false);
 const [privacy,setPrivacy]=useState(false);
 const [query,setQuery]=useState("");
 const [listening,setListening]=useState(false);
 const bottom=useRef<HTMLDivElement>(null);
 const active=threads.find(t=>t.id===activeId)||threads[0];
 useEffect(()=>{localStorage.setItem(KEY,JSON.stringify(threads));},[threads]);
 useEffect(()=>{bottom.current?.scrollIntoView({behavior:"smooth"});},[active?.messages.length]);
 function fresh(){const t={id:crypto.randomUUID(),title:"New conversation",updatedAt:Date.now(),messages:[]};setThreads(p=>[t,...p]);setActiveId(t.id);setMenu(false);}
 function send(){const text=input.trim();if(!text||!active)return;const u:Message={id:crypto.randomUUID(),role:"user",text,time:Date.now()};const a:Message={id:crypto.randomUUID(),role:"assistant",text:reply(text),time:Date.now()+1};setThreads(p=>p.map(t=>t.id===active.id?{...t,title:t.messages.length?t.title:text.slice(0,32),updatedAt:Date.now(),messages:[...t.messages,u,a]}:t));setInput("");}
 function voice(){const SR=(window as any).SpeechRecognition||(window as any).webkitSpeechRecognition;if(!SR){alert("Voice input is not supported in this browser. Try Chrome on Android.");return;}const r=new SR();r.lang="en-IN";r.onstart=()=>setListening(true);r.onend=()=>setListening(false);r.onerror=()=>setListening(false);r.onresult=(e:any)=>setInput(e.results[0][0].transcript);r.start();}
 function clear(){if(!confirm("Delete all conversations stored in this browser? This cannot be undone."))return;localStorage.removeItem(KEY);setThreads([welcome]);setActiveId("welcome");setPrivacy(false);}
 const shown=threads.filter(t=>t.title.toLowerCase().includes(query.toLowerCase())||t.messages.some(m=>m.text.toLowerCase().includes(query.toLowerCase())));
 return <div className="shell">
 {menu&&<button className="scrim" onClick={()=>setMenu(false)} aria-label="Close menu"/>}
 <aside className={menu?"sidebar open":"sidebar"}>
  <div className="brand"><div className="brand-icon"><Sparkles/></div><div><b>NEXA</b><small>PERSONAL INTELLIGENCE</small></div><button className="icon mobile-close" onClick={()=>setMenu(false)}><X/></button></div>
  <button className="new-chat" onClick={fresh}><Plus size={17}/> New conversation</button>
  <div className="section-label">WORKSPACE</div><button className="nav active"><BrainCircuit size={17}/> Assistant <i/></button><button className="nav" onClick={()=>setPrivacy(true)}><ShieldCheck size={17}/> Privacy center</button>
  <div className="history-label">RECENT CONVERSATIONS <Search size={14}/></div><input className="search" placeholder="Search conversations" value={query} onChange={e=>setQuery(e.target.value)}/>
  <div className="threads">{shown.map(t=><button key={t.id} className={t.id===activeId?"thread current":"thread"} onClick={()=>{setActiveId(t.id);setMenu(false);}}>{t.title}</button>)}</div>
  <div className="side-bottom"><div className="privacy-chip"><LockKeyhole size={15}/><span><b>Private by design</b><small>Stored on this device</small></span><Check size={14}/></div><button className="account" onClick={()=>setPrivacy(true)}><span className="avatar">N</span><span><b>Personal workspace</b><small>Local mode</small></span><Settings2 size={17}/></button></div>
 </aside>
 <main className="main">
  <header className="topbar"><div className="top-left"><button className="icon menu-button" onClick={()=>setMenu(true)}><Menu/></button><span>Workspace <i>/</i> <b>Assistant</b></span></div><div className="top-right"><span className="local-pill"><i/> LOCAL WORKSPACE</span><button className="icon" onClick={()=>setPrivacy(true)}><ShieldCheck/></button></div></header>
  <section className="content">
   <div className="hero"><div className="eyebrow">— YOUR PRIVATE AI SPACE —</div><div className="orb"><div><Sparkles size={30}/></div></div><h1>Intelligence, <em>in your hands.</em></h1><p>A calmer space to think, create, and get things done.<br/>Your workspace stays yours.</p><div className="features"><span><LockKeyhole/> Local-first</span><i/><span><Activity/> Ready to assist</span><i/><span><Sparkles/> Hybrid AI soon</span></div></div>
   <div className="messages">{active?.messages.map(m=><div className={"message "+m.role} key={m.id}><div className="message-icon">{m.role==="assistant"?<Sparkles size={15}/>:"Y"}</div><div className="message-body"><div className="message-label">{m.role==="assistant"?"NEXA":"YOU"} <small>{new Date(m.time).toLocaleTimeString([],{hour:"2-digit",minute:"2-digit"})}</small></div><p>{m.text}</p></div></div>)}<div ref={bottom}/></div>
   {(!active||active.messages.length<=1)&&<div className="suggestions"><button onClick={()=>setInput("Help me plan my day")}><WandSparkles/><span><b>Plan my day</b><small>Turn priorities into a clear plan</small></span></button><button onClick={()=>setInput("Help me write a professional email")}><FileText/><span><b>Write something</b><small>Draft with clarity and confidence</small></span></button><button onClick={()=>setInput("Explain a complex topic simply")}><BrainCircuit/><span><b>Explore an idea</b><small>Understand something new</small></span></button></div>}
  </section>
  <footer className="composer-wrap"><div className="composer"><textarea rows={1} placeholder="Message NEXA..." value={input} onChange={e=>setInput(e.target.value)} onKeyDown={e=>{if(e.key==="Enter"&&!e.shiftKey){e.preventDefault();send();}}}/><div className="composer-bottom"><small>↵ Enter to send · Shift + Enter for newline</small><div><button className={listening?"icon listening":"icon"} onClick={voice} aria-label="Voice input"><Mic/></button><button className="send" onClick={send} disabled={!input.trim()} aria-label="Send"><ArrowUp/></button></div></div></div><div className="footnote"><LockKeyhole/> Your conversations are saved locally on this device. <button onClick={()=>setPrivacy(true)}>Learn about privacy</button></div></footer>
 </main>
 {privacy&&<div className="modal-backdrop" onClick={()=>setPrivacy(false)}><section className="modal" onClick={e=>e.stopPropagation()}><div className="modal-top"><ShieldCheck/><button className="icon" onClick={()=>setPrivacy(false)}><X/></button></div><h2>Your privacy, your control.</h2><p>NEXA foundation stores conversation history in this browser on this device. No AI provider or remote database is connected in this build.</p><div className="privacy-items"><div><LockKeyhole/><span><b>Local storage</b><small>Chat data stays in this browser profile.</small></span><Check/></div><div><Activity/><span><b>No connected AI provider</b><small>Messages are not sent to an external model yet.</small></span><Check/></div><div><ShieldCheck/><span><b>No analytics added</b><small>No tracking scripts are included.</small></span><Check/></div></div><button className="delete" onClick={clear}>Delete local conversation history</button><small className="modal-caption">NEXA AI · Privacy-first foundation</small></section></div>}
 </div>;
}
