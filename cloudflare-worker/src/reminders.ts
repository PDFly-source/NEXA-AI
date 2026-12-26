import type { Env, ReminderRecord } from "./types.ts";

export async function createOrUpdateReminder(
  env: Env,
  uid: string,
  body: Record<string, unknown>
): Promise<{ id: string; triggerAt: number; deduplicated: boolean }> {
  const now = Date.now();
  const idempotencyKey = String(body.idempotencyKey ?? "").slice(0, 100);
  if (env.NEXA_D1 && idempotencyKey) {
    const existing = await env.NEXA_D1.prepare(
      "SELECT id, trigger_at FROM reminders WHERE uid = ? AND idempotency_key = ? AND deleted_at IS NULL LIMIT 1"
    )
      .bind(uid, idempotencyKey)
      .first<{ id: string; trigger_at: number }>();
    if (existing) {
      return { id: existing.id, triggerAt: existing.trigger_at, deduplicated: true };
    }
  }

  const id = String(body.id ?? crypto.randomUUID()).slice(0, 80);
  const triggerAt = Number(body.triggerAtMillis ?? now + 60_000);
  const kind = body.kind === "ALARM" ? "ALARM" : "REMINDER";
  const recurrence = (["NONE", "DAILY", "WEEKDAYS", "WEEKLY", "MONTHLY"].includes(String(body.recurrence))
    ? String(body.recurrence)
    : "NONE") as ReminderRecord["recurrence"];
  const timezone = String(body.timezone ?? "Asia/Kolkata").slice(0, 64);

  if (env.NEXA_D1) {
    await env.NEXA_D1.prepare(
      `INSERT INTO reminders (id, uid, title, kind, trigger_at, recurrence, timezone, status, snooze_until, idempotency_key, created_at, updated_at, deleted_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, 'active', 0, ?, ?, ?, NULL)
       ON CONFLICT(id) DO UPDATE SET
         title = excluded.title,
         kind = excluded.kind,
         trigger_at = excluded.trigger_at,
         recurrence = excluded.recurrence,
         timezone = excluded.timezone,
         status = 'active',
         updated_at = excluded.updated_at,
         deleted_at = NULL`
    )
      .bind(id, uid, String(body.title ?? kind).slice(0, 160), kind, triggerAt, recurrence, timezone, idempotencyKey, now, now)
      .run();
  }
  return { id, triggerAt, deduplicated: false };
}

export async function snoozeReminder(
  env: Env,
  uid: string,
  id: string,
  minutes = 10
): Promise<{ ok: boolean; snoozeUntil: number }> {
  const snoozeUntil = Date.now() + Math.max(1, Math.min(120, minutes)) * 60_000;
  if (!env.NEXA_D1) return { ok: true, snoozeUntil };
  const r = await env.NEXA_D1.prepare(
    "UPDATE reminders SET status = 'snoozed', snooze_until = ?, trigger_at = ?, updated_at = ? WHERE id = ? AND uid = ? AND deleted_at IS NULL"
  )
    .bind(snoozeUntil, snoozeUntil, Date.now(), id, uid)
    .run();
  return { ok: (r.meta?.changes ?? 0) > 0, snoozeUntil };
}

export async function completeReminder(env: Env, uid: string, id: string): Promise<boolean> {
  if (!env.NEXA_D1) return false;
  const r = await env.NEXA_D1.prepare(
    "UPDATE reminders SET status = 'completed', updated_at = ? WHERE id = ? AND uid = ? AND deleted_at IS NULL"
  )
    .bind(Date.now(), id, uid)
    .run();
  return (r.meta?.changes ?? 0) > 0;
}

export async function cancelReminder(env: Env, uid: string, id: string): Promise<boolean> {
  if (!env.NEXA_D1) return false;
  const now = Date.now();
  const r = await env.NEXA_D1.prepare(
    "UPDATE reminders SET status = 'cancelled', deleted_at = ?, updated_at = ? WHERE id = ? AND uid = ? AND deleted_at IS NULL"
  )
    .bind(now, now, id, uid)
    .run();
  return (r.meta?.changes ?? 0) > 0;
}
