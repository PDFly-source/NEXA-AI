import { dispatchFcmForUser } from "./fcm.ts";
import { reconcilePendingTasks, runDueAutomationsCron } from "./automation.ts";
import { computeNextTriggerAt, normalizeRecurrence, normalizeReminderKind } from "./reminders.ts";
import type { Env, ReminderRecord } from "./types.ts";

export interface DoReminderEntry {
  id: string;
  uid: string;
  title: string;
  kind: "ALARM" | "REMINDER";
  triggerAt: number;
  recurrence: ReminderRecord["recurrence"];
  timezone: string;
  status: "active" | "snoozed" | "completed" | "cancelled";
  idempotencyKey: string;
  lastFiredAt: number;
  updatedAt: number;
}

const DO_KV_KEY = "nexa_do_reminders_v1";
const AUTOMATION_MODE_KEY = "nexa_global_automation_scheduler_v1";

/**
 * Canonical Cloudflare Durable Object (`REMINDER_DO`) for NEXA ONE reminders & alarms.
 *
 * - Persists per-UID reminder state in Durable Object SQLite (`ctx.storage.sql`) when available,
 *   with automatic KV storage fallback for unit-test harnesses.
 * - Uses `ctx.storage.setAlarm()` for durable, restart-safe scheduled execution.
 * - Dispatches FCM HTTP v1 notifications via `dispatchFcmForUser` on alarm fire.
 * - Supports timezone-aware recurring rescheduling (`DAILY`, `WEEKDAYS`, `WEEKLY`, `MONTHLY`),
 *   snooze, completion, cancellation, and duplicate-fire prevention.
 */
export class ReminderScheduler {
  private readonly ctx: DurableObjectState;
  private readonly env: Env;
  private schemaReady = false;

  constructor(ctx: DurableObjectState, env: Env) {
    this.ctx = ctx;
    this.env = env;
  }

  private hasSql(): boolean {
    return Boolean((this.ctx.storage as unknown as { sql?: SqlStorage }).sql);
  }

  private ensureSqlSchema(): void {
    if (this.schemaReady || !this.hasSql()) return;
    const sql = (this.ctx.storage as unknown as { sql: SqlStorage }).sql;
    sql.exec(`
      CREATE TABLE IF NOT EXISTS reminders_do (
        id TEXT PRIMARY KEY,
        uid TEXT NOT NULL,
        title TEXT NOT NULL,
        kind TEXT NOT NULL,
        trigger_at INTEGER NOT NULL,
        recurrence TEXT NOT NULL,
        timezone TEXT NOT NULL,
        status TEXT NOT NULL,
        idempotency_key TEXT NOT NULL DEFAULT '',
        last_fired_at INTEGER NOT NULL DEFAULT 0,
        updated_at INTEGER NOT NULL
      );
      CREATE INDEX IF NOT EXISTS idx_reminders_do_status_trigger ON reminders_do (status, trigger_at);
    `);
    this.schemaReady = true;
  }

  private async loadAll(): Promise<DoReminderEntry[]> {
    if (this.hasSql()) {
      this.ensureSqlSchema();
      const sql = (this.ctx.storage as unknown as { sql: SqlStorage }).sql;
      const rows = sql
        .exec(
          `SELECT id, uid, title, kind, trigger_at, recurrence, timezone, status, idempotency_key, last_fired_at, updated_at
           FROM reminders_do`
        )
        .toArray() as Array<Record<string, unknown>>;
      return rows.map((r) => ({
        id: String(r.id),
        uid: String(r.uid),
        title: String(r.title),
        kind: normalizeReminderKind(r.kind),
        triggerAt: Number(r.trigger_at),
        recurrence: normalizeRecurrence(r.recurrence),
        timezone: String(r.timezone || "Asia/Kolkata"),
        status: (String(r.status || "active") as DoReminderEntry["status"]),
        idempotencyKey: String(r.idempotency_key || ""),
        lastFiredAt: Number(r.last_fired_at || 0),
        updatedAt: Number(r.updated_at || 0),
      }));
    }
    const map = await this.ctx.storage.get<Record<string, DoReminderEntry>>(DO_KV_KEY);
    return map ? Object.values(map) : [];
  }

  private async saveEntry(entry: DoReminderEntry): Promise<void> {
    if (this.hasSql()) {
      this.ensureSqlSchema();
      const sql = (this.ctx.storage as unknown as { sql: SqlStorage }).sql;
      sql.exec(
        `INSERT INTO reminders_do (id, uid, title, kind, trigger_at, recurrence, timezone, status, idempotency_key, last_fired_at, updated_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
         ON CONFLICT(id) DO UPDATE SET
           uid = excluded.uid,
           title = excluded.title,
           kind = excluded.kind,
           trigger_at = excluded.trigger_at,
           recurrence = excluded.recurrence,
           timezone = excluded.timezone,
           status = excluded.status,
           idempotency_key = excluded.idempotency_key,
           last_fired_at = excluded.last_fired_at,
           updated_at = excluded.updated_at`,
        entry.id,
        entry.uid,
        entry.title,
        entry.kind,
        entry.triggerAt,
        entry.recurrence,
        entry.timezone,
        entry.status,
        entry.idempotencyKey,
        entry.lastFiredAt,
        entry.updatedAt
      );
      return;
    }
    const map = (await this.ctx.storage.get<Record<string, DoReminderEntry>>(DO_KV_KEY)) ?? {};
    map[entry.id] = entry;
    await this.ctx.storage.put(DO_KV_KEY, map);
  }

  private async syncNextAlarm(): Promise<number | null> {
    const entries = await this.loadAll();
    const pending = entries
      .filter((e) => (e.status === "active" || e.status === "snoozed") && Number.isFinite(e.triggerAt))
      .sort((a, b) => a.triggerAt - b.triggerAt);
    if (pending.length === 0) {
      await this.ctx.storage.deleteAlarm();
      return null;
    }
    const nextAt = pending[0].triggerAt;
    await this.ctx.storage.setAlarm(nextAt);
    return nextAt;
  }

  async scheduleReminder(input: {
    id: string;
    uid: string;
    title: string;
    kind: "ALARM" | "REMINDER";
    triggerAt: number;
    recurrence: ReminderRecord["recurrence"];
    timezone: string;
    idempotencyKey?: string;
  }): Promise<{ ok: boolean; id: string; triggerAt: number; nextAlarmAt: number | null; deduplicated: boolean }> {
    const now = Date.now();
    const idem = String(input.idempotencyKey ?? "").slice(0, 100);
    const all = await this.loadAll();
    if (idem) {
      const existing = all.find(
        (e) => e.uid === input.uid && e.idempotencyKey === idem && e.status !== "cancelled"
      );
      if (existing) {
        const nextAlarmAt = await this.syncNextAlarm();
        return { ok: true, id: existing.id, triggerAt: existing.triggerAt, nextAlarmAt, deduplicated: true };
      }
    }

    const prev = all.find((e) => e.id === input.id);
    const entry: DoReminderEntry = {
      id: input.id,
      uid: input.uid,
      title: input.title,
      kind: normalizeReminderKind(input.kind),
      triggerAt: input.triggerAt,
      recurrence: normalizeRecurrence(input.recurrence),
      timezone: input.timezone || "Asia/Kolkata",
      status: "active",
      idempotencyKey: idem,
      lastFiredAt: prev?.lastFiredAt ?? 0,
      updatedAt: now,
    };
    await this.saveEntry(entry);
    const nextAlarmAt = await this.syncNextAlarm();
    return { ok: true, id: entry.id, triggerAt: entry.triggerAt, nextAlarmAt, deduplicated: false };
  }

  async cancelById(uid: string, id: string): Promise<{ ok: boolean; nextAlarmAt: number | null }> {
    const all = await this.loadAll();
    const target = all.find((e) => e.id === id && e.uid === uid && e.status !== "cancelled");
    if (!target) {
      const nextAlarmAt = await this.syncNextAlarm();
      return { ok: false, nextAlarmAt };
    }
    target.status = "cancelled";
    target.updatedAt = Date.now();
    await this.saveEntry(target);
    const nextAlarmAt = await this.syncNextAlarm();
    return { ok: true, nextAlarmAt };
  }

  async snoozeById(uid: string, id: string, snoozeUntil: number): Promise<{ ok: boolean; nextAlarmAt: number | null }> {
    const all = await this.loadAll();
    const target = all.find((e) => e.id === id && e.uid === uid && e.status !== "cancelled");
    if (!target) {
      const nextAlarmAt = await this.syncNextAlarm();
      return { ok: false, nextAlarmAt };
    }
    target.status = "snoozed";
    target.triggerAt = snoozeUntil;
    target.updatedAt = Date.now();
    await this.saveEntry(target);
    const nextAlarmAt = await this.syncNextAlarm();
    return { ok: true, nextAlarmAt };
  }

  async completeById(uid: string, id: string): Promise<{ ok: boolean; nextAlarmAt: number | null }> {
    const all = await this.loadAll();
    const target = all.find((e) => e.id === id && e.uid === uid && e.status !== "cancelled");
    if (!target) {
      const nextAlarmAt = await this.syncNextAlarm();
      return { ok: false, nextAlarmAt };
    }
    target.status = "completed";
    target.updatedAt = Date.now();
    await this.saveEntry(target);
    const nextAlarmAt = await this.syncNextAlarm();
    return { ok: true, nextAlarmAt };
  }

  async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);
    const path = url.pathname;

    if ((path === "/automation/reschedule" || path === "/automation/bootstrap") && request.method === "POST") {
      await this.ctx.storage.put(AUTOMATION_MODE_KEY, true);
      const body = (await request.json().catch(() => ({}))) as { reconcileOutbox?: boolean };
      const now = Date.now();
      let recoveredTasks = 0;
      if (path === "/automation/bootstrap" || body.reconcileOutbox) {
        recoveredTasks = await reconcilePendingTasks(this.env, now);
      }
      const next = await this.nextAutomationRunAt();
      const pendingOutbox = await this.hasPendingOutboxTasks();
      const candidate =
        next !== null
          ? Math.max(now + 1000, next)
          : pendingOutbox
            ? now + 60_000
            : null;
      const currentAlarm = await this.ctx.storage.getAlarm();
      let alarmUpdated = false;
      if (candidate === null) {
        if (currentAlarm !== null) {
          await this.ctx.storage.deleteAlarm();
          alarmUpdated = true;
        }
      } else if (currentAlarm === null || Math.abs(currentAlarm - candidate) > 1500) {
        await this.ctx.storage.setAlarm(candidate);
        alarmUpdated = true;
      }
      return new Response(
        JSON.stringify({
          ok: true,
          nextAlarmAt: candidate,
          alarmUpdated,
          recoveredTasks,
        }),
        {
          status: 200,
          headers: { "Content-Type": "application/json; charset=utf-8" },
        }
      );
    }

    if (path === "/state" && request.method === "GET") {
      const items = await this.loadAll();
      const currentAlarm = await this.ctx.storage.getAlarm();
      return new Response(JSON.stringify({ ok: true, items, nextAlarmAt: currentAlarm }), {
        status: 200,
        headers: { "Content-Type": "application/json; charset=utf-8" },
      });
    }

    const body = (await request.json().catch(() => ({}))) as Record<string, unknown>;

    if (path === "/schedule" && request.method === "POST") {
      const res = await this.scheduleReminder({
        id: String(body.id ?? ""),
        uid: String(body.uid ?? ""),
        title: String(body.title ?? "Reminder"),
        kind: normalizeReminderKind(body.kind),
        triggerAt: Number(body.triggerAt ?? Date.now() + 60_000),
        recurrence: normalizeRecurrence(body.recurrence),
        timezone: String(body.timezone ?? "Asia/Kolkata"),
        idempotencyKey: body.idempotencyKey ? String(body.idempotencyKey) : "",
      });
      return new Response(JSON.stringify(res), {
        status: 200,
        headers: { "Content-Type": "application/json; charset=utf-8" },
      });
    }

    if (path === "/cancel" && request.method === "POST") {
      const res = await this.cancelById(String(body.uid ?? ""), String(body.id ?? ""));
      return new Response(JSON.stringify(res), {
        status: 200,
        headers: { "Content-Type": "application/json; charset=utf-8" },
      });
    }

    if (path === "/snooze" && request.method === "POST") {
      const res = await this.snoozeById(
        String(body.uid ?? ""),
        String(body.id ?? ""),
        Number(body.snoozeUntil ?? Date.now() + 600_000)
      );
      return new Response(JSON.stringify(res), {
        status: 200,
        headers: { "Content-Type": "application/json; charset=utf-8" },
      });
    }

    if (path === "/complete" && request.method === "POST") {
      const res = await this.completeById(String(body.uid ?? ""), String(body.id ?? ""));
      return new Response(JSON.stringify(res), {
        status: 200,
        headers: { "Content-Type": "application/json; charset=utf-8" },
      });
    }

    return new Response(JSON.stringify({ error: "Not found" }), {
      status: 404,
      headers: { "Content-Type": "application/json; charset=utf-8" },
    });
  }

  private async nextAutomationRunAt(): Promise<number | null> {
    if (!this.env.NEXA_D1) return null;
    const row = await this.env.NEXA_D1.prepare(
      "SELECT MIN(next_run_at) AS next_run_at FROM automations WHERE status = 'enabled' AND deleted_at IS NULL AND next_run_at > 0"
    ).first<{ next_run_at: number | null }>();
    return row?.next_run_at && Number.isFinite(Number(row.next_run_at)) ? Number(row.next_run_at) : null;
  }

  private async hasPendingOutboxTasks(): Promise<boolean> {
    if (!this.env.NEXA_D1) return false;
    const row = await this.env.NEXA_D1.prepare(
      "SELECT id FROM scheduled_tasks WHERE status IN ('pending', 'failed') AND attempts < max_attempts LIMIT 1"
    ).first<{ id: string }>();
    return Boolean(row?.id);
  }

  async alarm(nowMs = Date.now(), fetchFn?: typeof fetch): Promise<{ fired: number; rescheduled: number }> {
    if (await this.ctx.storage.get<boolean>(AUTOMATION_MODE_KEY)) {
      let dispatched = 0;
      let next: number | null = null;
      let pendingOutbox = false;
      try {
        dispatched = await runDueAutomationsCron(this.env, nowMs);
        await reconcilePendingTasks(this.env, nowMs);
      } finally {
        // Always restore the durable wake-up after transient D1/Queue failures.
        // If D1 itself fails during next-run lookup, schedule a bounded 60s retry
        // so wake-up is never permanently lost and never enters a tight loop.
        try {
          next = await this.nextAutomationRunAt();
          pendingOutbox = await this.hasPendingOutboxTasks();
          const target =
            next !== null
              ? Math.max(nowMs + 60_000, next)
              : pendingOutbox
                ? nowMs + 60_000
                : null;
          if (target === null) await this.ctx.storage.deleteAlarm();
          else await this.ctx.storage.setAlarm(target);
        } catch {
          await this.ctx.storage.setAlarm(nowMs + 60_000);
        }
      }
      return { fired: dispatched, rescheduled: next !== null || pendingOutbox ? 1 : 0 };
    }
    const entries = await this.loadAll();
    const due = entries.filter(
      (e) => (e.status === "active" || e.status === "snoozed") && e.triggerAt <= nowMs
    );

    let fired = 0;
    let rescheduled = 0;

    for (const item of due) {
      // Duplicate-fire prevention for the same scheduled trigger timestamp
      if (item.lastFiredAt >= item.triggerAt) {
        continue;
      }

      const category = item.kind === "ALARM" ? "ALARMS" : "REMINDERS";
      await dispatchFcmForUser(this.env, {
        uid: item.uid,
        category,
        title: item.kind === "ALARM" ? `Alarm: ${item.title}` : `Reminder: ${item.title}`,
        body: `Scheduled for ${item.timezone}`,
        data: {
          reminderId: item.id,
          kind: item.kind,
          triggerAt: String(item.triggerAt),
          recurrence: item.recurrence,
          timezone: item.timezone,
        },
        idempotencyKey: `do_fire:${item.id}:${item.triggerAt}`,
        fetchFn,
      });

      fired++;
      item.lastFiredAt = nowMs;
      item.updatedAt = nowMs;

      const nextAt =
        item.recurrence !== "NONE"
          ? computeNextTriggerAt(item.triggerAt, item.recurrence, item.timezone, nowMs)
          : null;

      if (nextAt && nextAt > nowMs) {
        item.triggerAt = nextAt;
        item.status = "active";
        rescheduled++;
        if (this.env.NEXA_D1) {
          await this.env.NEXA_D1.prepare(
            "UPDATE reminders SET trigger_at = ?, status = 'active', updated_at = ? WHERE id = ? AND uid = ?"
          )
            .bind(nextAt, nowMs, item.id, item.uid)
            .run();
        }
      } else {
        item.status = "completed";
        if (this.env.NEXA_D1) {
          await this.env.NEXA_D1.prepare(
            "UPDATE reminders SET status = 'completed', updated_at = ? WHERE id = ? AND uid = ?"
          )
            .bind(nowMs, item.id, item.uid)
            .run();
        }
      }

      await this.saveEntry(item);
    }

    await this.syncNextAlarm();
    return { fired, rescheduled };
  }
}
