const DB_NAME = "nexa-ai-private-vault";
const DB_VERSION = 1;
const META_STORE = "meta";
const ITEMS_STORE = "items";
const META_ID = "vault";
const ITERATIONS = 310_000;
export type VaultItem = { id: string; title: string; text: string; mime: string; createdAt: number; updatedAt: number };
type VaultMeta = { id: string; salt: string; verifier: string; verifierIv: string; iterations: number; createdAt: number };
type CipherRecord = { id: string; iv: string; cipher: string; updatedAt: number };
function bytesToBase64(bytes: Uint8Array): string { let binary = ""; bytes.forEach(byte => binary += String.fromCharCode(byte)); return btoa(binary); }
function base64ToBytes(value: string): Uint8Array { const binary = atob(value); return Uint8Array.from(binary, char => char.charCodeAt(0)); }
function openDb(): Promise<IDBDatabase> {
  if (!("indexedDB" in window) || !("crypto" in window) || !crypto.subtle) return Promise.reject(new Error("Encrypted vault requires a modern browser on HTTPS or localhost."));
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB_NAME, DB_VERSION);
    request.onupgradeneeded = () => { const db = request.result; if (!db.objectStoreNames.contains(META_STORE)) db.createObjectStore(META_STORE, { keyPath: "id" }); if (!db.objectStoreNames.contains(ITEMS_STORE)) db.createObjectStore(ITEMS_STORE, { keyPath: "id" }); };
    request.onsuccess = () => resolve(request.result); request.onerror = () => reject(request.error || new Error("Could not open private vault."));
  });
}
function requestValue<T>(request: IDBRequest<T>): Promise<T> { return new Promise((resolve, reject) => { request.onsuccess = () => resolve(request.result); request.onerror = () => reject(request.error || new Error("Vault database request failed.")); }); }
async function getMeta(db: IDBDatabase): Promise<VaultMeta | undefined> { return requestValue(db.transaction(META_STORE, "readonly").objectStore(META_STORE).get(META_ID)); }
async function derive(password: string, salt: Uint8Array, iterations: number): Promise<CryptoKey> {
  const material = await crypto.subtle.importKey("raw", new TextEncoder().encode(password), "PBKDF2", false, ["deriveKey"]);
  return crypto.subtle.deriveKey({ name: "PBKDF2", salt, iterations, hash: "SHA-256" }, material, { name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"]);
}
async function digestVerifier(key: CryptoKey, iv: Uint8Array): Promise<string> { const proof = await crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, new TextEncoder().encode("NEXA private vault verification v1")); return bytesToBase64(new Uint8Array(proof)); }
async function keyFor(password: string, meta: VaultMeta): Promise<CryptoKey> {
  const key = await derive(password, base64ToBytes(meta.salt), meta.iterations);
  const proof = await digestVerifier(key, base64ToBytes(meta.verifierIv));
  if (proof !== meta.verifier) throw new Error("Incorrect vault passphrase.");
  return key;
}
export async function vaultStatus(): Promise<{ exists: boolean; count: number }> {
  const db = await openDb(); try { const meta = await getMeta(db); const count = await requestValue<number>(db.transaction(ITEMS_STORE, "readonly").objectStore(ITEMS_STORE).count()); return { exists: !!meta, count }; } finally { db.close(); }
}
export async function createVault(password: string): Promise<CryptoKey> {
  if (password.length < 10) throw new Error("Use a passphrase with at least 10 characters.");
  const db = await openDb(); try {
    if (await getMeta(db)) throw new Error("A vault already exists. Unlock it instead.");
    const salt = crypto.getRandomValues(new Uint8Array(16)); const key = await derive(password, salt, ITERATIONS);
    const verifierIv = crypto.getRandomValues(new Uint8Array(12));
    const meta: VaultMeta = { id: META_ID, salt: bytesToBase64(salt), verifier: await digestVerifier(key, verifierIv), verifierIv: bytesToBase64(verifierIv), iterations: ITERATIONS, createdAt: Date.now() };
    await requestValue(db.transaction(META_STORE, "readwrite").objectStore(META_STORE).put(meta)); return key;
  } finally { db.close(); }
}
export async function unlockVault(password: string): Promise<CryptoKey> {
  const db = await openDb(); try { const meta = await getMeta(db); if (!meta) throw new Error("Create a vault first."); return await keyFor(password, meta); } finally { db.close(); }
}
export async function saveVaultItem(key: CryptoKey, item: VaultItem): Promise<void> {
  const db = await openDb(); try {
    const iv = crypto.getRandomValues(new Uint8Array(12)); const plain = new TextEncoder().encode(JSON.stringify(item));
    const encrypted = await crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, plain);
    const record: CipherRecord = { id: item.id, iv: bytesToBase64(iv), cipher: bytesToBase64(new Uint8Array(encrypted)), updatedAt: item.updatedAt };
    await requestValue(db.transaction(ITEMS_STORE, "readwrite").objectStore(ITEMS_STORE).put(record));
  } finally { db.close(); }
}
export async function readVaultItems(key: CryptoKey): Promise<VaultItem[]> {
  const db = await openDb(); try {
    const records = await requestValue<CipherRecord[]>(db.transaction(ITEMS_STORE, "readonly").objectStore(ITEMS_STORE).getAll());
    const items = await Promise.all(records.map(async record => {
      const plain = await crypto.subtle.decrypt({ name: "AES-GCM", iv: base64ToBytes(record.iv) }, key, base64ToBytes(record.cipher));
      return JSON.parse(new TextDecoder().decode(plain)) as VaultItem;
    }));
    return items.sort((a,b) => b.updatedAt-a.updatedAt);
  } finally { db.close(); }
}
export async function deleteVaultItem(id: string): Promise<void> {
  const db = await openDb(); try { await requestValue(db.transaction(ITEMS_STORE, "readwrite").objectStore(ITEMS_STORE).delete(id)); } finally { db.close(); }
}
export async function deleteVault(): Promise<void> {
  await new Promise<void>((resolve,reject)=>{ const request=indexedDB.deleteDatabase(DB_NAME); request.onsuccess=()=>resolve(); request.onerror=()=>reject(request.error); request.onblocked=()=>reject(new Error("Close other NEXA tabs before deleting the vault.")); });
}
