import { useEffect, useMemo, useState } from "react";
import { AlarmClock, Battery, Bell, CalendarClock, Check, Clock3, Flashlight, MessageCircle, Music2, Phone, Play, Plus, Power, Send, Smartphone, Volume2, WandSparkles, X } from "lucide-react";

type RoutineStep={id:string;label:string;command:string};
type Routine={id:string;name:string;steps:RoutineStep[]};
type Approval={id:string;kind:"message"|"call"|"ticket";title:string;detail:string;status:"pending"|"opened"|"cancelled"};
const ROUTINES_KEY="nexa-automations.routines.v1";
const APPROVALS_KEY="nexa-automations.approvals.v1";
const read=<T,>(key:string,fallback:T):T=>{try{const value=localStorage.getItem(key);return value?JSON.parse(value) as T:fallback;}catch{return fallback;}};
declare global{interface Window{NexaNative?:{
 setVolume?:(level:number)=>Promise<void>; adjustVolume?:(direction:string)=>Promise<void>;
 setTorch?:(enabled:boolean)=>Promise<void>; launchApp?:(name:string)=>Promise<{opened:boolean;message?:string}>;
 getDeviceStatus?:()=>Promise<{time:string;date:string;battery:number;charging:boolean}>;
 setAlarm?:(hour:number,minute:number,label:string)=>Promise<void>;
 setTimer?:(seconds:number,label:string)=>Promise<void>;
 controlMedia?:(action:string)=>Promise<void>;
 openDialer?:(number:string)=>Promise<void>; openWhatsAppDraft?:(contact:string,message:string)=>Promise<void>;
};}}
const uid=()=>crypto.randomUUID();
export default function AutomationStudio(){
 const [routines,setRoutines]=useState<Routine[]>(()=>read(ROUTINES_KEY,[]));
 const [approvals,setApprovals]=useState<Approval[]>(()=>read(APPROVALS_KEY,[]));
 const [routineName,setRoutineName]=useState("");
 const [routineCommand,setRoutineCommand]=useState("");
 const [status,setStatus]=useState("Ready. Say “Hey NEXA” when voice activation is enabled.");
 const [busy,setBusy]=useState(false);
 const [volume,setVolume]=useState(30);
 const [contact,setContact]=useState("");
 const [message,setMessage]=useState("");
 const [phone,setPhone]=useState("");
 const [alarm,setAlarm]=useState("06:30");
 const [timer,setTimer]=useState("5");
 const [device,setDevice]=useState<{time:string;date:string;battery:number;charging:boolean}|null>(null);
 useEffect(()=>localStorage.setItem(ROUTINES_KEY,JSON.stringify(routines)),[routines]);
 useEffect(()=>localStorage.setItem(APPROVALS_KEY,JSON.stringify(approvals)),[approvals]);
 const pending=useMemo(()=>approvals.filter(x=>x.status==="pending"),[approvals]);
 async function native(action: keyof NonNullable<Window["NexaNative"]>,...args:any[]){
  const fn=window.NexaNative?.[action] as ((...a:any[])=>Promise<any>)|undefined;
  if(!fn){setStatus("This phone action needs the NEXA Android native build and its permission. It is not active in browser mode.");return;}
  setBusy(true);try{const result=await fn(...args);setStatus(result?.message||"Done.");}catch(e){setStatus(e instanceof Error?e.message:"The phone action failed.");}finally{setBusy(false);}
 }
 async function refreshStatus(){if(!window.NexaNative?.getDeviceStatus){setStatus("Device status requires the NEXA Android app.");return;}try{setDevice(await window.NexaNative.getDeviceStatus());}catch(e){setStatus(e instanceof Error?e.message:"Could not read device status.");}}
 function createRoutine(){const raw=routineCommand.trim();if(!routineName.trim()||!raw)return;const steps=raw.split(/\s*(?:,| then | and then )\s*/i).filter(Boolean).map(command=>({id:uid(),label:command,command}));setRoutines(p=>[{id:uid(),name:routineName.trim(),steps},...p]);setRoutineName("");setRoutineCommand("");setStatus("Routine saved on this device. Run it by saying its name when NEXA voice automation is enabled.");}
 async function runRoutine(r:Routine){for(const step of r.steps){const c=step.command.toLowerCase();if(/flashlight|torch/.test(c)){await native("setTorch",!/off|band|stop/.test(c));}else if(/volume/.test(c)){const m=c.match(/(\d{1,3})/);if(m)await native("setVolume",Math.max(0,Math.min(100,Number(m[1]))));else await native("adjustVolume",/down|kam|reduce/.test(c)?"down":"up");}else if(/pause music|music pause/.test(c))await native("controlMedia","pause");else if(/resume music|play music/.test(c))await native("controlMedia","play");else if(/alarm/.test(c)){const m=c.match(/(\d{1,2}):(\d{2})/);if(m)await native("setAlarm",Number(m[1]),Number(m[2]),r.name);}else setStatus("Saved step: "+step.command+". This step needs a supported NEXA action.");}}
 function queue(kind:Approval["kind"],title:string,detail:string){setApprovals(p=>[{id:uid(),kind,title,detail,status:"pending"},...p]);setStatus("Needs your approval. NEXA will not send, call or pay automatically.");}
 async function openApproved(a:Approval){if(a.kind==="message"){const [who,...rest]=a.detail.split("|");await native("openWhatsAppDraft",who,rest.join("|"));}else if(a.kind==="call")await native("openDialer",a.detail);else setStatus("Open your ticket app or search. NEXA never selects seats or pays without you.");setApprovals(p=>p.map(x=>x.id===a.id?{...x,status:"opened"}:x));}
 const card:React.CSSProperties={background:"#151d2a",border:"1px solid #263244",borderRadius:22,padding:20,marginBottom:18,color:"#e7edf7"};
 const muted:React.CSSProperties={color:"#98a6bb",fontSize:14,lineHeight:1.55};
 const btn:React.CSSProperties={background:"#1c3545",color:"#67e8f9",border:"1px solid #31546a",borderRadius:12,padding:"10px 13px",fontWeight:600};
 const input:React.CSSProperties={width:"100%",background:"#0d1420",color:"#eef4ff",border:"1px solid #334155",borderRadius:11,padding:12,boxSizing:"border-box" as const,marginTop:7};
 return <section style={{maxWidth:900,margin:"0 auto",padding:"24px 18px 80px",color:"#e7edf7"}}>
  <div style={{marginBottom:24}}><div style={{fontSize:12,letterSpacing:2,color:"#67e8f9",fontWeight:700}}>NEXA • PERSONAL AUTOMATION</div><h1 style={{fontSize:32,margin:"8px 0"}}>Automations</h1><p style={muted}>Say “Hey NEXA”, then your command. English, Hindi, Hinglish and Assamese support depends on the installed speech model.</p></div>
  <div style={card}><h2 style={{margin:"0 0 5px",fontSize:23}}>Routines</h2><p style={muted}>Say a routine name to run its steps. Create one by voice or here.</p>
   <div style={{display:"grid",gap:9,gridTemplateColumns:"1fr 1fr"}}><input style={input} value={routineName} onChange={e=>setRoutineName(e.target.value)} placeholder="Routine name"/><input style={input} value={routineCommand} onChange={e=>setRoutineCommand(e.target.value)} placeholder="e.g. volume 30, torch off"/></div><button style={{...btn,marginTop:10}} onClick={createRoutine}><Plus size={15} style={{verticalAlign:"middle"}}/> Create routine</button>
   {routines.length===0?<p style={muted}>No routines yet. Example: Good night — volume 20, torch off, alarm 06:30.</p>:routines.map(r=><div key={r.id} style={{borderTop:"1px solid #293548",paddingTop:13,marginTop:13}}><div style={{display:"flex",justifyContent:"space-between",alignItems:"center",gap:8}}><b>{r.name}</b><span style={{display:"flex",gap:7}}><button style={btn} onClick={()=>runRoutine(r)}><Play size={14}/></button><button style={{...btn,color:"#fca5a5"}} onClick={()=>setRoutines(p=>p.filter(x=>x.id!==r.id))}><X size={14}/></button></span></div><p style={muted}>{r.steps.map(s=>s.label).join(" · ")}</p></div>)}
  </div>
  <div style={card}><h2 style={{margin:"0 0 4px",fontSize:23}}>On this phone <span style={{float:"right",fontSize:13,color:"#67e8f9",background:"#153443",borderRadius:30,padding:"6px 12px"}}>● Local</span></h2><p style={muted}>Designed to work without internet. Phone controls require the NEXA Android native service and relevant permissions.</p>
   <div style={{display:"grid",gap:16,gridTemplateColumns:"repeat(auto-fit,minmax(210px,1fr))"}}>
    <div><b><Volume2 size={17} style={{verticalAlign:"middle"}}/> Volume</b><p style={muted}>Set or adjust media volume.</p><input type="range" min="0" max="100" value={volume} onChange={e=>setVolume(Number(e.target.value))}/><button style={btn} onClick={()=>native("setVolume",volume)}>Set {volume}%</button><button style={{...btn,marginLeft:6}} onClick={()=>native("adjustVolume","up")}>+</button><button style={{...btn,marginLeft:6}} onClick={()=>native("adjustVolume","down")}>−</button></div>
    <div><b><Flashlight size={17} style={{verticalAlign:"middle"}}/> Flashlight</b><p style={muted}>Turn torch on or off.</p><button style={btn} onClick={()=>native("setTorch",true)}>On</button><button style={{...btn,marginLeft:7}} onClick={()=>native("setTorch",false)}>Off</button></div>
    <div><b><Music2 size={17} style={{verticalAlign:"middle"}}/> Music</b><p style={muted}>Control current media session.</p><button style={btn} onClick={()=>native("controlMedia","pause")}>Pause</button><button style={{...btn,marginLeft:7}} onClick={()=>native("controlMedia","play")}>Resume</button><button style={{...btn,marginLeft:7}} onClick={()=>native("controlMedia","next")}>Next</button></div>
    <div><b><Smartphone size={17} style={{verticalAlign:"middle"}}/> Open apps</b><p style={muted}>Open an installed app by name.</p><input style={input} id="nexa-app-name" placeholder="YouTube, Calendar, Camera"/><button style={{...btn,marginTop:8}} onClick={()=>native("launchApp",(document.getElementById("nexa-app-name") as HTMLInputElement)?.value||"")}>Open app</button></div>
    <div><b><Clock3 size={17} style={{verticalAlign:"middle"}}/> Time, date, battery</b><p style={muted}>{device?device.time+" · "+device.date+" · "+device.battery+"% battery"+(device.charging?" · charging":""):"Read current time, date and battery."}</p><button style={btn} onClick={refreshStatus}>Refresh status</button></div>
    <div><b><AlarmClock size={17} style={{verticalAlign:"middle"}}/> Timers and alarms</b><p style={muted}>NEXA opens the Android clock UI for confirmation.</p><input style={input} type="time" value={alarm} onChange={e=>setAlarm(e.target.value)}/><button style={{...btn,marginTop:8}} onClick={()=>{const [h,m]=alarm.split(":").map(Number);void native("setAlarm",h,m,"NEXA alarm");}}>Set alarm</button><input style={input} type="number" min="1" value={timer} onChange={e=>setTimer(e.target.value)} placeholder="Minutes"/><button style={{...btn,marginTop:8}} onClick={()=>native("setTimer",Math.max(1,Number(timer))*60,"NEXA timer")}>Start timer</button></div>
   </div>
  </div>
  <div style={card}><h2 style={{margin:"0 0 5px",fontSize:23}}>Tasks with your OK <span style={{float:"right",fontSize:13,color:"#fdba74",background:"#3b3026",borderRadius:30,padding:"6px 12px"}}>● Needs you</span></h2><p style={muted}>NEXA prepares the action; you review and complete it. No messages are sent and no calls or payments are placed automatically.</p>
   <div style={{display:"grid",gap:9}}><h3 style={{margin:"8px 0 0"}}><MessageCircle size={17} style={{verticalAlign:"middle"}}/> WhatsApp message</h3><input style={input} value={contact} onChange={e=>setContact(e.target.value)} placeholder="Contact name or number"/><input style={input} value={message} onChange={e=>setMessage(e.target.value)} placeholder="Message to prepare"/><button style={btn} onClick={()=>{if(contact.trim()&&message.trim())queue("message","WhatsApp draft",contact.trim()+"|"+message.trim());}}>Prepare WhatsApp draft</button>
   <h3 style={{margin:"12px 0 0"}}><Phone size={17} style={{verticalAlign:"middle"}}/> Calls</h3><input style={input} value={phone} onChange={e=>setPhone(e.target.value)} placeholder="Phone number"/><button style={btn} onClick={()=>phone.trim()&&queue("call","Call "+phone,phone.trim())}>Prepare call</button>
   <h3 style={{margin:"12px 0 0"}}><CalendarClock size={17} style={{verticalAlign:"middle"}}/> Movie tickets</h3><p style={muted}>NEXA can open your ticket app or web search. You choose show, seats and payment yourself.</p><button style={btn} onClick={()=>queue("ticket","Find movie tickets","Open a ticket app or search for available shows.")}>Find tickets</button></div>
   {pending.map(a=><div key={a.id} style={{borderTop:"1px solid #334155",paddingTop:12,marginTop:12}}><b>{a.title}</b><p style={muted}>{a.kind==="message"?a.detail.split("|").slice(1).join("|"):a.detail}</p><button style={btn} onClick={()=>openApproved(a)}>Review / open</button><button style={{...btn,marginLeft:7,color:"#fca5a5"}} onClick={()=>setApprovals(p=>p.map(x=>x.id===a.id?{...x,status:"cancelled"}:x))}>Cancel</button></div>)}
  </div>
  <div style={card}><h2 style={{margin:"0 0 5px",fontSize:23}}>With Gemini / Online</h2><p style={muted}>Requires internet and your connected Gemini API key. Local phone controls stay separate.</p><ul style={muted as any}><li>Questions, facts and research</li><li>Screen understanding when you enable Accessibility</li><li>Reminders and planning</li><li>Music and web discovery</li></ul></div>
  <div role="status" aria-live="polite" style={{position:"sticky",bottom:10,background:"#101a27",border:"1px solid #334155",borderRadius:14,padding:12,color:"#a5f3fc"}}>{busy?"Working…":status}</div>
 </section>;
}
