import { CORS_HEADERS, jsonResponse, readBoundedJson } from "./auth.ts";
import {
  ENVELOPE_ALGO_V2,
  LEGACY_ALGO_V1,
  encodeDekB64,
  generateRandomDekBytes,
  isMasterKeyConfigured,
  unwrapAccountDek,
  wrapAccountDek,
} from "./envelope_crypto.ts";
import type { Env, FirebaseJwtPayload } from "./types.ts";

export const MAX_AVATAR_BYTES = 5 * 1024 * 1024; // 5 MiB
export const DEFAULT_AVATAR_CHUNK_SIZE = 512 * 1024; // 512 KiB (safely under D1 2 MB BLOB limit)
export const MAX_CHUNK_BYTES = 1024 * 1024; // 1 MiB hard cap per chunk
const ALLOWED_MIME_TYPES = new Set(["image/jpeg", "image/png", "image/webp"]);
const ALLOWED_CIPHER_ALGOS = new Set([LEGACY_ALGO_V1, ENVELOPE_ALGO_V2]);
const SCHEMA_VERSION = 6;

export async function sha256BytesHex(data: ArrayBuffer | Uint8Array): Promise<string> {
  const bytes = data instanceof Uint8Array ? data : new Uint8Array(data);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

/** Validates actual image file signatures (magic bytes), never trusting MIME headers alone. */
export function detectImageMimeSignature(bytes: Uint8Array): "image/jpeg" | "image/png" | "image/webp" | null {
  if (bytes.length < 12) return null;
  // JPEG: FF D8 FF
  if (bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) {
    return "image/jpeg";
  }
  // PNG: 89 50 4E 47 0D 0A 1A 0A
  if (
    bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47 &&
    bytes[4] === 0x0d && bytes[5] === 0x0a && bytes[6] === 0x1a && bytes[7] === 0x0a
  ) {
    return "image/png";
  }
  // WEBP: "RIFF" ???? "WEBP"
  if (
    bytes[0] === 0x52 && bytes[1] === 0x49 && bytes[2] === 0x46 && bytes[3] === 0x46 &&
    bytes[8] === 0x57 && bytes[9] === 0x45 && bytes[10] === 0x42 && bytes[11] === 0x50
  ) {
    return "image/webp";
  }
  return null;
}

async function ensureAccountRow(env: Env, uid: string, email = ""): Promise<Record<string, unknown> | null> {
  if (!env.NEXA_D1) return null;
  const now = Date.now();
  await env.NEXA_D1.prepare(
    `INSERT OR IGNORE INTO account_state (uid, email, schema_version, sync_version, created_at, updated_at)
     VALUES (?, ?, ?, 1, ?, ?)`
  )
    .bind(uid, email.slice(0, 160), SCHEMA_VERSION, now, now)
    .run();
  return env.NEXA_D1.prepare("SELECT * FROM account_state WHERE uid = ? LIMIT 1")
    .bind(uid)
    .first<Record<string, unknown>>();
}

async function recordSyncAudit(env: Env, uid: string, entityType: string, action: string, syncVersion: number): Promise<void> {
  if (!env.NEXA_D1) return;
  await env.NEXA_D1.prepare(
    `INSERT INTO account_sync_audit (id, uid, entity_type, action, sync_version, created_at)
     VALUES (?, ?, ?, ?, ?, ?)`
  )
    .bind(crypto.randomUUID(), uid, entityType.slice(0, 40), action.slice(0, 40), syncVersion, Date.now())
    .run();
}

function safeJsonParse<T>(raw: unknown, fallback: T): T {
  if (typeof raw !== "string" || !raw.trim()) return fallback;
  try {
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

function sanitizeUidBoundBody<T>(val: T): T {
  return val;
}

/**
 * Handles all /api/v1/account/* routes strictly under the verified Firebase JWT UID.
 * Never trusts any client-supplied uid field.
 */
export async function handleAccountSyncRequest(
  request: Request,
  env: Env,
  user: FirebaseJwtPayload,
  path: string,
  url: URL
): Promise<Response | null> {
  if (!path.startsWith("/api/v1/account/")) return null;
  if (!env.NEXA_D1) {
    return jsonResponse({ error: "D1 database not bound", code: "D1_UNBOUND" }, 503);
  }
  const uid = user.sub;
  const db = env.NEXA_D1;
  const now = Date.now();

  // ---------------------------------------------------------------- Account Version / Sync Status
  if (path === "/api/v1/account/version" && request.method === "GET") {
    const acc = await ensureAccountRow(env, uid, user.email ?? "");
    return jsonResponse({
      ok: true,
      uid,
      schemaVersion: Number(acc?.schema_version ?? SCHEMA_VERSION),
      syncVersion: Number(acc?.sync_version ?? 1),
      updatedAt: Number(acc?.updated_at ?? now),
      activeAvatarId: String(acc?.active_avatar_id ?? ""),
    });
  }

  if (path === "/api/v1/account/sync-status" && request.method === "GET") {
    const acc = await ensureAccountRow(env, uid, user.email ?? "");
    const memCount = await db.prepare("SELECT COUNT(*) AS cnt FROM encrypted_memories WHERE uid = ? AND deleted_at IS NULL")
      .bind(uid).first<{ cnt: number }>();
    const keyCount = await db.prepare("SELECT COUNT(*) AS cnt FROM encrypted_api_keys WHERE uid = ? AND deleted_at IS NULL")
      .bind(uid).first<{ cnt: number }>();
    const pluginCount = await db.prepare("SELECT COUNT(*) AS cnt FROM plugin_states WHERE uid = ? AND enabled = 1")
      .bind(uid).first<{ cnt: number }>();
    const remCount = await db.prepare("SELECT COUNT(*) AS cnt FROM reminder_backups WHERE uid = ? AND deleted_at IS NULL")
      .bind(uid).first<{ cnt: number }>();
    const avatar = await db.prepare(
      "SELECT id, mime_type, byte_size, sha256_hex, updated_at FROM user_avatars WHERE uid = ? AND status = 'active' ORDER BY updated_at DESC LIMIT 1"
    ).bind(uid).first<Record<string, unknown>>();
    return jsonResponse({
      ok: true,
      uid,
      storage: "cloudflare_d1",
      schemaVersion: Number(acc?.schema_version ?? SCHEMA_VERSION),
      syncVersion: Number(acc?.sync_version ?? 1),
      lastUpdatedAt: Number(acc?.updated_at ?? 0),
      recoveryConfigured: Boolean(acc?.recovery_salt && acc?.recovery_verifier),
      counts: {
        memories: Number(memCount?.cnt ?? 0),
        apiKeys: Number(keyCount?.cnt ?? 0),
        enabledPlugins: Number(pluginCount?.cnt ?? 0),
        reminders: Number(remCount?.cnt ?? 0),
      },
      avatar: avatar
        ? {
            id: avatar.id,
            mimeType: avatar.mime_type,
            byteSize: avatar.byte_size,
            sha256: avatar.sha256_hex,
            updatedAt: avatar.updated_at,
          }
        : null,
    });
  }

  // ---------------------------------------------------------------- Versioned Backup Manifest (counts + checksums)
  if (path === "/api/v1/account/manifest" && request.method === "GET") {
    const acc = await ensureAccountRow(env, uid, user.email ?? "");
    const memCnt = await db.prepare("SELECT COUNT(*) AS cnt, MAX(updated_at) AS ts FROM encrypted_memories WHERE uid = ? AND deleted_at IS NULL")
      .bind(uid).first<{ cnt: number; ts: number | null }>();
    const keyCnt = await db.prepare("SELECT COUNT(*) AS cnt, MAX(updated_at) AS ts FROM encrypted_api_keys WHERE uid = ? AND deleted_at IS NULL")
      .bind(uid).first<{ cnt: number; ts: number | null }>();
    const plCnt = await db.prepare("SELECT COUNT(*) AS cnt, MAX(updated_at) AS ts FROM plugin_states WHERE uid = ?")
      .bind(uid).first<{ cnt: number; ts: number | null }>();
    const remCnt = await db.prepare("SELECT COUNT(*) AS cnt, MAX(updated_at) AS ts FROM reminder_backups WHERE uid = ? AND deleted_at IS NULL")
      .bind(uid).first<{ cnt: number; ts: number | null }>();
    const wsRows = await db.prepare(
      "SELECT collection, COUNT(*) AS cnt, MAX(revision) AS rev, MAX(updated_at) AS ts FROM account_workspace_items WHERE uid = ? AND deleted_at IS NULL GROUP BY collection"
    ).bind(uid).all<{ collection: string; cnt: number; rev: number | null; ts: number | null }>();
    const avatar = await db.prepare(
      "SELECT id, byte_size, sha256_hex, updated_at FROM user_avatars WHERE uid = ? AND status = 'active' ORDER BY updated_at DESC LIMIT 1"
    ).bind(uid).first<{ id: string; byte_size: number; sha256_hex: string; updated_at: number }>();

    const wsMap: Record<string, { count: number; maxRevision: number; updatedAt: number }> = {};
    for (const r of wsRows.results ?? []) {
      wsMap[r.collection] = { count: Number(r.cnt ?? 0), maxRevision: Number(r.rev ?? 0), updatedAt: Number(r.ts ?? 0) };
    }
    const manifestPayload = {
      schemaVersion: Number(acc?.schema_version ?? SCHEMA_VERSION),
      serverRevision: Number(acc?.sync_version ?? 1),
      recoveryConfigured: Boolean(acc?.recovery_salt && acc?.recovery_verifier),
      automaticRecoveryAvailable: isMasterKeyConfigured(env.NEXA_DATA_MASTER_KEY),
      categories: {
        profile: { present: Boolean(acc?.first_name || acc?.last_name || acc?.display_name), updatedAt: Number(acc?.updated_at ?? 0) },
        avatar: { present: Boolean(avatar), byteSize: Number(avatar?.byte_size ?? 0), sha256: String(avatar?.sha256_hex ?? ""), updatedAt: Number(avatar?.updated_at ?? 0) },
        memories: { count: Number(memCnt?.cnt ?? 0), updatedAt: Number(memCnt?.ts ?? 0) },
        apiKeys: { count: Number(keyCnt?.cnt ?? 0), updatedAt: Number(keyCnt?.ts ?? 0) },
        plugins: { count: Number(plCnt?.cnt ?? 0), updatedAt: Number(plCnt?.ts ?? 0) },
        reminders: { count: Number(remCnt?.cnt ?? 0), updatedAt: Number(remCnt?.ts ?? 0) },
        workspace: wsMap,
      },
    };
    const checksum = await sha256BytesHex(new TextEncoder().encode(JSON.stringify(manifestPayload)));
    return jsonResponse({ ok: true, uid, checksum, ...manifestPayload });
  }

  // ---------------------------------------------------------------- Zero-Manual-Passphrase Account DEK (Envelope Encryption)
  if (path === "/api/v1/account/recovery-key" && request.method === "GET") {
    const rawMaster = env.NEXA_DATA_MASTER_KEY;
    if (!isMasterKeyConfigured(rawMaster)) {
      return jsonResponse(
        { error: "Automatic recovery master key not configured on Worker", code: "MASTER_KEY_UNAVAILABLE" },
        503
      );
    }
    await ensureAccountRow(env, uid, user.email ?? "");
    const existing = await db.prepare(
      "SELECT uid, wrapped_dek_b64, wrap_iv_b64, key_version, algo, master_key_id FROM account_encryption_keys WHERE uid = ? LIMIT 1"
    ).bind(uid).first<{
      uid: string;
      wrapped_dek_b64: string;
      wrap_iv_b64: string;
      key_version: number;
      algo: string;
      master_key_id: string;
    }>();

    if (existing) {
      try {
        const dekBytes = await unwrapAccountDek(rawMaster!, uid, existing.wrapped_dek_b64, existing.wrap_iv_b64);
        return jsonResponse(
          {
            ok: true,
            uid,
            algo: existing.algo || ENVELOPE_ALGO_V2,
            keyVersion: Number(existing.key_version ?? 1),
            masterKeyId: existing.master_key_id || "v1",
            dekB64: encodeDekB64(dekBytes),
          },
          200,
          { "Cache-Control": "no-store, private", Pragma: "no-cache" }
        );
      } catch {
        return jsonResponse(
          { error: "Account encryption key integrity check failed", code: "DEK_UNWRAP_FAILED" },
          500
        );
      }
    }

    // Create a fresh cryptographically random 256-bit per-account DEK and wrap it with AAD = uid.
    const dekBytes = generateRandomDekBytes();
    const { wrappedDekB64, wrapIvB64 } = await wrapAccountDek(rawMaster!, uid, dekBytes);
    const masterKeyId = String(env.NEXA_DATA_MASTER_KEY_ID ?? "v1").slice(0, 32);
    await db.prepare(
      `INSERT OR IGNORE INTO account_encryption_keys (uid, wrapped_dek_b64, wrap_iv_b64, key_version, algo, master_key_id, created_at, updated_at)
       VALUES (?, ?, ?, 1, ?, ?, ?, ?)`
    ).bind(uid, wrappedDekB64, wrapIvB64, ENVELOPE_ALGO_V2, masterKeyId, now, now).run();

    // Re-read winning row in case two concurrent logins initialized simultaneously.
    const row = await db.prepare(
      "SELECT wrapped_dek_b64, wrap_iv_b64, key_version, algo, master_key_id FROM account_encryption_keys WHERE uid = ? LIMIT 1"
    ).bind(uid).first<{
      wrapped_dek_b64: string;
      wrap_iv_b64: string;
      key_version: number;
      algo: string;
      master_key_id: string;
    }>();
    if (!row) {
      return jsonResponse({ error: "Failed to persist account encryption key", code: "DEK_STORE_FAILED" }, 500);
    }
    const finalDek = await unwrapAccountDek(rawMaster!, uid, row.wrapped_dek_b64, row.wrap_iv_b64);
    await recordSyncAudit(env, uid, "encryption_key", "init", 1);
    return jsonResponse(
      {
        ok: true,
        uid,
        algo: row.algo || ENVELOPE_ALGO_V2,
        keyVersion: Number(row.key_version ?? 1),
        masterKeyId: row.master_key_id || masterKeyId,
        dekB64: encodeDekB64(finalDek),
      },
      200,
      { "Cache-Control": "no-store, private", Pragma: "no-cache" }
    );
  }

  // ---------------------------------------------------------------- Profile
  if (path === "/api/v1/account/profile") {
    if (request.method === "GET") {
      const acc = await ensureAccountRow(env, uid, user.email ?? "");
      const avatar = await db.prepare(
        "SELECT id, mime_type, byte_size, sha256_hex, width, height, updated_at FROM user_avatars WHERE uid = ? AND status = 'active' ORDER BY updated_at DESC LIMIT 1"
      ).bind(uid).first<Record<string, unknown>>();
      return jsonResponse({
        ok: true,
        uid,
        profile: {
          uid,
          displayName: String(acc?.display_name ?? ""),
          firstName: String(acc?.first_name ?? ""),
          lastName: String(acc?.last_name ?? ""),
          email: String(acc?.email || user.email || ""),
          language: String(acc?.language ?? "en-IN"),
          voiceGender: String(acc?.voice_gender ?? "female"),
          voicePreset: String(acc?.voice_preset ?? "female_classic"),
          timezone: String(acc?.timezone ?? "Asia/Kolkata"),
          preferences: safeJsonParse<Record<string, unknown>>(acc?.preferences_json, {}),
          automationSettings: safeJsonParse<Record<string, unknown>>(acc?.automation_settings_json, {}),
          localBrainMeta: safeJsonParse<Record<string, unknown>>(acc?.local_brain_meta_json, {}),
          recovery: {
            configured: Boolean(acc?.recovery_salt && acc?.recovery_verifier),
            salt: String(acc?.recovery_salt ?? ""),
            kdfIterations: Number(acc?.kdf_iterations ?? 120000),
            verifier: String(acc?.recovery_verifier ?? ""),
            iv: String(acc?.recovery_iv ?? ""),
          },
          activeAvatarId: String(acc?.active_avatar_id ?? ""),
          avatar: avatar
            ? {
                id: avatar.id,
                mimeType: avatar.mime_type,
                byteSize: avatar.byte_size,
                sha256: avatar.sha256_hex,
                width: avatar.width,
                height: avatar.height,
                updatedAt: avatar.updated_at,
                url: "/api/v1/account/avatar",
              }
            : null,
          schemaVersion: Number(acc?.schema_version ?? SCHEMA_VERSION),
          syncVersion: Number(acc?.sync_version ?? 1),
          updatedAt: Number(acc?.updated_at ?? now),
        },
      });
    }

    if (request.method === "PUT" || request.method === "POST") {
      const body = await readBoundedJson(request, 65_536);
      if (!body) return jsonResponse({ error: "Invalid or oversized JSON payload", code: "INVALID_JSON" }, 400);
      const current = await ensureAccountRow(env, uid, user.email ?? "");
      const currentVer = Number(current?.sync_version ?? 1);
      if (body.expectedSyncVersion !== undefined && Number(body.expectedSyncVersion) !== currentVer) {
        return jsonResponse(
          { error: "Sync version conflict", code: "VERSION_CONFLICT", serverSyncVersion: currentVer },
          409
        );
      }

      const clearName = body.clearName === true;
      const incomingFirst = body.firstName !== undefined ? String(body.firstName).trim().slice(0, 60) : "";
      const incomingLast = body.lastName !== undefined ? String(body.lastName).trim().slice(0, 60) : "";
      const incomingDisplay = body.displayName !== undefined ? String(body.displayName).trim().slice(0, 120) : "";
      const firstName = clearName ? "" : (incomingFirst || String(current?.first_name ?? ""));
      const lastName = clearName ? "" : (incomingLast || String(current?.last_name ?? ""));
      const displayName = clearName
        ? ""
        : (incomingDisplay || [firstName, lastName].filter(Boolean).join(" ").trim() || String(current?.display_name ?? ""));
      const language = body.language !== undefined ? String(body.language).trim().slice(0, 16) : String(current?.language ?? "en-IN");
      const voiceGender = body.voiceGender !== undefined ? (body.voiceGender === "male" ? "male" : "female") : String(current?.voice_gender ?? "female");
      const voicePreset = body.voicePreset !== undefined ? String(body.voicePreset).trim().slice(0, 32) : String(current?.voice_preset ?? "female_classic");
      const timezone = body.timezone !== undefined ? String(body.timezone).trim().slice(0, 64) : String(current?.timezone ?? "Asia/Kolkata");
      const prefsJson = body.preferences !== undefined && typeof body.preferences === "object"
        ? JSON.stringify(body.preferences).slice(0, 16_384)
        : String(current?.preferences_json ?? "{}");
      const autoJson = body.automationSettings !== undefined && typeof body.automationSettings === "object"
        ? JSON.stringify(body.automationSettings).slice(0, 16_384)
        : String(current?.automation_settings_json ?? "{}");
      const localBrainJson = body.localBrainMeta !== undefined && typeof body.localBrainMeta === "object"
        ? JSON.stringify(body.localBrainMeta).slice(0, 8_192)
        : String(current?.local_brain_meta_json ?? "{}");

      const rec = (typeof body.recovery === "object" && body.recovery !== null ? body.recovery : null) as Record<string, unknown> | null;
      const recoverySalt = rec?.salt !== undefined ? String(rec.salt).slice(0, 128) : String(current?.recovery_salt ?? "");
      const kdfIterations = rec?.kdfIterations !== undefined
        ? Math.max(50_000, Math.min(600_000, Number(rec.kdfIterations) || 120_000))
        : Number(current?.kdf_iterations ?? 120_000);
      const recoveryVerifier = rec?.verifier !== undefined ? String(rec.verifier).slice(0, 256) : String(current?.recovery_verifier ?? "");
      const recoveryIv = rec?.iv !== undefined ? String(rec.iv).slice(0, 128) : String(current?.recovery_iv ?? "");

      const nextVer = currentVer + 1;
      await db.prepare(
        `UPDATE account_state
         SET display_name = ?, first_name = ?, last_name = ?, language = ?, voice_gender = ?, voice_preset = ?,
             timezone = ?, preferences_json = ?, automation_settings_json = ?, local_brain_meta_json = ?,
             recovery_salt = ?, kdf_iterations = ?, recovery_verifier = ?, recovery_iv = ?,
             sync_version = ?, updated_at = ?
         WHERE uid = ?`
      ).bind(
        displayName, firstName, lastName, language, voiceGender, voicePreset,
        timezone, prefsJson, autoJson, localBrainJson,
        recoverySalt, kdfIterations, recoveryVerifier, recoveryIv,
        nextVer, now, uid
      ).run();
      await recordSyncAudit(env, uid, "profile", "upsert", nextVer);
      return jsonResponse({ ok: true, uid, syncVersion: nextVer, updatedAt: now });
    }
  }

  // ---------------------------------------------------------------- Preferences
  if (path === "/api/v1/account/preferences") {
    const acc = await ensureAccountRow(env, uid, user.email ?? "");
    if (request.method === "GET") {
      return jsonResponse({
        ok: true,
        uid,
        preferences: safeJsonParse<Record<string, unknown>>(acc?.preferences_json, {}),
        syncVersion: Number(acc?.sync_version ?? 1),
        updatedAt: Number(acc?.updated_at ?? now),
      });
    }
    if (request.method === "PUT" || request.method === "POST") {
      const body = await readBoundedJson(request, 32_768);
      if (!body) return jsonResponse({ error: "Invalid JSON payload", code: "INVALID_JSON" }, 400);
      const nextVer = Number(acc?.sync_version ?? 1) + 1;
      const merged = typeof body.preferences === "object" && body.preferences !== null ? body.preferences : body;
      await db.prepare("UPDATE account_state SET preferences_json = ?, sync_version = ?, updated_at = ? WHERE uid = ?")
        .bind(JSON.stringify(merged).slice(0, 16_384), nextVer, now, uid).run();
      await recordSyncAudit(env, uid, "preferences", "upsert", nextVer);
      return jsonResponse({ ok: true, uid, syncVersion: nextVer, updatedAt: now });
    }
  }

  // ---------------------------------------------------------------- Chunked 5 MiB Binary Avatar Storage (NO R2, NO Base64)
  if (path === "/api/v1/account/avatar/init" && request.method === "POST") {
    const body = await readBoundedJson(request, 4096);
    if (!body) return jsonResponse({ error: "Invalid JSON payload", code: "INVALID_JSON" }, 400);
    const mimeType = String(body.mimeType ?? "").toLowerCase();
    const byteSize = Number(body.byteSize ?? 0);
    const chunkSize = Math.min(MAX_CHUNK_BYTES, Math.max(16_384, Number(body.chunkSize ?? DEFAULT_AVATAR_CHUNK_SIZE)));
    const sha256Hex = String(body.sha256 ?? "").toLowerCase();
    const width = Math.max(0, Math.min(8192, Number(body.width ?? 0)));
    const height = Math.max(0, Math.min(8192, Number(body.height ?? 0)));

    if (!ALLOWED_MIME_TYPES.has(mimeType)) {
      return jsonResponse({ error: "Unsupported avatar MIME type (JPEG, PNG, or WEBP only)", code: "INVALID_MIME" }, 400);
    }
    if (!Number.isInteger(byteSize) || byteSize <= 0 || byteSize > MAX_AVATAR_BYTES) {
      return jsonResponse({ error: `Avatar size must be between 1 and ${MAX_AVATAR_BYTES} bytes (5 MiB max)`, code: "INVALID_SIZE" }, 400);
    }
    if (!/^[a-f0-9]{64}$/.test(sha256Hex)) {
      return jsonResponse({ error: "Valid 64-char SHA-256 hex digest required", code: "INVALID_SHA256" }, 400);
    }
    await ensureAccountRow(env, uid, user.email ?? "");
    const chunkCount = Math.ceil(byteSize / chunkSize);
    const avatarId = crypto.randomUUID();
    await db.prepare(
      `INSERT INTO user_avatars (id, uid, mime_type, byte_size, chunk_size, chunk_count, sha256_hex, width, height, status, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'uploading', ?, ?)`
    ).bind(avatarId, uid, mimeType, byteSize, chunkSize, chunkCount, sha256Hex, width, height, now, now).run();
    return jsonResponse({ ok: true, avatarId, chunkSize, chunkCount, maxBytes: MAX_AVATAR_BYTES });
  }

  const chunkMatch = path.match(/^\/api\/v1\/account\/avatar\/([^/]+)\/chunk\/(\d+)$/);
  if (chunkMatch && request.method === "PUT") {
    const avatarId = decodeURIComponent(chunkMatch[1]);
    const chunkIndex = Number(chunkMatch[2]);
    const meta = await db.prepare(
      "SELECT id, uid, mime_type, chunk_size, chunk_count, status FROM user_avatars WHERE id = ? AND uid = ? LIMIT 1"
    ).bind(avatarId, uid).first<{ id: string; uid: string; mime_type: string; chunk_size: number; chunk_count: number; status: string }>();
    if (!meta || meta.status !== "uploading") {
      return jsonResponse({ error: "Avatar upload session not found or closed", code: "AVATAR_NOT_FOUND" }, 404);
    }
    if (!Number.isInteger(chunkIndex) || chunkIndex < 0 || chunkIndex >= meta.chunk_count) {
      return jsonResponse({ error: "Chunk index out of range", code: "INVALID_CHUNK_INDEX" }, 400);
    }
    const buf = new Uint8Array(await request.arrayBuffer());
    if (buf.byteLength === 0 || buf.byteLength > MAX_CHUNK_BYTES || buf.byteLength > meta.chunk_size) {
      return jsonResponse({ error: "Invalid chunk byte length", code: "INVALID_CHUNK_SIZE" }, 400);
    }
    if (chunkIndex === 0) {
      const detected = detectImageMimeSignature(buf);
      if (!detected || detected !== meta.mime_type) {
        return jsonResponse({ error: "File signature does not match declared image MIME type", code: "INVALID_SIGNATURE" }, 400);
      }
    }
    const chunkHash = await sha256BytesHex(buf);
    await db.prepare(
      `INSERT INTO user_avatar_chunks (avatar_id, uid, chunk_index, data, byte_size, sha256_hex, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?)
       ON CONFLICT(avatar_id, chunk_index) DO UPDATE SET
         data = excluded.data,
         byte_size = excluded.byte_size,
         sha256_hex = excluded.sha256_hex,
         created_at = excluded.created_at`
    ).bind(avatarId, uid, chunkIndex, buf, buf.byteLength, chunkHash, now).run();
    return jsonResponse({ ok: true, avatarId, chunkIndex, byteSize: buf.byteLength, sha256: chunkHash });
  }

  const finalizeMatch = path.match(/^\/api\/v1\/account\/avatar\/([^/]+)\/finalize$/);
  if (finalizeMatch && request.method === "POST") {
    const avatarId = decodeURIComponent(finalizeMatch[1]);
    const meta = await db.prepare(
      "SELECT * FROM user_avatars WHERE id = ? AND uid = ? LIMIT 1"
    ).bind(avatarId, uid).first<{
      id: string; uid: string; mime_type: string; byte_size: number; chunk_count: number; sha256_hex: string; status: string;
    }>();
    if (!meta || meta.status !== "uploading") {
      return jsonResponse({ error: "Avatar upload session not found", code: "AVATAR_NOT_FOUND" }, 404);
    }

    const chunksRes = await db.prepare(
      "SELECT chunk_index, data, byte_size FROM user_avatar_chunks WHERE avatar_id = ? AND uid = ? ORDER BY chunk_index ASC"
    ).bind(avatarId, uid).all<{ chunk_index: number; data: ArrayBuffer | number[] | Uint8Array; byte_size: number }>();
    const chunks = chunksRes.results ?? [];
    if (chunks.length !== meta.chunk_count) {
      return jsonResponse({ error: `Incomplete upload: expected ${meta.chunk_count} chunks, got ${chunks.length}`, code: "INCOMPLETE_UPLOAD" }, 400);
    }

    let totalBytes = 0;
    const normalizedChunks: Uint8Array[] = [];
    for (let i = 0; i < chunks.length; i++) {
      if (chunks[i].chunk_index !== i) {
        return jsonResponse({ error: `Missing chunk index ${i}`, code: "MISSING_CHUNK" }, 400);
      }
      const raw = chunks[i].data;
      const bytes = raw instanceof Uint8Array ? raw : raw instanceof ArrayBuffer ? new Uint8Array(raw) : new Uint8Array(raw);
      totalBytes += bytes.byteLength;
      normalizedChunks.push(bytes);
    }
    if (totalBytes !== meta.byte_size) {
      return jsonResponse({ error: `Byte size mismatch: expected ${meta.byte_size}, got ${totalBytes}`, code: "SIZE_MISMATCH" }, 400);
    }
    const merged = new Uint8Array(totalBytes);
    let offset = 0;
    for (const c of normalizedChunks) {
      merged.set(c, offset);
      offset += c.byteLength;
    }
    const actualSha = await sha256BytesHex(merged);
    if (actualSha !== meta.sha256_hex) {
      return jsonResponse({ error: "SHA-256 integrity verification failed", code: "SHA256_MISMATCH" }, 400);
    }

    // Only promote new avatar and clean up old chunks AFTER complete verification.
    const oldAvatars = await db.prepare(
      "SELECT id FROM user_avatars WHERE uid = ? AND id != ? AND status IN ('active', 'superseded')"
    ).bind(uid, avatarId).all<{ id: string }>();

    await db.prepare("UPDATE user_avatars SET status = 'superseded', updated_at = ? WHERE uid = ? AND id != ? AND status = 'active'")
      .bind(now, uid, avatarId).run();
    await db.prepare("UPDATE user_avatars SET status = 'active', updated_at = ? WHERE id = ? AND uid = ?")
      .bind(now, avatarId, uid).run();
    const acc = await ensureAccountRow(env, uid, user.email ?? "");
    const nextVer = Number(acc?.sync_version ?? 1) + 1;
    await db.prepare("UPDATE account_state SET active_avatar_id = ?, sync_version = ?, updated_at = ? WHERE uid = ?")
      .bind(avatarId, nextVer, now, uid).run();

    for (const old of oldAvatars.results ?? []) {
      await db.prepare("DELETE FROM user_avatar_chunks WHERE avatar_id = ? AND uid = ?").bind(old.id, uid).run();
    }
    await recordSyncAudit(env, uid, "avatar", "finalize", nextVer);
    return jsonResponse({
      ok: true,
      avatarId,
      mimeType: meta.mime_type,
      byteSize: totalBytes,
      sha256: actualSha,
      syncVersion: nextVer,
      url: "/api/v1/account/avatar",
    });
  }

  if (path === "/api/v1/account/avatar") {
    if (request.method === "GET") {
      const meta = await db.prepare(
        "SELECT id, mime_type, byte_size, sha256_hex FROM user_avatars WHERE uid = ? AND status = 'active' ORDER BY updated_at DESC LIMIT 1"
      ).bind(uid).first<{ id: string; mime_type: string; byte_size: number; sha256_hex: string }>();
      if (!meta) return jsonResponse({ error: "No active avatar", code: "AVATAR_NOT_FOUND" }, 404);
      const etag = `"${meta.sha256_hex.slice(0, 16)}"`;
      if (request.headers.get("If-None-Match") === etag) {
        return new Response(null, { status: 304, headers: { ETag: etag, ...CORS_HEADERS } });
      }
      const chunksRes = await db.prepare(
        "SELECT data FROM user_avatar_chunks WHERE avatar_id = ? AND uid = ? ORDER BY chunk_index ASC"
      ).bind(meta.id, uid).all<{ data: ArrayBuffer | number[] | Uint8Array }>();
      const out = new Uint8Array(meta.byte_size);
      let offset = 0;
      for (const row of chunksRes.results ?? []) {
        const bytes = row.data instanceof Uint8Array
          ? row.data
          : row.data instanceof ArrayBuffer
            ? new Uint8Array(row.data)
            : new Uint8Array(row.data);
        out.set(bytes, offset);
        offset += bytes.byteLength;
      }
      return new Response(out.subarray(0, offset), {
        status: 200,
        headers: {
          "Content-Type": meta.mime_type,
          "Content-Length": String(offset),
          ETag: etag,
          "X-Avatar-Sha256": meta.sha256_hex,
          "Cache-Control": "private, max-age=300",
          ...CORS_HEADERS,
        },
      });
    }

    if (request.method === "DELETE") {
      const allAvatars = await db.prepare("SELECT id FROM user_avatars WHERE uid = ?").bind(uid).all<{ id: string }>();
      for (const a of allAvatars.results ?? []) {
        await db.prepare("DELETE FROM user_avatar_chunks WHERE avatar_id = ? AND uid = ?").bind(a.id, uid).run();
      }
      await db.prepare("UPDATE user_avatars SET status = 'deleted', updated_at = ? WHERE uid = ?").bind(now, uid).run();
      const acc = await ensureAccountRow(env, uid, user.email ?? "");
      const nextVer = Number(acc?.sync_version ?? 1) + 1;
      await db.prepare("UPDATE account_state SET active_avatar_id = '', sync_version = ?, updated_at = ? WHERE uid = ?")
        .bind(nextVer, now, uid).run();
      await recordSyncAudit(env, uid, "avatar", "delete", nextVer);
      return jsonResponse({ ok: true, deleted: true, syncVersion: nextVer });
    }
  }

  // ---------------------------------------------------------------- Encrypted Memories (Paginated + Tombstones)
  if (path === "/api/v1/account/memories" && request.method === "GET") {
    const limit = Math.max(1, Math.min(200, Number(url.searchParams.get("limit") ?? 100)));
    const since = Number(url.searchParams.get("since") ?? 0);
    const includeDeleted = url.searchParams.get("includeDeleted") === "true";
    const res = includeDeleted
      ? await db.prepare(
          "SELECT source_key, kind, ciphertext_b64, iv_b64, algo, tags_json, revision, deleted_at, updated_at FROM encrypted_memories WHERE uid = ? AND updated_at > ? ORDER BY updated_at ASC LIMIT ?"
        ).bind(uid, since, limit).all<Record<string, unknown>>()
      : await db.prepare(
          "SELECT source_key, kind, ciphertext_b64, iv_b64, algo, tags_json, revision, deleted_at, updated_at FROM encrypted_memories WHERE uid = ? AND deleted_at IS NULL AND updated_at > ? ORDER BY updated_at ASC LIMIT ?"
        ).bind(uid, since, limit).all<Record<string, unknown>>();
    return jsonResponse({
      ok: true,
      uid,
      memories: (res.results ?? []).map((r) => ({
        sourceKey: r.source_key,
        kind: r.kind,
        ciphertextB64: r.ciphertext_b64,
        ivB64: r.iv_b64,
        algo: r.algo,
        tags: safeJsonParse<string[]>(r.tags_json, []),
        revision: r.revision,
        deletedAt: r.deleted_at,
        updatedAt: r.updated_at,
      })),
    });
  }

  if (path === "/api/v1/account/memories/sync" && request.method === "POST") {
    const body = await readBoundedJson(request, 262_144);
    if (!body || !Array.isArray(body.items)) {
      return jsonResponse({ error: "items array required", code: "INVALID_PAYLOAD" }, 400);
    }
    const acc = await ensureAccountRow(env, uid, user.email ?? "");
    let applied = 0;
    let conflicts = 0;
    for (const rawItem of body.items.slice(0, 100)) {
      const item = rawItem as Record<string, unknown>;
      const sourceKey = String(item.sourceKey ?? "").trim().slice(0, 160);
      const cipher = String(item.ciphertextB64 ?? "");
      const iv = String(item.ivB64 ?? "");
      if (!sourceKey || (!item.deletedAt && (!cipher || !iv))) continue;
      const incomingRev = Number(item.revision ?? 1);
      const existing = await db.prepare(
        "SELECT revision, updated_at FROM encrypted_memories WHERE uid = ? AND source_key = ? LIMIT 1"
      ).bind(uid, sourceKey).first<{ revision: number; updated_at: number }>();
      if (existing && incomingRev < existing.revision) {
        conflicts++;
        continue;
      }
      const nextRev = Math.max(incomingRev, (existing?.revision ?? 0) + 1);
      const deletedAt = item.deletedAt ? Number(item.deletedAt) : null;
      const rawAlgo = String(item.algo ?? LEGACY_ALGO_V1).trim();
      const algo = ALLOWED_CIPHER_ALGOS.has(rawAlgo) ? rawAlgo : LEGACY_ALGO_V1;
      await db.prepare(
        `INSERT INTO encrypted_memories (uid, source_key, kind, ciphertext_b64, iv_b64, algo, tags_json, revision, deleted_at, updated_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
         ON CONFLICT(uid, source_key) DO UPDATE SET
           kind = excluded.kind,
           ciphertext_b64 = excluded.ciphertext_b64,
           iv_b64 = excluded.iv_b64,
           algo = excluded.algo,
           tags_json = excluded.tags_json,
           revision = excluded.revision,
           deleted_at = excluded.deleted_at,
           updated_at = excluded.updated_at`
      ).bind(
        uid, sourceKey, String(item.kind ?? "fact").slice(0, 32), cipher.slice(0, 16_384), iv.slice(0, 128), algo,
        JSON.stringify(Array.isArray(item.tags) ? item.tags.slice(0, 16) : []), nextRev, deletedAt, now
      ).run();
      applied++;
    }
    const nextVer = Number(acc?.sync_version ?? 1) + 1;
    await db.prepare("UPDATE account_state SET sync_version = ?, updated_at = ? WHERE uid = ?").bind(nextVer, now, uid).run();
    await recordSyncAudit(env, uid, "memories", "sync", nextVer);
    return jsonResponse({ ok: true, uid, applied, conflicts, syncVersion: nextVer, updatedAt: now });
  }

  const memDelMatch = path.match(/^\/api\/v1\/account\/memories\/(.+)$/);
  if (memDelMatch && request.method === "DELETE") {
    const sourceKey = decodeURIComponent(memDelMatch[1]);
    await db.prepare(
      "UPDATE encrypted_memories SET deleted_at = ?, revision = revision + 1, updated_at = ? WHERE uid = ? AND source_key = ?"
    ).bind(now, now, uid, sourceKey).run();
    return jsonResponse({ ok: true, sourceKey, deletedAt: now });
  }

  // ---------------------------------------------------------------- Encrypted API Keys (never plaintext)
  if (path === "/api/v1/account/api-keys") {
    if (request.method === "GET") {
      const res = await db.prepare(
        "SELECT id, provider, key_label, masked_hint, ciphertext_b64, iv_b64, algo, selected_model, status, revision, created_at, updated_at FROM encrypted_api_keys WHERE uid = ? AND deleted_at IS NULL ORDER BY updated_at DESC"
      ).bind(uid).all<Record<string, unknown>>();
      return jsonResponse({
        ok: true,
        uid,
        keys: (res.results ?? []).map((r) => ({
          id: r.id,
          provider: r.provider,
          keyLabel: r.key_label,
          maskedHint: r.masked_hint,
          ciphertextB64: r.ciphertext_b64,
          ivB64: r.iv_b64,
          algo: r.algo,
          selectedModel: r.selected_model,
          status: r.status,
          revision: r.revision,
          createdAt: r.created_at,
          updatedAt: r.updated_at,
        })),
      });
    }
    if (request.method === "PUT" || request.method === "POST") {
      const body = await readBoundedJson(request, 32_768);
      if (!body) return jsonResponse({ error: "Invalid JSON payload", code: "INVALID_JSON" }, 400);
      const provider = String(body.provider ?? "").trim().toLowerCase().slice(0, 40);
      const keyLabel = String(body.keyLabel ?? "default").trim().slice(0, 60);
      const maskedHint = String(body.maskedHint ?? "").slice(0, 24);
      const ciphertextB64 = String(body.ciphertextB64 ?? "");
      const ivB64 = String(body.ivB64 ?? "");
      const selectedModel = String(body.selectedModel ?? "").slice(0, 80);
      if (!provider || !ciphertextB64 || !ivB64) {
        return jsonResponse({ error: "provider, ciphertextB64, and ivB64 are required", code: "MISSING_FIELDS" }, 400);
      }
      const id = String(body.id ?? crypto.randomUUID()).slice(0, 80);
      const rawAlgo = String(body.algo ?? LEGACY_ALGO_V1).trim();
      const algo = ALLOWED_CIPHER_ALGOS.has(rawAlgo) ? rawAlgo : LEGACY_ALGO_V1;
      await db.prepare(
        `INSERT INTO encrypted_api_keys (id, uid, provider, key_label, masked_hint, ciphertext_b64, iv_b64, algo, selected_model, status, revision, created_at, updated_at, deleted_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'active', 1, ?, ?, NULL)
         ON CONFLICT(uid, provider, key_label) DO UPDATE SET
           masked_hint = excluded.masked_hint,
           ciphertext_b64 = excluded.ciphertext_b64,
           iv_b64 = excluded.iv_b64,
           algo = excluded.algo,
           selected_model = excluded.selected_model,
           status = 'active',
           revision = encrypted_api_keys.revision + 1,
           updated_at = excluded.updated_at,
           deleted_at = NULL`
      ).bind(id, uid, provider, keyLabel, maskedHint, ciphertextB64, ivB64, algo, selectedModel, now, now).run();
      const acc = await ensureAccountRow(env, uid, user.email ?? "");
      const nextVer = Number(acc?.sync_version ?? 1) + 1;
      await db.prepare("UPDATE account_state SET sync_version = ?, updated_at = ? WHERE uid = ?").bind(nextVer, now, uid).run();
      await recordSyncAudit(env, uid, "api_keys", "upsert", nextVer);
      return jsonResponse({ ok: true, uid, provider, keyLabel, maskedHint, algo, syncVersion: nextVer, updatedAt: now });
    }
  }

  const keyProvDelMatch = path.match(/^\/api\/v1\/account\/api-keys\/provider\/([^/]+)$/);
  if (keyProvDelMatch && request.method === "DELETE") {
    const provider = decodeURIComponent(keyProvDelMatch[1]).trim().toLowerCase().slice(0, 40);
    await db.prepare("UPDATE encrypted_api_keys SET status = 'revoked', deleted_at = ?, updated_at = ? WHERE uid = ? AND provider = ? AND deleted_at IS NULL")
      .bind(now, now, uid, provider).run();
    const acc = await ensureAccountRow(env, uid, user.email ?? "");
    const nextVer = Number(acc?.sync_version ?? 1) + 1;
    await db.prepare("UPDATE account_state SET sync_version = ?, updated_at = ? WHERE uid = ?").bind(nextVer, now, uid).run();
    await recordSyncAudit(env, uid, "api_keys", "revoke_provider", nextVer);
    return jsonResponse({ ok: true, uid, provider, deleted: true, syncVersion: nextVer });
  }

  const keyDelMatch = path.match(/^\/api\/v1\/account\/api-keys\/([^/]+)$/);
  if (keyDelMatch && request.method === "DELETE") {
    const keyId = decodeURIComponent(keyDelMatch[1]);
    await db.prepare("UPDATE encrypted_api_keys SET status = 'revoked', deleted_at = ?, updated_at = ? WHERE id = ? AND uid = ?")
      .bind(now, now, keyId, uid).run();
    return jsonResponse({ ok: true, id: keyId, deleted: true });
  }

  // ---------------------------------------------------------------- Plugin States
  if (path === "/api/v1/account/plugins") {
    if (request.method === "GET") {
      const res = await db.prepare(
        "SELECT plugin_id, enabled, config_json, last_status, last_result_summary, last_executed_at, revision, updated_at FROM plugin_states WHERE uid = ? ORDER BY plugin_id ASC"
      ).bind(uid).all<Record<string, unknown>>();
      return jsonResponse({
        ok: true,
        uid,
        plugins: (res.results ?? []).map((r) => ({
          pluginId: r.plugin_id,
          enabled: Boolean(r.enabled),
          config: safeJsonParse<Record<string, unknown>>(r.config_json, {}),
          lastStatus: r.last_status,
          lastResultSummary: r.last_result_summary,
          lastExecutedAt: r.last_executed_at,
          revision: r.revision,
          updatedAt: r.updated_at,
        })),
      });
    }
    if (request.method === "PUT" || request.method === "POST") {
      const body = await readBoundedJson(request, 131_072);
      if (!body || !Array.isArray(body.plugins)) {
        return jsonResponse({ error: "plugins array required", code: "INVALID_PAYLOAD" }, 400);
      }
      let updated = 0;
      for (const raw of body.plugins.slice(0, 100)) {
        const p = raw as Record<string, unknown>;
        const pluginId = String(p.pluginId ?? "").trim().slice(0, 48);
        if (!pluginId) continue;
        await db.prepare(
          `INSERT INTO plugin_states (uid, plugin_id, enabled, config_json, last_status, last_result_summary, last_executed_at, revision, updated_at)
           VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?)
           ON CONFLICT(uid, plugin_id) DO UPDATE SET
             enabled = excluded.enabled,
             config_json = excluded.config_json,
             last_status = excluded.last_status,
             last_result_summary = excluded.last_result_summary,
             last_executed_at = excluded.last_executed_at,
             revision = plugin_states.revision + 1,
             updated_at = excluded.updated_at`
        ).bind(
          uid, pluginId, p.enabled ? 1 : 0, JSON.stringify(p.config ?? {}).slice(0, 4096),
          String(p.lastStatus ?? "ADD").slice(0, 32), String(p.lastResultSummary ?? "").slice(0, 240),
          Number(p.lastExecutedAt ?? 0), now
        ).run();
        updated++;
      }
      const acc = await ensureAccountRow(env, uid, user.email ?? "");
      const nextVer = Number(acc?.sync_version ?? 1) + 1;
      await db.prepare("UPDATE account_state SET sync_version = ?, updated_at = ? WHERE uid = ?").bind(nextVer, now, uid).run();
      return jsonResponse({ ok: true, uid, updated, syncVersion: nextVer, updatedAt: now });
    }
  }

  // ---------------------------------------------------------------- Automation Settings Sync
  if (path === "/api/v1/account/automations") {
    const acc = await ensureAccountRow(env, uid, user.email ?? "");
    if (request.method === "GET") {
      return jsonResponse({
        ok: true,
        uid,
        automationSettings: safeJsonParse<Record<string, unknown>>(acc?.automation_settings_json, {}),
        syncVersion: Number(acc?.sync_version ?? 1),
      });
    }
    if (request.method === "PUT" || request.method === "POST") {
      const body = await readBoundedJson(request, 65_536);
      if (!body) return jsonResponse({ error: "Invalid JSON payload", code: "INVALID_JSON" }, 400);
      const nextVer = Number(acc?.sync_version ?? 1) + 1;
      await db.prepare("UPDATE account_state SET automation_settings_json = ?, sync_version = ?, updated_at = ? WHERE uid = ?")
        .bind(JSON.stringify(body.automationSettings ?? body).slice(0, 32_768), nextVer, now, uid).run();
      return jsonResponse({ ok: true, uid, syncVersion: nextVer, updatedAt: now });
    }
  }

  // ---------------------------------------------------------------- Reminder Backups Sync
  if (path === "/api/v1/account/reminders") {
    if (request.method === "GET") {
      const res = await db.prepare(
        "SELECT reminder_id, payload_json, status, revision, deleted_at, updated_at FROM reminder_backups WHERE uid = ? AND deleted_at IS NULL ORDER BY updated_at DESC LIMIT 200"
      ).bind(uid).all<Record<string, unknown>>();
      return jsonResponse({
        ok: true,
        uid,
        reminders: (res.results ?? []).map((r) => ({
          id: r.reminder_id,
          payload: safeJsonParse<Record<string, unknown>>(r.payload_json, {}),
          status: r.status,
          revision: r.revision,
          updatedAt: r.updated_at,
        })),
      });
    }
    if (request.method === "PUT" || request.method === "POST") {
      const body = await readBoundedJson(request, 131_072);
      if (!body || !Array.isArray(body.reminders)) {
        return jsonResponse({ error: "reminders array required", code: "INVALID_PAYLOAD" }, 400);
      }
      let saved = 0;
      for (const raw of body.reminders.slice(0, 150)) {
        const r = raw as Record<string, unknown>;
        const rid = String(r.id ?? "").trim().slice(0, 80);
        if (!rid) continue;
        const deletedAt = r.deletedAt ? Number(r.deletedAt) : null;
        await db.prepare(
          `INSERT INTO reminder_backups (uid, reminder_id, payload_json, status, revision, deleted_at, updated_at)
           VALUES (?, ?, ?, ?, 1, ?, ?)
           ON CONFLICT(uid, reminder_id) DO UPDATE SET
             payload_json = excluded.payload_json,
             status = excluded.status,
             revision = reminder_backups.revision + 1,
             deleted_at = excluded.deleted_at,
             updated_at = excluded.updated_at`
        ).bind(uid, rid, JSON.stringify(r.payload ?? r).slice(0, 4096), String(r.status ?? "ACTIVE").slice(0, 24), deletedAt, now).run();
        saved++;
      }
      const acc = await ensureAccountRow(env, uid, user.email ?? "");
      const nextVer = Number(acc?.sync_version ?? 1) + 1;
      await db.prepare("UPDATE account_state SET sync_version = ?, updated_at = ? WHERE uid = ?").bind(nextVer, now, uid).run();
      return jsonResponse({ ok: true, uid, saved, syncVersion: nextVer, updatedAt: now });
    }
  }

  // ---------------------------------------------------------------- Workspace Collections (Todos, Notes, Expenses, Shopping, Learning, Automations)
  const ALLOWED_COLLECTIONS = new Set([
    "todo", "note", "expense", "shopping", "learning", "automation_rule", "plugin_config"
  ]);
  if (path === "/api/v1/account/workspace") {
    if (request.method === "GET") {
      const col = url.searchParams.get("collection")?.trim() ?? "";
      const since = Number(url.searchParams.get("since") ?? 0);
      const includeDeleted = url.searchParams.get("includeDeleted") === "true";
      const rows = col && ALLOWED_COLLECTIONS.has(col)
        ? await db.prepare(
            includeDeleted
              ? "SELECT collection, item_id, payload_json, revision, deleted_at, updated_at FROM account_workspace_items WHERE uid = ? AND collection = ? AND updated_at > ? ORDER BY updated_at ASC LIMIT 500"
              : "SELECT collection, item_id, payload_json, revision, deleted_at, updated_at FROM account_workspace_items WHERE uid = ? AND collection = ? AND deleted_at IS NULL AND updated_at > ? ORDER BY updated_at ASC LIMIT 500"
          ).bind(uid, col, since).all<Record<string, unknown>>()
        : await db.prepare(
            includeDeleted
              ? "SELECT collection, item_id, payload_json, revision, deleted_at, updated_at FROM account_workspace_items WHERE uid = ? AND updated_at > ? ORDER BY updated_at ASC LIMIT 500"
              : "SELECT collection, item_id, payload_json, revision, deleted_at, updated_at FROM account_workspace_items WHERE uid = ? AND deleted_at IS NULL AND updated_at > ? ORDER BY updated_at ASC LIMIT 500"
          ).bind(uid, since).all<Record<string, unknown>>();
      return jsonResponse({
        ok: true,
        uid,
        items: (rows.results ?? []).map((r) => ({
          collection: r.collection,
          itemId: r.item_id,
          payload: safeJsonParse<Record<string, unknown>>(r.payload_json, {}),
          revision: r.revision,
          deletedAt: r.deleted_at,
          updatedAt: r.updated_at,
        })),
      });
    }
    if (request.method === "PUT" || request.method === "POST") {
      const body = await readBoundedJson(request, 262_144);
      if (!body || !Array.isArray(body.items)) {
        return jsonResponse({ error: "items array required", code: "INVALID_PAYLOAD" }, 400);
      }
      const acc = await ensureAccountRow(env, uid, user.email ?? "");
      if (body.items.length === 0) {
        return jsonResponse({ ok: true, uid, applied: 0, conflicts: 0, syncVersion: Number(acc?.sync_version ?? 1), updatedAt: now });
      }
      let applied = 0;
      let conflicts = 0;
      for (const raw of body.items.slice(0, 200)) {
        const it = raw as Record<string, unknown>;
        const collection = String(it.collection ?? "").trim();
        const itemId = String(it.itemId ?? it.id ?? "").trim().slice(0, 120);
        if (!ALLOWED_COLLECTIONS.has(collection) || !itemId) continue;
        const incomingRev = Number(it.revision ?? 1);
        const existing = await db.prepare(
          "SELECT revision, updated_at FROM account_workspace_items WHERE uid = ? AND collection = ? AND item_id = ? LIMIT 1"
        ).bind(uid, collection, itemId).first<{ revision: number; updated_at: number }>();
        if (existing && incomingRev < existing.revision) {
          conflicts++;
          continue;
        }
        const nextRev = Math.max(incomingRev, (existing?.revision ?? 0) + 1);
        const deletedAt = it.deletedAt ? Number(it.deletedAt) : null;
        const payloadJson = JSON.stringify(it.payload ?? {}).slice(0, 8192);
        await db.prepare(
          `INSERT INTO account_workspace_items (uid, collection, item_id, payload_json, revision, deleted_at, updated_at)
           VALUES (?, ?, ?, ?, ?, ?, ?)
           ON CONFLICT(uid, collection, item_id) DO UPDATE SET
             payload_json = excluded.payload_json,
             revision = excluded.revision,
             deleted_at = excluded.deleted_at,
             updated_at = excluded.updated_at`
        ).bind(uid, collection, itemId, payloadJson, nextRev, deletedAt, now).run();
        applied++;
      }
      const nextVer = Number(acc?.sync_version ?? 1) + 1;
      await db.prepare("UPDATE account_state SET sync_version = ?, updated_at = ? WHERE uid = ?").bind(nextVer, now, uid).run();
      await recordSyncAudit(env, uid, "workspace", "sync", nextVer);
      return jsonResponse({ ok: true, uid, applied, conflicts, syncVersion: nextVer, updatedAt: now });
    }
  }

  // ---------------------------------------------------------------- Export & Explicit Delete
  if (path === "/api/v1/account/export" && request.method === "GET") {
    const acc = await ensureAccountRow(env, uid, user.email ?? "");
    const memories = await db.prepare("SELECT source_key, kind, ciphertext_b64, iv_b64, tags_json, revision, deleted_at, updated_at FROM encrypted_memories WHERE uid = ?").bind(uid).all();
    const keys = await db.prepare("SELECT id, provider, key_label, masked_hint, selected_model, status, updated_at FROM encrypted_api_keys WHERE uid = ? AND deleted_at IS NULL").bind(uid).all();
    const plugins = await db.prepare("SELECT plugin_id, enabled, config_json, last_status, updated_at FROM plugin_states WHERE uid = ?").bind(uid).all();
    const rems = await db.prepare("SELECT reminder_id, payload_json, status, updated_at FROM reminder_backups WHERE uid = ? AND deleted_at IS NULL").bind(uid).all();
    const workspace = await db.prepare("SELECT collection, item_id, payload_json, revision, deleted_at, updated_at FROM account_workspace_items WHERE uid = ? AND deleted_at IS NULL").bind(uid).all();
    return jsonResponse(sanitizeUidBoundBody({
      ok: true,
      exportedAt: now,
      uid,
      profile: acc,
      encryptedMemories: memories.results ?? [],
      apiKeyMetadata: keys.results ?? [],
      plugins: plugins.results ?? [],
      reminders: rems.results ?? [],
      workspace: workspace.results ?? [],
    }));
  }

  if (path === "/api/v1/account/data" && request.method === "DELETE") {
    const body = await readBoundedJson(request, 2048);
    if (body?.confirm !== "DELETE_MY_DATA") {
      return jsonResponse({ error: "Explicit confirmation required: { confirm: 'DELETE_MY_DATA' }", code: "CONFIRM_REQUIRED" }, 400);
    }
    const avatars = await db.prepare("SELECT id FROM user_avatars WHERE uid = ?").bind(uid).all<{ id: string }>();
    for (const a of avatars.results ?? []) {
      await db.prepare("DELETE FROM user_avatar_chunks WHERE avatar_id = ? AND uid = ?").bind(a.id, uid).run();
    }
    await db.prepare("DELETE FROM user_avatars WHERE uid = ?").bind(uid).run();
    await db.prepare("DELETE FROM encrypted_memories WHERE uid = ?").bind(uid).run();
    await db.prepare("DELETE FROM user_notes WHERE uid = ?").bind(uid).run();
    await db.prepare("DELETE FROM encrypted_api_keys WHERE uid = ?").bind(uid).run();
    await db.prepare("DELETE FROM plugin_states WHERE uid = ?").bind(uid).run();
    await db.prepare("DELETE FROM reminder_backups WHERE uid = ?").bind(uid).run();
    await db.prepare("DELETE FROM account_workspace_items WHERE uid = ?").bind(uid).run();
    await db.prepare("DELETE FROM account_encryption_keys WHERE uid = ?").bind(uid).run();
    await db.prepare("DELETE FROM account_sync_audit WHERE uid = ?").bind(uid).run();
    await db.prepare("DELETE FROM account_state WHERE uid = ?").bind(uid).run();
    return jsonResponse({ ok: true, uid, deleted: true, deletedAt: now });
  }

  return jsonResponse({ error: "Account endpoint not found", code: "NOT_FOUND" }, 404);
}
