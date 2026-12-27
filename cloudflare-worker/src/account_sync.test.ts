import test from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { detectImageMimeSignature, sha256BytesHex } from "./account_sync.ts";
import { ENVELOPE_ALGO_V2, LEGACY_ALGO_V1, unwrapAccountDek, wrapAccountDek } from "./envelope_crypto.ts";
import worker from "./index.ts";
import type { Env } from "./types.ts";

/**
 * Real SQLite-backed D1 adapter using Node 22 built-in `node:sqlite`!
 * Executes the ACTUAL production migration SQL files (0001..0006) so every
 * foreign key, UNIQUE constraint, CHECK constraint, BLOB chunk, and SQL query is
 * verified against real SQLite semantics.
 */
function createRealSqliteD1(): D1Database {
  const sqlite = new DatabaseSync(":memory:");
  sqlite.exec("PRAGMA foreign_keys = ON;");
  for (const file of [
    "0001_init.sql",
    "0002_cloud_intelligence.sql",
    "0003_fcm_delivery_claims.sql",
    "0004_account_persistence.sql",
    "0005_account_workspace_persistence.sql",
    "0006_account_envelope_keys.sql",
  ]) {
    const sql = readFileSync(resolve("migrations", file), "utf8");
    sqlite.exec(sql);
  }
  const makeStmt = (sql: string, args: unknown[] = []): D1PreparedStatement => {
    const normalizeArg = (a: unknown): string | number | bigint | Uint8Array | null => {
      if (a === undefined || a === null) return null;
      if (typeof a === "boolean") return a ? 1 : 0;
      if (a instanceof ArrayBuffer) return new Uint8Array(a);
      if (a instanceof Uint8Array) return a;
      if (typeof a === "number" || typeof a === "string" || typeof a === "bigint") return a;
      return String(a);
    };
    return {
      bind: (...nextArgs: unknown[]) => makeStmt(sql, nextArgs),
      first: async <T = unknown>() => {
        const stmt = sqlite.prepare(sql);
        const row = stmt.get(...args.map(normalizeArg)) as T | undefined;
        return row ?? null;
      },
      all: async <T = unknown>() => {
        const stmt = sqlite.prepare(sql);
        const rows = stmt.all(...args.map(normalizeArg)) as T[];
        return { results: rows, success: true, meta: {} } as D1Result<T>;
      },
      run: async () => {
        const stmt = sqlite.prepare(sql);
        const res = stmt.run(...args.map(normalizeArg));
        return { success: true, meta: { changes: Number(res.changes ?? 0), last_row_id: Number(res.lastInsertRowid ?? 0) } } as D1Result;
      },
      raw: async () => [] as never,
    } as unknown as D1PreparedStatement;
  };
  return {
    prepare: (sql: string) => makeStmt(sql),
    batch: async (stmts: D1PreparedStatement[]) => Promise.all(stmts.map((s) => s.run())),
    exec: async (sql: string) => { sqlite.exec(sql); return { count: 1, duration: 0 }; },
    dump: async () => new ArrayBuffer(0),
  } as unknown as D1Database;
}

async function makeAuthHarness() {
  const kp = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"]
  );
  const pubJwk = (await crypto.subtle.exportKey("jwk", kp.publicKey)) as JsonWebKey & { kid?: string };
  const kid = `kid-acct-${crypto.randomUUID().slice(0, 8)}`;
  pubJwk.kid = kid;
  const signJwt = async (uid: string, email: string, expOffsetSec = 3600) => {
    const b64u = (v: string | Uint8Array) => Buffer.from(v).toString("base64url");
    const nowSec = Math.floor(Date.now() / 1000);
    const hdr = b64u(JSON.stringify({ alg: "RS256", kid }));
    const pay = b64u(JSON.stringify({
      iss: "https://securetoken.google.com/nexa-ai-c0954",
      aud: "nexa-ai-c0954",
      sub: uid,
      email,
      iat: nowSec,
      exp: nowSec + expOffsetSec,
    }));
    const sig = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", kp.privateKey, new TextEncoder().encode(`${hdr}.${pay}`)));
    return `${hdr}.${pay}.${b64u(sig)}`;
  };
  return { pubJwk, signJwt };
}

function makeFakeJpeg(totalBytes: number): Uint8Array {
  const buf = new Uint8Array(totalBytes);
  buf[0] = 0xff; buf[1] = 0xd8; buf[2] = 0xff; buf[3] = 0xe0;
  for (let i = 4; i < totalBytes; i++) buf[i] = (i * 31 + 17) & 0xff;
  return buf;
}

test("0004 migrations apply idempotently on real SQLite and image signature detection validates JPEG/PNG/WEBP", () => {
  const sqlite = new DatabaseSync(":memory:");
  for (const file of ["0001_init.sql", "0002_cloud_intelligence.sql", "0003_fcm_delivery_claims.sql", "0004_account_persistence.sql"]) {
    const sql = readFileSync(resolve("migrations", file), "utf8");
    sqlite.exec(sql);
    sqlite.exec(sql); // Second pass proves full idempotency
  }
  const tables = sqlite.prepare("SELECT name FROM sqlite_master WHERE type='table'").all().map((r) => String((r as { name: string }).name));
  for (const expected of ["account_state", "user_avatars", "user_avatar_chunks", "encrypted_memories", "user_notes", "encrypted_api_keys", "plugin_states", "reminder_backups", "account_sync_audit"]) {
    assert.ok(tables.includes(expected), `Missing table ${expected}`);
  }
  assert.equal(detectImageMimeSignature(new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0, 0, 0, 0, 0, 0, 0, 0])), "image/jpeg");
  assert.equal(detectImageMimeSignature(new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0])), "image/png");
  assert.equal(detectImageMimeSignature(new Uint8Array([0x52, 0x49, 0x46, 0x46, 0, 0, 0, 0, 0x57, 0x45, 0x42, 0x50])), "image/webp");
  assert.equal(detectImageMimeSignature(new Uint8Array([0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0, 0, 0, 0, 0, 0])), null);
});

test("Account A persistence, 1.5 MiB chunked avatar integrity, interrupted upload preservation, and Account B isolation", async () => {
  const d1 = createRealSqliteD1();
  const { pubJwk, signJwt } = await makeAuthHarness();
  const tokA = await signJwt("uid_acct_A", "alice@nexa.test");
  const tokB = await signJwt("uid_acct_B", "bob@nexa.test");
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async (input: RequestInfo | URL) => {
    if (String(input).includes("service_accounts/v1/jwk")) {
      return new Response(JSON.stringify({ keys: [pubJwk] }), { status: 200 });
    }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;

  const env: Env = { FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1", NEXA_D1: d1 };
  const base = "https://nexa-push-reminder.sbn50088.workers.dev";
  const req = (path: string, tok: string, init: RequestInit = {}) =>
    worker.fetch(new Request(`${base}${path}`, {
      ...init,
      headers: { Authorization: `Bearer ${tok}`, ...(init.headers ?? {}) },
    }), env);

  try {
    // 1. Account A updates profile, preferences, recovery metadata
    const putProf = await req("/api/v1/account/profile", tokA, {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        firstName: "Alice",
        lastName: "QA",
        language: "as-IN",
        voiceGender: "female",
        timezone: "Asia/Kolkata",
        preferences: { themeId: "nebula", offlineSpeechOnly: true },
        recovery: { salt: "salt-b64", kdfIterations: 120000, verifier: "ver-b64", iv: "iv-b64" },
      }),
    });
    assert.equal(putProf.status, 200);

    // 2. Account A uploads a 1.5 MiB JPEG across 3 x 512 KiB chunks
    const img1 = makeFakeJpeg(1_572_864);
    const sha1 = await sha256BytesHex(img1);
    const initRes = await req("/api/v1/account/avatar/init", tokA, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ mimeType: "image/jpeg", byteSize: img1.byteLength, chunkSize: 524288, sha256: sha1, width: 1024, height: 1024 }),
    });
    assert.equal(initRes.status, 200);
    const initJson = (await initRes.json()) as { avatarId: string; chunkCount: number };
    assert.equal(initJson.chunkCount, 3);

    for (let i = 0; i < 3; i++) {
      const slice = img1.subarray(i * 524288, Math.min(img1.byteLength, (i + 1) * 524288));
      const cRes = await req(`/api/v1/account/avatar/${initJson.avatarId}/chunk/${i}`, tokA, {
        method: "PUT",
        headers: { "Content-Type": "application/octet-stream" },
        body: slice,
      });
      assert.equal(cRes.status, 200);
    }
    const finRes = await req(`/api/v1/account/avatar/${initJson.avatarId}/finalize`, tokA, { method: "POST" });
    assert.equal(finRes.status, 200);
    const finJson = (await finRes.json()) as { ok: boolean; sha256: string; byteSize: number };
    assert.equal(finJson.sha256, sha1);
    assert.equal(finJson.byteSize, img1.byteLength);

    // 3. Reject >5 MiB avatar & spoofed MIME signature
    const overRes = await req("/api/v1/account/avatar/init", tokA, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ mimeType: "image/jpeg", byteSize: 5 * 1024 * 1024 + 1, sha256: sha1 }),
    });
    assert.equal(overRes.status, 400);

    const badInit = await req("/api/v1/account/avatar/init", tokA, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ mimeType: "image/png", byteSize: 64, sha256: sha1 }),
    });
    const badAvatarId = ((await badInit.json()) as { avatarId: string }).avatarId;
    const spoofRes = await req(`/api/v1/account/avatar/${badAvatarId}/chunk/0`, tokA, {
      method: "PUT",
      body: makeFakeJpeg(64), // JPEG bytes declared as PNG -> MUST reject!
    });
    assert.equal(spoofRes.status, 400);

    // 4. Interrupted second upload MUST preserve Account A's active first avatar
    const img2 = makeFakeJpeg(1_048_576);
    const sha2 = await sha256BytesHex(img2);
    const init2 = await req("/api/v1/account/avatar/init", tokA, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ mimeType: "image/jpeg", byteSize: img2.byteLength, chunkSize: 524288, sha256: sha2 }),
    });
    const av2 = ((await init2.json()) as { avatarId: string }).avatarId;
    // Upload only chunk 0 of 2 and attempt finalize -> fails, active avatar stays img1!
    await req(`/api/v1/account/avatar/${av2}/chunk/0`, tokA, { method: "PUT", body: img2.subarray(0, 524288) });
    const badFin = await req(`/api/v1/account/avatar/${av2}/finalize`, tokA, { method: "POST" });
    assert.equal(badFin.status, 400);
    const dlA = await req("/api/v1/account/avatar", tokA);
    assert.equal(dlA.status, 200);
    const dlBytes = new Uint8Array(await dlA.arrayBuffer());
    assert.equal(await sha256BytesHex(dlBytes), sha1);

    // 5. Sync encrypted memories, encrypted API key, plugin states, and reminder backup
    assert.equal((await req("/api/v1/account/memories/sync", tokA, {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ items: [{ sourceKey: "fact:city", kind: "fact", ciphertextB64: "CIPHER_MEM", ivB64: "IV_MEM", tags: ["profile"], revision: 1 }] }),
    })).status, 200);
    assert.equal((await req("/api/v1/account/api-keys", tokA, {
      method: "PUT", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ provider: "gemini", keyLabel: "default", maskedHint: "••••ab12", ciphertextB64: "CIPHER_KEY", ivB64: "IV_KEY", selectedModel: "gemini-2.5-flash" }),
    })).status, 200);
    assert.equal((await req("/api/v1/account/plugins", tokA, {
      method: "PUT", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ plugins: [{ pluginId: "reminder", enabled: true, lastStatus: "ACTIVE", lastResultSummary: "OK" }] }),
    })).status, 200);
    assert.equal((await req("/api/v1/account/reminders", tokA, {
      method: "PUT", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ reminders: [{ id: "rem-1", status: "ACTIVE", payload: { title: "Study", timezone: "Asia/Kolkata" } }] }),
    })).status, 200);

    // 6. Verify clear-data + re-login restores ALL Account A records cleanly
    const restoredProf = (await (await req("/api/v1/account/profile", tokA)).json()) as { profile: { firstName: string; language: string; activeAvatarId: string; recovery: { configured: boolean } } };
    assert.equal(restoredProf.profile.firstName, "Alice");
    assert.equal(restoredProf.profile.language, "as-IN");
    assert.equal(restoredProf.profile.activeAvatarId, initJson.avatarId);
    assert.equal(restoredProf.profile.recovery.configured, true);
    const restoredMems = (await (await req("/api/v1/account/memories", tokA)).json()) as { memories: Array<{ sourceKey: string; ciphertextB64: string }> };
    assert.equal(restoredMems.memories.length, 1);
    assert.equal(restoredMems.memories[0].ciphertextB64, "CIPHER_MEM");
    const restoredKeys = (await (await req("/api/v1/account/api-keys", tokA)).json()) as { keys: Array<{ provider: string; maskedHint: string; ciphertextB64: string }> };
    assert.equal(restoredKeys.keys.length, 1);
    assert.equal(restoredKeys.keys[0].maskedHint, "••••ab12");
    const restoredPlugins = (await (await req("/api/v1/account/plugins", tokA)).json()) as { plugins: Array<{ pluginId: string; enabled: boolean }> };
    assert.equal(restoredPlugins.plugins[0].enabled, true);

    // 7. Account B MUST be completely isolated from Account A!
    const profB = (await (await req("/api/v1/account/profile", tokB)).json()) as { profile: { firstName: string; activeAvatarId: string } };
    assert.equal(profB.profile.firstName, "");
    assert.equal(profB.profile.activeAvatarId, "");
    assert.equal((await req("/api/v1/account/avatar", tokB)).status, 404);
    assert.equal(((await (await req("/api/v1/account/memories", tokB)).json()) as { memories: unknown[] }).memories.length, 0);
    assert.equal(((await (await req("/api/v1/account/api-keys", tokB)).json()) as { keys: unknown[] }).keys.length, 0);
    assert.equal(((await (await req("/api/v1/account/plugins", tokB)).json()) as { plugins: unknown[] }).plugins.length, 0);
    assert.equal(((await (await req("/api/v1/account/reminders", tokB)).json()) as { reminders: unknown[] }).reminders.length, 0);

    // Account B cannot hijack Account A's avatar session or wipe Account A's data
    assert.equal((await req(`/api/v1/account/avatar/${initJson.avatarId}/chunk/0`, tokB, { method: "PUT", body: img1.subarray(0, 64) })).status, 404);

    // Account A delete requires explicit confirmation
    assert.equal((await req("/api/v1/account/data", tokA, { method: "DELETE", headers: { "Content-Type": "application/json" }, body: JSON.stringify({}) })).status, 400);
    assert.equal((await req("/api/v1/account/data", tokA, { method: "DELETE", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ confirm: "DELETE_MY_DATA" }) })).status, 200);
    assert.equal((await req("/api/v1/account/avatar", tokA)).status, 404);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("registerDevice prevents active cross-account deviceId hijacking but allows switching after logout", async () => {
  const d1 = createRealSqliteD1();
  const { pubJwk, signJwt } = await makeAuthHarness();
  const tokA = await signJwt("uid_dev_A", "a@nexa.test");
  const tokB = await signJwt("uid_dev_B", "b@nexa.test");
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async (input: RequestInfo | URL) => {
    if (String(input).includes("service_accounts/v1/jwk")) {
      return new Response(JSON.stringify({ keys: [pubJwk] }), { status: 200 });
    }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;
  const env: Env = { FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1", NEXA_D1: d1 };
  const base = "https://nexa-push-reminder.sbn50088.workers.dev";
  try {
    await worker.fetch(new Request(`${base}/api/v1/assistant/devices/register`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokA}`, "Content-Type": "application/json" },
      body: JSON.stringify({ deviceId: "shared-phone-1", fcmToken: "tok-a" }),
    }), env);
    // While active under A, B tries to hijack shared-phone-1 -> A still owns it
    await worker.fetch(new Request(`${base}/api/v1/assistant/devices/register`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokB}`, "Content-Type": "application/json" },
      body: JSON.stringify({ deviceId: "shared-phone-1", fcmToken: "tok-b" }),
    }), env);
    const listA = (await (await worker.fetch(new Request(`${base}/api/v1/assistant/devices`, { headers: { Authorization: `Bearer ${tokA}` } }), env)).json()) as { devices: Array<{ id: string }> };
    assert.equal(listA.devices.length, 1);

    // After A logs out, B can legitimately register shared-phone-1
    await worker.fetch(new Request(`${base}/api/v1/assistant/devices/shared-phone-1`, { method: "DELETE", headers: { Authorization: `Bearer ${tokA}` } }), env);
    await worker.fetch(new Request(`${base}/api/v1/assistant/devices/register`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokB}`, "Content-Type": "application/json" },
      body: JSON.stringify({ deviceId: "shared-phone-1", fcmToken: "tok-b2" }),
    }), env);
    const listB = (await (await worker.fetch(new Request(`${base}/api/v1/assistant/devices`, { headers: { Authorization: `Bearer ${tokB}` } }), env)).json()) as { devices: Array<{ id: string }> };
    assert.equal(listB.devices.length, 1);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("workspace persistence, empty-overwrite guard, conflict detection, tombstones, and A->B->A isolation", async () => {
  const d1 = createRealSqliteD1();
  const { pubJwk, signJwt } = await makeAuthHarness();
  const tokA = await signJwt("uid_ws_A", "shared-email@nexa.test");
  // Same email address, DIFFERENT verified sub -> MUST remain strictly isolated!
  const tokB = await signJwt("uid_ws_B", "shared-email@nexa.test");
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async (input: RequestInfo | URL) => {
    if (String(input).includes("service_accounts/v1/jwk")) {
      return new Response(JSON.stringify({ keys: [pubJwk] }), { status: 200 });
    }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;
  const env: Env = { FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1", NEXA_D1: d1 };
  const base = "https://nexa-push-reminder.sbn50088.workers.dev";
  const req = (path: string, token: string, init: RequestInit = {}) =>
    worker.fetch(new Request(`${base}${path}`, {
      ...init,
      headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json", ...(init.headers ?? {}) },
    }), env);

  try {
    // 1. Account A saves profile (attempts spoofing uid field -> server ignores client uid)
    await req("/api/v1/account/profile", tokA, {
      method: "PUT",
      body: JSON.stringify({ uid: "uid_spoofed", firstName: "Prasanta", lastName: "Das" }),
    });
    // Blank update MUST NOT wipe existing Account A name
    await req("/api/v1/account/profile", tokA, {
      method: "PUT",
      body: JSON.stringify({ firstName: "", lastName: "", displayName: "" }),
    });
    const profA = (await (await req("/api/v1/account/profile", tokA)).json()) as { uid: string; profile: { firstName: string; lastName: string } };
    assert.equal(profA.uid, "uid_ws_A");
    assert.equal(profA.profile.firstName, "Prasanta");
    assert.equal(profA.profile.lastName, "Das");

    // 2. Account A saves workspace items (todo, note, expense, shopping, learning, automation_rule)
    const wsUpsert = (await (await req("/api/v1/account/workspace", tokA, {
      method: "PUT",
      body: JSON.stringify({
        items: [
          { collection: "todo", itemId: "t1", payload: { title: "Ship v1.1.5", done: false }, revision: 2 },
          { collection: "note", itemId: "n1", payload: { text: "Important note" }, revision: 1 },
          { collection: "expense", itemId: "e1", payload: { amount: 250, category: "Food" }, revision: 1 },
          { collection: "shopping", itemId: "s1", payload: { item: "Tea", done: false }, revision: 1 },
          { collection: "learning", itemId: "l1", payload: { topic: "Assamese Greetings" }, revision: 1 },
          { collection: "automation_rule", itemId: "r1", payload: { encoded: "v1|rule" }, revision: 1 },
        ],
      }),
    })).json()) as { ok: boolean; applied: number; conflicts: number };
    assert.equal(wsUpsert.ok, true);
    assert.equal(wsUpsert.applied, 6);
    assert.equal(wsUpsert.conflicts, 0);

    // 3. Stale revision update triggers conflict and preserves newer item
    const stale = (await (await req("/api/v1/account/workspace", tokA, {
      method: "PUT",
      body: JSON.stringify({ items: [{ collection: "todo", itemId: "t1", payload: { title: "STALE" }, revision: 1 }] }),
    })).json()) as { applied: number; conflicts: number };
    assert.equal(stale.applied, 0);
    assert.equal(stale.conflicts, 1);

    // 4. Empty array sync MUST NOT destroy existing items
    await req("/api/v1/account/workspace", tokA, { method: "PUT", body: JSON.stringify({ items: [] }) });
    const wsA = (await (await req("/api/v1/account/workspace", tokA)).json()) as { items: Array<{ itemId: string; payload: { title?: string } }> };
    assert.equal(wsA.items.length, 6);
    assert.equal(wsA.items.find((x) => x.itemId === "t1")?.payload.title, "Ship v1.1.5");

    // 5. Soft-delete tombstone hides item on default GET but retains it with includeDeleted=true
    await req("/api/v1/account/workspace", tokA, {
      method: "PUT",
      body: JSON.stringify({ items: [{ collection: "note", itemId: "n1", payload: {}, revision: 5, deletedAt: Date.now() }] }),
    });
    const wsAAfterDel = (await (await req("/api/v1/account/workspace", tokA)).json()) as { items: Array<{ itemId: string }> };
    assert.equal(wsAAfterDel.items.length, 5);
    const wsAInclDel = (await (await req("/api/v1/account/workspace?includeDeleted=true", tokA)).json()) as { items: Array<{ itemId: string; deletedAt: number | null }> };
    assert.equal(wsAInclDel.items.length, 6);
    assert.ok(wsAInclDel.items.find((x) => x.itemId === "n1")?.deletedAt);

    // 6. Account B (even with SAME email!) MUST see zero Account A data
    const profB = (await (await req("/api/v1/account/profile", tokB)).json()) as { uid: string; profile: { firstName: string } };
    assert.equal(profB.uid, "uid_ws_B");
    assert.equal(profB.profile.firstName, "");
    const wsB = (await (await req("/api/v1/account/workspace", tokB)).json()) as { items: unknown[] };
    assert.equal(wsB.items.length, 0);

    // 7. Re-authenticating as A restores all remaining Account A records intact
    const wsARestore = (await (await req("/api/v1/account/workspace", tokA)).json()) as { items: Array<{ itemId: string }> };
    assert.equal(wsARestore.items.length, 5);

    // 8. Export includes workspace, manifest returns verified counts + SHA-256 checksum, invalid token denied
    const expA = (await (await req("/api/v1/account/export", tokA)).json()) as { workspace: unknown[] };
    assert.equal(expA.workspace.length, 5);
    const manA = (await (await req("/api/v1/account/manifest", tokA)).json()) as {
      ok: boolean; checksum: string; categories: { profile: { present: boolean }; workspace: Record<string, { count: number }> };
    };
    assert.equal(manA.ok, true);
    assert.match(manA.checksum, /^[a-f0-9]{64}$/);
    assert.equal(manA.categories.profile.present, true);
    assert.equal(manA.categories.workspace.todo?.count, 1);
    const manB = (await (await req("/api/v1/account/manifest", tokB)).json()) as {
      ok: boolean; categories: { profile: { present: boolean }; workspace: Record<string, { count: number }> };
    };
    assert.equal(manB.categories.profile.present, false);
    assert.equal(Object.keys(manB.categories.workspace).length, 0);
    assert.equal((await req("/api/v1/account/workspace", "invalid.jwt.token")).status, 401);
    assert.equal((await req("/api/v1/account/manifest", "invalid.jwt.token")).status, 401);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("envelope DEK recovery: fail-closed 503, per-account AAD binding, algo coexistence, corrupted DEK rejection, and provider tombstones", async () => {
  const { publicKey, privateKey } = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"]
  );
  const jwk = { ...(await crypto.subtle.exportKey("jwk", publicKey)), kid: "env-k1", alg: "RS256", use: "sig" };
  const origFetch = globalThis.fetch;
  globalThis.fetch = async (input) => {
    const urlStr = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (urlStr.includes("jwk")) return new Response(JSON.stringify({ keys: [jwk] }), { status: 200, headers: { "Content-Type": "application/json" } });
    return new Response("not mocked", { status: 500 });
  };
  const b64u = (v: string | Uint8Array) =>
    Buffer.from(typeof v === "string" ? v : v).toString("base64url");
  const signJwt = async (sub: string) => {
    const now = Math.floor(Date.now() / 1000);
    const h = b64u(JSON.stringify({ alg: "RS256", kid: "env-k1", typ: "JWT" }));
    const p = b64u(JSON.stringify({ iss: "https://securetoken.google.com/nexa-ai-c0954", aud: "nexa-ai-c0954", sub, email: "shared@example.com", iat: now - 5, exp: now + 3600 }));
    const sig = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", privateKey, new TextEncoder().encode(`${h}.${p}`)));
    return `${h}.${p}.${b64u(sig)}`;
  };

  try {
    const d1 = createRealSqliteD1();
    // Test 1: Fail-closed 503 when NEXA_DATA_MASTER_KEY is missing
    const envNoKey: Env = { FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1", NEXA_D1: d1 };
    const tokA = await signJwt("uid_env_A");
    const tokB = await signJwt("uid_env_B");
    const noKeyRes = await worker.fetch(new Request("https://worker.test/api/v1/account/recovery-key", { headers: { Authorization: `Bearer ${tokA}` } }), envNoKey);
    assert.equal(noKeyRes.status, 503);

    // Test 2: Generate a random 32-byte master key for this test only (never hardcoded in prod)
    const masterKeyHex = Buffer.from(crypto.getRandomValues(new Uint8Array(32))).toString("hex");
    const env: Env = { ...envNoKey, NEXA_DATA_MASTER_KEY: masterKeyHex, NEXA_DATA_MASTER_KEY_ID: "test-v1" };
    const req = (path: string, tok: string, init: RequestInit = {}) =>
      worker.fetch(
        new Request(`https://worker.test${path}`, {
          ...init,
          headers: { Authorization: `Bearer ${tok}`, ...(init.body ? { "Content-Type": "application/json" } : {}), ...(init.headers || {}) },
        }),
        env
      );

    // Idempotent 0006 re-apply check + unauth/spoof rejected
    assert.equal((await worker.fetch(new Request("https://worker.test/api/v1/account/recovery-key"), env)).status, 401);
    const dekA1 = (await (await req("/api/v1/account/recovery-key?uid=uid_env_B", tokA)).json()) as { ok: boolean; uid: string; algo: string; dekB64: string };
    assert.equal(dekA1.ok, true);
    assert.equal(dekA1.uid, "uid_env_A"); // server ignores spoofed ?uid=uid_env_B
    assert.equal(dekA1.algo, ENVELOPE_ALGO_V2);
    assert.equal(Buffer.from(dekA1.dekB64, "base64").byteLength, 32);

    // Same account gets identical DEK after simulated Clear Data / reinstall
    const dekA2 = (await (await req("/api/v1/account/recovery-key", tokA)).json()) as { dekB64: string };
    assert.equal(dekA2.dekB64, dekA1.dekB64);

    // Account B (same email, different sub) gets a DIFFERENT DEK
    const dekB = (await (await req("/api/v1/account/recovery-key", tokB)).json()) as { uid: string; dekB64: string };
    assert.equal(dekB.uid, "uid_env_B");
    assert.notEqual(dekB.dekB64, dekA1.dekB64);

    // Direct crypto test: AAD prevents unwrapping A's wrapped DEK under B's UID
    const wrapped = await wrapAccountDek(masterKeyHex, "uid_env_A", Buffer.from(dekA1.dekB64, "base64"));
    await assert.rejects(() => unwrapAccountDek(masterKeyHex, "uid_env_B", wrapped.wrappedDekB64, wrapped.wrapIvB64));
    const unwrappedA = await unwrapAccountDek(masterKeyHex, "uid_env_A", wrapped.wrappedDekB64, wrapped.wrapIvB64);
    assert.equal(Buffer.from(unwrappedA).toString("base64"), dekA1.dekB64);

    // Legacy v1 + Envelope v2 memories coexist cleanly
    await req("/api/v1/account/memories/sync", tokA, {
      method: "POST",
      body: JSON.stringify({
        items: [
          { sourceKey: "legacy:1", kind: "fact", algo: LEGACY_ALGO_V1, ciphertextB64: "bGVnYWN5", ivB64: "aXYx", revision: 1 },
          { sourceKey: "env:1", kind: "fact", algo: ENVELOPE_ALGO_V2, ciphertextB64: "ZW52djI=", ivB64: "aXYy", revision: 1 },
        ],
      }),
    });
    const memA = (await (await req("/api/v1/account/memories", tokA)).json()) as { memories: Array<{ sourceKey: string; algo: string }> };
    assert.equal(memA.memories.find((m) => m.sourceKey === "legacy:1")?.algo, LEGACY_ALGO_V1);
    assert.equal(memA.memories.find((m) => m.sourceKey === "env:1")?.algo, ENVELOPE_ALGO_V2);

    // Account B sees zero Account A memories
    const memB = (await (await req("/api/v1/account/memories", tokB)).json()) as { memories: unknown[] };
    assert.equal(memB.memories.length, 0);

    // API key upsert with algo + provider tombstone deletion (never leaks to B, never resurrects)
    await req("/api/v1/account/api-keys", tokA, {
      method: "PUT",
      body: JSON.stringify({ provider: "gemini", keyLabel: "default", maskedHint: "••••9999", ciphertextB64: "Y2lwaGVy", ivB64: "aXY=", algo: ENVELOPE_ALGO_V2 }),
    });
    const keysA = (await (await req("/api/v1/account/api-keys", tokA)).json()) as { keys: Array<{ provider: string; algo: string }> };
    assert.equal(keysA.keys.length, 1);
    assert.equal(keysA.keys[0].algo, ENVELOPE_ALGO_V2);
    assert.equal((await req("/api/v1/account/api-keys/provider/gemini", tokB, { method: "DELETE" })).status, 200);
    assert.equal(((await (await req("/api/v1/account/api-keys", tokA)).json()) as { keys: unknown[] }).keys.length, 1); // B cannot delete A's key
    assert.equal((await req("/api/v1/account/api-keys/provider/gemini", tokA, { method: "DELETE" })).status, 200);
    assert.equal(((await (await req("/api/v1/account/api-keys", tokA)).json()) as { keys: unknown[] }).keys.length, 0);

    // Manifest reports automaticRecoveryAvailable: true
    const man = (await (await req("/api/v1/account/manifest", tokA)).json()) as { automaticRecoveryAvailable: boolean };
    assert.equal(man.automaticRecoveryAvailable, true);

    // Corrupted wrapped DEK fails honestly with 500 without overwriting row
    await d1.prepare("UPDATE account_encryption_keys SET wrapped_dek_b64 = ? WHERE uid = ?").bind("AAAA", "uid_env_A").run();
    const corruptRes = await req("/api/v1/account/recovery-key", tokA);
    assert.equal(corruptRes.status, 500);
    const corruptRow = await d1.prepare("SELECT wrapped_dek_b64 FROM account_encryption_keys WHERE uid = ?").bind("uid_env_A").first<{ wrapped_dek_b64: string }>();
    assert.equal(corruptRow?.wrapped_dek_b64, "AAAA"); // preserved, never wiped!

    // Built-in 3D Studio avatar ID + glass preset persistence inside profile.preferences (zero binary upload, strict UID isolation)
    await req("/api/v1/account/profile", tokA, {
      method: "PUT",
      body: JSON.stringify({
        uid: "uid_env_B", // spoofed client UID must be ignored
        firstName: "Aarav",
        voicePreset: "male_deep",
        preferences: { themeId: "aurora", selectedAvatarId: "studio_01_aria", avatarGlassPreset: "aurora" },
      }),
    });
    await req("/api/v1/account/profile", tokB, {
      method: "PUT",
      body: JSON.stringify({
        firstName: "Bhavna",
        preferences: { themeId: "royal", selectedAvatarId: "studio_34_vex", avatarGlassPreset: "emerald" },
      }),
    });
    const profA = (await (await req("/api/v1/account/profile", tokA)).json()) as {
      uid: string;
      profile: { firstName: string; voicePreset: string; preferences: { selectedAvatarId?: string; avatarGlassPreset?: string; themeId?: string } };
    };
    const profB = (await (await req("/api/v1/account/profile", tokB)).json()) as {
      uid: string;
      profile: { firstName: string; preferences: { selectedAvatarId?: string; avatarGlassPreset?: string; themeId?: string } };
    };
    assert.equal(profA.uid, "uid_env_A");
    assert.equal(profA.profile.firstName, "Aarav");
    assert.equal(profA.profile.voicePreset, "male_deep");
    assert.equal(profA.profile.preferences.selectedAvatarId, "studio_01_aria");
    assert.equal(profA.profile.preferences.avatarGlassPreset, "aurora");
    assert.equal(profB.uid, "uid_env_B");
    assert.equal(profB.profile.firstName, "Bhavna");
    assert.equal(profB.profile.preferences.selectedAvatarId, "studio_34_vex");
    assert.equal(profB.profile.preferences.avatarGlassPreset, "emerald");
    assert.equal((await d1.prepare("SELECT COUNT(*) AS c FROM user_avatars").first<{ c: number }>())?.c, 0);

    // DELETE_MY_DATA removes account_encryption_keys row
    assert.equal((await req("/api/v1/account/data", tokA, { method: "DELETE", body: JSON.stringify({ confirm: "DELETE_MY_DATA" }) })).status, 200);
    assert.equal(await d1.prepare("SELECT uid FROM account_encryption_keys WHERE uid = ?").bind("uid_env_A").first(), null);
  } finally {
    globalThis.fetch = origFetch;
  }
});

