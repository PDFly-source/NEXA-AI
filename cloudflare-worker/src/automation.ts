import type { AutomationRecord, Env } from "./types.ts";

const VALID_SCHEDULE_TYPES: ReadonlySet<AutomationRecord["schedule_type"]> = new Set([
  "one_time",
  "daily",
  "weekly",
  "monthly",
  "custom",
  "connectivity",
]);

const VALID_STATUSES: ReadonlySet<"enabled" | "disabled" | "paused"> = new Set([
  "enabled",
  "disabled",
  "paused",
]);

export function isValidTimezone(tz: string): boolean {
  if (!tz || tz.length > 64) return false;
  try {
    Intl.DateTimeFormat("en-US", { timeZone: tz });
    return true;
  } catch {
    return false;
  }
}

/**
 * Parses supported custom interval expressions (`interval:30m`, `every:2h`, or empty -> 1h).
 * Returns null for unsupported syntax (such as arbitrary 5-field cron expressions)
 * so callers reject them explicitly instead of silently mis-scheduling.
 */
export function parseCustomIntervalMs(cronOrTime: string): number | null {
  const trimmed = cronOrTime.trim();
  if (!trimmed) return 3_600_000;
  const match = trimmed.match(/^(?:interval|every)\s*:\s*(\d+)\s*([mh])$/i);
  if (!match) return null;
  const amount = Number(match[1]);
  if (!Number.isFinite(amount) || amount <= 0) return null;
  const unit = match[2].toLowerCase();
  const ms = unit === "h" ? amount * 3_600_000 : amount * 60_000;
  return ms >= 60_000 && ms <= 365 * 24 * 3_600_000 ? ms : null;
}

function getLocalWallClockParts(epochMs: number, timeZone: string): {
  year: number;
  month: number;
  day: number;
  hour: number;
  minute: number;
  second: number;
} {
  const fmt = new Intl.DateTimeFormat("en-US", {
    timeZone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hour12: false,
  });
  const parts = fmt.formatToParts(new Date(epochMs));
  const map: Record<string, string> = {};
  for (const p of parts) map[p.type] = p.value;
  return {
    year: Number(map.year),
    month: Number(map.month),
    day: Number(map.day),
    hour: Number(map.hour) % 24,
    minute: Number(map.minute),
    second: Number(map.second),
  };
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

export function computeNextAutomationRun(
  scheduleType: AutomationRecord["schedule_type"],
  nowMs = Date.now(),
  explicitNextRunAt?: number,
  timezone = "Asia/Kolkata",
  cronOrTime = ""
): number {
  if (explicitNextRunAt !== undefined && Number.isFinite(explicitNextRunAt) && explicitNextRunAt > nowMs) {
    return explicitNextRunAt;
  }
  const safeTz = isValidTimezone(timezone) ? timezone : "Asia/Kolkata";
  switch (scheduleType) {
    case "daily": {
      const p = getLocalWallClockParts(nowMs, safeTz);
      const next = new Date(Date.UTC(p.year, p.month - 1, p.day + 1));
      return zonedWallClockToEpochMs(
        { year: next.getUTCFullYear(), month: next.getUTCMonth() + 1, day: next.getUTCDate(), hour: p.hour, minute: p.minute, second: p.second },
        safeTz
      );
    }
    case "weekly": {
      const p = getLocalWallClockParts(nowMs, safeTz);
      const next = new Date(Date.UTC(p.year, p.month - 1, p.day + 7));
      return zonedWallClockToEpochMs(
        { year: next.getUTCFullYear(), month: next.getUTCMonth() + 1, day: next.getUTCDate(), hour: p.hour, minute: p.minute, second: p.second },
        safeTz
      );
    }
    case "monthly": {
      const p = getLocalWallClockParts(nowMs, safeTz);
      const nextMonth = p.month; // 1-indexed current month == 0-indexed next month
      const targetYear = p.year + Math.floor(nextMonth / 12);
      const targetMonth = (nextMonth % 12) + 1;
      const maxDay = new Date(Date.UTC(targetYear, targetMonth, 0)).getUTCDate();
      return zonedWallClockToEpochMs(
        { year: targetYear, month: targetMonth, day: Math.min(p.day, maxDay), hour: p.hour, minute: p.minute, second: p.second },
        safeTz
      );
    }
    case "custom": {
      const intervalMs = parseCustomIntervalMs(cronOrTime) ?? 3_600_000;
      return nowMs + intervalMs;
    }
    case "one_time":
    case "connectivity":
    default:
      return nowMs + 60_000;
  }
}

export function validateAutomationPayload(body: Record<string, unknown>, isPatch: boolean): string | null {
  if (body.title !== undefined && (typeof body.title !== "string" || !body.title.trim())) {
    return "Invalid title";
  }
  if (body.scheduleType !== undefined && !VALID_SCHEDULE_TYPES.has(String(body.scheduleType) as AutomationRecord["schedule_type"])) {
    return "Unsupported scheduleType";
  }
  if (body.timezone !== undefined && !isValidTimezone(String(body.timezone))) {
    return "Invalid IANA timezone";
  }
  if (body.nextRunAt !== undefined && (!Number.isFinite(Number(body.nextRunAt)) || Number(body.nextRunAt) <= 0)) {
    return "Invalid nextRunAt";
  }
  if (body.status !== undefined && !VALID_STATUSES.has(String(body.status) as "enabled" | "disabled" | "paused")) {
    return "Invalid automation status";
  }
  const effectiveType = (body.scheduleType ? String(body.scheduleType) : undefined) as AutomationRecord["schedule_type"] | undefined;
  if (effectiveType === "custom" && body.cronOrTime !== undefined && body.nextRunAt === undefined) {
    if (parseCustomIntervalMs(String(body.cronOrTime)) === null) {
      return "Unsupported custom schedule format; provide nextRunAt or interval:<N>m|h";
    }
  }
  if (!isPatch && body.cronOrTime !== undefined && effectiveType === undefined && parseCustomIntervalMs(String(body.cronOrTime)) === null) {
    // Allow HH:mm for daily/weekly/monthly/one_time, only reject invalid cronOrTime when scheduleType is custom.
  }
  return null;
}

export async function createAutomation(
  env: Env,
  uid: string,
  body: Record<string, unknown>
): Promise<{ id: string; nextRunAt: number; deduplicated: boolean }> {
  const now = Date.now();
  const idempotencyKey = String(body.idempotencyKey ?? "").slice(0, 100);
  if (env.NEXA_D1 && idempotencyKey) {
    const existing = await env.NEXA_D1.prepare(
      "SELECT id, next_run_at FROM automations WHERE uid = ? AND idempotency_key = ? AND deleted_at IS NULL LIMIT 1"
    )
      .bind(uid, idempotencyKey)
      .first<{ id: string; next_run_at: number }>();
    if (existing) {
      return { id: existing.id, nextRunAt: existing.next_run_at, deduplicated: true };
    }
  }

  const id = String(body.id ?? crypto.randomUUID()).slice(0, 80);
  const scheduleType = (VALID_SCHEDULE_TYPES.has(String(body.scheduleType) as AutomationRecord["schedule_type"])
    ? String(body.scheduleType)
    : "one_time") as AutomationRecord["schedule_type"];
  const timezone = isValidTimezone(String(body.timezone ?? "")) ? String(body.timezone) : "Asia/Kolkata";
  const cronOrTime = String(body.cronOrTime ?? "").slice(0, 64);
  const nextRunAt = computeNextAutomationRun(
    scheduleType,
    now,
    typeof body.nextRunAt === "number" ? body.nextRunAt : undefined,
    timezone,
    cronOrTime
  );

  if (env.NEXA_D1) {
    await env.NEXA_D1.prepare(
      `INSERT INTO automations (id, uid, title, prompt_or_action, schedule_type, cron_or_time, timezone, condition_json, status, next_run_at, last_run_at, retry_count, idempotency_key, created_at, updated_at, deleted_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'enabled', ?, 0, 0, ?, ?, ?, NULL)`
    )
      .bind(
        id,
        uid,
        String(body.title ?? "NEXA Automation").trim().slice(0, 140),
        String(body.promptOrAction ?? "").slice(0, 1000),
        scheduleType,
        cronOrTime,
        timezone,
        JSON.stringify(body.condition ?? {}),
        nextRunAt,
        idempotencyKey,
        now,
        now
      )
      .run();
  }
  return { id, nextRunAt, deduplicated: false };
}

export async function listAutomations(env: Env, uid: string): Promise<unknown[]> {
  if (!env.NEXA_D1) return [];
  const res = await env.NEXA_D1.prepare(
    "SELECT * FROM automations WHERE uid = ? AND deleted_at IS NULL ORDER BY updated_at DESC LIMIT 100"
  )
    .bind(uid)
    .all();
  return res.results ?? [];
}

export async function setAutomationStatus(
  env: Env,
  uid: string,
  id: string,
  status: "enabled" | "disabled" | "paused"
): Promise<boolean> {
  if (!env.NEXA_D1) return false;
  const r = await env.NEXA_D1.prepare(
    "UPDATE automations SET status = ?, updated_at = ? WHERE id = ? AND uid = ? AND deleted_at IS NULL"
  )
    .bind(status, Date.now(), id, uid)
    .run();
  return (r.meta?.changes ?? 0) > 0;
}

export async function updateAutomation(
  env: Env,
  uid: string,
  id: string,
  body: Record<string, unknown>
): Promise<{ ok: boolean; id: string; nextRunAt?: number }> {
  if (!env.NEXA_D1) return { ok: false, id };
  const existing = await env.NEXA_D1.prepare(
    "SELECT * FROM automations WHERE id = ? AND uid = ? AND deleted_at IS NULL LIMIT 1"
  )
    .bind(id, uid)
    .first<AutomationRecord>();
  if (!existing) return { ok: false, id };

  const now = Date.now();
  const title = body.title !== undefined ? String(body.title).trim().slice(0, 140) : existing.title;
  const promptOrAction =
    body.promptOrAction !== undefined ? String(body.promptOrAction).slice(0, 1000) : existing.prompt_or_action;
  const scheduleType = (
    body.scheduleType !== undefined && VALID_SCHEDULE_TYPES.has(String(body.scheduleType) as AutomationRecord["schedule_type"])
      ? String(body.scheduleType)
      : existing.schedule_type
  ) as AutomationRecord["schedule_type"];
  const cronOrTime = body.cronOrTime !== undefined ? String(body.cronOrTime).slice(0, 64) : existing.cron_or_time;
  const timezone =
    body.timezone !== undefined && isValidTimezone(String(body.timezone))
      ? String(body.timezone)
      : existing.timezone || "Asia/Kolkata";
  const conditionJson = body.condition !== undefined ? JSON.stringify(body.condition) : existing.condition_json;
  const status = (
    body.status !== undefined && VALID_STATUSES.has(String(body.status) as "enabled" | "disabled" | "paused")
      ? String(body.status)
      : existing.status
  ) as AutomationRecord["status"];

  let nextRunAt = existing.next_run_at;
  if (body.nextRunAt !== undefined) {
    nextRunAt = Number(body.nextRunAt);
  } else if (
    body.scheduleType !== undefined ||
    body.cronOrTime !== undefined ||
    body.timezone !== undefined
  ) {
    nextRunAt = computeNextAutomationRun(scheduleType, now, undefined, timezone, cronOrTime);
  }

  const r = await env.NEXA_D1.prepare(
    `UPDATE automations
     SET title = ?, prompt_or_action = ?, schedule_type = ?, cron_or_time = ?, timezone = ?, condition_json = ?, status = ?, next_run_at = ?, updated_at = ?
     WHERE id = ? AND uid = ? AND deleted_at IS NULL`
  )
    .bind(title, promptOrAction, scheduleType, cronOrTime, timezone, conditionJson, status, nextRunAt, now, id, uid)
    .run();
  return { ok: (r.meta?.changes ?? 0) > 0, id, nextRunAt };
}

export async function deleteAutomation(env: Env, uid: string, id: string): Promise<boolean> {
  if (!env.NEXA_D1) return false;
  const now = Date.now();
  const r = await env.NEXA_D1.prepare(
    "UPDATE automations SET status = 'disabled', deleted_at = ?, updated_at = ? WHERE id = ? AND uid = ? AND deleted_at IS NULL"
  )
    .bind(now, now, id, uid)
    .run();
  return (r.meta?.changes ?? 0) > 0;
}

/**
 * Re-enqueues stale outbox rows (`pending` or `failed` with remaining attempts)
 * whose initial Queue.send() failed or whose consumer has not yet claimed them.
 */
export async function reconcilePendingTasks(env: Env, nowMs = Date.now()): Promise<number> {
  if (!env.NEXA_D1 || !env.NEXA_TASK_QUEUE) return 0;
  const staleCutoff = nowMs - 60_000;
  const rows = await env.NEXA_D1.prepare(
    `SELECT id, uid, status, attempts, max_attempts, updated_at
     FROM scheduled_tasks
     WHERE status IN ('pending', 'failed') AND attempts < max_attempts AND updated_at <= ?
     ORDER BY updated_at ASC
     LIMIT 25`
  )
    .bind(staleCutoff)
    .all<{ id: string; uid: string; status: string; attempts: number; max_attempts: number; updated_at: number }>();

  let recovered = 0;
  for (const row of rows.results ?? []) {
    await env.NEXA_TASK_QUEUE.send({
      jobType: "execute_automation",
      uid: row.uid,
      resourceId: row.id,
      attempt: row.attempts + 1,
      idempotencyKey: row.id,
    });
    await env.NEXA_D1.prepare(
      "UPDATE scheduled_tasks SET updated_at = ? WHERE id = ? AND uid = ? AND status IN ('pending', 'failed')"
    )
      .bind(nowMs, row.id, row.uid)
      .run();
    recovered++;
  }
  return recovered;
}

export async function runDueAutomationsCron(env: Env, nowMs = Date.now()): Promise<number> {
  if (!env.NEXA_D1) return 0;
  const due = await env.NEXA_D1.prepare(
    "SELECT * FROM automations WHERE status = 'enabled' AND deleted_at IS NULL AND next_run_at > 0 AND next_run_at <= ? LIMIT 25"
  )
    .bind(nowMs)
    .all<AutomationRecord>();

  let dispatched = 0;
  for (const auto of due.results ?? []) {
    const idempotencyKey = `${auto.id}:${auto.next_run_at}`;
    const candidateTaskId = crypto.randomUUID();
    // The unique (uid, idempotency_key) index makes alarm retries and concurrent
    // invocations safe. Only the creator (changes === 1) or a stale recovery
    // (updated_at <= nowMs - 60_000) dispatches to Cloudflare Queue.
    const insertRes = await env.NEXA_D1.prepare(
      `INSERT OR IGNORE INTO scheduled_tasks (id, uid, automation_id, task_type, payload_json, status, scheduled_for, attempts, max_attempts, idempotency_key, created_at, updated_at)
       VALUES (?, ?, ?, 'execute_automation', ?, 'pending', ?, 0, 3, ?, ?, ?)`
    )
      .bind(
        candidateTaskId,
        auto.uid,
        auto.id,
        JSON.stringify({ title: auto.title, promptOrAction: auto.prompt_or_action }),
        nowMs,
        idempotencyKey,
        nowMs,
        nowMs
      )
      .run();

    const task = await env.NEXA_D1.prepare(
      "SELECT id, status, updated_at FROM scheduled_tasks WHERE uid = ? AND idempotency_key = ? LIMIT 1"
    )
      .bind(auto.uid, idempotencyKey)
      .first<{ id: string; status: string; updated_at: number }>();

    if (!task) {
      continue;
    }

    const createdHere = (insertRes.meta?.changes ?? 0) > 0;
    let shouldSend = createdHere;
    if (!createdHere && (task.status === "pending" || task.status === "failed") && nowMs - task.updated_at >= 60_000) {
      const recoveryClaim = await env.NEXA_D1.prepare(
        "UPDATE scheduled_tasks SET updated_at = ? WHERE id = ? AND uid = ? AND status IN ('pending', 'failed') AND updated_at = ?"
      )
        .bind(nowMs, task.id, auto.uid, task.updated_at)
        .run();
      shouldSend = (recoveryClaim.meta?.changes ?? 0) > 0;
    }

    if (env.NEXA_TASK_QUEUE && shouldSend) {
      await env.NEXA_TASK_QUEUE.send({
        jobType: "execute_automation",
        uid: auto.uid,
        resourceId: task.id,
        idempotencyKey,
      });
    }

    // Only advance the automation schedule after the durable task is persisted
    // and (when bound) enqueued; conditional WHERE prevents concurrent double-advance.
    const nextRun =
      auto.schedule_type === "one_time"
        ? 0
        : computeNextAutomationRun(
            auto.schedule_type,
            nowMs,
            undefined,
            auto.timezone || "Asia/Kolkata",
            auto.cron_or_time || ""
          );
    const nextStatus = auto.schedule_type === "one_time" ? "completed" : "enabled";
    const adv = await env.NEXA_D1.prepare(
      "UPDATE automations SET last_run_at = ?, next_run_at = ?, status = ?, updated_at = ? WHERE id = ? AND uid = ? AND status = 'enabled' AND next_run_at = ? AND deleted_at IS NULL"
    )
      .bind(nowMs, nextRun, nextStatus, nowMs, auto.id, auto.uid, auto.next_run_at)
      .run();
    if ((adv.meta?.changes ?? 0) > 0) {
      dispatched++;
    }
  }
  return dispatched;
}
