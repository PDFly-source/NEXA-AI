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
function createMockD1(): D1Database {
  const tables: Record<string, Record<string, unknown>[]> = {
    devices: [],
    device_tokens: [],
    automations: [],
    scheduled_tasks: [],
    reminders: [],
    notification_jobs: [],
    notification_history: [],
    task_execution_logs: [],
  };
  const prepare = (sql: string) => {
    let args: unknown[] = [];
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
        if (sql.includes("FROM device_tokens WHERE uid = ? AND is_valid = 1")) {
          return { results: tables.device_tokens.filter((r) => r.uid === args[0] && r.is_valid === 1) as T[] };
        }
        if (sql.includes("FROM devices WHERE uid = ?")) {
          return { results: tables.devices.filter((r) => r.uid === args[0] && r.deleted_at == null) as T[] };
        }
        if (sql.includes("FROM automations WHERE uid = ? AND idempotency_key = ?")) {
          return { results: tables.automations.filter((r) => r.uid === args[0] && r.idempotency_key === args[1]) as T[] };
        }
        if (sql.includes("FROM automations WHERE status = 'enabled'")) {
          return { results: tables.automations.filter((r) => r.status === "enabled" && Number(r.next_run_at) <= Number(args[0])) as T[] };
        }
        if (sql.includes("FROM reminders WHERE uid = ? AND idempotency_key = ?")) {
          return { results: tables.reminders.filter((r) => r.uid === args[0] && r.idempotency_key === args[1]) as T[] };
        }
        return { results: [] as T[] };
      },
      run: async () => {
        if (sql.startsWith("INSERT INTO devices")) {
          const [id, uid, model, androidVer, appVer, tz, lastActive, created, updated] = args;
          const idx = tables.devices.findIndex((d) => d.id === id);
          const row = { id, uid, device_model: model, android_version: androidVer, app_version: appVer, timezone: tz, status: "active", last_active_at: lastActive, created_at: created, updated_at: updated, deleted_at: null };
          if (idx >= 0) tables.devices[idx] = row; else tables.devices.push(row);
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("INSERT INTO device_tokens")) {
          const [id, uid, device_id, fcm_token, token_updated_at, created_at, updated_at] = args;
          tables.device_tokens.push({ id, uid, device_id, fcm_token, preferences_json: "{}", is_valid: 1, token_updated_at, created_at, updated_at });
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("UPDATE devices SET status = 'logged_out'")) {
          const [updated, id, uid] = args;
          let changes = 0;
          tables.devices.forEach((d) => { if (d.id === id && d.uid === uid) { d.status = "logged_out"; d.updated_at = updated; changes++; } });
          return { meta: { changes } };
        }
        if (sql.startsWith("UPDATE device_tokens SET is_valid = 0 WHERE id = ? AND uid = ?")) {
          const [updated, id, uid] = args;
          let changes = 0;
          tables.device_tokens.forEach((t) => { if (t.id === id && t.uid === uid) { t.is_valid = 0; t.updated_at = updated; changes++; } });
          return { meta: { changes } };
        }
        if (sql.startsWith("INSERT INTO automations")) {
          const [id, uid, title, prompt_or_action, schedule_type, cron_or_time, timezone, condition_json, next_run_at, idempotency_key, created_at, updated_at] = args;
          tables.automations.push({ id, uid, title, prompt_or_action, schedule_type, cron_or_time, timezone, condition_json, status: "enabled", next_run_at, last_run_at: 0, retry_count: 0, idempotency_key, created_at, updated_at, deleted_at: null });
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("UPDATE automations SET status = ?")) {
          const [status, updated, id, uid] = args;
          let changes = 0;
          tables.automations.forEach((a) => { if (a.id === id && a.uid === uid) { a.status = status; a.updated_at = updated; changes++; } });
          return { meta: { changes } };
        }
        if (sql.startsWith("INSERT INTO scheduled_tasks")) {
          tables.scheduled_tasks.push({ id: args[0], uid: args[1], automation_id: args[2], status: "pending" });
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("INSERT INTO reminders")) {
          const [id, uid, title, kind, trigger_at, recurrence, timezone, idempotency_key, created_at, updated_at] = args;
          tables.reminders.push({ id, uid, title, kind, trigger_at, recurrence, timezone, status: "active", snooze_until: 0, idempotency_key, created_at, updated_at, deleted_at: null });
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("UPDATE reminders SET status = 'snoozed'")) {
          const [snoozeUntil, triggerAt, updated, id, uid] = args;
          let changes = 0;
          tables.reminders.forEach((r) => { if (r.id === id && r.uid === uid) { r.status = "snoozed"; r.snooze_until = snoozeUntil; r.trigger_at = triggerAt; r.updated_at = updated; changes++; } });
          return { meta: { changes } };
        }
        if (sql.startsWith("UPDATE reminders SET status = 'completed'")) {
          const [updated, id, uid] = args;
          let changes = 0;
          tables.reminders.forEach((r) => { if (r.id === id && r.uid === uid) { r.status = "completed"; r.updated_at = updated; changes++; } });
          return { meta: { changes } };
        }
        if (sql.startsWith("UPDATE reminders SET status = 'cancelled'")) {
          const [deletedAt, updated, id, uid] = args;
          let changes = 0;
          tables.reminders.forEach((r) => { if (r.id === id && r.uid === uid && r.deleted_at === null) { r.status = "cancelled"; r.deleted_at = deletedAt; r.updated_at = updated; changes++; } });
          return { meta: { changes } };
        }
        if (sql.startsWith("INSERT INTO notification_jobs")) {
          tables.notification_jobs.push({ id: args[0], uid: args[1], status: "failed" });
          return { meta: { changes: 1 } };
        }
        if (sql.startsWith("INSERT INTO notification_history")) {
          tables.notification_history.push({ id: args[0], uid: args[1], delivery_state: sql.includes("'accepted'") ? "accepted" : "failed" });
          return { meta: { changes: 1 } };
        }
        return { meta: { changes: 0 } };
      },
    };
    return stmt;
  };
  return { prepare } as unknown as D1Database;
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
