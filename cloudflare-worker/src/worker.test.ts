import test from "node:test";
import assert from "node:assert/strict";
import { verifyFirebaseIdTokenWithKeys } from "./auth.ts";
import { computeNextAutomationRun, createAutomation, runDueAutomationsCron, setAutomationStatus } from "./automation.ts";
import { deactivateDevice, listUserDevices, registerDevice } from "./devices.ts";
import { buildFcmV1Payload, dispatchFcmForUser, isCategoryAllowedByPrefs } from "./fcm.ts";
import { cancelReminder, completeReminder, computeNextTriggerAt, createOrUpdateReminder, snoozeReminder } from "./reminders.ts";
import { ReminderScheduler } from "./reminder_do.ts";
import worker from "./index.ts";
import type { Env } from "./types.ts";

// Lightweight in-memory D1 mock to verify UID scoping, idempotency, retries & invalid token cleanup
function createMockD1(seedTables?: Partial<Record<string, Record<string, unknown>[]>>): D1Database & {
  _tables: Record<string, Record<string, unknown>[]>;
} {
  const tables: Record<string, Record<string, unknown>[]> = {
    devices: seedTables?.devices ? [...seedTables.devices] : [],
    device_tokens: seedTables?.device_tokens ? [...seedTables.device_tokens] : [],
    automations: seedTables?.automations ? [...seedTables.automations] : [],
    scheduled_tasks: seedTables?.scheduled_tasks ? [...seedTables.scheduled_tasks] : [],
    reminders: seedTables?.reminders ? [...seedTables.reminders] : [],
    notification_jobs: seedTables?.notification_jobs ? [...seedTables.notification_jobs] : [],
    fcm_delivery_claims: seedTables?.fcm_delivery_claims ? [...seedTables.fcm_delivery_claims] : [],
    notification_history: seedTables?.notification_history ? [...seedTables.notification_history] : [],
    task_execution_logs: seedTables?.task_execution_logs ? [...seedTables.task_execution_logs] : [],
  };
  const prepare = (sql: string) => {
    let args: unknown[] = [];
    const normSql = sql.replace(/\s+/g, " ").trim();
    const stmt = {
      bind: (...params: unknown[]) => {
        args = params;
        return stmt;
      },
      first: async <T = unknown>(): Promise<T | null> => {
        const res = await stmt.all<T>();
        return res.results?.[0] ?? null;
      },
      all: async <T = unknown>() => {
        if (normSql.includes("FROM fcm_delivery_claims WHERE uid = ? AND device_id = ? AND idempotency_key = ?")) {
          return { results: tables.fcm_delivery_claims
            .filter((c) => c.uid === args[0] && c.device_id === args[1] && c.idempotency_key === args[2])
            .map((c) => ({ status: c.status })) as T[] };
        }
        if (normSql.includes("FROM device_tokens WHERE uid = ? AND is_valid = 1")) {
          return { results: tables.device_tokens.filter((r) => r.uid === args[0] && r.is_valid === 1) as T[] };
        }
        if (normSql.includes("FROM devices WHERE uid = ?")) {
          return { results: tables.devices.filter((r) => r.uid === args[0] && r.deleted_at == null) as T[] };
        }
        if (normSql.includes("SELECT MIN(next_run_at) AS next_run_at FROM automations")) {
          const active = tables.automations
            .filter((r) => r.status === "enabled" && r.deleted_at == null && Number(r.next_run_at) > 0)
            .map((r) => Number(r.next_run_at));
          const minVal = active.length > 0 ? Math.min(...active) : null;
          return { results: [{ next_run_at: minVal }] as T[] };
        }
        if (normSql.includes("FROM automations WHERE uid = ? AND idempotency_key = ?")) {
          return { results: tables.automations.filter((r) => r.uid === args[0] && r.idempotency_key === args[1] && r.deleted_at == null) as T[] };
        }
        if (normSql.includes("FROM automations WHERE id = ? AND uid = ? AND deleted_at IS NULL")) {
          return { results: tables.automations.filter((r) => r.id === args[0] && r.uid === args[1] && r.deleted_at == null) as T[] };
        }
        if (normSql.includes("FROM automations WHERE uid = ? AND deleted_at IS NULL")) {
          return { results: tables.automations.filter((r) => r.uid === args[0] && r.deleted_at == null) as T[] };
        }
        if (normSql.includes("FROM automations WHERE status = 'enabled'")) {
          return {
            results: tables.automations
              .filter(
                (r) => r.status === "enabled" && r.deleted_at == null && Number(r.next_run_at) > 0 && Number(r.next_run_at) <= Number(args[0])
              )
              .map((r) => ({ ...r })) as T[],
          };
        }
        if (normSql.includes("FROM scheduled_tasks WHERE uid = ? AND idempotency_key = ?")) {
          return {
            results: tables.scheduled_tasks.filter(
              (r) => r.uid === args[0] && r.idempotency_key === args[1]
            ) as T[],
          };
        }
        if (normSql.includes("FROM scheduled_tasks WHERE status IN ('pending', 'failed') AND attempts < max_attempts AND updated_at <= ?")) {
          const cutoff = Number(args[0]);
          return {
            results: tables.scheduled_tasks.filter(
              (r) => (r.status === "pending" || r.status === "failed") && Number(r.attempts) < Number(r.max_attempts) && Number(r.updated_at) <= cutoff
            ) as T[],
          };
        }
        if (normSql.includes("FROM scheduled_tasks WHERE status IN ('pending', 'failed') AND attempts < max_attempts LIMIT 1")) {
          const found = tables.scheduled_tasks.find(
            (r) => (r.status === "pending" || r.status === "failed") && Number(r.attempts) < Number(r.max_attempts)
          );
          return { results: (found ? [{ id: found.id }] : []) as T[] };
        }
        if (normSql.includes("SELECT payload_json FROM scheduled_tasks WHERE id = ? AND uid = ?")) {
          return { results: tables.scheduled_tasks.filter((r) => r.id === args[0] && r.uid === args[1]) as T[] };
        }
        if (normSql.includes("SELECT attempts, max_attempts FROM scheduled_tasks WHERE id = ? AND uid = ?")) {
          return { results: tables.scheduled_tasks.filter((r) => r.id === args[0] && r.uid === args[1]) as T[] };
        }
        if (normSql.includes("FROM notification_jobs WHERE uid = ? AND device_id = ? AND idempotency_key = ? AND status = 'accepted'")) {
          return {
            results: tables.notification_jobs.filter(
              (r) => r.uid === args[0] && r.device_id === args[1] && r.idempotency_key === args[2] && r.status === "accepted"
            ) as T[],
          };
        }
        if (normSql.includes("FROM reminders WHERE uid = ? AND idempotency_key = ?")) {
          return { results: tables.reminders.filter((r) => r.uid === args[0] && r.idempotency_key === args[1]) as T[] };
        }
        return { results: [] as T[] };
      },
      run: async () => {
        if (normSql.startsWith("INSERT INTO devices")) {
          const [id, uid, model, androidVer, appVer, tz, lastActive, created, updated] = args;
          const idx = tables.devices.findIndex((d) => d.id === id);
          const row = { id, uid, device_model: model, android_version: androidVer, app_version: appVer, timezone: tz, status: "active", last_active_at: lastActive, created_at: created, updated_at: updated, deleted_at: null };
          if (idx >= 0) tables.devices[idx] = row; else tables.devices.push(row);
          return { meta: { changes: 1 } };
        }
        if (normSql.startsWith("INSERT INTO device_tokens")) {
          const [id, uid, device_id, fcm_token, token_updated_at, created_at, updated_at] = args;
          tables.device_tokens.push({ id, uid, device_id, fcm_token, preferences_json: "{}", is_valid: 1, token_updated_at, created_at, updated_at });
          return { meta: { changes: 1 } };
        }
        if (normSql.startsWith("UPDATE devices SET status = 'logged_out'")) {
          const [updated, id, uid] = args;
          let changes = 0;
          tables.devices.forEach((d) => { if (d.id === id && d.uid === uid) { d.status = "logged_out"; d.updated_at = updated; changes++; } });
          return { meta: { changes } };
        }
        if (normSql.startsWith("UPDATE device_tokens SET is_valid = 0") && normSql.includes("WHERE id = ? AND uid = ?")) {
          const [updated, id, uid] = args;
          let changes = 0;
          tables.device_tokens.forEach((t) => { if (t.id === id && t.uid === uid) { t.is_valid = 0; t.updated_at = updated; changes++; } });
          return { meta: { changes } };
        }
        if (normSql.startsWith("INSERT INTO automations")) {
          const [id, uid, title, prompt_or_action, schedule_type, cron_or_time, timezone, condition_json, next_run_at, idempotency_key, created_at, updated_at] = args;
          tables.automations.push({ id, uid, title, prompt_or_action, schedule_type, cron_or_time, timezone, condition_json, status: "enabled", next_run_at, last_run_at: 0, retry_count: 0, idempotency_key, created_at, updated_at, deleted_at: null });
          return { meta: { changes: 1 } };
        }
        if (normSql.startsWith("UPDATE automations SET status = ?, updated_at = ?")) {
          const [status, updated, id, uid] = args;
          let changes = 0;
          tables.automations.forEach((a) => { if (a.id === id && a.uid === uid && a.deleted_at == null) { a.status = status; a.updated_at = updated; changes++; } });
          return { meta: { changes } };
        }
        if (normSql.startsWith("UPDATE automations SET status = 'disabled', deleted_at = ?")) {
          const [deletedAt, updated, id, uid] = args;
          let changes = 0;
          tables.automations.forEach((a) => { if (a.id === id && a.uid === uid && a.deleted_at == null) { a.status = "disabled"; a.deleted_at = deletedAt; a.updated_at = updated; changes++; } });
          return { meta: { changes } };
        }
        if (normSql.startsWith("UPDATE automations SET title = ?, prompt_or_action = ?")) {
          const [title, promptOrAction, scheduleType, cronOrTime, timezone, conditionJson, status, nextRunAt, updated, id, uid] = args;
          let changes = 0;
          tables.automations.forEach((a) => {
            if (a.id === id && a.uid === uid && a.deleted_at == null) {
              a.title = title;
              a.prompt_or_action = promptOrAction;
              a.schedule_type = scheduleType;
              a.cron_or_time = cronOrTime;
              a.timezone = timezone;
              a.condition_json = conditionJson;
              a.status = status;
              a.next_run_at = nextRunAt;
              a.updated_at = updated;
              changes++;
            }
          });
          return { meta: { changes } };
        }
        if (normSql.startsWith("UPDATE automations SET last_run_at = ?, next_run_at = ?, status = ?, updated_at = ? WHERE id = ? AND uid = ? AND status = 'enabled' AND next_run_at = ?")) {
          const [lastRunAt, nextRunAt, status, updated, id, uid, expectedNextRunAt] = args;
          let changes = 0;
          tables.automations.forEach((a) => {
            if (a.id === id && a.uid === uid && a.status === "enabled" && a.deleted_at == null && Number(a.next_run_at) === Number(expectedNextRunAt)) {
              a.last_run_at = lastRunAt;
              a.next_run_at = nextRunAt;
              a.status = status;
              a.updated_at = updated;
              changes++;
            }
          });
          return { meta: { changes } };
        }
        if (normSql.startsWith("INSERT OR IGNORE INTO scheduled_tasks")) {
          const [id, uid, automation_id, payload_json, scheduled_for, idempotency_key, created_at, updated_at] = args;
          const dup =
            (idempotency_key && tables.scheduled_tasks.some((t) => t.uid === uid && t.idempotency_key === idempotency_key)) ||
            tables.scheduled_tasks.some((t) => t.id === id);
          if (dup) return { meta: { changes: 0 } };
          tables.scheduled_tasks.push({
            id,
            uid,
            automation_id,
            task_type: "execute_automation",
            payload_json,
            status: "pending",
            scheduled_for,
            attempts: 0,
            max_attempts: 3,
            last_error: "",
            idempotency_key,
            created_at,
            updated_at,
          });
          return { meta: { changes: 1 } };
        }
        if (normSql.startsWith("INSERT INTO scheduled_tasks")) {
          tables.scheduled_tasks.push({
            id: args[0],
            uid: args[1],
            automation_id: args[2],
            status: "pending",
            attempts: 0,
            max_attempts: 3,
            last_error: "",
            idempotency_key: "",
            created_at: Date.now(),
            updated_at: Date.now(),
          });
          return { meta: { changes: 1 } };
        }
        if (normSql.startsWith("UPDATE scheduled_tasks SET status = 'running', attempts = attempts + 1")) {
          const [now, id, uid, leaseCutoff] = args;
          let changes = 0;
          tables.scheduled_tasks.forEach((t) => {
            if (
              t.id === id &&
              t.uid === uid &&
              Number(t.attempts) < Number(t.max_attempts) &&
              (t.status === "pending" || t.status === "failed" || (t.status === "running" && Number(t.updated_at) < Number(leaseCutoff)))
            ) {
              t.status = "running";
              t.attempts = Number(t.attempts) + 1;
              t.updated_at = now;
              changes++;
            }
          });
          return { meta: { changes } };
        }
        if (normSql.startsWith("UPDATE scheduled_tasks SET status = 'dead_letter', last_error = 'Max attempts exhausted after lease expiry'")) {
          const [now, id, uid, leaseCutoff] = args;
          let changes = 0;
          tables.scheduled_tasks.forEach((t) => {
            if (t.id === id && t.uid === uid && t.status === "running" && Number(t.attempts) >= Number(t.max_attempts) && Number(t.updated_at) < Number(leaseCutoff)) {
              t.status = "dead_letter";
              t.last_error = "Max attempts exhausted after lease expiry";
              t.updated_at = now;
              changes++;
            }
          });
          return { meta: { changes } };
        }
        if (normSql.startsWith("UPDATE scheduled_tasks SET status = 'succeeded'")) {
          const hasErrParam = normSql.includes("last_error = ?");
          const lastError = hasErrParam ? String(args[0] ?? "") : "";
          const now = hasErrParam ? args[1] : args[0];
          const id = hasErrParam ? args[2] : args[1];
          const uid = hasErrParam ? args[3] : args[2];
          let changes = 0;
          tables.scheduled_tasks.forEach((t) => {
            if (t.id === id && t.uid === uid && t.status === "running") {
              t.status = "succeeded";
              t.last_error = lastError;
              t.updated_at = now;
              changes++;
            }
          });
          return { meta: { changes } };
        }
        if (normSql.startsWith("UPDATE scheduled_tasks SET status = ?, last_error = ?")) {
          const [status, lastError, now, id, uid] = args;
          let changes = 0;
          tables.scheduled_tasks.forEach((t) => {
            if (t.id === id && t.uid === uid && t.status === "running") {
              t.status = status;
              t.last_error = lastError;
              t.updated_at = now;
              changes++;
            }
          });
          return { meta: { changes } };
        }
        if (normSql.startsWith("UPDATE scheduled_tasks SET updated_at = ? WHERE id = ? AND uid = ?")) {
          const [now, id, uid, expectedUpdatedAt] = args;
          const checkExpected = normSql.includes("AND updated_at = ?");
          let changes = 0;
          tables.scheduled_tasks.forEach((t) => {
            if (
              t.id === id &&
              t.uid === uid &&
              (t.status === "pending" || t.status === "failed") &&
              (!checkExpected || Number(t.updated_at) === Number(expectedUpdatedAt))
            ) {
              t.updated_at = now;
              changes++;
            }
          });
          return { meta: { changes } };
        }
        if (normSql.startsWith("INSERT INTO task_execution_logs")) {
          const hasMsgParam = !normSql.includes("'Executed cleanly'");
          const id = args[0];
          const uid = args[1];
          const task_id = args[2];
          const message = hasMsgParam ? String(args[3] ?? "") : "Executed cleanly";
          const duration_ms = hasMsgParam ? args[4] : args[3];
          const created_at = hasMsgParam ? args[5] : args[4];
          tables.task_execution_logs.push({ id, uid, task_id, status: "succeeded", message, duration_ms, created_at });
          return { meta: { changes: 1 } };
        }
        if (normSql.startsWith("INSERT INTO reminders")) {
          const [id, uid, title, kind, trigger_at, recurrence, timezone, idempotency_key, created_at, updated_at] = args;
          tables.reminders.push({ id, uid, title, kind, trigger_at, recurrence, timezone, status: "active", snooze_until: 0, idempotency_key, created_at, updated_at, deleted_at: null });
          return { meta: { changes: 1 } };
        }
        if (normSql.startsWith("UPDATE reminders SET status = 'snoozed'")) {
          const [snoozeUntil, triggerAt, updated, id, uid] = args;
          let changes = 0;
          tables.reminders.forEach((r) => { if (r.id === id && r.uid === uid) { r.status = "snoozed"; r.snooze_until = snoozeUntil; r.trigger_at = triggerAt; r.updated_at = updated; changes++; } });
          return { meta: { changes } };
        }
        if (normSql.startsWith("UPDATE reminders SET status = 'completed'")) {
          const [updated, id, uid] = args;
          let changes = 0;
          tables.reminders.forEach((r) => { if (r.id === id && r.uid === uid) { r.status = "completed"; r.updated_at = updated; changes++; } });
          return { meta: { changes } };
        }
        if (normSql.startsWith("UPDATE reminders SET status = 'cancelled'")) {
          const [deletedAt, updated, id, uid] = args;
          let changes = 0;
          tables.reminders.forEach((r) => { if (r.id === id && r.uid === uid && r.deleted_at === null) { r.status = "cancelled"; r.deleted_at = deletedAt; r.updated_at = updated; changes++; } });
          return { meta: { changes } };
        }
        if (normSql.startsWith("INSERT OR IGNORE INTO fcm_delivery_claims")) {
          const [id, uid, device_id, idempotency_key, created_at, updated_at] = args;
          const exists = tables.fcm_delivery_claims.some((c) => c.uid === uid && c.device_id === device_id && c.idempotency_key === idempotency_key);
          if (exists) return { meta: { changes: 0 } };
          tables.fcm_delivery_claims.push({ id, uid, device_id, idempotency_key, status: "sending", attempts: 1, last_error: "", created_at, updated_at });
          return { meta: { changes: 1 } };
        }
        if (normSql.startsWith("UPDATE fcm_delivery_claims SET status = 'uncertain'") && normSql.includes("AND updated_at <= ?")) {
          const [updated, uid, device_id, idempotency_key, cutoff] = args;
          let changes = 0;
          tables.fcm_delivery_claims.forEach((c) => {
            if (c.uid === uid && c.device_id === device_id && c.idempotency_key === idempotency_key && c.status === "sending" && Number(c.updated_at) <= Number(cutoff)) {
              c.status = "uncertain"; c.last_error = "Stale sending claim; external outcome unknown"; c.updated_at = updated; changes++;
            }
          });
          return { meta: { changes } };
        }
        if (normSql.startsWith("UPDATE fcm_delivery_claims SET status = 'sending'")) {
          const [updated, uid, device_id, idempotency_key] = args;
          let changes = 0;
          tables.fcm_delivery_claims.forEach((c) => {
            if (c.uid === uid && c.device_id === device_id && c.idempotency_key === idempotency_key && c.status === "failed") {
              c.status = "sending"; c.attempts = Number(c.attempts) + 1; c.last_error = ""; c.updated_at = updated; changes++;
            }
          });
          return { meta: { changes } };
        }
        if (normSql.startsWith("UPDATE fcm_delivery_claims SET status =")) {
          const literal = normSql.match(/SET status = '(accepted|failed|uncertain)'/);
          const [first, second, third, fourth, fifth, sixth] = args;
          const status = literal?.[1] ?? String(first);
          const lastError = literal ? (status === "accepted" ? "" : String(first ?? "")) : String(second ?? "");
          const updated = literal ? (status === "accepted" ? first : second) : third;
          const uid = literal ? (status === "accepted" ? second : third) : fourth;
          const deviceId = literal ? (status === "accepted" ? third : fourth) : fifth;
          const idempotencyKey = literal ? (status === "accepted" ? fourth : fifth) : sixth;
          let changes = 0;
          tables.fcm_delivery_claims.forEach((c) => {
            if (c.uid === uid && c.device_id === deviceId && c.idempotency_key === idempotencyKey && c.status === "sending") {
              c.status = status; c.last_error = lastError; c.updated_at = updated; changes++;
            }
          });
          return { meta: { changes } };
        }
        if (normSql.startsWith("INSERT INTO notification_jobs")) {
          const accepted = normSql.includes("'accepted'");
          const idempotency_key = accepted ? args[7] : args[8];
          tables.notification_jobs.push({
            id: args[0],
            uid: args[1],
            device_id: args[2],
            status: accepted ? "accepted" : "failed",
            idempotency_key,
          });
          return { meta: { changes: 1 } };
        }
        if (normSql.startsWith("INSERT INTO notification_history")) {
          const delivery_state = normSql.includes("'accepted'")
            ? "accepted"
            : normSql.includes("'uncertain'")
              ? "uncertain"
              : normSql.includes("'failed'")
                ? "failed"
                : String(args[7]);
          tables.notification_history.push({ id: args[0], uid: args[1], device_id: args[2], delivery_state });
          return { meta: { changes: 1 } };
        }
        return { meta: { changes: 0 } };
      },
    };
    return stmt;
  };
  return { prepare, _tables: tables } as unknown as D1Database & { _tables: Record<string, Record<string, unknown>[]> };
}

test("verifyFirebaseIdTokenWithKeys rejects malformed, expired, and cross-project tokens", async () => {
  const kp = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"]
  );
  const pubJwk = (await crypto.subtle.exportKey("jwk", kp.publicKey)) as JsonWebKey & { kid?: string };
  pubJwk.kid = "test-kid-1";
  const b64u = (obj: unknown) => Buffer.from(JSON.stringify(obj)).toString("base64url");
  const signJwt = async (payload: Record<string, unknown>) => {
    const input = `${b64u({ alg: "RS256", kid: "test-kid-1" })}.${b64u(payload)}`;
    const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", kp.privateKey, new TextEncoder().encode(input));
    return `${input}.${Buffer.from(sig).toString("base64url")}`;
  };
  const nowSec = 2_000_000_000;
  const validJwt = await signJwt({ iss: "https://securetoken.google.com/nexa-ai-c0954", aud: "nexa-ai-c0954", sub: "uid_user_A", iat: nowSec - 10, exp: nowSec + 3600 });

  assert.equal((await verifyFirebaseIdTokenWithKeys(validJwt, "nexa-ai-c0954", async () => [pubJwk], nowSec))?.sub, "uid_user_A");
  assert.equal(await verifyFirebaseIdTokenWithKeys(validJwt, "nexa-ai-c0954", async () => [pubJwk], nowSec + 5000), null);
  assert.equal(await verifyFirebaseIdTokenWithKeys(validJwt, "other-project", async () => [pubJwk], nowSec), null);
});

test("device registration, cross-UID isolation, and logout deactivation work cleanly", async () => {
  const env: Env = { FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1", NEXA_D1: createMockD1() };
  await registerDevice(env, "uidA", { deviceId: "dev1", fcmToken: "tokA1", deviceModel: "Infinix X6857B" });
  assert.equal((await listUserDevices(env, "uidA")).length, 1);
  assert.equal((await listUserDevices(env, "uidB")).length, 0);
  // Cross-account UID B cannot deactivate UID A's device
  assert.equal(await deactivateDevice(env, "uidB", "dev1"), false);
  assert.equal(await deactivateDevice(env, "uidA", "dev1"), true);
});

test("automation CRUD, idempotency, pause/resume, and cron dispatch enforce UID isolation", async () => {
  const env: Env = { FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1", NEXA_D1: createMockD1() };
  const now = Date.now();
  const a1 = await createAutomation(env, "uidA", { title: "Daily Summary", scheduleType: "daily", idempotencyKey: "k1", nextRunAt: now + 5_000 });
  const a1Dup = await createAutomation(env, "uidA", { title: "Daily Summary", scheduleType: "daily", idempotencyKey: "k1", nextRunAt: now + 5_000 });
  assert.equal(a1Dup.deduplicated, true);
  assert.equal(a1Dup.id, a1.id);

  assert.equal(await setAutomationStatus(env, "uidB", a1.id, "paused"), false);
  assert.equal(await setAutomationStatus(env, "uidA", a1.id, "paused"), true);
  assert.equal(await setAutomationStatus(env, "uidA", a1.id, "enabled"), true);

  const count = await runDueAutomationsCron(env, now + 10_000);
  assert.equal(count, 1);
  assert.equal(computeNextAutomationRun("weekly", 1_000_000), 1_000_000 + 7 * 24 * 3_600_000);
});

test("reminders support duplicate prevention, snooze, completion, and cross-UID isolation", async () => {
  const env: Env = { FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1", NEXA_D1: createMockD1() };
  const r1 = await createOrUpdateReminder(env, "uidA", { title: "Standup", idempotencyKey: "rem-1" });
  const r1Dup = await createOrUpdateReminder(env, "uidA", { title: "Standup", idempotencyKey: "rem-1" });
  assert.equal(r1Dup.deduplicated, true);

  assert.equal((await snoozeReminder(env, "uidB", r1.id, 10)).ok, false);
  assert.equal((await snoozeReminder(env, "uidA", r1.id, 10)).ok, true);
  assert.equal(await completeReminder(env, "uidA", r1.id), true);

  const r2 = await createOrUpdateReminder(env, "uidA", { title: "Evening Walk", idempotencyKey: "rem-2" });
  assert.equal(await cancelReminder(env, "uidB", r2.id), false);
  assert.equal(await cancelReminder(env, "uidA", r2.id), true);
});

test("FCM HTTP v1 payload, preference filtering, and invalid token cleanup behave accurately", async () => {
  const kp = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"]
  );
  const pkcs8 = Buffer.from(await crypto.subtle.exportKey("pkcs8", kp.privateKey)).toString("base64");
  const pem = `-----BEGIN PRIVATE KEY-----\n${pkcs8}\n-----END PRIVATE KEY-----`;
  const env: Env = {
    FIREBASE_PROJECT_ID: "nexa-ai-c0954",
    MIN_APP_VERSION: "1.1.0",
    CONFIGURATION_VERSION: "1",
    NEXA_D1: createMockD1(),
    FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({ client_email: "fcm@nexa.iam.gserviceaccount.com", private_key: pem }),
  };

  await registerDevice(env, "uidA", { deviceId: "d1", fcmToken: "stale-token" });
  const mockFetch: typeof fetch = async (input) => {
    const url = String(input);
    if (url.includes("oauth2.googleapis.com/token")) {
      return new Response(JSON.stringify({ access_token: "oauth-tok" }), { status: 200 });
    }
    return new Response(JSON.stringify({ error: { status: "NOT_FOUND", message: "UNREGISTERED" } }), { status: 404 });
  };
  const res = await dispatchFcmForUser(env, { uid: "uidA", category: "REMINDERS", title: "Test", body: "Body", fetchFn: mockFetch });
  assert.equal(res.failed, 1);

  const payload = buildFcmV1Payload({ token: "t1", title: "Alert", body: "Hello", category: "ACCOUNT_SECURITY" }) as {
    message: { android: { notification: { channel_id: string } } };
  };
  assert.equal(payload.message.android.notification.channel_id, "nexa_security_alerts");
  assert.equal(isCategoryAllowedByPrefs(JSON.stringify({ REMINDERS: false }), "REMINDERS"), false);
});

test("HTTP router enforces auth on Android /api/v1/assistant/* routes and exposes /health", async () => {
  const env: Env = { FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1", NEXA_D1: createMockD1() };
  const healthRes = await worker.fetch(new Request("https://example.com/health"), env);
  assert.equal(healthRes.status, 200);
  const healthJson = await healthRes.json() as { ok: boolean };
  assert.equal(healthJson.ok, true);

  for (const path of [
    "/api/v1/assistant/devices/register",
    "/api/v1/assistant/reminders",
    "/api/v1/assistant/reminders/rem-1/cancel",
    "/api/v1/assistant/automations",
  ]) {
    const res = await worker.fetch(new Request(`https://example.com${path}`, { method: "POST", body: "{}" }), env);
    assert.equal(res.status, 401);
  }

  const optRes = await worker.fetch(new Request("https://example.com/health", { method: "OPTIONS" }), env);
  assert.equal(optRes.status, 204);
});

test("HTTP router handles POST success, invalid payload (400), duplicate idempotency, and cancellation", async () => {
  const kp = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"]
  );
  const pubJwk = { ...(await crypto.subtle.exportKey("jwk", kp.publicKey)), kid: "contract-kid" };
  const nowSec = Math.floor(Date.now() / 1000);
  const b64 = (v: unknown) => Buffer.from(JSON.stringify(v)).toString("base64url");
  const unsigned = `${b64({ alg: "RS256", kid: "contract-kid" })}.${b64({
    sub: "uidContract",
    aud: "nexa-ai-c0954",
    iss: "https://securetoken.google.com/nexa-ai-c0954",
    exp: nowSec + 3600,
    iat: nowSec,
  })}`;
  const sig = Buffer.from(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", kp.privateKey, new TextEncoder().encode(unsigned))).toString("base64url");
  const jwt = `${unsigned}.${sig}`;

  const origFetch = globalThis.fetch;
  globalThis.fetch = (async () => new Response(JSON.stringify({ keys: [pubJwk] }), { status: 200 })) as typeof fetch;
  try {
    const env: Env = { FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1", NEXA_D1: createMockD1() };
    const authHeaders = { Authorization: `Bearer ${jwt}`, "Content-Type": "application/json" };

    // 1. Invalid JSON payload -> 400
    const badRes = await worker.fetch(
      new Request("https://example.com/api/v1/assistant/reminders", { method: "POST", headers: authHeaders, body: "{bad-json" }),
      env
    );
    assert.equal(badRes.status, 400);

    // 2. Device registration POST -> 200
    const devRes = await worker.fetch(
      new Request("https://example.com/api/v1/assistant/devices/register", {
        method: "POST",
        headers: authHeaders,
        body: JSON.stringify({ deviceId: "Infinix-X6857B", fcmToken: "fcm-tok-1" }),
      }),
      env
    );
    assert.equal(devRes.status, 200);

    // 3. Reminder create & duplicate idempotency -> 200
    const remBody = JSON.stringify({
      id: "rem-contract-1",
      title: "Take Medicine",
      kind: "reminder",
      triggerAtMillis: Date.now() + 120_000,
      recurrence: "none",
      idempotencyKey: "rem:rem-contract-1:1",
    });
    const r1 = await worker.fetch(new Request("https://example.com/api/v1/assistant/reminders", { method: "POST", headers: authHeaders, body: remBody }), env);
    assert.equal(r1.status, 200);
    assert.equal((await r1.json() as { deduplicated: boolean }).deduplicated, false);

    const rDup = await worker.fetch(new Request("https://example.com/api/v1/assistant/reminders", { method: "POST", headers: authHeaders, body: remBody }), env);
    assert.equal(rDup.status, 200);
    assert.equal((await rDup.json() as { deduplicated: boolean }).deduplicated, true);

    // 4. Reminder cancellation POST -> 200
    const cancelRes = await worker.fetch(
      new Request("https://example.com/api/v1/assistant/reminders/rem-contract-1/cancel", {
        method: "POST",
        headers: authHeaders,
        body: JSON.stringify({ id: "rem-contract-1", idempotencyKey: "cancel:rem-contract-1" }),
      }),
      env
    );
    assert.equal(cancelRes.status, 200);
    const cancelJson = await cancelRes.json() as { ok: boolean; status: string };
    assert.equal(cancelJson.ok, true);
    assert.equal(cancelJson.status, "cancelled");

    // 5. Automation create POST -> 200
    const autoRes = await worker.fetch(
      new Request("https://example.com/api/v1/assistant/automations", {
        method: "POST",
        headers: authHeaders,
        body: JSON.stringify({ title: "Daily Summary", scheduleType: "daily", idempotencyKey: "auto-1" }),
      }),
      env
    );
    assert.equal(autoRes.status, 200);
  } finally {
    globalThis.fetch = origFetch;
  }
});

function createMockDurableObjectNamespace(envRef: { current: Env }): {
  ns: DurableObjectNamespace;
  getAlarmAt: (uid: string) => number | null;
  getInstance: (uid: string) => ReminderScheduler;
  restartInstance: (uid: string) => ReminderScheduler;
} {
  const states = new Map<string, { kv: Map<string, unknown>; alarm: number | null; instance: ReminderScheduler }>();

  const makeState = (name: string) => {
    const kv = new Map<string, unknown>();
    let alarm: number | null = null;
    const state = {
      id: { toString: () => `do:${name}` },
      storage: {
        get: async <T>(k: string) => kv.get(k) as T | undefined,
        put: async (k: string, v: unknown) => {
          kv.set(k, v);
        },
        setAlarm: async (ts: number | Date) => {
          alarm = typeof ts === "number" ? ts : ts.getTime();
        },
        getAlarm: async () => alarm,
        deleteAlarm: async () => {
          alarm = null;
        },
      },
    } as unknown as DurableObjectState;
    return {
      kv,
      get alarm() {
        return alarm;
      },
      state,
    };
  };

  const getOrCreate = (name: string) => {
    let entry = states.get(name);
    if (!entry) {
      const raw = makeState(name);
      const instance = new ReminderScheduler(raw.state, envRef.current);
      entry = {
        kv: raw.kv,
        get alarm() {
          return raw.alarm;
        },
        instance,
      };
      // Store raw.state on entry via closure
      (entry as unknown as { rawState: DurableObjectState; rawHolder: typeof raw }).rawState = raw.state;
      (entry as unknown as { rawHolder: typeof raw }).rawHolder = raw;
      states.set(name, entry);
    }
    return entry;
  };

  const ns = {
    idFromName: (name: string) => ({ toString: () => name } as DurableObjectId),
    get: (id: DurableObjectId) => {
      const entry = getOrCreate(id.toString());
      return {
        fetch: (reqOrUrl: Request | string, init?: RequestInit) => {
          const req = typeof reqOrUrl === "string" ? new Request(reqOrUrl, init) : reqOrUrl;
          return entry.instance.fetch(req);
        },
      } as unknown as DurableObjectStub;
    },
  } as unknown as DurableObjectNamespace;

  return {
    ns,
    getAlarmAt: (uid: string) => {
      const e = getOrCreate(uid) as unknown as { rawHolder: { alarm: number | null } };
      return e.rawHolder.alarm;
    },
    getInstance: (uid: string) => getOrCreate(uid).instance,
    restartInstance: (uid: string) => {
      const entry = getOrCreate(uid) as unknown as { instance: ReminderScheduler; rawState: DurableObjectState };
      entry.instance = new ReminderScheduler(entry.rawState, envRef.current);
      return entry.instance;
    },
  };
}

test("canonical health, CORS preflight, and REMINDER_DO scheduling/alarm/FCM/recurrence/restart recovery", async () => {
  const kp = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"]
  );
  const pubJwk = (await crypto.subtle.exportKey("jwk", kp.publicKey)) as JsonWebKey & { kid?: string };
  pubJwk.kid = "kid-do-1";
  const nowSec = Math.floor(Date.now() / 1000);
  const headerB64 = Buffer.from(JSON.stringify({ alg: "RS256", kid: "kid-do-1" })).toString("base64url");
  const unsigned = `${headerB64}.${Buffer.from(
    JSON.stringify({
      sub: "uidDoUser",
      aud: "nexa-ai-c0954",
      iss: "https://securetoken.google.com/nexa-ai-c0954",
      exp: nowSec + 3600,
      iat: nowSec,
    })
  ).toString("base64url")}`;
  const sig = Buffer.from(
    await crypto.subtle.sign("RSASSA-PKCS1-v1_5", kp.privateKey, new TextEncoder().encode(unsigned))
  ).toString("base64url");
  const jwt = `${unsigned}.${sig}`;

  // Also generate a real RSA private key for mock Service Account OAuth assertion
  const saKp = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"]
  );
  const pkcs8 = Buffer.from(await crypto.subtle.exportKey("pkcs8", saKp.privateKey)).toString("base64");
  const pem = `-----BEGIN PRIVATE KEY-----\n${pkcs8}\n-----END PRIVATE KEY-----`;

  const envRef: { current: Env } = {
    current: {
      FIREBASE_PROJECT_ID: "nexa-ai-c0954",
      MIN_APP_VERSION: "1.1.0",
      CONFIGURATION_VERSION: "1",
      NEXA_D1: createMockD1(),
      FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({
        client_email: "fcm@nexa-ai-c0954.iam.gserviceaccount.com",
        private_key: pem,
      }),
    },
  };
  const doMock = createMockDurableObjectNamespace(envRef);
  envRef.current.REMINDER_DO = doMock.ns;

  let fcmSendCount = 0;
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async (input: RequestInfo | URL) => {
    const urlStr = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (urlStr.includes("jwk")) {
      return new Response(JSON.stringify({ keys: [pubJwk] }), { status: 200 });
    }
    if (urlStr.includes("oauth2.googleapis.com/token")) {
      return new Response(JSON.stringify({ access_token: "mock-fcm-oauth-token" }), { status: 200 });
    }
    if (urlStr.includes("fcm.googleapis.com/v1/projects/nexa-ai-c0954/messages:send")) {
      fcmSendCount++;
      return new Response(JSON.stringify({ name: "projects/nexa-ai-c0954/messages/m-do-1" }), { status: 200 });
    }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;

  try {
    // 1. Canonical health & OPTIONS preflight
    const optRes = await worker.fetch(new Request("https://nexa-push-reminder.sbn50088.workers.dev/health", { method: "OPTIONS" }), envRef.current);
    assert.equal(optRes.status, 204);
    assert.equal(optRes.headers.get("Access-Control-Allow-Origin"), "*");
    assert.ok(optRes.headers.get("Access-Control-Allow-Methods")?.includes("POST"));
    assert.ok(optRes.headers.get("Access-Control-Allow-Headers")?.includes("X-Idempotency-Key"));

    const h1 = await worker.fetch(new Request("https://nexa-push-reminder.sbn50088.workers.dev/health"), envRef.current);
    const h1Json = (await h1.json()) as { ok: boolean; status: string; service: string; reminderDoBound: boolean; credentialsConfigured: boolean };
    assert.equal(h1Json.ok, true);
    assert.equal(h1Json.status, "ok");
    assert.equal(h1Json.service, "nexa-push-reminder");
    assert.equal(h1Json.reminderDoBound, true);
    assert.equal(h1Json.credentialsConfigured, true);

    const h2 = await worker.fetch(new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/health"), envRef.current);
    assert.equal(h2.status, 200);

    const authHeaders = { Authorization: `Bearer ${jwt}`, "Content-Type": "application/json" };

    // Register device so DO alarm can deliver FCM
    await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/devices/register", {
        method: "POST",
        headers: authHeaders,
        body: JSON.stringify({ deviceId: "Infinix-X6857B", fcmToken: "fcm-do-tok-1" }),
      }),
      envRef.current
    );

    // 2. Schedule a recurring DAILY alarm + verify REMINDER_DO alarm is set
    const trigger1 = Date.now() + 60_000;
    const schedRes = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/reminders", {
        method: "POST",
        headers: authHeaders,
        body: JSON.stringify({
          id: "rem-do-daily",
          title: "Morning Alarm",
          kind: "alarm",
          triggerAtMillis: trigger1,
          recurrence: "daily",
          timezone: "Asia/Kolkata",
          idempotencyKey: "rem:rem-do-daily:1",
        }),
      }),
      envRef.current
    );
    assert.equal(schedRes.status, 200);
    const schedJson = (await schedRes.json()) as { scheduledInDo: boolean; kind: string; recurrence: string; nextAlarmAt: number };
    assert.equal(schedJson.scheduledInDo, true);
    assert.equal(schedJson.kind, "ALARM");
    assert.equal(schedJson.recurrence, "DAILY");
    assert.equal(doMock.getAlarmAt("uidDoUser"), trigger1);

    // 3. Simulate Worker restart before alarm fires; state & alarm must survive
    const restartedDo = doMock.restartInstance("uidDoUser");
    const stateResp = await restartedDo.fetch(new Request("https://reminder-do.internal/state"));
    const stateJson = (await stateResp.json()) as { items: Array<{ id: string; status: string }> };
    assert.equal(stateJson.items.length, 1);
    assert.equal(stateJson.items[0].id, "rem-do-daily");

    // 4. Fire DO alarm -> dispatches FCM & reschedules next daily occurrence
    const fire1 = await restartedDo.alarm(trigger1 + 500, globalThis.fetch);
    assert.equal(fire1.fired, 1);
    assert.equal(fire1.rescheduled, 1);
    assert.equal(fcmSendCount, 1);
    const nextTrigger = doMock.getAlarmAt("uidDoUser");
    assert.ok(nextTrigger !== null && nextTrigger > trigger1);

    // 5. Duplicate alarm invocation at same timestamp does not re-fire
    const fireDup = await restartedDo.alarm(trigger1 + 600, globalThis.fetch);
    assert.equal(fireDup.fired, 0);
    assert.equal(fcmSendCount, 1);

    // 6. PATCH reminder update + invalid triggerAtMillis -> 400
    const badTrigger = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/reminders", {
        method: "POST",
        headers: authHeaders,
        body: JSON.stringify({ id: "bad", triggerAtMillis: -5 }),
      }),
      envRef.current
    );
    assert.equal(badTrigger.status, 400);

    const patchRes = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/reminders/rem-do-daily", {
        method: "PATCH",
        headers: authHeaders,
        body: JSON.stringify({ title: "Updated Morning Alarm", kind: "ALARM", triggerAtMillis: trigger1 + 120_000, recurrence: "WEEKLY" }),
      }),
      envRef.current
    );
    assert.equal(patchRes.status, 200);
    assert.equal(doMock.getAlarmAt("uidDoUser"), trigger1 + 120_000);

    // 7. Cancel reminder clears DO alarm
    const cancelRes = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/reminders/rem-do-daily/cancel", {
        method: "POST",
        headers: authHeaders,
        body: JSON.stringify({ id: "rem-do-daily" }),
      }),
      envRef.current
    );
    assert.equal(cancelRes.status, 200);
    assert.equal(doMock.getAlarmAt("uidDoUser"), null);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("timezone-aware recurrence handles DST transitions and WEEKDAYS/MONTHLY correctly", () => {
  // America/New_York spring-forward: 2026-03-08 02:00 jumps to 03:00; 09:00 local must stay 09:00 local
  const beforeDst = Date.parse("2026-03-07T14:00:00Z"); // 09:00 EST (-05:00)
  const nextDaily = computeNextTriggerAt(beforeDst, "DAILY", "America/New_York", beforeDst);
  assert.ok(nextDaily !== null);
  // 2026-03-08 09:00 EDT (-04:00) = 13:00Z (23 hours later, preserving 09:00 wall clock)
  assert.equal(nextDaily, Date.parse("2026-03-08T13:00:00Z"));

  // Friday 2026-12-25 -> WEEKDAYS jumps to Monday 2026-12-28
  const friday = Date.parse("2026-12-25T03:30:00Z"); // 09:00 IST
  const nextWeekday = computeNextTriggerAt(friday, "WEEKDAYS", "Asia/Kolkata", friday);
  assert.equal(nextWeekday, Date.parse("2026-12-28T03:30:00Z"));

  // Jan 31 -> MONTHLY clamps to Feb 28 in 2026
  const jan31 = Date.parse("2026-01-31T03:30:00Z");
  const nextMonth = computeNextTriggerAt(jan31, "MONTHLY", "Asia/Kolkata", jan31);
  assert.equal(nextMonth, Date.parse("2026-02-28T03:30:00Z"));
});

test("worker queue handler retries on failure and acks on success", async () => {
  let acked = 0;
  let retried = 0;
  const envFail: Env = {
    FIREBASE_PROJECT_ID: "nexa-ai-c0954",
    MIN_APP_VERSION: "1.1.0",
    CONFIGURATION_VERSION: "1",
    NEXA_D1: {
      prepare: () => ({
        bind: () => ({
          run: async () => {
            throw new Error("D1 transient error");
          },
          all: async () => ({ results: [] }),
          first: async () => null,
        }),
      }),
    } as unknown as D1Database,
  };
  await worker.queue(
    {
      messages: [
        {
          body: { jobType: "execute_automation", uid: "u1", resourceId: "t1" },
          ack: () => {
            acked++;
          },
          retry: () => {
            retried++;
          },
        },
      ],
    } as unknown as MessageBatch<never>,
    envFail
  );
  assert.equal(retried, 1);
  assert.equal(acked, 0);

  const envOk: Env = {
    FIREBASE_PROJECT_ID: "nexa-ai-c0954",
    MIN_APP_VERSION: "1.1.0",
    CONFIGURATION_VERSION: "1",
    NEXA_D1: createMockD1(),
  };
  await worker.queue(
    {
      messages: [
        {
          body: { jobType: "execute_automation", uid: "u1", resourceId: "t1" },
          ack: () => {
            acked++;
          },
          retry: () => {
            retried++;
          },
        },
      ],
    } as unknown as MessageBatch<never>,
    envOk
  );
  assert.equal(acked, 1);
});

async function makeSignedTestJwt(sub: string): Promise<{ jwt: string; pubJwk: JsonWebKey & { kid?: string } }> {
  const kp = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"]
  );
  const pubJwk = (await crypto.subtle.exportKey("jwk", kp.publicKey)) as JsonWebKey & { kid?: string };
  pubJwk.kid = `kid-${sub}`;
  const nowSec = Math.floor(Date.now() / 1000);
  const headerB64 = Buffer.from(JSON.stringify({ alg: "RS256", kid: pubJwk.kid })).toString("base64url");
  const unsigned = `${headerB64}.${Buffer.from(
    JSON.stringify({
      sub,
      aud: "nexa-ai-c0954",
      iss: "https://securetoken.google.com/nexa-ai-c0954",
      exp: nowSec + 3600,
      iat: nowSec,
    })
  ).toString("base64url")}`;
  const sig = Buffer.from(
    await crypto.subtle.sign("RSASSA-PKCS1-v1_5", kp.privateKey, new TextEncoder().encode(unsigned))
  ).toString("base64url");
  return { jwt: `${unsigned}.${sig}`, pubJwk };
}

test("global automation bootstrap handles existing D1 automations, empty state, and idempotency without resetting unchanged alarms", async () => {
  const { jwt, pubJwk } = await makeSignedTestJwt("uidBoot");
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async () => new Response(JSON.stringify({ keys: [pubJwk] }), { status: 200 })) as typeof fetch;

  try {
    // 1. Empty scheduler bootstrap -> no alarm scheduled
    const emptyEnvRef: { current: Env } = {
      current: { FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1", NEXA_D1: createMockD1() },
    };
    const emptyDo = createMockDurableObjectNamespace(emptyEnvRef);
    emptyEnvRef.current.REMINDER_DO = emptyDo.ns;

    const emptyBoot = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/automations/bootstrap", {
        method: "POST",
        headers: { Authorization: `Bearer ${jwt}` },
      }),
      emptyEnvRef.current
    );
    assert.equal(emptyBoot.status, 200);
    const emptyJson = (await emptyBoot.json()) as { bootstrapped: boolean; nextAlarmAt: number | null };
    assert.equal(emptyJson.bootstrapped, true);
    assert.equal(emptyJson.nextAlarmAt, null);
    assert.equal(emptyDo.getAlarmAt("nexa-global-automation-scheduler"), null);

    // 2. Seed existing enabled automation in D1 with no global alarm initialized
    const targetRun = Date.now() + 120_000;
    const seededD1 = createMockD1({
      automations: [
        {
          id: "auto-preexisting",
          uid: "uidBoot",
          title: "Seeded Daily",
          prompt_or_action: "Summary",
          schedule_type: "daily",
          cron_or_time: "08:00",
          timezone: "Asia/Kolkata",
          condition_json: "{}",
          status: "enabled",
          next_run_at: targetRun,
          last_run_at: 0,
          retry_count: 0,
          idempotency_key: "seed-1",
          created_at: Date.now(),
          updated_at: Date.now(),
          deleted_at: null,
        },
      ],
    });
    const seededEnvRef: { current: Env } = {
      current: { FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1", NEXA_D1: seededD1 },
    };
    const seededDo = createMockDurableObjectNamespace(seededEnvRef);
    seededEnvRef.current.REMINDER_DO = seededDo.ns;
    assert.equal(seededDo.getAlarmAt("nexa-global-automation-scheduler"), null);

    // First bootstrap sets the global alarm
    const boot1 = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/automations/bootstrap", {
        method: "POST",
        headers: { Authorization: `Bearer ${jwt}` },
      }),
      seededEnvRef.current
    );
    assert.equal(boot1.status, 200);
    const boot1Json = (await boot1.json()) as { alarmUpdated: boolean; nextAlarmAt: number };
    assert.equal(boot1Json.alarmUpdated, true);
    assert.equal(seededDo.getAlarmAt("nexa-global-automation-scheduler"), targetRun);

    // 3. Repeated bootstrap is idempotent and does NOT unnecessarily reset the alarm
    const boot2 = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/automations/bootstrap", {
        method: "POST",
        headers: { Authorization: `Bearer ${jwt}` },
      }),
      seededEnvRef.current
    );
    assert.equal(boot2.status, 200);
    const boot2Json = (await boot2.json()) as { alarmUpdated: boolean; nextAlarmAt: number };
    assert.equal(boot2Json.alarmUpdated, false);
    assert.equal(seededDo.getAlarmAt("nexa-global-automation-scheduler"), targetRun);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("automation lifecycle (create, pause, resume, PATCH fields, delete), global alarm rescheduling, and cross-UID isolation", async () => {
  const userA = await makeSignedTestJwt("uidAutoA");
  const userB = await makeSignedTestJwt("uidAutoB");
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async (input: RequestInfo | URL) => {
    const u = typeof input === "string" ? input : input.toString();
    if (u.includes("jwk")) return new Response(JSON.stringify({ keys: [userA.pubJwk, userB.pubJwk] }), { status: 200 });
    return new Response("{}", { status: 404 });
  }) as typeof fetch;

  try {
    const d1 = createMockD1();
    const envRef: { current: Env } = {
      current: { FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1", NEXA_D1: d1 },
    };
    const doMock = createMockDurableObjectNamespace(envRef);
    envRef.current.REMINDER_DO = doMock.ns;

    const headersA = { Authorization: `Bearer ${userA.jwt}`, "Content-Type": "application/json" };
    const headersB = { Authorization: `Bearer ${userB.jwt}`, "Content-Type": "application/json" };

    // Unsupported custom cron & invalid timezone rejected with 400
    const badCron = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/automations", {
        method: "POST",
        headers: headersA,
        body: JSON.stringify({ title: "Bad Cron", scheduleType: "custom", cronOrTime: "0 9 * * 1-5" }),
      }),
      envRef.current
    );
    assert.equal(badCron.status, 400);

    const badTz = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/automations", {
        method: "POST",
        headers: headersA,
        body: JSON.stringify({ title: "Bad TZ", scheduleType: "daily", timezone: "Mars/Olympus" }),
      }),
      envRef.current
    );
    assert.equal(badTz.status, 400);

    // Create automation -> schedules global alarm
    const t1 = Date.now() + 300_000;
    const cRes = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/automations", {
        method: "POST",
        headers: headersA,
        body: JSON.stringify({ id: "auto-life-1", title: "Evening Brief", scheduleType: "daily", nextRunAt: t1, idempotencyKey: "k-life-1" }),
      }),
      envRef.current
    );
    assert.equal(cRes.status, 200);
    assert.equal(doMock.getAlarmAt("nexa-global-automation-scheduler"), t1);

    // User B cannot PATCH, pause, or DELETE User A's automation
    const patchB = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/automations/auto-life-1", {
        method: "PATCH",
        headers: headersB,
        body: JSON.stringify({ title: "Hacked" }),
      }),
      envRef.current
    );
    assert.equal(patchB.status, 404);
    const delB = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/automations/auto-life-1", {
        method: "DELETE",
        headers: headersB,
      }),
      envRef.current
    );
    assert.equal(((await delB.json()) as { ok: boolean }).ok, false);

    // Pause -> clears global alarm
    const pauseA = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/automations/auto-life-1/pause", {
        method: "POST",
        headers: headersA,
      }),
      envRef.current
    );
    assert.equal(((await pauseA.json()) as { ok: boolean }).ok, true);
    assert.equal(doMock.getAlarmAt("nexa-global-automation-scheduler"), null);

    // Resume -> restores global alarm
    const resumeA = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/automations/auto-life-1/resume", {
        method: "POST",
        headers: headersA,
      }),
      envRef.current
    );
    assert.equal(((await resumeA.json()) as { ok: boolean }).ok, true);
    assert.equal(doMock.getAlarmAt("nexa-global-automation-scheduler"), t1);

    // PATCH updates title, scheduleType, nextRunAt and reschedules global alarm
    const t2 = Date.now() + 600_000;
    const patchA = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/automations/auto-life-1", {
        method: "PATCH",
        headers: headersA,
        body: JSON.stringify({ title: "Updated Weekly Brief", scheduleType: "weekly", nextRunAt: t2 }),
      }),
      envRef.current
    );
    assert.equal(patchA.status, 200);
    assert.equal(d1._tables.automations[0].title, "Updated Weekly Brief");
    assert.equal(d1._tables.automations[0].schedule_type, "weekly");
    assert.equal(doMock.getAlarmAt("nexa-global-automation-scheduler"), t2);

    // Delete -> soft deletes & clears global alarm
    const delA = await worker.fetch(
      new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/automations/auto-life-1", {
        method: "DELETE",
        headers: headersA,
      }),
      envRef.current
    );
    assert.equal(((await delA.json()) as { ok: boolean }).ok, true);
    assert.equal(doMock.getAlarmAt("nexa-global-automation-scheduler"), null);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("concurrent scheduler invocations, D1 idempotency race, Queue send failure/outbox recovery, and one-time vs recurring semantics", async () => {
  const now = Date.now();
  const d1 = createMockD1({
    automations: [
      {
        id: "auto-once",
        uid: "uidRace",
        title: "One-Time",
        prompt_or_action: "Ping",
        schedule_type: "one_time",
        cron_or_time: "",
        timezone: "Asia/Kolkata",
        condition_json: "{}",
        status: "enabled",
        next_run_at: now - 1000,
        last_run_at: 0,
        retry_count: 0,
        idempotency_key: "once-1",
        created_at: now - 5000,
        updated_at: now - 5000,
        deleted_at: null,
      },
      {
        id: "auto-rec",
        uid: "uidRace",
        title: "Daily",
        prompt_or_action: "Ping",
        schedule_type: "daily",
        cron_or_time: "",
        timezone: "Asia/Kolkata",
        condition_json: "{}",
        status: "enabled",
        next_run_at: now - 1000,
        last_run_at: 0,
        retry_count: 0,
        idempotency_key: "rec-1",
        created_at: now - 5000,
        updated_at: now - 5000,
        deleted_at: null,
      },
    ],
  });

  let failQueue = true;
  const sentMessages: Array<{ resourceId: string }> = [];
  const env: Env = {
    FIREBASE_PROJECT_ID: "nexa-ai-c0954",
    MIN_APP_VERSION: "1.1.0",
    CONFIGURATION_VERSION: "1",
    NEXA_D1: d1,
    NEXA_TASK_QUEUE: {
      send: async (msg: { resourceId: string }) => {
        if (failQueue) throw new Error("Queue unavailable");
        sentMessages.push(msg);
      },
    } as unknown as Queue<never>,
  };

  // 1. Queue send failure leaves automation schedule un-advanced and task row pending
  await assert.rejects(() => runDueAutomationsCron(env, now), /Queue unavailable/);
  assert.equal(d1._tables.scheduled_tasks.length, 1);
  assert.equal(d1._tables.automations[0].status, "enabled");
  assert.equal(d1._tables.automations[0].next_run_at, now - 1000);

  // 2. Concurrent recovery after Queue recovers (>=60s later so stale outbox row is eligible)
  failQueue = false;
  const later = now + 65_000;
  const [c1, c2] = await Promise.all([runDueAutomationsCron(env, later), runDueAutomationsCron(env, later)]);
  assert.equal(c1 + c2, 2); // Each of the 2 automations advanced exactly once
  assert.equal(d1._tables.scheduled_tasks.length, 2); // No duplicate task rows
  assert.equal(sentMessages.length, 2); // No duplicate queue sends

  // One-time automation is completed and never repeated; recurring automation advances
  const onceRow = d1._tables.automations.find((a) => a.id === "auto-once")!;
  const recRow = d1._tables.automations.find((a) => a.id === "auto-rec")!;
  assert.equal(onceRow.status, "completed");
  assert.equal(onceRow.next_run_at, 0);
  assert.equal(recRow.status, "enabled");
  assert.ok(Number(recRow.next_run_at) > later);
});

test("queue consumer enforces atomic claim, lease recovery, retry counting, max_attempts dead_letter, and no duplicate logs/notifications", async () => {
  const saKp = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"]
  );
  const pkcs8 = Buffer.from(await crypto.subtle.exportKey("pkcs8", saKp.privateKey)).toString("base64");
  const pem = `-----BEGIN PRIVATE KEY-----\n${pkcs8}\n-----END PRIVATE KEY-----`;

  const now = Date.now();
  const d1 = createMockD1({
    device_tokens: [
      { id: "dt1", uid: "uidQ", device_id: "d1", fcm_token: "tok-q-1", preferences_json: "{}", is_valid: 1, token_updated_at: now, created_at: now, updated_at: now },
    ],
    scheduled_tasks: [
      { id: "task-ok", uid: "uidQ", automation_id: "a1", task_type: "execute_automation", payload_json: '{"title":"Morning Brief"}', status: "pending", scheduled_for: now, attempts: 0, max_attempts: 3, last_error: "", idempotency_key: "k-ok", created_at: now, updated_at: now },
      { id: "task-fail", uid: "uidQ", automation_id: "a2", task_type: "execute_automation", payload_json: '{"title":"Failing Task"}', status: "pending", scheduled_for: now, attempts: 0, max_attempts: 2, last_error: "", idempotency_key: "k-fail", created_at: now, updated_at: now },
      { id: "task-crashed", uid: "uidQ", automation_id: "a3", task_type: "execute_automation", payload_json: '{"title":"Crashed Lease"}', status: "running", scheduled_for: now - 400_000, attempts: 1, max_attempts: 3, last_error: "", idempotency_key: "k-crash", created_at: now - 400_000, updated_at: now - 360_000 },
    ],
  });

  const env: Env = {
    FIREBASE_PROJECT_ID: "nexa-ai-c0954",
    MIN_APP_VERSION: "1.1.0",
    CONFIGURATION_VERSION: "1",
    NEXA_D1: d1,
    FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({ client_email: "fcm@nexa-ai-c0954.iam.gserviceaccount.com", private_key: pem }),
  };

  let failFcm = false;
  let fcmSends = 0;
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async (input: RequestInfo | URL) => {
    const u = typeof input === "string" ? input : input.toString();
    if (u.includes("oauth2.googleapis.com/token")) return new Response(JSON.stringify({ access_token: "tok" }), { status: 200 });
    if (u.includes("fcm.googleapis.com")) {
      if (failFcm) return new Response("FCM 500", { status: 500 });
      fcmSends++;
      return new Response(JSON.stringify({ name: "msg-1" }), { status: 200 });
    }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;

  try {
    const makeMsg = (resourceId: string) => {
      const state = { acked: 0, retried: 0 };
      return {
        state,
        msg: {
          body: { jobType: "execute_automation", uid: "uidQ", resourceId },
          ack: () => { state.acked++; },
          retry: () => { state.retried++; },
        },
      };
    };

    // 1. Concurrent consumers for task-ok -> only ONE executes, both ack, 1 log, 1 notification
    const m1 = makeMsg("task-ok");
    const m2 = makeMsg("task-ok");
    await Promise.all([
      worker.queue({ messages: [m1.msg] } as unknown as MessageBatch<never>, env),
      worker.queue({ messages: [m2.msg] } as unknown as MessageBatch<never>, env),
    ]);
    assert.equal(m1.state.acked + m2.state.acked, 2);
    assert.equal(fcmSends, 1);
    assert.equal(d1._tables.task_execution_logs.filter((l) => l.task_id === "task-ok").length, 1);

    // Duplicate redelivery after completion -> acked, no duplicate log/notification
    const mDup = makeMsg("task-ok");
    await worker.queue({ messages: [mDup.msg] } as unknown as MessageBatch<never>, env);
    assert.equal(mDup.state.acked, 1);
    assert.equal(fcmSends, 1);
    assert.equal(d1._tables.task_execution_logs.filter((l) => l.task_id === "task-ok").length, 1);

    // 2. Crashed consumer with expired 5-min lease recovers and succeeds
    const mCrash = makeMsg("task-crashed");
    await worker.queue({ messages: [mCrash.msg] } as unknown as MessageBatch<never>, env);
    assert.equal(mCrash.state.acked, 1);
    const crashedRow = d1._tables.scheduled_tasks.find((t) => t.id === "task-crashed")!;
    assert.equal(crashedRow.status, "succeeded");
    assert.equal(crashedRow.attempts, 2);

    // 3. Failing task retries up to max_attempts (2) and transitions to dead_letter
    failFcm = true;
    const mf1 = makeMsg("task-fail");
    await worker.queue({ messages: [mf1.msg] } as unknown as MessageBatch<never>, env);
    assert.equal(mf1.state.retried, 1);
    assert.equal(d1._tables.scheduled_tasks.find((t) => t.id === "task-fail")!.status, "failed");

    const mf2 = makeMsg("task-fail");
    await worker.queue({ messages: [mf2.msg] } as unknown as MessageBatch<never>, env);
    assert.equal(mf2.state.acked, 1); // Exhausted -> dead_letter & acked (no infinite retry)
    assert.equal(mf2.state.retried, 0);
    assert.equal(d1._tables.scheduled_tasks.find((t) => t.id === "task-fail")!.status, "dead_letter");
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("global automation DO alarm reschedules cleanly after transient D1/Queue failures and DO restart", async () => {
  let failD1 = true;
  const baseD1 = createMockD1({
    automations: [
      {
        id: "auto-rec-do",
        uid: "uidDoRec",
        title: "Recoverable",
        prompt_or_action: "Ping",
        schedule_type: "daily",
        cron_or_time: "",
        timezone: "Asia/Kolkata",
        condition_json: "{}",
        status: "enabled",
        next_run_at: Date.now() - 1000,
        last_run_at: 0,
        retry_count: 0,
        idempotency_key: "do-rec-1",
        created_at: Date.now() - 5000,
        updated_at: Date.now() - 5000,
        deleted_at: null,
      },
    ],
  });
  const flakyD1 = {
    prepare: (sql: string) => {
      if (failD1) {
        return {
          bind: () => ({
            all: async () => { throw new Error("D1 transient"); },
            first: async () => { throw new Error("D1 transient"); },
            run: async () => { throw new Error("D1 transient"); },
          }),
          all: async () => { throw new Error("D1 transient"); },
          first: async () => { throw new Error("D1 transient"); },
          run: async () => { throw new Error("D1 transient"); },
        };
      }
      return baseD1.prepare(sql);
    },
  } as unknown as D1Database;

  const envRef: { current: Env } = {
    current: { FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1", NEXA_D1: flakyD1 },
  };
  const doMock = createMockDurableObjectNamespace(envRef);
  envRef.current.REMINDER_DO = doMock.ns;

  // Put DO into global automation mode
  const stub = doMock.ns.get(doMock.ns.idFromName("nexa-global-automation-scheduler"));
  failD1 = false;
  await stub.fetch("https://automation-do.internal/automation/bootstrap", { method: "POST" });

  // Simulate transient D1 outage during alarm(): alarm() throws, but finally MUST schedule 60s backoff alarm (not lose wake-up!)
  failD1 = true;
  const tFail = Date.now();
  await assert.rejects(() => doMock.getInstance("nexa-global-automation-scheduler").alarm(tFail), /D1 transient/);
  const backoffAlarm = doMock.getAlarmAt("nexa-global-automation-scheduler");
  assert.equal(backoffAlarm, tFail + 60_000);

  // Simulate DO restart after outage, then D1 recovers -> alarm fires & schedules next daily run
  failD1 = false;
  const restarted = doMock.restartInstance("nexa-global-automation-scheduler");
  const res = await restarted.alarm(tFail + 60_000);
  assert.equal(res.fired, 1);
  assert.equal(res.rescheduled, 1);
  assert.ok((doMock.getAlarmAt("nexa-global-automation-scheduler") ?? 0) > tFail + 60_000);
});

test("FCM idempotencyKey prevents duplicate external FCM notifications on post-send failure and retry", async () => {
  const saKp = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"]
  );
  const pkcs8 = Buffer.from(await crypto.subtle.exportKey("pkcs8", saKp.privateKey)).toString("base64");
  const pem = `-----BEGIN PRIVATE KEY-----\n${pkcs8}\n-----END PRIVATE KEY-----`;

  const now = Date.now();
  const baseD1 = createMockD1({
    device_tokens: [
      { id: "dt-idem", uid: "uidFcmIdem", device_id: "dev-1", fcm_token: "tok-idem-1", preferences_json: "{}", is_valid: 1, token_updated_at: now, created_at: now, updated_at: now },
    ],
    scheduled_tasks: [
      { id: "task-post-fail", uid: "uidFcmIdem", automation_id: "a1", task_type: "execute_automation", payload_json: '{"title":"Idempotent Alert"}', status: "pending", scheduled_for: now, attempts: 0, max_attempts: 3, last_error: "", idempotency_key: "k-post-fail", created_at: now, updated_at: now },
    ],
  });

  // Simulate D1 failing on UPDATE scheduled_tasks SET status = 'succeeded' during attempt 1
  // AFTER dispatchFcmForUser already sent the external FCM request.
  let failSucceededUpdate = true;
  const wrappedD1 = {
    prepare: (sql: string) => {
      if (failSucceededUpdate && sql.includes("UPDATE scheduled_tasks SET status = 'succeeded'")) {
        return {
          bind: () => ({
            run: async () => { throw new Error("Post-FCM D1 write timeout"); },
          }),
        };
      }
      return baseD1.prepare(sql);
    },
  } as unknown as D1Database;

  const env: Env = {
    FIREBASE_PROJECT_ID: "nexa-ai-c0954",
    MIN_APP_VERSION: "1.1.0",
    CONFIGURATION_VERSION: "1",
    NEXA_D1: wrappedD1,
    FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({ client_email: "fcm@nexa-ai-c0954.iam.gserviceaccount.com", private_key: pem }),
  };

  let externalFcmCalls = 0;
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async (input: RequestInfo | URL) => {
    const u = typeof input === "string" ? input : input.toString();
    if (u.includes("oauth2.googleapis.com/token")) return new Response(JSON.stringify({ access_token: "tok" }), { status: 200 });
    if (u.includes("fcm.googleapis.com")) {
      externalFcmCalls++;
      return new Response(JSON.stringify({ name: "msg-idem-1" }), { status: 200 });
    }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;

  try {
    let retried = 0;
    let acked = 0;
    const msg = {
      body: { jobType: "execute_automation", uid: "uidFcmIdem", resourceId: "task-post-fail" },
      ack: () => { acked++; },
      retry: () => { retried++; },
    };

    // Attempt 1: FCM succeeds, then D1 status='succeeded' update fails -> task marked failed & retried
    await worker.queue({ messages: [msg] } as unknown as MessageBatch<never>, env);
    assert.equal(externalFcmCalls, 1);
    assert.equal(retried, 1);
    assert.equal(acked, 0);
    assert.equal(baseD1._tables.scheduled_tasks[0].status, "failed");

    // Attempt 2: D1 recovers -> queue retries, FCM idempotencyKey suppresses duplicate external send!
    failSucceededUpdate = false;
    await worker.queue({ messages: [msg] } as unknown as MessageBatch<never>, env);
    assert.equal(externalFcmCalls, 1); // Still 1: zero duplicate FCM notifications!
    assert.equal(acked, 1);
    assert.equal(baseD1._tables.scheduled_tasks[0].status, "succeeded");
    assert.equal(baseD1._tables.task_execution_logs.length, 1);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("FCM durable claim suppresses concurrent duplicate sends", async () => {
  const saKp = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true, ["sign", "verify"]
  );
  const pkcs8 = Buffer.from(await crypto.subtle.exportKey("pkcs8", saKp.privateKey)).toString("base64");
  const pem = `-----BEGIN PRIVATE KEY-----\n${pkcs8}\n-----END PRIVATE KEY-----`;
  const now = Date.now();
  const baseD1 = createMockD1({
    device_tokens: [{ id: "dt-claim", uid: "uidClaim", device_id: "dev-claim", fcm_token: "tok-claim", preferences_json: "{}", is_valid: 1, token_updated_at: now, created_at: now, updated_at: now }],
  });
  let sends = 0;
  let releaseSend!: () => void;
  const sendGate = new Promise<void>((resolve) => { releaseSend = resolve; });
  const fetchFn = (async (input: RequestInfo | URL) => {
    const url = typeof input === "string" ? input : input.toString();
    if (url.includes("oauth2.googleapis.com/token")) return new Response(JSON.stringify({ access_token: "access" }), { status: 200 });
    if (url.includes("fcm.googleapis.com")) {
      sends++;
      await sendGate;
      return new Response(JSON.stringify({ name: "accepted-claim" }), { status: 200 });
    }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;
  const env: Env = {
    FIREBASE_PROJECT_ID: "nexa-ai-c0954",
    MIN_APP_VERSION: "1.1.0",
    CONFIGURATION_VERSION: "1",
    NEXA_D1: baseD1,
    FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({ client_email: "fcm@nexa-ai-c0954.iam.gserviceaccount.com", private_key: pem }),
  };
  const params = { uid: "uidClaim", category: "AUTOMATION" as const, title: "Test", body: "Test", idempotencyKey: "same-key", fetchFn };
  const first = dispatchFcmForUser(env, params);
  // Let first request reach FCM after its reservation, then race a second invocation.
  while (sends === 0) await new Promise((resolve) => setTimeout(resolve, 0));
  const second = await dispatchFcmForUser(env, params);
  assert.equal(second.suppressed, 1);
  assert.equal(sends, 1);
  releaseSend();
  const firstResult = await first;
  assert.equal(firstResult.accepted, 1);
  assert.equal(baseD1._tables.fcm_delivery_claims.length, 1);
  assert.equal(baseD1._tables.fcm_delivery_claims[0].status, "accepted");
});

async function makeTestServiceAccountPem(): Promise<string> {
  const saKp = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"]
  );
  const pkcs8 = Buffer.from(await crypto.subtle.exportKey("pkcs8", saKp.privateKey)).toString("base64");
  return `-----BEGIN PRIVATE KEY-----\n${pkcs8}\n-----END PRIVATE KEY-----`;
}

test("FCM durable claim allows retry on definite 429 reject and blocks replay on uncertain transport/408/503", async () => {
  const pem = await makeTestServiceAccountPem();
  const now = Date.now();

  // 1. Definite reject (429) -> status 'failed', retry succeeds with attempts=2
  const d1Retry = createMockD1({
    device_tokens: [{ id: "dt-429", uid: "uid429", device_id: "dev-1", fcm_token: "tok-429", preferences_json: "{}", is_valid: 1, token_updated_at: now, created_at: now, updated_at: now }],
  });
  let retryCalls = 0;
  const fetch429 = (async (input: RequestInfo | URL) => {
    const url = typeof input === "string" ? input : input.toString();
    if (url.includes("oauth2.googleapis.com/token")) return new Response(JSON.stringify({ access_token: "access" }), { status: 200 });
    if (url.includes("fcm.googleapis.com")) {
      retryCalls++;
      return retryCalls === 1
        ? new Response(JSON.stringify({ error: { status: "RESOURCE_EXHAUSTED" } }), { status: 429 })
        : new Response(JSON.stringify({ name: "msg-retry-ok" }), { status: 200 });
    }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;
  const envRetry: Env = {
    FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1",
    NEXA_D1: d1Retry,
    FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({ client_email: "fcm@nexa-ai-c0954.iam.gserviceaccount.com", private_key: pem }),
  };
  const r1 = await dispatchFcmForUser(envRetry, { uid: "uid429", category: "AUTOMATION", title: "T", body: "B", idempotencyKey: "k-429", fetchFn: fetch429 });
  assert.equal(r1.failed, 1);
  assert.equal(r1.uncertain, 0);
  assert.equal(d1Retry._tables.fcm_delivery_claims[0].status, "failed");

  const r2 = await dispatchFcmForUser(envRetry, { uid: "uid429", category: "AUTOMATION", title: "T", body: "B", idempotencyKey: "k-429", fetchFn: fetch429 });
  assert.equal(r2.accepted, 1);
  assert.equal(retryCalls, 2);
  assert.equal(d1Retry._tables.fcm_delivery_claims[0].status, "accepted");
  assert.equal(d1Retry._tables.fcm_delivery_claims[0].attempts, 2);

  // Subsequent replay is suppressed
  const r3 = await dispatchFcmForUser(envRetry, { uid: "uid429", category: "AUTOMATION", title: "T", body: "B", idempotencyKey: "k-429", fetchFn: fetch429 });
  assert.equal(r3.suppressed, 1);
  assert.equal(retryCalls, 2);

  // 2. Ambiguous transport error -> status 'uncertain', history recorded, replay blocked
  const d1Net = createMockD1({
    device_tokens: [{ id: "dt-net", uid: "uidNet", device_id: "dev-1", fcm_token: "tok-net", preferences_json: "{}", is_valid: 1, token_updated_at: now, created_at: now, updated_at: now }],
  });
  let netCalls = 0;
  const fetchNet = (async (input: RequestInfo | URL) => {
    const url = typeof input === "string" ? input : input.toString();
    if (url.includes("oauth2.googleapis.com/token")) return new Response(JSON.stringify({ access_token: "access" }), { status: 200 });
    if (url.includes("fcm.googleapis.com")) {
      netCalls++;
      throw new Error("Socket reset after write");
    }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;
  const envNet: Env = { ...envRetry, NEXA_D1: d1Net };
  const n1 = await dispatchFcmForUser(envNet, { uid: "uidNet", category: "AUTOMATION", title: "T", body: "B", idempotencyKey: "k-net", fetchFn: fetchNet });
  assert.equal(n1.failed, 1);
  assert.equal(n1.uncertain, 1);
  assert.equal(d1Net._tables.fcm_delivery_claims[0].status, "uncertain");
  assert.equal(d1Net._tables.notification_history[0].delivery_state, "uncertain");

  const n2 = await dispatchFcmForUser(envNet, { uid: "uidNet", category: "AUTOMATION", title: "T", body: "B", idempotencyKey: "k-net", fetchFn: fetchNet });
  assert.equal(n2.failed, 1);
  assert.equal(n2.uncertain, 1);
  assert.equal(n2.suppressed, 0);
  assert.equal(netCalls, 1);

  // 3. HTTP 408 and 503 -> status 'uncertain', replay blocked
  for (const status of [408, 503]) {
    const d1Ambig = createMockD1({
      device_tokens: [{ id: `dt-${status}`, uid: `uid${status}`, device_id: "dev-1", fcm_token: `tok-${status}`, preferences_json: "{}", is_valid: 1, token_updated_at: now, created_at: now, updated_at: now }],
    });
    let calls = 0;
    const fetchAmbig = (async (input: RequestInfo | URL) => {
      const url = typeof input === "string" ? input : input.toString();
      if (url.includes("oauth2.googleapis.com/token")) return new Response(JSON.stringify({ access_token: "access" }), { status: 200 });
      if (url.includes("fcm.googleapis.com")) { calls++; return new Response("upstream timeout", { status }); }
      return new Response("{}", { status: 404 });
    }) as typeof fetch;
    const envAmbig: Env = { ...envRetry, NEXA_D1: d1Ambig };
    const a1 = await dispatchFcmForUser(envAmbig, { uid: `uid${status}`, category: "AUTOMATION", title: "T", body: "B", idempotencyKey: `k-${status}`, fetchFn: fetchAmbig });
    assert.equal(a1.uncertain, 1);
    assert.equal(d1Ambig._tables.fcm_delivery_claims[0].status, "uncertain");
    assert.equal(d1Ambig._tables.notification_history[0].delivery_state, "uncertain");
    const a2 = await dispatchFcmForUser(envAmbig, { uid: `uid${status}`, category: "AUTOMATION", title: "T", body: "B", idempotencyKey: `k-${status}`, fetchFn: fetchAmbig });
    assert.equal(a2.uncertain, 1);
    assert.equal(calls, 1);
  }
});

test("FCM stale sending claim transitions to uncertain and is never replayed", async () => {
  const pem = await makeTestServiceAccountPem();
  const now = Date.now();
  const staleAt = now - 6 * 60_000;
  const d1 = createMockD1({
    device_tokens: [{ id: "dt-stale", uid: "uidStale", device_id: "dev-1", fcm_token: "tok-stale", preferences_json: "{}", is_valid: 1, token_updated_at: now, created_at: now, updated_at: now }],
    fcm_delivery_claims: [{ id: "cl-stale", uid: "uidStale", device_id: "dev-1", idempotency_key: "k-stale", status: "sending", attempts: 1, last_error: "", created_at: staleAt, updated_at: staleAt }],
  });
  let fcmCalls = 0;
  const fetchFn = (async (input: RequestInfo | URL) => {
    const url = typeof input === "string" ? input : input.toString();
    if (url.includes("oauth2.googleapis.com/token")) return new Response(JSON.stringify({ access_token: "access" }), { status: 200 });
    if (url.includes("fcm.googleapis.com")) { fcmCalls++; return new Response("{}", { status: 200 }); }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;
  const env: Env = {
    FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1",
    NEXA_D1: d1,
    FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({ client_email: "fcm@nexa-ai-c0954.iam.gserviceaccount.com", private_key: pem }),
  };
  const res = await dispatchFcmForUser(env, { uid: "uidStale", category: "AUTOMATION", title: "T", body: "B", idempotencyKey: "k-stale", fetchFn });
  assert.equal(res.failed, 1);
  assert.equal(res.uncertain, 1);
  assert.equal(res.accepted, 0);
  assert.equal(fcmCalls, 0);
  assert.equal(d1._tables.fcm_delivery_claims[0].status, "uncertain");
});

test("FCM preserves accepted claim when secondary D1 history write fails and skips token invalidation on generic INVALID_ARGUMENT", async () => {
  const pem = await makeTestServiceAccountPem();
  const now = Date.now();

  // 1. Secondary notification_history write fails after claim is already marked 'accepted'
  const baseD1 = createMockD1({
    device_tokens: [{ id: "dt-hist", uid: "uidHist", device_id: "dev-1", fcm_token: "tok-hist", preferences_json: "{}", is_valid: 1, token_updated_at: now, created_at: now, updated_at: now }],
  });
  let failHistory = true;
  const wrappedD1 = {
    prepare: (sql: string) => {
      if (failHistory && sql.includes("INSERT INTO notification_history")) {
        return { bind: () => ({ run: async () => { throw new Error("D1 history write error"); } }) };
      }
      return baseD1.prepare(sql);
    },
  } as unknown as D1Database;
  let histCalls = 0;
  const fetchOk = (async (input: RequestInfo | URL) => {
    const url = typeof input === "string" ? input : input.toString();
    if (url.includes("oauth2.googleapis.com/token")) return new Response(JSON.stringify({ access_token: "access" }), { status: 200 });
    if (url.includes("fcm.googleapis.com")) { histCalls++; return new Response(JSON.stringify({ name: "msg-ok" }), { status: 200 }); }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;
  const envHist: Env = {
    FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1",
    NEXA_D1: wrappedD1,
    FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({ client_email: "fcm@nexa-ai-c0954.iam.gserviceaccount.com", private_key: pem }),
  };
  await assert.rejects(
    () => dispatchFcmForUser(envHist, { uid: "uidHist", category: "AUTOMATION", title: "T", body: "B", idempotencyKey: "k-hist", fetchFn: fetchOk }),
    /D1 history write error/
  );
  assert.equal(baseD1._tables.fcm_delivery_claims[0].status, "accepted");
  failHistory = false;
  const replay = await dispatchFcmForUser(envHist, { uid: "uidHist", category: "AUTOMATION", title: "T", body: "B", idempotencyKey: "k-hist", fetchFn: fetchOk });
  assert.equal(replay.suppressed, 1);
  assert.equal(histCalls, 1);

  // 2. Generic INVALID_ARGUMENT payload error must NOT invalidate token; 404/UNREGISTERED must invalidate token
  const d1Tok = createMockD1({
    device_tokens: [
      { id: "dt-ia", uid: "uidTok", device_id: "dev-ia", fcm_token: "tok-ia", preferences_json: "{}", is_valid: 1, token_updated_at: now, created_at: now, updated_at: now },
      { id: "dt-unreg", uid: "uidTok", device_id: "dev-unreg", fcm_token: "tok-unreg", preferences_json: "{}", is_valid: 1, token_updated_at: now, created_at: now, updated_at: now },
    ],
  });
  const fetchTok = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = typeof input === "string" ? input : input.toString();
    if (url.includes("oauth2.googleapis.com/token")) return new Response(JSON.stringify({ access_token: "access" }), { status: 200 });
    if (url.includes("fcm.googleapis.com")) {
      const bodyStr = String(init?.body ?? "");
      if (bodyStr.includes("tok-ia")) {
        return new Response(JSON.stringify({ error: { status: "INVALID_ARGUMENT", message: "Invalid payload" } }), { status: 400 });
      }
      return new Response(JSON.stringify({ error: { status: "NOT_FOUND", message: "UNREGISTERED" } }), { status: 404 });
    }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;
  const envTok: Env = { ...envHist, NEXA_D1: d1Tok };
  const tokRes = await dispatchFcmForUser(envTok, { uid: "uidTok", category: "AUTOMATION", title: "T", body: "B", idempotencyKey: "k-tok", fetchFn: fetchTok });
  assert.equal(tokRes.failed, 2);
  assert.equal(d1Tok._tables.device_tokens.find((t) => t.id === "dt-ia")?.is_valid, 1);
  assert.equal(d1Tok._tables.device_tokens.find((t) => t.id === "dt-unreg")?.is_valid, 0);
});

test("FCM multi-device partial uncertainty suppresses accepted device, blocks uncertain device, and logs warning in queue consumer", async () => {
  const pem = await makeTestServiceAccountPem();
  const now = Date.now();
  const d1 = createMockD1({
    device_tokens: [
      { id: "dt-a", uid: "uidMulti", device_id: "dev-a", fcm_token: "tok-a", preferences_json: "{}", is_valid: 1, token_updated_at: now, created_at: now, updated_at: now },
      { id: "dt-b", uid: "uidMulti", device_id: "dev-b", fcm_token: "tok-b", preferences_json: "{}", is_valid: 1, token_updated_at: now, created_at: now, updated_at: now },
    ],
    scheduled_tasks: [
      { id: "task-multi", uid: "uidMulti", automation_id: "a-multi", task_type: "execute_automation", payload_json: '{"title":"Multi Device"}', status: "pending", scheduled_for: now, attempts: 0, max_attempts: 3, last_error: "", idempotency_key: "k-multi", created_at: now, updated_at: now },
    ],
  });
  let devACalls = 0;
  let devBCalls = 0;
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = typeof input === "string" ? input : input.toString();
    if (url.includes("oauth2.googleapis.com/token")) return new Response(JSON.stringify({ access_token: "access" }), { status: 200 });
    if (url.includes("fcm.googleapis.com")) {
      const bodyStr = String(init?.body ?? "");
      if (bodyStr.includes("tok-a")) { devACalls++; return new Response(JSON.stringify({ name: "msg-a" }), { status: 200 }); }
      devBCalls++;
      return new Response("upstream 500", { status: 500 });
    }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;

  try {
    const env: Env = {
      FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1",
      NEXA_D1: d1,
      FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({ client_email: "fcm@nexa-ai-c0954.iam.gserviceaccount.com", private_key: pem }),
    };
    let acked = 0;
    await worker.queue({
      messages: [{ body: { jobType: "execute_automation", uid: "uidMulti", resourceId: "task-multi" }, ack: () => { acked++; }, retry: () => {} }],
    } as unknown as MessageBatch<never>, env);
    assert.equal(acked, 1);
    assert.equal(devACalls, 1);
    assert.equal(devBCalls, 1);
    assert.match(String(d1._tables.task_execution_logs[0].message), /Partial delivery: accepted=1, suppressed=0, failed=1, uncertain=1/);
    assert.equal(d1._tables.fcm_delivery_claims.find((c) => c.device_id === "dev-a")?.status, "accepted");
    assert.equal(d1._tables.fcm_delivery_claims.find((c) => c.device_id === "dev-b")?.status, "uncertain");

    // Re-invoking dispatch directly with same key suppresses dev-a and blocks dev-b (zero extra sends)
    const second = await dispatchFcmForUser(env, { uid: "uidMulti", category: "TASK_COMPLETION", title: "T", body: "B", idempotencyKey: "task_exec:task-multi" });
    assert.equal(second.accepted, 0);
    assert.equal(second.suppressed, 1);
    assert.equal(second.failed, 1);
    assert.equal(second.uncertain, 1);
    assert.equal(devACalls, 1);
    assert.equal(devBCalls, 1);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("POST /api/v1/assistant/fcm/dispatch honors X-Idempotency-Key header", async () => {
  const jwtKp = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"]
  );
  const pubJwk = (await crypto.subtle.exportKey("jwk", jwtKp.publicKey)) as JsonWebKey & { kid?: string };
  pubJwk.kid = "kid-fcm-http";
  const b64u = (v: string | Uint8Array) => Buffer.from(v).toString("base64url");
  const nowSec = Math.floor(Date.now() / 1000);
  const hdr = b64u(JSON.stringify({ alg: "RS256", kid: "kid-fcm-http" }));
  const pay = b64u(JSON.stringify({ iss: "https://securetoken.google.com/nexa-ai-c0954", aud: "nexa-ai-c0954", sub: "uidHttpFcm", iat: nowSec, exp: nowSec + 3600 }));
  const sig = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", jwtKp.privateKey, new TextEncoder().encode(`${hdr}.${pay}`)));
  const token = `${hdr}.${pay}.${b64u(sig)}`;

  const pem = await makeTestServiceAccountPem();
  const now = Date.now();
  const d1 = createMockD1({
    device_tokens: [{ id: "dt-http", uid: "uidHttpFcm", device_id: "dev-http", fcm_token: "tok-http", preferences_json: "{}", is_valid: 1, token_updated_at: now, created_at: now, updated_at: now }],
  });
  let fcmCalls = 0;
  const origFetch = globalThis.fetch;
  globalThis.fetch = (async (input: RequestInfo | URL) => {
    const url = typeof input === "string" ? input : input.toString();
    if (url.includes("service_accounts/v1/jwk")) return new Response(JSON.stringify({ keys: [pubJwk] }), { status: 200 });
    if (url.includes("oauth2.googleapis.com/token")) return new Response(JSON.stringify({ access_token: "access" }), { status: 200 });
    if (url.includes("fcm.googleapis.com")) { fcmCalls++; return new Response(JSON.stringify({ name: "msg-http-1" }), { status: 200 }); }
    return new Response("{}", { status: 404 });
  }) as typeof fetch;

  try {
    const env: Env = {
      FIREBASE_PROJECT_ID: "nexa-ai-c0954", MIN_APP_VERSION: "1.1.0", CONFIGURATION_VERSION: "1",
      NEXA_D1: d1,
      FIREBASE_SERVICE_ACCOUNT_JSON: JSON.stringify({ client_email: "fcm@nexa-ai-c0954.iam.gserviceaccount.com", private_key: pem }),
    };
    const makeReq = () => new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/fcm/dispatch", {
      method: "POST",
      headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json", "X-Idempotency-Key": "http-idem-1" },
      body: JSON.stringify({ category: "SYSTEM_STATUS", title: "Ping", body: "Test" }),
    });
    const res1 = await worker.fetch(makeReq(), env);
    assert.equal(res1.status, 200);
    const j1 = (await res1.json()) as { accepted: number; suppressed: number };
    assert.equal(j1.accepted, 1);

    const res2 = await worker.fetch(makeReq(), env);
    assert.equal(res2.status, 200);
    const j2 = (await res2.json()) as { accepted: number; suppressed: number };
    assert.equal(j2.accepted, 0);
    assert.equal(j2.suppressed, 1);
    assert.equal(fcmCalls, 1);
  } finally {
    globalThis.fetch = origFetch;
  }
});

test("GET /api/v1/assistant/prompts serves 12 verified modules with ETag, and admin publish/rollback enforces Prasanta (PKD) identity and hides adminPrompt", async () => {
  const kvStore = new Map<string, string>();
  const mockKv = {
    async get(key: string) {
      return kvStore.get(key) ?? null;
    },
    async put(key: string, value: string) {
      kvStore.set(key, value);
    },
  } as unknown as KVNamespace;

  const env: Env = {
    FIREBASE_PROJECT_ID: "nexa-ai-c0954",
    MIN_APP_VERSION: "1.1.0",
    CONFIGURATION_VERSION: "2026.12.31-v1.1.10",
    NEXA_KV: mockKv,
    NEXA_ADMIN_TOKEN: "test-admin-secret-token",
  };

  // 1. Public GET /api/v1/assistant/prompts returns all 12 modules with SHA-256 & ETag
  const res1 = await worker.fetch(
    new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/prompts"),
    env
  );
  assert.equal(res1.status, 200);
  const etag = res1.headers.get("ETag");
  assert.ok(etag);
  const body1 = (await res1.json()) as {
    promptVersion: string;
    integrityHash: string;
    modules: Record<string, { content: string; integrityHash: string }>;
  };
  assert.equal(Object.keys(body1.modules).length, 12);
  assert.equal(body1.integrityHash.length, 64);
  assert.ok(body1.modules.identity_prompt.content.includes("Prasanta (PKD)"));

  // 2. Conditional GET with ETag returns 304
  const res304 = await worker.fetch(
    new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/prompts", {
      headers: { "If-None-Match": etag! },
    }),
    env
  );
  assert.equal(res304.status, 304);

  // 3. Unauthorized publish is rejected (403)
  const unauthPub = await worker.fetch(
    new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/prompts/publish", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ promptVersion: "1.1.10-v3" }),
    }),
    env
  );
  assert.equal(unauthPub.status, 403);

  // 4. Authorized publish with tampered identity_prompt is rejected (400)
  const badIdentityPub = await worker.fetch(
    new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/prompts/publish", {
      method: "POST",
      headers: {
        Authorization: "Bearer test-admin-secret-token",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        promptVersion: "1.1.10-bad",
        modules: { identity_prompt: "Created by Google." },
      }),
    }),
    env
  );
  assert.equal(badIdentityPub.status, 400);

  // 5. Authorized publish v2 and v3, verify confidential adminPrompt is NOT leaked publicly, then rollback to v2
  const pub2 = await worker.fetch(
    new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/prompts/publish", {
      method: "POST",
      headers: {
        Authorization: "Bearer test-admin-secret-token",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        promptVersion: "1.1.10-v2",
        adminPrompt: "CONFIDENTIAL_ADMIN_DIRECTIVE_DO_NOT_LEAK",
        modules: { response_style_prompt: "V2 style" },
      }),
    }),
    env
  );
  assert.equal(pub2.status, 200);

  const pub3 = await worker.fetch(
    new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/prompts/publish", {
      method: "POST",
      headers: {
        Authorization: "Bearer test-admin-secret-token",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        promptVersion: "1.1.10-v3",
        modules: { response_style_prompt: "V3 style" },
      }),
    }),
    env
  );
  assert.equal(pub3.status, 200);

  const rb = await worker.fetch(
    new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/prompts/rollback", {
      method: "POST",
      headers: {
        Authorization: "Bearer test-admin-secret-token",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({}),
    }),
    env
  );
  assert.equal(rb.status, 200);
  const rbJson = (await rb.json()) as { promptVersion: string };
  assert.equal(rbJson.promptVersion, "1.1.10-v2");

  const afterRb = await worker.fetch(
    new Request("https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/prompts"),
    env
  );
  const afterText = await afterRb.text();
  assert.ok(afterText.includes("V2 style"));
  assert.ok(!afterText.includes("CONFIDENTIAL_ADMIN_DIRECTIVE_DO_NOT_LEAK"));
});
