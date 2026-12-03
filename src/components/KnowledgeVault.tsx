import { useEffect, useMemo, useState } from "react";
import * as pdfjsLib from "pdfjs-dist";
import mammoth from "mammoth/mammoth.browser";
pdfjsLib.GlobalWorkerOptions.workerSrc = new URL("pdfjs-dist/build/pdf.worker.min.mjs", import.meta.url).toString();
import { FilePlus2, KeyRound, LockKeyhole, LockOpen, Search, ShieldCheck, Trash2, Upload, Vault } from "lucide-react";
import { createVault, deleteVault, deleteVaultItem, readVaultItems, saveVaultItem, unlockVault, vaultStatus, type VaultItem } from "../lib/private-vault";
export default function KnowledgeVault() {
  const [exists,setExists]=useState(false),[count,setCount]=useState(0),[key,setKey]=useState<CryptoKey|null>(null),[password,setPassword]=useState("");
  const [items,setItems]=useState<VaultItem[]>([]),[title,setTitle]=useState(""),[body,setBody]=useState(""),[query,setQuery]=useState("");
  const [busy,setBusy]=useState(false),[error,setError]=useState(""),[notice,setNotice]=useState("");
  async function refresh(){try{const status=await vaultStatus();setExists(status.exists);setCount(status.count);}catch(e){setError(e instanceof Error?e.message:"Vault unavailable.");}}
  useEffect(()=>{void refresh();},[]);
  const visible=useMemo(()=>items.filter(x=>(x.title+" "+x.text).toLowerCase().includes(query.toLowerCase())),[items,query]);
  async function loadItems(secret:CryptoKey){const saved=await readVaultItems(secret);setItems(saved);setCount(saved.length);}
  async function submit(){if(!password)return;setBusy(true);setError("");setNotice("");try{const secret=exists?await unlockVault(password):await createVault(password);setKey(secret);setPassword("");await loadItems(secret);setNotice(exists?"Private vault unlocked.":"Encrypted vault created on this device.");await refresh();}catch(e){setError(e instanceof Error?e.message:"Could not unlock vault.");}finally{setBusy(false);}}
  async function addItem(){if(!key||(!title.trim()&&!body.trim()))return;setBusy(true);setError("");try{const now=Date.now();const item={id:crypto.randomUUID(),title:title.trim()||"Untitled document",text:body.trim(),mime:"text/plain",createdAt:now,updatedAt:now};await saveVaultItem(key,item);setTitle("");setBody("");await loadItems(key);setNotice("Encrypted note saved.");}catch(e){setError(e instanceof Error?e.message:"Could not save encrypted note.");}finally{setBusy(false);}}
  async function importFile(file?:File){
    if(!key||!file)return;
    setBusy(true);setError("");
    try{
      if(file.size>20*1024*1024)throw new Error("Maximum import size is 20 MB.");
      const name=file.name.toLowerCase();let text="";let mime=file.type||"text/plain";
      if(name.endsWith(".pdf")){
        mime="application/pdf";
        const pdf=await pdfjsLib.getDocument({data:await file.arrayBuffer()}).promise;
        const pages:string[]=[];
        for(let pageNo=1;pageNo<=pdf.numPages;pageNo++){
          const page=await pdf.getPage(pageNo);const content=await page.getTextContent();
          pages.push(content.items.map(item=>"str" in item?item.str:"").filter(Boolean).join(" "));
        }
        text=pages.join("\n\n");
        if(!text.trim())throw new Error("No selectable text found. Scanned PDFs need OCR, which is not supported yet.");
      }else if(name.endsWith(".docx")){
        mime="application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        const result=await mammoth.extractRawText({arrayBuffer:await file.arrayBuffer()});text=result.value;
        if(!text.trim())throw new Error("No text found in this DOCX file.");
      }else{
        const allowed=["text/plain","text/markdown","text/csv","application/json"];
        if(!allowed.includes(file.type)&&!(/\.(txt|md|csv|json)$/i).test(file.name))throw new Error("Supported formats: TXT, Markdown, CSV, JSON, PDF and DOCX.");
        text=await file.text();
      }
      const item={id:crypto.randomUUID(),title:file.name,text,mime,createdAt:Date.now(),updatedAt:Date.now()};
      await saveVaultItem(key,item);await loadItems(key);setNotice(file.name+" extracted and encrypted in your local vault.");
    }catch(e){setError(e instanceof Error?e.message:"Import failed.");}
    finally{setBusy(false);}
  }
  async function remove(id:string){if(!confirm("Permanently delete this encrypted item?"))return;try{await deleteVaultItem(id);if(key)await loadItems(key);}catch(e){setError(e instanceof Error?e.message:"Delete failed.");}}
  async function lock(){setKey(null);setItems([]);setPassword("");setNotice("Vault locked. The encryption key was cleared from this page's state.");}
  async function destroy(){if(!confirm("Permanently delete the entire encrypted vault and every item? This cannot be undone."))return;try{await lock();await deleteVault();await refresh();setNotice("Encrypted vault deleted.");}catch(e){setError(e instanceof Error?e.message:"Could not delete vault.");}}
  return <section className="workspace-page vault-page">
    <div className="page-heading"><div><div className="eyebrow left">PRIVATE KNOWLEDGE BASE</div><h1>Knowledge <em>Vault.</em></h1><p>Encrypt notes and extracted text from TXT, Markdown, CSV, JSON, PDF and DOCX files on this device.</p></div><span className="count-pill">{key?items.length:count} items</span></div>
    {!key?<div className="create-panel vault-unlock"><div className="vault-mark"><Vault size={24}/></div><h2>{exists?"Unlock your private vault":"Create your encrypted vault"}</h2><p>{exists?"Your vault is encrypted with a passphrase only you know.":"Set a strong passphrase. NEXA cannot recover it if you forget it."}</p><label>VAULT PASSPHRASE<input type="password" autoComplete="current-password" value={password} onChange={e=>setPassword(e.target.value)} onKeyDown={e=>e.key==="Enter"&&submit()} placeholder="At least 10 characters"/></label><button className="primary" disabled={busy||password.length<10} onClick={submit}>{busy?"Working…":exists?<><LockOpen size={15}/> Unlock vault</>:<><KeyRound size={15}/> Create encrypted vault</>}</button></div>:
    <><div className="vault-banner"><ShieldCheck/><span><b>AES-256-GCM encryption enabled</b><small>PBKDF2-SHA-256 · 310,000 iterations · data encrypted before IndexedDB storage</small></span><button className="cap-secondary" onClick={lock}><LockKeyhole size={14}/> Lock</button></div>
    <div className="create-panel vault-create"><input value={title} onChange={e=>setTitle(e.target.value)} placeholder="Document or note title"/><textarea rows={4} value={body} onChange={e=>setBody(e.target.value)} placeholder="Write private notes. Content is encrypted before it is stored."/><div className="panel-actions"><small>Plain text is never stored in IndexedDB.</small><button className="primary" disabled={busy||!body.trim()} onClick={addItem}><FilePlus2 size={15}/> Encrypt & save</button></div><label className="vault-import"><Upload size={15}/> Import TXT / MD / CSV / JSON / PDF / DOCX<input type="file" accept=".txt,.md,.csv,.json,.pdf,.docx,text/plain,text/markdown,text/csv,application/json,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document" disabled={busy} onChange={e=>importFile(e.target.files?.[0])}/></label></div>
    <div className="vault-search"><Search size={15}/><input value={query} onChange={e=>setQuery(e.target.value)} placeholder="Search decrypted vault items"/></div>
    <div className="vault-items">{visible.map(item=><article className="vault-item" key={item.id}><div><b>{item.title}</b><small>{new Date(item.updatedAt).toLocaleString()} · {item.mime}</small></div><p>{item.text}</p><button className="icon" onClick={()=>remove(item.id)} aria-label="Delete item"><Trash2 size={15}/></button></article>)}</div>{!visible.length&&<div className="empty-state"><Vault/><b>No vault items</b><span>Add a note or import a text document.</span></div>}
    <button className="vault-danger" onClick={destroy}>Delete entire encrypted vault</button></>}
    {error&&<p className="error-note">{error}</p>}{notice&&<p className="vault-notice">{notice}</p>}
    <p className="cap-note">Security note: this is a passphrase-encrypted local vault, not device biometric storage. Keep a secure copy of your passphrase. Clearing browser data or uninstalling the app can permanently remove the vault. Imported content is sent nowhere unless you later choose to share it with an AI provider.</p>
  </section>;
}
