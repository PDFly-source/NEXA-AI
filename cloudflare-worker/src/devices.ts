import type { Env } from "./types.ts";

export async function registerDevice(
  env: Env,
  uid: string,
  body: Record<string, unknown>
): Promise<{ deviceId: string; status: string }> {
  const now = Date.now();
  const deviceId = String(body.deviceId ?? crypto.randomUUID()).slice(0, 80);
  const fcmToken = String(body.fcmToken ?? "").slice(0, 512);
  const deviceModel = String(body.deviceModel ?? "").slice(0, 120);
  const androidVersion = String(body.androidVersion ?? "").slice(0, 32);
  const appVersion = String(body.appVersion ?? "1.1.4").slice(0, 32);
  const timezone = String(body.timezone ?? "Asia/Kolkata").slice(0, 64);

  if (env.NEXA_D1) {
    await env.NEXA_D1.prepare(
      `INSERT INTO devices (id, uid, device_model, android_version, app_version, timezone, status, last_active_at, created_at, updated_at, deleted_at)
       VALUES (?, ?, ?, ?, ?, ?, 'active', ?, ?, ?, NULL)
       ON CONFLICT(id) DO UPDATE SET
         uid = excluded.uid,
         device_model = excluded.device_model,
         android_version = excluded.android_version,
         app_version = excluded.app_version,
         timezone = excluded.timezone,
         status = 'active',
         last_active_at = excluded.last_active_at,
         updated_at = excluded.updated_at,
         deleted_at = NULL
       WHERE devices.uid = excluded.uid OR devices.status = 'logged_out'`
    )
      .bind(deviceId, uid, deviceModel, androidVersion, appVersion, timezone, now, now, now)
      .run();

    if (fcmToken) {
      await env.NEXA_D1.prepare(
        `INSERT INTO device_tokens (id, uid, device_id, fcm_token, is_valid, token_updated_at, created_at, updated_at)
         VALUES (?, ?, ?, ?, 1, ?, ?, ?)
         ON CONFLICT(uid, fcm_token) DO UPDATE SET
           device_id = excluded.device_id,
           is_valid = 1,
           token_updated_at = excluded.token_updated_at,
           updated_at = excluded.updated_at`
      )
        .bind(crypto.randomUUID(), uid, deviceId, fcmToken, now, now, now)
        .run();
    }
  }
  return { deviceId, status: "active" };
}

export async function listUserDevices(env: Env, uid: string): Promise<unknown[]> {
  if (!env.NEXA_D1) return [];
  const res = await env.NEXA_D1.prepare(
    "SELECT id, device_model, android_version, app_version, timezone, status, last_active_at, updated_at FROM devices WHERE uid = ? AND deleted_at IS NULL ORDER BY last_active_at DESC"
  )
    .bind(uid)
    .all();
  return res.results ?? [];
}

export async function deactivateDevice(env: Env, uid: string, deviceId: string): Promise<boolean> {
  if (!env.NEXA_D1) return false;
  const now = Date.now();
  const r = await env.NEXA_D1.prepare(
    "UPDATE devices SET status = 'logged_out', updated_at = ? WHERE id = ? AND uid = ?"
  )
    .bind(now, deviceId, uid)
    .run();
  await env.NEXA_D1.prepare(
    "UPDATE device_tokens SET is_valid = 0, updated_at = ? WHERE device_id = ? AND uid = ?"
  )
    .bind(now, deviceId, uid)
    .run();
  return (r.meta?.changes ?? 0) > 0;
}
