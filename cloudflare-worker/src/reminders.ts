import type { Env, ReminderRecord } from "./types.ts";

export function normalizeReminderKind(raw: unknown, fallback: "ALARM" | "REMINDER" = "REMINDER"): "ALARM" | "REMINDER" {
  const upper = String(raw ?? "").trim().toUpperCase();
  if (upper === "ALARM") return "ALARM";
  if (upper === "REMINDER") return "REMINDER";
  return fallback;
}

export function normalizeRecurrence(raw: unknown): ReminderRecord["recurrence"] {
  const upper = String(raw ?? "").trim().toUpperCase();
  if (upper === "DAILY" || upper === "WEEKDAYS" || upper === "WEEKLY" || upper === "MONTHLY") {
    return upper;
  }
  return "NONE";
}

function getLocalWallClockParts(epochMs: number, timeZone: string): {
  year: number;
  month: number;
  day: number;
  hour: number;
  minute: number;
  second: number;
  weekday: number;
} {
  const safeTz = timeZone || "UTC";
  try {
    const fmt = new Intl.DateTimeFormat("en-US", {
      timeZone: safeTz,
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      hour: "2-digit",
      minute: "2-digit",
      second: "2-digit",
      weekday: "short",
      hour12: false,
    });
    const parts = fmt.formatToParts(new Date(epochMs));
    const map: Record<string, string> = {};
    for (const p of parts) map[p.type] = p.value;
    const weekdayMap: Record<string, number> = { Sun: 0, Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6 };
    return {
      year: Number(map.year),
      month: Number(map.month),
      day: Number(map.day),
      hour: Number(map.hour) % 24,
      minute: Number(map.minute),
      second: Number(map.second),
      weekday: weekdayMap[map.weekday ?? ""] ?? new Date(epochMs).getUTCDay(),
    };
  } catch {
    const d = new Date(epochMs);
    return {
      year: d.getUTCFullYear(),
      month: d.getUTCMonth() + 1,
      day: d.getUTCDate(),
      hour: d.getUTCHours(),
      minute: d.getUTCMinutes(),
      second: d.getUTCSeconds(),
      weekday: d.getUTCDay(),
    };
  }
}

function zonedWallClockToEpochMs(
  target: { year: number; month: number; day: number; hour: number; minute: number; second: number },
  timeZone: string
): number {
  const utcGuess = Date.UTC(target.year, target.month - 1, target.day, target.hour, target.minute, target.second);
  const actual = getLocalWallClockParts(utcGuess, timeZone);
  const actualAsUtc = Date.UTC(actual.year, actual.month - 1, actual.day, actual.hour, actual.minute, actual.second);
  return utcGuess + (utcGuess - actualAsUtc);
}

export function computeNextTriggerAt(
  currentTriggerAt: number,
  recurrence: ReminderRecord["recurrence"],
  timezone = "Asia/Kolkata",
  nowMs = Date.now()
): number | null {
  if (recurrence === "NONE") return null;
  const safeTz = timezone || "Asia/Kolkata";
  let candidate = currentTriggerAt;
  const step = (): void => {
    const p = getLocalWallClockParts(candidate, safeTz);
    if (recurrence === "DAILY") {
      const next = new Date(Date.UTC(p.year, p.month - 1, p.day + 1));
      candidate = zonedWallClockToEpochMs(
        { year: next.getUTCFullYear(), month: next.getUTCMonth() + 1, day: next.getUTCDate(), hour: p.hour, minute: p.minute, second: p.second },
        safeTz
      );
    } else if (recurrence === "WEEKDAYS") {
      let addDays = 1;
      if (p.weekday === 5) addDays = 3; // Fri -> Mon
      else if (p.weekday === 6) addDays = 2; // Sat -> Mon
      const next = new Date(Date.UTC(p.year, p.month - 1, p.day + addDays));
      candidate = zonedWallClockToEpochMs(
        { year: next.getUTCFullYear(), month: next.getUTCMonth() + 1, day: next.getUTCDate(), hour: p.hour, minute: p.minute, second: p.second },
        safeTz
      );
    } else if (recurrence === "WEEKLY") {
      const next = new Date(Date.UTC(p.year, p.month - 1, p.day + 7));
      candidate = zonedWallClockToEpochMs(
        { year: next.getUTCFullYear(), month: next.getUTCMonth() + 1, day: next.getUTCDate(), hour: p.hour, minute: p.minute, second: p.second },
        safeTz
      );
    } else if (recurrence === "MONTHLY") {
      const nextMonth = p.month; // 0-indexed next month = current 1-indexed month
      const targetYear = p.year + Math.floor(nextMonth / 12);
      const targetMonth = (nextMonth % 12) + 1;
      const maxDay = new Date(Date.UTC(targetYear, targetMonth, 0)).getUTCDate();
      candidate = zonedWallClockToEpochMs(
        { year: targetYear, month: targetMonth, day: Math.min(p.day, maxDay), hour: p.hour, minute: p.minute, second: p.second },
        safeTz
      );
    }
  };
  let guard = 0;
  do {
    step();
    guard++;
  } while (candidate <= nowMs && guard < 366);
  return candidate;
}

export async function createOrUpdateReminder(
  env: Env,
  uid: string,
  body: Record<string, unknown>
): Promise<{ id: string; triggerAt: number; kind: "ALARM" | "REMINDER"; recurrence: ReminderRecord["recurrence"]; timezone: string; title: string; deduplicated: boolean }> {
  const now = Date.now();
  const idempotencyKey = String(body.idempotencyKey ?? "").slice(0, 100);
  const kind = normalizeReminderKind(body.kind);
  const recurrence = normalizeRecurrence(body.recurrence);
  const timezone = String(body.timezone ?? "Asia/Kolkata").slice(0, 64) || "Asia/Kolkata";
  const title = String(body.title ?? kind).slice(0, 160);

  if (env.NEXA_D1 && idempotencyKey) {
    const existing = await env.NEXA_D1.prepare(
      "SELECT id, trigger_at, kind, recurrence, timezone, title FROM reminders WHERE uid = ? AND idempotency_key = ? AND deleted_at IS NULL LIMIT 1"
    )
      .bind(uid, idempotencyKey)
      .first<{ id: string; trigger_at: number; kind: "ALARM" | "REMINDER"; recurrence: ReminderRecord["recurrence"]; timezone: string; title: string }>();
    if (existing) {
      return {
        id: existing.id,
        triggerAt: existing.trigger_at,
        kind: normalizeReminderKind(existing.kind, kind),
        recurrence: normalizeRecurrence(existing.recurrence),
        timezone: existing.timezone || timezone,
        title: existing.title || title,
        deduplicated: true,
      };
    }
  }

  const id = String(body.id ?? crypto.randomUUID()).slice(0, 80);
  const triggerAt = Number(body.triggerAtMillis ?? now + 60_000);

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
      .bind(id, uid, title, kind, triggerAt, recurrence, timezone, idempotencyKey, now, now)
      .run();
  }
  return { id, triggerAt, kind, recurrence, timezone, title, deduplicated: false };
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
