import { useEffect, useMemo, useState } from "react";
import { FilePlus2, KeyRound, LockKeyhole, LockOpen, Search, ShieldCheck, Trash2, Upload, Vault } from "lucide-react";
import { createVault, deleteVault, deleteVaultItem, readVaultItems, saveVaultItem, unlockVault, vaultStatus, type VaultItem } from "../lib/private-vault";
export default function KnowledgeVault() {
  const [exists,setExists]=useState(false),[count,setCount]=useState(0),[key,setKey]=useState<CryptoKey|null>(null),[password,setPassword]=useState("");
  const [items,setItems]=useState<VaultItem[]>([]),[title,setTitle]=useState(""),[body,setBody]=useState(""),[query,setQuery]=useState("");
  const [busy,setBusy]=useState(false),[error,setError]=useState(""),[notice,setNotice]=useState("");
  async function refresh(){try{const status=await vaultStatus();setExists(status.exists);setCount(status.count);}catch(e){setError(e instanceof Error?e.message:"Vault unavailable.");}}
  useEffect(()=>{void refresh();},[]);
  const visible=useMemo(()=>{const terms=Array.from(new Set(query.toLowerCase().normalize("NFKC").split(/[^\\p{L}\\p{N}]+/u).filter(token=>token.length>1)));if(!terms.length)return items;return items.map(item=>{const title=item.title.toLowerCase().normalize("NFKC"),text=item.text.toLowerCase().normalize("NFKC");let score=0;for(const term of terms){const titleHits=title.split(term).length-1;const textHits=text.split(term).length-1;if(titleHits)score+=titleHits*8;if(textHits)score+=Math.min(textHits,12)*2;if(title.includes(term))score+=4;}const phrase=(item.title+" "+item.text).toLowerCase().includes(query.toLowerCase().trim());if(phrase)score+=12;return {item,score};}).filter(result=>result.score>0).sort((a,b)=>b.score-a.score||b.item.updatedAt-a.item.updatedAt).map(result=>result.item);},[items,query]);
  async function loadItems(secret:CryptoKey){const saved=await readVaultItems(secret);setItems(saved);setCount(saved.length);}
  async function submit(){if(!password)return;setBusy(true);setError("");setNotice("");try{const secret=exists?await unlockVault(password):await createVault(password);setKey(secret);setPassword("");await loadItems(secret);setNotice(exists?"Private vault unlocked.":"Encrypted vault created on this device.");await refresh();}catch(e){setError(e instanceof Error?e.message:"Could not unlock vault.");}finally{setBusy(false);}}
  async function addItem(){if(!key||(!title.trim()&&!body.trim()))return;setBusy(true);setError("");try{const now=Date.now();const item={id:crypto.randomUUID(),title:title.trim()||"Untitled document",text:body.trim(),mime:"text/plain",createdAt:now,updatedAt:now};await saveVaultItem(key,item);setTitle("");setBody("");await loadItems(key);setNotice("Encrypted note saved.");}catch(e){setError(e instanceof Error?e.message:"Could not save encrypted note.");}finally{setBusy(false);}}
  async function extractDocumentText(file:File):Promise<string>{
    const extension=file.name.toLowerCase().split(".").pop();
    if(extension==="pdf"){
      const pdfjs=await import("pdfjs-dist");
      pdfjs.GlobalWorkerOptions.workerSrc=new URL("pdfjs-dist/build/pdf.worker.min.mjs",import.meta.url).toString();
      // pdfjs-dist 6 removed PDFDocumentProxy.destroy(); the loading task owns the worker now.
      // Releasing it through the task keeps the worker from leaking after every import.
      const task=pdfjs.getDocument({data:await file.arrayBuffer()});
      const document=await task.promise;
      if(document.numPages>100){await task.destroy();throw new Error("PDF is over the 100-page import limit.");}
      const pages:string[]=[];
      try{
        for(let pageNumber=1;pageNumber<=document.numPages;pageNumber++){
          const page=await document.getPage(pageNumber);
          const content=await page.getTextContent();
          pages.push(content.items.map(item=>"str" in item?item.str:"").join(" "));
        }
      }finally{await task.destroy();}
      return pages.join("\n\n");
    }
    if(extension==="docx"){
      const mammoth=await import("mammoth");
      const result=await mammoth.extractRawText({arrayBuffer:await file.arrayBuffer()});
      return result.value;
    }
    return file.text();
  }
  async function importFile(file?:File){
    if(!key||!file)return;
    setBusy(true);setError("");setNotice("");
    try{
      if(file.size>5*1024*1024)throw new Error("Maximum import size is 5 MB.");
      const extension=file.name.toLowerCase().split(".").pop();
      if(!extension||!["txt","md","csv","json","pdf","docx"].includes(extension))throw new Error("Supported formats: TXT, Markdown, CSV, JSON, PDF and DOCX.");
      const text=await extractDocumentText(file);
      if(!text.trim())throw new Error("No selectable text found. Scanned PDFs require OCR, which is not included yet.");
      const item={id:crypto.randomUUID(),title:file.name,text,mime:file.type||"text/plain",createdAt:Date.now(),updatedAt:Date.now()};
      await saveVaultItem(key,item);await loadItems(key);setNotice(file.name+" encrypted and imported.");
    }catch(e){setError(e instanceof Error?e.message:"Import failed.");}
    finally{setBusy(false);}
  }
  async function exportBackup(){if(!key)return;setBusy(true);setError("");try{const records=await readVaultItems(key);const iv=crypto.getRandomValues(new Uint8Array(12));const plain=new TextEncoder().encode(JSON.stringify({format:"nexa-vault-backup",version:1,exportedAt:new Date().toISOString(),items:records}));const cipher=await crypto.subtle.encrypt({name:"AES-GCM",iv},key,plain);const payload={format:"nexa-vault-backup",version:1,iv:Array.from(iv),ciphertext:Array.from(new Uint8Array(cipher))};const blob=new Blob([JSON.stringify(payload)],{type:"application/json"});const url=URL.createObjectURL(blob);const a=document.createElement("a");a.href=url;a.download="nexa-encrypted-vault-backup-"+new Date().toISOString().slice(0,10)+".json";a.click();URL.revokeObjectURL(url);setNotice("Encrypted backup exported. Keep your vault passphrase safe; it is required to restore.");}catch(e){setError(e instanceof Error?e.message:"Backup export failed.");}finally{setBusy(false);}}
  async function importBackup(file?:File){if(!key||!file)return;setBusy(true);setError("");setNotice("");try{if(file.size>25*1024*1024)throw new Error("Backup exceeds the 25 MB limit.");const payload=JSON.parse(await file.text());if(payload.format!=="nexa-vault-backup"||payload.version!==1||!Array.isArray(payload.iv)||!Array.isArray(payload.ciphertext))throw new Error("This is not a supported NEXA encrypted vault backup.");const plain=await crypto.subtle.decrypt({name:"AES-GCM",iv:new Uint8Array(payload.iv)},key,new Uint8Array(payload.ciphertext));const bundle=JSON.parse(new TextDecoder().decode(plain));if(bundle.format!=="nexa-vault-backup"||bundle.version!==1||!Array.isArray(bundle.items))throw new Error("Backup contents are invalid.");if(bundle.items.length>10000)throw new Error("Backup contains too many records.");for(const item of bundle.items){if(!item||typeof item.id!=="string"||typeof item.title!=="string"||typeof item.text!=="string"||typeof item.mime!=="string"||typeof item.createdAt!=="number"||typeof item.updatedAt!=="number"||item.text.length>10*1024*1024)throw new Error("Backup contains an invalid or oversized record.");}for(const item of bundle.items)await saveVaultItem(key,item);await loadItems(key);setNotice("Restored "+bundle.items.length+" encrypted item(s). Existing items with matching IDs were updated.");}catch(e){setError(e instanceof Error?e.message:"Backup import failed. Check that this backup belongs to this vault and its passphrase is correct.");}finally{setBusy(false);}}
  async function remove(id:string){if(!confirm("Permanently delete this encrypted item?"))return;try{await deleteVaultItem(id);if(key)await loadItems(key);}catch(e){setError(e instanceof Error?e.message:"Delete failed.");}}
  async function lock(){setKey(null);setItems([]);setPassword("");setNotice("Vault locked. The encryption key was cleared from this page's state.");}
  async function destroy(){if(!confirm("Permanently delete the entire encrypted vault and every item? This cannot be undone."))return;try{await lock();await deleteVault();await refresh();setNotice("Encrypted vault deleted.");}catch(e){setError(e instanceof Error?e.message:"Could not delete vault.");}}
  return <section className="workspace-page vault-page">
    <div className="page-heading"><div><div className="eyebrow left">PRIVATE KNOWLEDGE BASE</div><h1>Knowledge <em>Vault.</em></h1><p>Encrypt private notes and text documents on this device.</p></div><span className="count-pill">{key?items.length:count} items</span></div>
    {!key?<div className="create-panel vault-unlock"><div className="vault-mark"><Vault size={24}/></div><h2>{exists?"Unlock your private vault":"Create your encrypted vault"}</h2><p>{exists?"Your vault is encrypted with a passphrase only you know.":"Set a strong passphrase. NEXA cannot recover it if you forget it."}</p><label>VAULT PASSPHRASE<input type="password" autoComplete="current-password" value={password} onChange={e=>setPassword(e.target.value)} onKeyDown={e=>e.key==="Enter"&&submit()} placeholder="At least 10 characters"/></label><button className="primary" disabled={busy||password.length<10} onClick={submit}>{busy?"Working…":exists?<><LockOpen size={15}/> Unlock vault</>:<><KeyRound size={15}/> Create encrypted vault</>}</button></div>:
    <><div className="vault-banner"><ShieldCheck/><span><b>AES-256-GCM encryption enabled</b><small>PBKDF2-SHA-256 · 310,000 iterations · data encrypted before IndexedDB storage</small></span><button className="cap-secondary" onClick={lock}><LockKeyhole size={14}/> Lock</button></div>
    <div className="create-panel vault-create"><input value={title} onChange={e=>setTitle(e.target.value)} placeholder="Document or note title"/><textarea rows={4} value={body} onChange={e=>setBody(e.target.value)} placeholder="Write private notes. Content is encrypted before it is stored."/><div className="panel-actions"><small>Plain text is never stored in IndexedDB.</small><button className="primary" disabled={busy||!body.trim()} onClick={addItem}><FilePlus2 size={15}/> Encrypt & save</button></div><label className="vault-import"><Upload size={15}/> Import TXT / MD / CSV / JSON / PDF / DOCX<input type="file" accept=".txt,.md,.csv,.json,.pdf,.docx,text/plain,text/markdown,text/csv,application/json,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document" disabled={busy} onChange={e=>importFile(e.target.files?.[0])}/></label></div>
    <div className="panel-actions vault-backup-actions"><button className="cap-secondary" disabled={busy} onClick={exportBackup}>Export encrypted backup</button><label className="vault-import">Import encrypted backup<input type="file" accept=".json,application/json" disabled={busy} onChange={e=>{void importBackup(e.target.files?.[0]);e.currentTarget.value="";}}/></label></div>
    <div className="vault-search"><Search size={15}/><input value={query} onChange={e=>setQuery(e.target.value)} placeholder="Search by keywords or phrases · best matches first"/></div>
    <div className="vault-items">{visible.map(item=><article className="vault-item" key={item.id}><div><b>{item.title}</b><small>{new Date(item.updatedAt).toLocaleString()} · {item.mime}</small></div><p>{item.text}</p><button className="icon" onClick={()=>remove(item.id)} aria-label="Delete item"><Trash2 size={15}/></button></article>)}</div>{!visible.length&&<div className="empty-state"><Vault/><b>No vault items</b><span>Add a note or import a text document.</span></div>}
    <button className="vault-danger" onClick={destroy}>Delete entire encrypted vault</button></>}
    {error&&<p className="error-note">{error}</p>}{notice&&<p className="vault-notice">{notice}</p>}
    <p className="cap-note">Security note: this is a passphrase-encrypted local vault, not device biometric storage. Keep a secure copy of your passphrase. Clearing browser data or uninstalling the app can permanently remove the vault. Imported content is sent nowhere unless you later choose to share it with an AI provider.</p>
  </section>;
}
