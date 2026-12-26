import type { Env, FirebaseJwtPayload } from "./types.ts";

const JWK_URL =
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";

export const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, PUT, PATCH, DELETE, OPTIONS",
  "Access-Control-Allow-Headers": "Authorization, Content-Type, If-None-Match, X-Idempotency-Key",
  "Access-Control-Max-Age": "86400",
};

let cachedJwks: { keys: JsonWebKey[]; fetchedAt: number } | null = null;
const memoryRateWindow = new Map<string, { count: number; resetAt: number }>();

export function jsonResponse(data: unknown, status = 200, extraHeaders: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...CORS_HEADERS,
      ...extraHeaders,
    },
  });
}

export async function sha256Hex(input: string): Promise<string> {
  const bytes = new TextEncoder().encode(input);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

export function base64UrlToUint8Array(input: string): Uint8Array {
  const padded = input.replace(/-/g, "+").replace(/_/g, "/") + "=".repeat((4 - (input.length % 4)) % 4);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

async function getFirebaseJwks(): Promise<JsonWebKey[]> {
  const now = Date.now();
  if (cachedJwks && now - cachedJwks.fetchedAt < 300_000) {
    return cachedJwks.keys;
  }
  const resp = await fetch(JWK_URL);
  if (!resp.ok) {
    throw new Error(`Failed to fetch Firebase JWKs: ${resp.status}`);
  }
  const body = (await resp.json()) as { keys?: JsonWebKey[] };
  const keys = body.keys ?? [];
  cachedJwks = { keys, fetchedAt: now };
  return keys;
}

export async function verifyFirebaseIdTokenWithKeys(
  token: string,
  projectId: string,
  keysProvider: () => Promise<JsonWebKey[]> = getFirebaseJwks,
  nowSec = Math.floor(Date.now() / 1000)
): Promise<FirebaseJwtPayload | null> {
  const parts = token.split(".");
  if (parts.length !== 3) return null;

  try {
    const headerJson = JSON.parse(new TextDecoder().decode(base64UrlToUint8Array(parts[0]))) as {
      alg?: string;
      kid?: string;
    };
    if (headerJson.alg !== "RS256" || !headerJson.kid) return null;

    const payload = JSON.parse(new TextDecoder().decode(base64UrlToUint8Array(parts[1]))) as FirebaseJwtPayload;
    if (
      payload.aud !== projectId ||
      payload.iss !== `https://securetoken.google.com/${projectId}` ||
      !payload.sub ||
      payload.exp <= nowSec
    ) {
      return null;
    }

    let keys = await keysProvider();
    let jwk = keys.find((k) => (k as { kid?: string }).kid === headerJson.kid);
    if (!jwk && keysProvider === getFirebaseJwks) {
      cachedJwks = null;
      keys = await getFirebaseJwks();
      jwk = keys.find((k) => (k as { kid?: string }).kid === headerJson.kid);
    }
    if (!jwk) return null;

    const cryptoKey = await crypto.subtle.importKey(
      "jwk",
      jwk,
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
      false,
      ["verify"]
    );
    const signingInput = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);
    const signature = base64UrlToUint8Array(parts[2]);
    const valid = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", cryptoKey, signature, signingInput);
    return valid ? payload : null;
  } catch {
    return null;
  }
}

export async function verifyFirebaseIdToken(request: Request, projectId: string): Promise<FirebaseJwtPayload | null> {
  const auth = request.headers.get("Authorization") ?? "";
  if (!auth.startsWith("Bearer ")) return null;
  return verifyFirebaseIdTokenWithKeys(auth.slice(7).trim(), projectId);
}

export async function checkRateLimit(env: Env, key: string, limitPerMinute = 60): Promise<boolean> {
  if (env.NEXA_KV) {
    const kvKey = `rl:${key}:${Math.floor(Date.now() / 60_000)}`;
    const current = Number((await env.NEXA_KV.get(kvKey)) ?? "0");
    if (current >= limitPerMinute) return false;
    await env.NEXA_KV.put(kvKey, String(current + 1), { expirationTtl: 120 });
    return true;
  }
  const now = Date.now();
  const entry = memoryRateWindow.get(key);
  if (!entry || now > entry.resetAt) {
    memoryRateWindow.set(key, { count: 1, resetAt: now + 60_000 });
    return true;
  }
  if (entry.count >= limitPerMinute) return false;
  entry.count += 1;
  return true;
}

export async function readBoundedJson(request: Request, maxBytes = 65_536): Promise<Record<string, unknown> | null> {
  const raw = await request.text();
  if (raw.length > maxBytes) return null;
  if (!raw.trim()) return {};
  try {
    const parsed = JSON.parse(raw) as unknown;
    return typeof parsed === "object" && parsed !== null && !Array.isArray(parsed)
      ? (parsed as Record<string, unknown>)
      : null;
  } catch {
    return null;
  }
}
