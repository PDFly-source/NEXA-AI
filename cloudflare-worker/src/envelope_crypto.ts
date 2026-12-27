/**
 * Per-account envelope encryption helpers for Cloudflare Worker (WebCrypto AES-256-GCM).
 *
 * Security model & honest trade-off:
 * - Each account (verified Firebase JWT `sub`) gets a unique cryptographically random 256-bit DEK.
 * - The DEK is wrapped (encrypted) using the Worker secret `NEXA_DATA_MASTER_KEY` with
 *   AES-256-GCM and AAD = `"nexa-dek-v2:<uid>"`, preventing cross-UID ciphertext swaps in D1.
 * - Only wrapped ciphertext + IV are stored in D1 (`account_encryption_keys`).
 * - Master key never enters source code, git, APK, D1, or API responses.
 * - Fails closed when `NEXA_DATA_MASTER_KEY` is missing or invalid length (!= 32 bytes).
 * - Provides encryption at rest with strict authenticated account recovery; it is NOT
 *   end-to-end encryption against the Cloudflare Worker operator.
 */

export const ENVELOPE_ALGO_V2 = "AES-256-GCM-ENV-V2";
export const LEGACY_ALGO_V1 = "AES-256-GCM";

function bytesToB64(bytes: Uint8Array): string {
  let bin = "";
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  return btoa(bin);
}

function b64ToBytes(b64: string): Uint8Array {
  const bin = atob(b64.trim());
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

function hexToBytes(hex: string): Uint8Array {
  const clean = hex.trim();
  const out = new Uint8Array(clean.length / 2);
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16);
  }
  return out;
}

export function isMasterKeyConfigured(raw: string | undefined): boolean {
  if (!raw || !raw.trim()) return false;
  try {
    return parseMasterKeyBytes(raw).byteLength === 32;
  } catch {
    return false;
  }
}

export function parseMasterKeyBytes(raw: string): Uint8Array {
  const clean = raw.trim();
  if (/^[0-9a-fA-F]{64}$/.test(clean)) {
    return hexToBytes(clean);
  }
  const bytes = b64ToBytes(clean);
  if (bytes.byteLength !== 32) {
    throw new Error("NEXA_DATA_MASTER_KEY must decode to exactly 32 bytes (AES-256).");
  }
  return bytes;
}

async function importMasterKey(rawMasterKey: string): Promise<CryptoKey> {
  const keyBytes = parseMasterKeyBytes(rawMasterKey);
  return crypto.subtle.importKey("raw", keyBytes, { name: "AES-GCM" }, false, ["encrypt", "decrypt"]);
}

function aadForUid(uid: string): Uint8Array {
  return new TextEncoder().encode(`nexa-dek-v2:${uid}`);
}

export function generateRandomDekBytes(): Uint8Array {
  return crypto.getRandomValues(new Uint8Array(32));
}

export async function wrapAccountDek(
  rawMasterKey: string,
  uid: string,
  dekBytes: Uint8Array
): Promise<{ wrappedDekB64: string; wrapIvB64: string }> {
  if (!uid || !uid.trim()) throw new Error("UID required for AAD binding.");
  if (dekBytes.byteLength !== 32) throw new Error("DEK must be 32 bytes.");
  const masterKey = await importMasterKey(rawMasterKey);
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = await crypto.subtle.encrypt(
    { name: "AES-GCM", iv, additionalData: aadForUid(uid), tagLength: 128 },
    masterKey,
    dekBytes
  );
  return {
    wrappedDekB64: bytesToB64(new Uint8Array(ct)),
    wrapIvB64: bytesToB64(iv),
  };
}

export async function unwrapAccountDek(
  rawMasterKey: string,
  uid: string,
  wrappedDekB64: string,
  wrapIvB64: string
): Promise<Uint8Array> {
  if (!uid || !uid.trim()) throw new Error("UID required for AAD binding.");
  const masterKey = await importMasterKey(rawMasterKey);
  const iv = b64ToBytes(wrapIvB64);
  const ct = b64ToBytes(wrappedDekB64);
  const plain = await crypto.subtle.decrypt(
    { name: "AES-GCM", iv, additionalData: aadForUid(uid), tagLength: 128 },
    masterKey,
    ct
  );
  return new Uint8Array(plain);
}

export function encodeDekB64(dekBytes: Uint8Array): string {
  return bytesToB64(dekBytes);
}
