import type { AutomationRecord, Env } from "./types.ts";

export function computeNextAutomationRun(
  scheduleType: AutomationRecord["schedule_type"],
  nowMs = Date.now(),
  explicitNextRunAt?: number
): number {
  if (explicitNextRunAt && explicitNextRunAt > nowMs) return explicitNextRunAt;
  switch (scheduleType) {
    case "daily":
      return nowMs + 24 * 3_600_000;
    case "weekly":
      return nowMs + 7 * 24 * 3_600_000;
    case "monthly":
      return nowMs + 30 * 24 * 3_600_000;
    case "custom":
      return nowMs + 3_600_000;
    case "one_time":
    case "connectivity":
    default:
      return nowMs + 60_000;
  }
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
  const scheduleType = (["one_time", "daily", "weekly", "monthly", "custom", "connectivity"].includes(
    String(body.scheduleType)
  )
    ? String(body.scheduleType)
    : "one_time") as AutomationRecord["schedule_type"];
  const nextRunAt = computeNextAutomationRun(
    scheduleType,
    now,
    typeof body.nextRunAt === "number" ? body.nextRunAt : undefined
  );

  if (env.NEXA_D1) {
    await env.NEXA_D1.prepare(
      `INSERT INTO automations (id, uid, title, prompt_or_action, schedule_type, cron_or_time, timezone, condition_json, status, next_run_at, last_run_at, retry_count, idempotency_key, created_at, updated_at, deleted_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'enabled', ?, 0, 0, ?, ?, ?, NULL)`
    )
      .bind(
        id,
        uid,
        String(body.title ?? "NEXA Automation").slice(0, 140),
        String(body.promptOrAction ?? "").slice(0, 1000),
        scheduleType,
        String(body.cronOrTime ?? "").slice(0, 64),
        String(body.timezone ?? "Asia/Kolkata").slice(0, 64),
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
    // The unique (uid, idempotency_key) index makes alarm retries safe. If a
    // prior alarm inserted the outbox row but failed before Queue.send(), reuse it.
    await env.NEXA_D1.prepare(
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
      "SELECT id, status FROM scheduled_tasks WHERE uid = ? AND idempotency_key = ? LIMIT 1"
    )
      .bind(auto.uid, idempotencyKey)
      .first<{ id: string; status: string }>();

    if (env.NEXA_TASK_QUEUE && task && (task.status === "pending" || task.status === "failed")) {
      await env.NEXA_TASK_QUEUE.send({
        jobType: "execute_automation",
        uid: auto.uid,
        resourceId: task.id,
      });
    }

    const nextRun =
      auto.schedule_type === "one_time"
        ? 0
        : computeNextAutomationRun(auto.schedule_type, nowMs);
    const nextStatus = auto.schedule_type === "one_time" ? "completed" : "enabled";
    await env.NEXA_D1.prepare(
      "UPDATE automations SET last_run_at = ?, next_run_at = ?, status = ?, updated_at = ? WHERE id = ? AND uid = ?"
    )
      .bind(nowMs, nextRun, nextStatus, nowMs, auto.id, auto.uid)
      .run();
    dispatched++;
  }
  return dispatched;
}
