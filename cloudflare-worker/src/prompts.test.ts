import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";
import {
  DEFAULT_PROMPT_MODULES,
  PROMPT_MODULE_KEYS,
  handleAdminPromptRequest,
  handlePublicPromptRequest,
  isPromptAdmin,
} from "./prompts.ts";
import type { Env, FirebaseJwtPayload } from "./types.ts";

function makeD1Adapter(db: DatabaseSync): D1Database {
  const mkStmt = (sql: string, args: unknown[] = []) => ({
    bind: (...nextArgs: unknown[]) => mkStmt(sql, nextArgs),
    first: async <T = Record<string, unknown>>() => {
      const row = db.prepare(sql).get(...(args as any[])) as T | undefined;
      return row ?? null;
    },
    all: async <T = Record<string, unknown>>() => {
      const results = db.prepare(sql).all(...(args as any[])) as T[];
      return { results, success: true, meta: {} } as any;
    },
    run: async () => {
      db.prepare(sql).run(...(args as any[]));
      return { success: true, meta: {} } as any;
    },
  });
  return {
    prepare: (sql: string) => mkStmt(sql),
  } as unknown as D1Database;
}

function createEnv(adminUids = "admin_uid_1"): { env: Env; db: DatabaseSync } {
  const db = new DatabaseSync(":memory:");
  const sql = readFileSync(new URL("../migrations/0007_remote_prompts.sql", import.meta.url), "utf8");
  db.exec(sql);
  const env: Env = {
    FIREBASE_PROJECT_ID: "nexa-test",
    MIN_APP_VERSION: "1.1.0",
    CONFIGURATION_VERSION: "2026.12.27-v1",
    NEXA_D1: makeD1Adapter(db),
    NEXA_ADMIN_UIDS: adminUids,
  };
  return { env, db };
}

const adminUser: FirebaseJwtPayload = {
  iss: "https://securetoken.google.com/nexa-test",
  aud: "nexa-test",
  sub: "admin_uid_1",
  exp: Math.floor(Date.now() / 1000) + 3600,
  iat: Math.floor(Date.now() / 1000),
};

const normalUser: FirebaseJwtPayload = {
  ...adminUser,
  sub: "normal_user_99",
};

test("public prompts endpoint returns all 12 default modules with ETag & integrityHash", async () => {
  const { env } = createEnv();
  const url = new URL("https://example.com/api/v1/assistant/prompts?appVersion=10106");
  const resp = await handlePublicPromptRequest(new Request(url), env, url.pathname, url);
  assert.ok(resp);
  assert.equal(resp.status, 200);
  const etag = resp.headers.get("ETag");
  assert.ok(etag);
  const body = (await resp.json()) as any;
  assert.equal(body.moduleCount, 12);
  for (const key of PROMPT_MODULE_KEYS) {
    assert.ok(body.modules[key], `Missing module ${key}`);
    assert.equal(body.modules[key].content, DEFAULT_PROMPT_MODULES[key]);
    assert.equal(body.modules[key].integrityHash.length, 64);
  }
  const notModified = await handlePublicPromptRequest(
    new Request(url, { headers: { "If-None-Match": etag } }),
    env,
    url.pathname,
    url
  );
  assert.equal(notModified?.status, 304);
});

test("admin prompt endpoints fail closed for normal users and unconfigured allowlist", async () => {
  const { env } = createEnv("admin_uid_1");
  assert.equal(isPromptAdmin(env, normalUser), false);
  assert.equal(isPromptAdmin(env, adminUser), true);

  const req = new Request("https://example.com/api/v1/assistant/admin/prompts", { method: "GET" });
  const resp = await handleAdminPromptRequest(req, env, normalUser, "/api/v1/assistant/admin/prompts");
  assert.equal(resp?.status, 403);

  const { env: emptyAdminEnv } = createEnv("");
  assert.equal(isPromptAdmin(emptyAdminEnv, adminUser), false);
});

test("admin publish, version compatibility filtering, and rollback work end-to-end", async () => {
  const { env, db } = createEnv("admin_uid_1");

  // Publish v1 for identity_prompt (minAppVersion 10100)
  const pub1 = await handleAdminPromptRequest(
    new Request("https://example.com/api/v1/assistant/admin/prompts/identity_prompt", {
      method: "POST",
      body: JSON.stringify({ content: "Identity v1 — Created by PKD", minAppVersion: 10100, changeNote: "initial" }),
    }),
    env,
    adminUser,
    "/api/v1/assistant/admin/prompts/identity_prompt"
  );
  assert.equal(pub1?.status, 201);
  const p1 = (await pub1!.json()) as any;
  assert.equal(p1.version, 1);

  // Publish v2 requiring newer app version 10200
  const pub2 = await handleAdminPromptRequest(
    new Request("https://example.com/api/v1/assistant/admin/prompts/identity_prompt", {
      method: "POST",
      body: JSON.stringify({ content: "Identity v2 — Future app", minAppVersion: 10200, changeNote: "future" }),
    }),
    env,
    adminUser,
    "/api/v1/assistant/admin/prompts/identity_prompt"
  );
  assert.equal(pub2?.status, 201);
  const p2 = (await pub2!.json()) as any;
  assert.equal(p2.version, 2);

  // Newer app sees v2
  const urlNew = new URL("https://example.com/api/v1/assistant/prompts/identity_prompt?appVersion=10200");
  const respNew = await handlePublicPromptRequest(new Request(urlNew), env, urlNew.pathname, urlNew);
  const bodyNew = (await respNew!.json()) as any;
  assert.equal(bodyNew.version, 2);
  assert.equal(bodyNew.source, "d1");

  // Older app falls back to default (since v1 is inactive and v2 needs 10200)
  const urlOld = new URL("https://example.com/api/v1/assistant/prompts/identity_prompt?appVersion=10106");
  const respOld = await handlePublicPromptRequest(new Request(urlOld), env, urlOld.pathname, urlOld);
  const bodyOld = (await respOld!.json()) as any;
  assert.equal(bodyOld.source, "default");

  // Rollback to v1
  const rb = await handleAdminPromptRequest(
    new Request("https://example.com/api/v1/assistant/admin/prompts/identity_prompt/rollback", {
      method: "POST",
      body: JSON.stringify({ targetVersion: 1, reason: "revert_test" }),
    }),
    env,
    adminUser,
    "/api/v1/assistant/admin/prompts/identity_prompt/rollback"
  );
  assert.equal(rb?.status, 200);
  const rbBody = (await rb!.json()) as any;
  assert.equal(rbBody.activeVersion, 1);

  // Now older app sees rolled-back v1
  const respAfter = await handlePublicPromptRequest(new Request(urlOld), env, urlOld.pathname, urlOld);
  const bodyAfter = (await respAfter!.json()) as any;
  assert.equal(bodyAfter.version, 1);
  assert.equal(bodyAfter.content, "Identity v1 — Created by PKD");

  // Audit table captured publish, publish, rollback
  const auditRows = db.prepare("SELECT action, version FROM prompt_admin_audit ORDER BY id ASC").all() as any[];
  assert.deepEqual(
    auditRows.map((r) => `${r.action}:${r.version}`),
    ["publish:1", "publish:2", "rollback:1"]
  );
});

test("invalid module keys and oversized prompt bodies are rejected", async () => {
  const { env } = createEnv("admin_uid_1");
  const badUrl = new URL("https://example.com/api/v1/assistant/prompts/nonexistent_module");
  const badGet = await handlePublicPromptRequest(new Request(badUrl), env, badUrl.pathname, badUrl);
  assert.equal(badGet?.status, 404);

  const oversized = await handleAdminPromptRequest(
    new Request("https://example.com/api/v1/assistant/admin/prompts/core_system_prompt", {
      method: "POST",
      body: JSON.stringify({ content: "x".repeat(16_001) }),
    }),
    env,
    adminUser,
    "/api/v1/assistant/admin/prompts/core_system_prompt"
  );
  assert.equal(oversized?.status, 400);
});
