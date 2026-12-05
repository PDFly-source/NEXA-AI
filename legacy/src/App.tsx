import { useEffect, useRef, useState } from "react";
import shellHtml from "../public/nexa-app.html?raw";
import MissionStudio from "./components/MissionStudio";
import CapabilitiesStudio from "./components/CapabilitiesStudio";
import KnowledgeVault from "./components/KnowledgeVault";
import NativePanel from "./components/NativePanel";
import { normaliseGender, runVoiceCommand, speakWithDeviceVoice, takePendingCommand } from "./lib/voice-commands";
import { Activity, ArrowUp, BrainCircuit, Check, FileText, LockKeyhole, Menu, Mic, Plus, Search, Settings2, ShieldCheck, Sparkles, WandSparkles, X, ListTodo, Trash2, CalendarDays, MessageSquare, StickyNote, Cpu, Save, Smartphone } from "lucide-react";

const isNativeShell = () => Boolean((window as unknown as { Capacitor?: { isNativePlatform?: () => boolean } }).Capacitor?.isNativePlatform?.());
// Inside the APK the shell HTML ships inside the JS bundle, so no request can fail
// and no path can be wrong. On the web the same file is fetched so a deploy is fresh.
async function loadShellSource(): Promise<string> {
  if (isNativeShell()) return shellHtml;
  try {
    const response = await fetch(`${import.meta.env.BASE_URL}nexa-app.html?build=${encodeURIComponent(__BUILD_ID__)}`, { cache: "no-store" });
    if (!response.ok) throw new Error("HTTP " + response.status);
    const text = await response.text();
    return text.includes('id="gl"') ? text : shellHtml;
  } catch {
    return shellHtml;
  }
}
type Message = { id: string; role: "user" | "assistant"; text: string; time: number };
type Thread = { id: string; title: string; updatedAt: number; messages: Message[] };
type Note = { id: string; title: string; body: string; updatedAt: number };
type Task = { id: string; title: string; due: string; done: boolean; createdAt: number };
type View = "assistant" | "notes" | "tasks" | "missions" | "capabilities" | "vault" | "device";
const AI_KEY = "nexa-ai.ai-settings.v1";
const KEY = "nexa-ai.threads.v1", NOTES_KEY = "nexa-ai.notes.v1", TASKS_KEY = "nexa-ai.tasks.v1";
const welcome: Thread = { id: "welcome", title: "Welcome to NEXA", updatedAt: Date.now(), messages: [{ id: "hello", role: "assistant", text: "Hello. I’m NEXA — your personal intelligence workspace. Your conversations are stored in this browser on this device. Ask me to brainstorm, plan, explain, or organize an idea.", time: Date.now() }] };
function read<T>(key:string, fallback:T):T { try { const value=localStorage.getItem(key); return value ? JSON.parse(value) as T : fallback; } catch { return fallback; } }
const SECRET_DB="nexa-secure-settings-v1", SECRET_STORE="secrets", GEMINI_SECRET_ID="gemini-api-key";
function openSecretDb():Promise<IDBDatabase>{return new Promise((resolve,reject)=>{const request=indexedDB.open(SECRET_DB,1);request.onupgradeneeded=()=>{if(!request.result.objectStoreNames.contains(SECRET_STORE))request.result.createObjectStore(SECRET_STORE);};request.onsuccess=()=>resolve(request.result);request.onerror=()=>reject(request.error||new Error("Secure local storage is unavailable."));});}
async function secretRead<T>(id:string):Promise<T|undefined>{const db=await openSecretDb();return new Promise((resolve,reject)=>{const tx=db.transaction(SECRET_STORE,"readonly"),request=tx.objectStore(SECRET_STORE).get(id);request.onsuccess=()=>resolve(request.result as T|undefined);request.onerror=()=>reject(request.error);tx.oncomplete=()=>db.close();});}
async function secretWrite(id:string,value:unknown):Promise<void>{const db=await openSecretDb();return new Promise((resolve,reject)=>{const tx=db.transaction(SECRET_STORE,"readwrite");tx.objectStore(SECRET_STORE).put(value,id);tx.oncomplete=()=>{db.close();resolve();};tx.onerror=()=>{db.close();reject(tx.error||new Error("Could not save encrypted key."));};tx.onabort=()=>{db.close();reject(tx.error||new Error("Could not save encrypted key."));};});}
async function secretDelete(id:string):Promise<void>{const db=await openSecretDb();return new Promise((resolve,reject)=>{const tx=db.transaction(SECRET_STORE,"readwrite");tx.objectStore(SECRET_STORE).delete(id);tx.oncomplete=()=>{db.close();resolve();};tx.onerror=()=>{db.close();reject(tx.error);};});}
async function saveDeviceApiKey(value:string):Promise<void>{if(!window.crypto?.subtle)throw new Error("This browser does not support encrypted device storage. Keep session-only mode.");const key=await crypto.subtle.generateKey({name:"AES-GCM",length:256},false,["encrypt","decrypt"]);const iv=crypto.getRandomValues(new Uint8Array(12));const encrypted=await crypto.subtle.encrypt({name:"AES-GCM",iv},key,new TextEncoder().encode(value));await secretWrite(GEMINI_SECRET_ID,{key,iv:Array.from(iv),ciphertext:Array.from(new Uint8Array(encrypted)),version:1});}
async function loadDeviceApiKey():Promise<string|null>{const saved=await secretRead<{key:CryptoKey;iv:number[];ciphertext:number[];version:number}>(GEMINI_SECRET_ID);if(!saved)return null;if(saved.version!==1)throw new Error("Saved key format is not supported.");const plain=await crypto.subtle.decrypt({name:"AES-GCM",iv:new Uint8Array(saved.iv)},saved.key,new Uint8Array(saved.ciphertext));return new TextDecoder().decode(plain);}
type GeminiResult = { text: string; model: string; };
type GeminiApiError = Error & { status?: number };
async function geminiRequest(apiKey:string, selectedModel:string, payload:unknown):Promise<GeminiResult>{
  const headers={"Content-Type":"application/json","x-goog-api-key":apiKey};
  const readJson=async(response:Response)=>{const raw=await response.text();try{return raw?JSON.parse(raw):{};}catch{return {error:{message:raw||"Empty response from Google."}};}};
  const modelsResponse=await fetch("https://generativelanguage.googleapis.com/v1beta/models?pageSize=100",{headers:{"x-goog-api-key":apiKey}});
  const modelsData=await readJson(modelsResponse);
  if(!modelsResponse.ok){const error=new Error(modelsData.error?.message||"Could not list models (HTTP "+modelsResponse.status+"). Check API key and Gemini API access.") as GeminiApiError;error.status=modelsResponse.status;throw error;}
  const available=(modelsData.models||[]).filter((m:any)=>Array.isArray(m.supportedGenerationMethods)&&m.supportedGenerationMethods.includes("generateContent")).map((m:any)=>String(m.name||"").replace(/^models\//,"")).filter(Boolean);
  if(!available.length)throw new Error("Google returned no models supporting generateContent for this API key.");
  const preferred=["gemini-3.8-flash","gemini-3.5-flash-lite","gemini-3.1-flash-lite","gemini-flash-latest"];
  const ranked=[selectedModel,...preferred,...available.filter((m:string)=>/flash/i.test(m))].filter((m:string,i:number,a:string[])=>available.includes(m)&&a.indexOf(m)===i);
  if(!ranked.length)throw new Error("No supported Gemini Flash model is available for this API key. Check Google AI Studio model access.");
  const failures:string[]=[];
  for(const model of ranked.slice(0,4)){
    for(let attempt=0;attempt<3;attempt++){
      const controller=new AbortController();const timeout=setTimeout(()=>controller.abort(),30000);
      try{
        const response=await fetch("https://generativelanguage.googleapis.com/v1beta/models/"+encodeURIComponent(model)+":generateContent",{method:"POST",headers,body:JSON.stringify(payload),signal:controller.signal});
        const data=await readJson(response);
        if(response.ok){
          const text=(data.candidates?.[0]?.content?.parts||[]).map((p:any)=>p.text||"").join("").trim();
          if(!text)throw new Error(data.promptFeedback?.blockReason?"Google blocked this prompt: "+data.promptFeedback.blockReason:"Gemini returned an empty response.");
          return {text,model};
        }
        const status=response.status;const message=data.error?.message||("Gemini API returned HTTP "+status);
        failures.push(model+" ("+status+"): "+message);
        if(status===401||status===403)throw Object.assign(new Error(message),{status});
        if(status===400&&/API key|API_KEY|permission|not authorized/i.test(message))throw Object.assign(new Error(message),{status});
        if(status===503||status===500||status===502||status===504){
          if(attempt<2){await new Promise(resolve=>setTimeout(resolve,800*Math.pow(2,attempt)));continue;}
          break;
        }
        if(status===429){break;}
        if(status===404||status===400){break;}
        break;
      }catch(error){
        if(error instanceof Error&&(error as GeminiApiError).status&&(error as GeminiApiError).status!>=400&&(error as GeminiApiError).status!<500)throw error;
        const message=error instanceof Error?error.message:"Network request failed";
        failures.push(model+": "+message);
        if(error instanceof DOMException&&error.name==="AbortError"&&attempt<2){await new Promise(resolve=>setTimeout(resolve,800*Math.pow(2,attempt)));continue;}
        break;
      }finally{clearTimeout(timeout);}
    }
  }
  const summary=failures.slice(-8).join("\n");
  throw new Error("NEXA tried the selected Gemini model and other models available to your API key, with automatic retries, but Google did not accept the request. "+summary+" Check AI Studio quota/rate limits if errors are 429, or retry later if errors are 503.");
}
function reply(s: string) { const q=s.toLowerCase(); if (/^(hi|hello|hey)\\b/.test(q)) return "Hello! What would you like to work on today?"; if (q.includes("plan")) return "Let’s make this actionable: define the outcome, list the key steps, estimate the time, and choose the smallest first action. You can also capture actions in the Tasks workspace."; if (q.includes("write")||q.includes("email")) return "I can help draft that. Tell me the audience, purpose, and tone, or paste your rough notes."; if (q.includes("privacy")) return "Your chat history is currently stored in this browser’s local storage. No AI provider is connected in this foundation build, so messages are not sent to a model."; return "Your message has been saved in this device’s NEXA workspace. The AI engine is not connected yet, so this is a local starter response — not a generated model answer. Optional AI providers and on-device model support are planned for a later phase."; }
export default function App() {
 const [threads,setThreads]=useState<Thread[]>(()=>read(KEY,[welcome]));
 const [notes,setNotes]=useState<Note[]>(()=>read(NOTES_KEY,[]));
 const [tasks,setTasks]=useState<Task[]>(()=>read(TASKS_KEY,[]));
 const [activeId,setActiveId]=useState("welcome"), [input,setInput]=useState("");
 const [menu,setMenu]=useState(false), [privacy,setPrivacy]=useState(false), [query,setQuery]=useState("");
 const [aiSettings,setAiSettings]=useState(()=>{const saved=read(AI_KEY,{provider:"gemini",model:"gemini-3.8-flash"});const legacyModel=/^(gpt-|claude-|openai\/)/i.test(saved.model||"");return {...saved,provider:"gemini",model:legacyModel?"gemini-3.8-flash":(saved.model||"gemini-3.8-flash")};});
 const [apiKey,setApiKey]=useState(""); const [availableGeminiModels,setAvailableGeminiModels]=useState<string[]>([]); const [loadingGeminiModels,setLoadingGeminiModels]=useState(false); const [rememberApiKey,setRememberApiKey]=useState(false); const [keyStorageBusy,setKeyStorageBusy]=useState(false); const [keyStorageMessage,setKeyStorageMessage]=useState(""); const [settingsOpen,setSettingsOpen]=useState(false); const [aiBusy,setAiBusy]=useState(false); const [aiError,setAiError]=useState(""); const [keyTest,setKeyTest]=useState(""); const [testingKey,setTestingKey]=useState(false);
 const [listening,setListening]=useState(false), [view,setView]=useState<View>("assistant");
 const [noteTitle,setNoteTitle]=useState(""), [noteBody,setNoteBody]=useState("");
 const [taskTitle,setTaskTitle]=useState(""), [taskDue,setTaskDue]=useState("");
 const bottom=useRef<HTMLDivElement>(null);
 const referenceRoot = useRef<HTMLDivElement>(null);
 const hostConfigRef = useRef({apiKey,model:aiSettings.model,threads});
 useEffect(()=>{hostConfigRef.current={apiKey,model:aiSettings.model,threads};},[apiKey,aiSettings.model,threads]);
 const active=threads.find(t=>t.id===activeId)||threads[0];
 useEffect(()=>{localStorage.setItem(KEY,JSON.stringify(threads));},[threads]);
 useEffect(()=>{localStorage.setItem(NOTES_KEY,JSON.stringify(notes));},[notes]);
 useEffect(()=>{localStorage.setItem(TASKS_KEY,JSON.stringify(tasks));},[tasks]);
 useEffect(()=>{localStorage.setItem(AI_KEY,JSON.stringify(aiSettings));},[aiSettings]);
 useEffect(()=>{let active=true;(async()=>{try{const saved=await loadDeviceApiKey();if(active&&saved){setApiKey(saved);setRememberApiKey(true);setKeyStorageMessage("Your encrypted device key was restored.");}}catch(e){if(active)setKeyStorageMessage(e instanceof Error?e.message:"Could not restore the saved key.");}})();return()=>{active=false;};},[]);
 useEffect(()=>{bottom.current?.scrollIntoView({behavior:"smooth"});},[active?.messages.length]);
 const [voiceNotice,setVoiceNotice]=useState("");
 // A command captured by the "Hey NEXA" service while the app was closed is picked up
 // here, run through the same router the Device powers screen uses, and spoken back.
 useEffect(()=>{
  let cancelled=false, timer=0;
  const check=async()=>{
   const pending=await takePendingCommand();
   if(!pending||cancelled)return;
   setVoiceNotice(`“${pending.text}”`);
   const outcome=await runVoiceCommand(pending.text);
   if(cancelled)return;
   setVoiceNotice(`“${pending.text}” → ${outcome.reply}`);
   window.setTimeout(()=>{if(!cancelled)setVoiceNotice("");},10000);
  };
  void check();
  timer=window.setInterval(()=>{if(document.visibilityState==="visible")void check();},4000);
  const onVisible=()=>{if(document.visibilityState==="visible")void check();};
  document.addEventListener("visibilitychange",onVisible);
  return()=>{cancelled=true;window.clearInterval(timer);document.removeEventListener("visibilitychange",onVisible);};
 },[]);
 useEffect(()=>{
  let cancelled=false;
  (async()=>{
   try{
    const source=await loadShellSource();
    const doc=new DOMParser().parseFromString(source,"text/html");
    const root=referenceRoot.current;if(!root||cancelled)return;
    root.replaceChildren();
    const appScript=doc.querySelector("script")?.textContent||"";
    doc.body.querySelectorAll("script").forEach(node=>node.remove());
    doc.head.querySelectorAll("style").forEach((node,index)=>{
     const style=document.createElement("style");style.dataset.nexaOriginalStyle=String(index);style.textContent=node.textContent||"";document.head.appendChild(style);
    });
    doc.head.querySelectorAll('link[rel="stylesheet"]').forEach(node=>{
     const link=document.createElement("link");link.rel="stylesheet";link.href=(node as HTMLLinkElement).href;link.dataset.nexaOriginalStyle="font";document.head.appendChild(link);
    });
    // The shell is mounted twice at most. A WebView that rejected the first paint (a slow
    // first frame, a blocked font, a script error mid-boot) gets one clean retry before the
    // recovery panel appears, so a transient failure never leaves a black screen.
    const mountShell=()=>{
     if(cancelled)return false;
     const host=referenceRoot.current;if(!host)return false;
     host.replaceChildren();
     [...doc.body.childNodes].forEach(node=>host.appendChild(document.importNode(node,true)));
     if(appScript){
      const beforeScriptNodes=new Set(Array.from(document.body.childNodes));
      const script=document.createElement("script");
      // The shell keeps its global scope: the host, the smoke suite and the shell's own
      // postMessage handlers all read its top-level bindings. It runs exactly once.
      script.textContent=appScript;
      document.body.appendChild(script);
      Array.from(document.body.childNodes).forEach(node=>{if(!beforeScriptNodes.has(node)&&node!==script)host.appendChild(node)});
      script.remove();
     }
     // Ready means the shell painted AND its own script reached the end. Markup alone is not
     // enough: a shell that threw halfway would look alive while every control stayed dead.
     const app=document.getElementById("app");
     const flag=(window as unknown as { __nexaShellReady?: boolean }).__nexaShellReady;
     return !!app&&app.offsetHeight>0&&flag===true;
    };
    let mounted=false;
    (window as unknown as { __nexaShellReady?: boolean }).__nexaShellReady=false;
    try{mounted=mountShell();}catch(error){console.error("NEXA shell mount failed",error);}
    const config=hostConfigRef.current;window.postMessage({type:"NEXA_HOST_CONFIG",keyAvailable:!!config.apiKey.trim(),model:config.model,threads:config.threads},"*");
    // A failed paint must still dismiss the splash, otherwise the recovery panel stays hidden
    // behind it and the owner sees only the splash - the blank/blue screen reported on 0.5.3.
    if(!mounted){
     const host=referenceRoot.current;
     if(host&&!cancelled){
      const box=document.createElement("div");
      box.style.cssText="position:fixed;inset:0;display:grid;place-items:center;padding:24px;text-align:center;background:#04040a;color:#f3f3f8;font:400 14px/1.6 system-ui,sans-serif;z-index:2147483646";
      box.innerHTML='<div><b style="font-size:16px">NEXA could not draw its interface.</b><p style="color:#8b8b9b;margin:8px 0 16px">The app started but the screen stayed empty. Reloading usually clears it.</p></div>';
      const retry=document.createElement("button");
      retry.textContent="Reload";
      retry.style.cssText="padding:12px 22px;border-radius:999px;border:0;background:linear-gradient(135deg,#22d3ee,#a855f7);color:#08080f;font:600 14px system-ui,sans-serif";
      retry.onclick=()=>location.reload();
      box.appendChild(retry);
      host.replaceChildren(box);
     }
    }
    (window as unknown as { NEXA_BOOT_OK?: () => void }).NEXA_BOOT_OK?.();
   }catch(error){
    console.error("NEXA original UI failed to initialize",error);
    const root=referenceRoot.current;
    if(root&&!cancelled){
     const box=document.createElement("div");
     box.style.cssText="position:fixed;inset:0;display:grid;place-items:center;gap:12px;padding:24px;text-align:center;background:#04040a;color:#f3f3f8;font:400 14px/1.6 system-ui,sans-serif;z-index:5";
     box.innerHTML='<div><b style="font-size:16px">NEXA could not start the voice interface.</b><p style="color:#8b8b9b;margin:8px 0 16px">'+(error instanceof Error?error.message:"Unknown error")+'</p></div>';
     const retry=document.createElement("button");
     retry.textContent="Reload";
     retry.style.cssText="padding:12px 22px;border-radius:999px;border:0;background:linear-gradient(135deg,#22d3ee,#a855f7);color:#08080f;font:600 14px system-ui,sans-serif";
     retry.onclick=()=>location.reload();
     box.appendChild(retry);
     root.replaceChildren(box);
     (window as unknown as { NEXA_BOOT_OK?: () => void }).NEXA_BOOT_OK?.();
    }
   }
  })();
  return()=>{cancelled=true;};
 },[]);

 useEffect(()=>{
  const onHostMessage=async(event:MessageEvent)=>{
   if(event.origin!==window.location.origin||event.source!==window)return;
   const d=event.data||{};
   if(d.type==="NEXA_OPEN_AI_SETTINGS"){setSettingsOpen(true);return;}
   if(d.type==="NEXA_OPEN_PRIVACY"){setPrivacy(true);return;}
   if(d.type==="NEXA_NAVIGATE"){
    const destinations:Record<string,View>={"Notes":"notes","Tasks":"tasks","Agent missions":"missions","Capabilities":"capabilities","Knowledge vault":"vault"};
    const destination=destinations[String(d.view||"")];
    if(destination){setView(destination);setSettingsOpen(false);setPrivacy(false);}
    return;
   }
   if(d.type==="NEXA_CLEAR_CHATS"){
    setThreads([welcome]);setActiveId("welcome");setAiError("");
    try{localStorage.removeItem("nexa-threads");localStorage.removeItem("nexa-convs");}catch{}
    return;
   }

   if(d.type==="NEXA_NAVIGATE"){
    const map:Record<string,View>={"Notes":"notes","Tasks":"tasks","Agent missions":"missions","Capabilities":"capabilities","Knowledge vault":"vault"};
    const next=map[d.view];if(next)setView(next);return;
   }
   if(d.type==="NEXA_MODEL_CHANGED"&&typeof d.model==="string"){setAiSettings(p=>({...p,model:d.model}));return;}
   if(d.type==="NEXA_LEGACY_KEY_IMPORT"&&typeof d.key==="string"&&d.key.trim()&&!apiKey.trim()){
    setApiKey(d.key.trim());setRememberApiKey(false);
    setKeyStorageMessage("Your previous key was imported for this session only. Enable Remember to encrypt it on this device.");
    return;
   }
   if(d.type==="NEXA_CONVERSATIONS_UPDATE"&&Array.isArray(d.conversations)){
    const next:Thread[]=d.conversations.map((c:any)=>({id:String(c.id),title:String(c.title||"Conversation"),updatedAt:Date.now(),messages:(Array.isArray(c.m)?c.m:[]).map((m:any,i:number)=>({id:String(c.id)+"-"+i,role:m[0]==="u"?"user":"assistant",text:String(m[1]||""),time:Date.now()}))}));
    setThreads(prev=>{const byId=new Map(prev.map(t=>[t.id,t]));for(const t of next)byId.set(t.id,t);return [...byId.values()].sort((x,y)=>y.updatedAt-x.updatedAt);});return;
   }
   if(d.type==="NEXA_GEMINI_REQUEST"){
    const source=event.source as Window|null;
    try{
     if(!apiKey.trim())throw new Error("No Gemini key is connected. Open AI connections and add your key.");
     const result=await geminiRequest(apiKey.trim(),aiSettings.model,d.body);
     if(result.model!==aiSettings.model)setAiSettings(p=>({...p,model:result.model}));
     source?.postMessage({type:"NEXA_GEMINI_RESPONSE",id:d.id,text:result.text},"*");
    }catch(error){source?.postMessage({type:"NEXA_GEMINI_RESPONSE",id:d.id,error:error instanceof Error?error.message:"Gemini request failed."},"*");}
   }
   if(d.type==="NEXA_GEMINI_MODELS_REQUEST"){
    const source=event.source as Window|null;
    try{
     if(!apiKey.trim())throw new Error("No Gemini key is connected. Open AI connections and add your key.");
     const response=await fetch("https://generativelanguage.googleapis.com/v1beta/models?pageSize=100",{headers:{"x-goog-api-key":apiKey.trim()}});
     const data=await response.json();
     if(!response.ok)throw new Error(data.error?.message||"Could not load Gemini models.");
     const models=(data.models||[]).filter((m:any)=>Array.isArray(m.supportedGenerationMethods)&&m.supportedGenerationMethods.includes("generateContent")).map((m:any)=>String(m.name||"").replace(/^models\//,"")).filter(Boolean);
     source?.postMessage({type:"NEXA_GEMINI_MODELS_RESPONSE",models},"*");
    }catch(error){source?.postMessage({type:"NEXA_GEMINI_MODELS_RESPONSE",error:error instanceof Error?error.message:"Model discovery failed."},"*");}
   }
  };
  window.addEventListener("message",onHostMessage);return()=>window.removeEventListener("message",onHostMessage);
 },[apiKey,aiSettings.model]);
 useEffect(()=>{
  if(!referenceRoot.current)return;
  window.postMessage({type:"NEXA_HOST_CONFIG",keyAvailable:!!apiKey.trim(),model:aiSettings.model,threads},"*");
 },[apiKey,aiSettings.model,threads]);

 function fresh(){const t={id:crypto.randomUUID(),title:"New conversation",updatedAt:Date.now(),messages:[]};setThreads(p=>[t,...p]);setActiveId(t.id);setView("assistant");setMenu(false);}
 async function send(){const text=input.trim();if(!text||!active||aiBusy)return;const u:Message={id:crypto.randomUUID(),role:"user",text,time:Date.now()};setThreads(p=>p.map(t=>t.id===active.id?{...t,title:t.messages.length?t.title:text.slice(0,32),updatedAt:Date.now(),messages:[...t.messages,u]}:t));setInput("");setAiBusy(true);setAiError("");let answer=reply(text);if(apiKey.trim()){try{const contents=[...active.messages,u].slice(-18).map(m=>({role:m.role==="assistant"?"model":"user",parts:[{text:m.text}]}));const result=await geminiRequest(apiKey.trim(),aiSettings.model,{contents,generationConfig:{temperature:0.7,maxOutputTokens:2048}});answer=result.text;if(result.model!==aiSettings.model){setAiSettings(p=>({...p,model:result.model}));setAiError("The selected model was busy or unavailable. NEXA automatically switched to "+result.model+" and completed your request.");}}catch(e){const msg=e instanceof Error?e.message:"Request failed";setAiError(msg);answer="Gemini could not complete this request. Your message remains saved locally. "+msg;}}const a:Message={id:crypto.randomUUID(),role:"assistant",text:answer,time:Date.now()};setThreads(p=>p.map(t=>t.id===active.id?{...t,updatedAt:Date.now(),messages:[...t.messages,a]}:t));const voicePrefs=read("nexa-ai.capabilities.v1",{speakReplies:false,language:"as-IN",voice:"system"});if(voicePrefs.speakReplies){void speakWithDeviceVoice(answer,{lang:voicePrefs.language==="en-IN-hinglish"?"en-IN":voicePrefs.language||"as-IN",gender:normaliseGender(voicePrefs.voice)});}setAiBusy(false);} async function refreshGeminiModels(){if(!apiKey.trim()){setKeyTest("Paste your API key first.");return;}setLoadingGeminiModels(true);setKeyTest("");try{const response=await fetch("https://generativelanguage.googleapis.com/v1beta/models?pageSize=100",{headers:{"x-goog-api-key":apiKey.trim()}});const raw=await response.text();let data:any={};try{data=raw?JSON.parse(raw):{};}catch{}if(!response.ok)throw new Error(data.error?.message||"Google model discovery failed (HTTP "+response.status+").");const models=(data.models||[]).filter((m:any)=>Array.isArray(m.supportedGenerationMethods)&&m.supportedGenerationMethods.includes("generateContent")).map((m:any)=>String(m.name||"").replace(/^models\//,"")).filter(Boolean).sort((a:string,b:string)=>a.localeCompare(b));if(!models.length)throw new Error("Google returned no models supporting generateContent for this key.");setAvailableGeminiModels(models);if(!models.includes(aiSettings.model))setAiSettings(p=>({...p,model:models.find((m:string)=>/flash/i.test(m))||models[0]}));setKeyTest("Loaded "+models.length+" Gemini model(s) available to this API key.");}catch(e){setKeyTest(e instanceof Error?e.message:"Model discovery failed.");}finally{setLoadingGeminiModels(false);}} async function testGemini(){if(!apiKey.trim()){setKeyTest("Paste your API key first.");return;}setTestingKey(true);setKeyTest("");try{const result=await geminiRequest(apiKey.trim(),aiSettings.model,{contents:[{role:"user",parts:[{text:"Reply with exactly: NEXA connection successful"}]}],generationConfig:{maxOutputTokens:32}});if(result.model!==aiSettings.model)setAiSettings(p=>({...p,model:result.model}));setKeyTest("Connected successfully using "+result.model+". Automatic model fallback is enabled.");}catch(e){setKeyTest(e instanceof Error?e.message:"Connection test failed.");}finally{setTestingKey(false);}} function voice(){const SR=(window as any).SpeechRecognition||(window as any).webkitSpeechRecognition;if(!SR){alert("Voice input is not supported in this browser. Try Chrome on Android.");return;}const prefs=read("nexa-ai.capabilities.v1",{language:"as-IN"});const r=new SR();r.lang=prefs.language==="en-IN-hinglish"?"en-IN":prefs.language||"as-IN";r.interimResults=false;r.maxAlternatives=1;r.onstart=()=>setListening(true);r.onend=()=>setListening(false);r.onerror=()=>setListening(false);r.onresult=(e:any)=>setInput(e.results[0][0].transcript);r.start();}
 function clear(){if(!confirm("Delete all NEXA data stored in this browser? This cannot be undone."))return;void secretDelete(GEMINI_SECRET_ID);[KEY,NOTES_KEY,TASKS_KEY,AI_KEY].forEach(k=>localStorage.removeItem(k));setApiKey("");setThreads([welcome]);setNotes([]);setTasks([]);setAiSettings({provider:"gemini",model:"gemini-3.8-flash"});setActiveId("welcome");setPrivacy(false);}
 function addNote(){if(!noteTitle.trim()&&!noteBody.trim())return;setNotes(p=>[{id:crypto.randomUUID(),title:noteTitle.trim()||"Untitled note",body:noteBody.trim(),updatedAt:Date.now()},...p]);setNoteTitle("");setNoteBody("");}
 function addTask(){if(!taskTitle.trim())return;setTasks(p=>[{id:crypto.randomUUID(),title:taskTitle.trim(),due:taskDue,done:false,createdAt:Date.now()},...p]);setTaskTitle("");setTaskDue("");}
 const shown=threads.filter(t=>t.title.toLowerCase().includes(query.toLowerCase())||t.messages.some(m=>m.text.toLowerCase().includes(query.toLowerCase())));
 return <>{voiceNotice&&<div role="status" style={{position:"fixed",left:"50%",bottom:26,transform:"translateX(-50%)",zIndex:4000,maxWidth:"min(92vw,560px)",padding:"11px 18px",borderRadius:999,background:"rgba(11,13,23,0.96)",border:"1px solid rgba(103,232,249,0.4)",color:"#e9eaf5",font:"500 13px/1.5 system-ui,sans-serif",boxShadow:"0 18px 40px rgba(0,0,0,0.45)"}}>{voiceNotice}</div>}<div className="shell" style={{display:view==="assistant"&&!settingsOpen&&!privacy?"none":"block"}}>
 {menu&&<button className="scrim" onClick={()=>setMenu(false)} aria-label="Close menu"/>}
 <aside className={menu?"sidebar open":"sidebar"}>
  <div className="brand"><div className="brand-icon"><Sparkles/></div><div><b>NEXA</b><small>PERSONAL INTELLIGENCE</small></div><button className="icon mobile-close" onClick={()=>setMenu(false)}><X/></button></div>
  <button className="new-chat" onClick={fresh}><Plus size={17}/> New conversation</button>
  <div className="section-label">WORKSPACE</div>
  <button className={view==="assistant"?"nav active":"nav"} onClick={()=>{setView("assistant");setMenu(false);}}><MessageSquare size={17}/> Assistant {view==="assistant"&&<i/>}</button>
  <button className={view==="notes"?"nav active":"nav"} onClick={()=>{setView("notes");setMenu(false);}}><StickyNote size={17}/> Notes <span className="nav-count">{notes.length}</span></button>
  <button className={view==="tasks"?"nav active":"nav"} onClick={()=>{setView("tasks");setMenu(false);}}><ListTodo size={17}/> Tasks <span className="nav-count">{tasks.filter(t=>!t.done).length}</span></button>
  <button className={view==="missions"?"nav active":"nav"} onClick={()=>{setView("missions");setMenu(false);}}><BrainCircuit size={17}/> Agent missions</button>
  <button className={view==="capabilities"?"nav active":"nav"} onClick={()=>{setView("capabilities");setMenu(false);}}><Sparkles size={17}/> Capabilities</button>
  <button className={view==="vault"?"nav active":"nav"} onClick={()=>{setView("vault");setMenu(false);}}><LockKeyhole size={17}/> Knowledge vault</button>
  <button className={view==="device"?"nav active":"nav"} onClick={()=>{setView("device");setMenu(false);}}><Smartphone size={17}/> Device powers</button>
  <button className="nav" onClick={()=>setSettingsOpen(true)}><Cpu size={17}/> AI connections</button><button className="nav" onClick={()=>setPrivacy(true)}><ShieldCheck size={17}/> Privacy center</button>
  {view==="assistant"&&<><div className="history-label">RECENT CONVERSATIONS <Search size={14}/></div><input className="search" placeholder="Search conversations" value={query} onChange={e=>setQuery(e.target.value)}/><div className="threads">{shown.map(t=><button key={t.id} className={t.id===activeId?"thread current":"thread"} onClick={()=>{setActiveId(t.id);setMenu(false);}}>{t.title}</button>)}</div></>}
  <div className="side-bottom"><div className="privacy-chip"><LockKeyhole size={15}/><span><b>Private by design</b><small>Stored on this device</small></span><Check size={14}/></div><button className="account" onClick={()=>setPrivacy(true)}><span className="avatar">N</span><span><b>Personal workspace</b><small>Local mode</small></span><Settings2 size={17}/></button></div>
 </aside>
 <main className="main">
  <header className="topbar"><div className="top-left"><button className="icon menu-button" onClick={()=>setMenu(true)}><Menu/></button><span>Workspace <i>/</i> <b>{view==="assistant"?"Assistant":view==="notes"?"Notes":view==="tasks"?"Tasks":view==="missions"?"Agent missions":view==="vault"?"Knowledge vault":view==="device"?"Device powers":"Capabilities"}</b></span></div><div className="top-right"><span className="local-pill"><i/> LOCAL WORKSPACE</span><button className="icon" onClick={()=>setSettingsOpen(true)} aria-label="AI settings"><Cpu/></button><button className="icon" onClick={()=>setPrivacy(true)}><ShieldCheck/></button></div></header>
  {view==="assistant"&&<><section className="content">
   <div className="hero"><div className="eyebrow">— YOUR PRIVATE AI SPACE —</div><div className="orb"><div><Sparkles size={30}/></div></div><h1>Intelligence, <em>in your hands.</em></h1><p>A calmer space to think, create, and get things done.<br/>Your workspace stays yours.</p><div className="features"><span><LockKeyhole/> Local-first</span><i/><span><Activity/> Ready to assist</span><i/><span><Sparkles/> Hybrid AI roadmap</span></div></div>
   <div className="messages">{active?.messages.map(m=><div className={"message "+m.role} key={m.id}><div className="message-icon">{m.role==="assistant"?<Sparkles size={15}/>:"Y"}</div><div className="message-body"><div className="message-label">{m.role==="assistant"?"NEXA":"YOU"} <small>{new Date(m.time).toLocaleTimeString([],{hour:"2-digit",minute:"2-digit"})}</small></div><p>{m.text}</p></div></div>)}<div ref={bottom}/></div>
   {(!active||active.messages.length<=1)&&<div className="suggestions"><button onClick={()=>setInput("Help me plan my day")}><WandSparkles/><span><b>Plan my day</b><small>Turn priorities into a clear plan</small></span></button><button onClick={()=>setInput("Help me write a professional email")}><FileText/><span><b>Write something</b><small>Draft with clarity and confidence</small></span></button><button onClick={()=>setInput("Explain a complex topic simply")}><BrainCircuit/><span><b>Explore an idea</b><small>Understand something new</small></span></button></div>}
  </section>
  <footer className="composer-wrap"><div className="composer"><textarea rows={1} placeholder="Message NEXA..." value={input} onChange={e=>setInput(e.target.value)} onKeyDown={e=>{if(e.key==="Enter"&&!e.shiftKey){e.preventDefault();send();}}}/><div className="composer-bottom"><small>↵ Enter to send · Shift + Enter for newline</small><div><button className={listening?"icon listening":"icon"} onClick={voice} aria-label="Voice input"><Mic/></button><button className="send" onClick={send} disabled={!input.trim()||aiBusy} aria-label="Send">{aiBusy?<span className="spinner"/>:<ArrowUp/>}</button></div></div></div><div className="footnote"><LockKeyhole/> Your conversations are saved locally on this device. <button onClick={()=>setPrivacy(true)}>Learn about privacy</button></div></footer></>}
  {view==="notes"&&<section className="workspace-page"><div className="page-heading"><div><div className="eyebrow left">PERSONAL KNOWLEDGE</div><h1>Your <em>Notes.</em></h1><p>Capture ideas and keep them on this device.</p></div><span className="count-pill">{notes.length} saved</span></div><div className="create-panel"><input value={noteTitle} onChange={e=>setNoteTitle(e.target.value)} placeholder="Note title"/><textarea value={noteBody} onChange={e=>setNoteBody(e.target.value)} placeholder="Write down an idea, thought, or reminder..." rows={4}/><div className="panel-actions"><small>Saved locally in this browser</small><button className="primary" onClick={addNote}><Plus size={15}/> Save note</button></div></div><div className="note-grid">{notes.map(n=><article className="note-card" key={n.id}><div className="note-card-top"><StickyNote size={16}/><button className="icon" onClick={()=>setNotes(p=>p.filter(x=>x.id!==n.id))} aria-label="Delete note"><Trash2 size={15}/></button></div><h3>{n.title}</h3><p>{n.body}</p><small>{new Date(n.updatedAt).toLocaleString()}</small></article>)}</div>{notes.length===0&&<div className="empty-state"><StickyNote/><b>No notes yet</b><span>Your saved notes will appear here.</span></div>}</section>}
  {view==="missions"&&<MissionStudio apiKey={apiKey} model={aiSettings.model}/>}
  {view==="capabilities"&&<CapabilitiesStudio apiKey={apiKey} model={aiSettings.model}/>}
  {view==="vault"&&<KnowledgeVault/>}
  {view==="device"&&<NativePanel/>}
  {view==="tasks"&&<section className="workspace-page"><div className="page-heading"><div><div className="eyebrow left">PERSONAL PRODUCTIVITY</div><h1>Make it <em>happen.</em></h1><p>Keep track of the next small step.</p></div><span className="count-pill">{tasks.filter(t=>!t.done).length} open</span></div><div className="create-panel task-create"><input value={taskTitle} onChange={e=>setTaskTitle(e.target.value)} onKeyDown={e=>e.key==="Enter"&&addTask()} placeholder="What needs to get done?"/><div className="panel-actions"><label><CalendarDays size={14}/> <input type="date" value={taskDue} onChange={e=>setTaskDue(e.target.value)}/></label><button className="primary" onClick={addTask}><Plus size={15}/> Add task</button></div></div><div className="task-list">{tasks.map(t=><div className={t.done?"task-row done":"task-row"} key={t.id}><button className="task-check" onClick={()=>setTasks(p=>p.map(x=>x.id===t.id?{...x,done:!x.done}:x))}>{t.done&&<Check size={14}/>}</button><div className="task-copy"><b>{t.title}</b>{t.due&&<small>Due {new Date(t.due+"T00:00:00").toLocaleDateString()}</small>}</div><button className="icon" onClick={()=>setTasks(p=>p.filter(x=>x.id!==t.id))} aria-label="Delete task"><Trash2 size={15}/></button></div>)}</div>{tasks.length===0&&<div className="empty-state"><ListTodo/><b>Nothing on your list</b><span>Add a task to get started.</span></div>}</section>}
 </main>
 {settingsOpen&&<div className="modal-backdrop" onClick={()=>setSettingsOpen(false)}><section className="modal" onClick={e=>e.stopPropagation()}><div className="modal-top"><Cpu/><button className="icon" onClick={()=>setSettingsOpen(false)}><X/></button></div><h2>AI connections</h2><p>Connect Google Gemini using a key from Google AI Studio. The key stays in tab memory only and is never saved by NEXA. Sending a prompt transmits that conversation to Google.</p><div className="settings-form"><label>Provider<input value="Google Gemini API" readOnly/></label><label>Gemini model<select value={aiSettings.model} onChange={e=>{setAiSettings(p=>({...p,model:e.target.value}));setKeyTest("");}}>{(availableGeminiModels.length?availableGeminiModels:["gemini-3.8-flash","gemini-3.5-flash-lite","gemini-3.1-flash-lite"]).map(model=><option key={model} value={model}>{model}</option>)}</select></label><label>Google AI Studio API key <small>{rememberApiKey?"(encrypted on this device)":"(session only)"}</small><input type="password" autoComplete="off" value={apiKey} onChange={e=>{setApiKey(e.target.value);setKeyTest("");setKeyStorageMessage("");}} placeholder="Paste your Google AI Studio key"/></label><label className="remember-key-option"><input type="checkbox" checked={rememberApiKey} onChange={e=>setRememberApiKey(e.target.checked)}/> Remember my API key on this device (encrypted)</label></div><div className="provider-note"><LockKeyhole/> {rememberApiKey?"Your key is encrypted with a non-exportable AES-256 device key and stored only in this browser profile. It is never synced to NEXA servers.":"Your key stays in memory only and is cleared when the page reloads. Turn on the option above to remember it encrypted on this device."} Free-tier model access and quotas depend on your Google AI Studio project.</div>{keyStorageMessage&&<p className="key-test-result">{keyStorageMessage}</p>}<button className="secondary test-key" onClick={refreshGeminiModels} disabled={loadingGeminiModels||testingKey||!apiKey.trim()}>{loadingGeminiModels?"Loading available models…":"Refresh available Gemini models"}</button><button className="secondary test-key" onClick={testGemini} disabled={testingKey}>{testingKey?"Testing Gemini…":"Test Gemini connection"}</button>{keyTest&&<p className="key-test-result">{keyTest}</p>}{aiError&&<p className="error-note">{aiError}</p>}<div className="modal-actions"><button className="secondary" disabled={keyStorageBusy} onClick={async()=>{setKeyStorageBusy(true);try{setApiKey("");setRememberApiKey(false);await secretDelete(GEMINI_SECRET_ID);setKeyStorageMessage("Saved device key removed.");setAiError("");setKeyTest("");}catch(e){setKeyStorageMessage(e instanceof Error?e.message:"Could not remove saved key.");}finally{setKeyStorageBusy(false);}}}>Clear saved key</button><button className="primary" disabled={keyStorageBusy} onClick={async()=>{setKeyStorageBusy(true);try{if(rememberApiKey&&apiKey.trim()){await saveDeviceApiKey(apiKey.trim());setKeyStorageMessage("API key saved encrypted on this device.");}else if(!rememberApiKey){await secretDelete(GEMINI_SECRET_ID);setKeyStorageMessage("Session-only mode selected. Saved key removed.");}setSettingsOpen(false);}catch(e){setKeyStorageMessage(e instanceof Error?e.message:"Could not save key securely.");}finally{setKeyStorageBusy(false);}}}><Save size={14}/> {keyStorageBusy?"Saving…":"Save settings"}</button></div><small className="modal-caption">NEXA AI · Optional provider connection</small></section></div>}
 {privacy&&<div className="modal-backdrop" onClick={()=>setPrivacy(false)}><section className="modal" onClick={e=>e.stopPropagation()}><div className="modal-top"><ShieldCheck/><button className="icon" onClick={()=>setPrivacy(false)}><X/></button></div><h2>Your privacy, your control.</h2><p>NEXA stores conversations, notes and tasks in this browser on this device. If you connect an AI provider, the conversation you send is transmitted directly to that provider. Your API key is kept in tab memory unless you explicitly enable encrypted on-device saving; NEXA has no app backend.</p><div className="privacy-items"><div><LockKeyhole/><span><b>Local storage</b><small>Workspace data stays in this browser profile.</small></span><Check/></div><div><Activity/><span><b>Optional AI provider</b><small>{apiKey.trim()?"A provider key is active for this tab.":"No provider key is active right now."}</small></span><Check/></div><div><ShieldCheck/><span><b>No analytics added</b><small>No tracking scripts are included.</small></span><Check/></div></div><button className="delete" onClick={clear}>Delete all local NEXA data</button><small className="modal-caption">NEXA AI · Privacy-first foundation</small></section></div>}
 </div><div ref={referenceRoot} id="nexa-original-app" style={{position:"fixed",inset:0,zIndex:10000,display:view==="assistant"&&!settingsOpen&&!privacy?"block":"none",background:"#04040a"}} /></>;
}
