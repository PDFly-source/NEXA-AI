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
  resolveBackendComposedPrompt,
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

test("public prompts endpoint returns metadata only for all 12 modules and NEVER leaks raw content", async () => {
  const { env } = createEnv();
  const url = new URL("https://example.com/api/v1/assistant/prompts?appVersion=10106");
  const resp = await handlePublicPromptRequest(new Request(url), env, url.pathname, url);
  assert.ok(resp);
  assert.equal(resp.status, 200);
  const etag = resp.headers.get("ETag");
  assert.ok(etag);
  const rawText = await resp.text();
  const body = JSON.parse(rawText) as any;
  assert.equal(body.moduleCount, 12);
  assert.equal(body.backendManaged, true);
  for (const key of PROMPT_MODULE_KEYS) {
    assert.ok(body.modules[key], `Missing module ${key}`);
    assert.equal(body.modules[key].backendManaged, true);
    assert.equal("content" in body.modules[key], false, `Public response leaked content for ${key}`);
    assert.equal(body.modules[key].integrityHash.length, 64);
    assert.equal(
      rawText.includes(DEFAULT_PROMPT_MODULES[key]),
      false,
      `Raw prompt text leaked for ${key}`
    );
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

  const reqGet = new Request("https://example.com/api/v1/assistant/admin/prompts", { method: "GET" });
  const respGet = await handleAdminPromptRequest(reqGet, env, normalUser, "/api/v1/assistant/admin/prompts");
  assert.equal(respGet?.status, 403);

  const reqPost = new Request("https://example.com/api/v1/assistant/admin/prompts/identity_prompt", {
    method: "POST",
    body: JSON.stringify({ content: "Injected prompt attempt" }),
  });
  const respPost = await handleAdminPromptRequest(
    reqPost,
    env,
    normalUser,
    "/api/v1/assistant/admin/prompts/identity_prompt"
  );
  assert.equal(respPost?.status, 403);

  const { env: emptyAdminEnv } = createEnv("");
  assert.equal(isPromptAdmin(emptyAdminEnv, adminUser), false);
  const respEmpty = await handleAdminPromptRequest(
    reqGet,
    emptyAdminEnv,
    adminUser,
    "/api/v1/assistant/admin/prompts"
  );
  assert.equal(respEmpty?.status, 403);
});

test("admin publish, version compatibility, rollback, and backend-only prompt composition keep raw prompts strictly server-side", async () => {
  const { env, db } = createEnv("admin_uid_1");
  const secretPhrase = "INTERNAL_ADMIN_PROMPT_SECRET_991827";

  // Publish v1 for identity_prompt (minAppVersion 10100)
  const pub1 = await handleAdminPromptRequest(
    new Request("https://example.com/api/v1/assistant/admin/prompts/identity_prompt", {
      method: "POST",
      body: JSON.stringify({ content: `Identity v1 ${secretPhrase}`, minAppVersion: 10100, changeNote: "initial" }),
    }),
    env,
    adminUser,
    "/api/v1/assistant/admin/prompts/identity_prompt"
  );
  assert.equal(pub1?.status, 201);
  const p1 = (await pub1!.json()) as any;
  assert.equal(p1.version, 1);

  // Public single-module endpoint MUST NOT leak the secret phrase or content field
  const urlOld = new URL("https://example.com/api/v1/assistant/prompts/identity_prompt?appVersion=10106");
  const publicResp = await handlePublicPromptRequest(new Request(urlOld), env, urlOld.pathname, urlOld);
  const publicText = await publicResp!.text();
  assert.equal(publicText.includes(secretPhrase), false, "Secret admin prompt leaked via public endpoint!");
  const publicMeta = JSON.parse(publicText) as any;
  assert.equal(publicMeta.version, 1);
  assert.equal(publicMeta.source, "d1");
  assert.equal(publicMeta.backendManaged, true);
  assert.equal("content" in publicMeta, false);

  // Backend-only internal composer DOES receive the active Admin Prompt
  const composedV1 = await resolveBackendComposedPrompt(env, 10106, "text_to_nexa_prompt");
  assert.equal(composedV1.composedPrompt.includes(secretPhrase), true);
  assert.equal(composedV1.versions.identity_prompt, 1);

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
  assert.equal(((await pub2!.json()) as any).version, 2);

  // Older app metadata falls back to default (since v1 is inactive and v2 needs 10200)
  const respOld = await handlePublicPromptRequest(new Request(urlOld), env, urlOld.pathname, urlOld);
  const bodyOld = (await respOld!.json()) as any;
  assert.equal(bodyOld.source, "default");

  // Newer app sees v2 metadata only
  const urlNew = new URL("https://example.com/api/v1/assistant/prompts/identity_prompt?appVersion=10200");
  const respNew = await handlePublicPromptRequest(new Request(urlNew), env, urlNew.pathname, urlNew);
  const bodyNew = (await respNew!.json()) as any;
  assert.equal(bodyNew.version, 2);
  assert.equal(bodyNew.source, "d1");
  assert.equal("content" in bodyNew, false);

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
  assert.equal(((await rb!.json()) as any).activeVersion, 1);

  // Backend-only composer now resolves rolled-back v1 again
  const composedAfter = await resolveBackendComposedPrompt(env, 10106);
  assert.equal(composedAfter.composedPrompt.includes(secretPhrase), true);
  assert.equal(composedAfter.versions.identity_prompt, 1);

  // Audit table captured publish, publish, rollback
  const auditRows = db.prepare("SELECT action, version FROM prompt_admin_audit ORDER BY id ASC").all() as any[];
  assert.deepEqual(
    auditRows.map((r) => `${r.action}:${r.version}`),
    ["publish:1", "publish:2", "rollback:1"]
  );
});

test("invalid module keys and oversized prompt bodies are rejected without leaking prompt content", async () => {
  const { env } = createEnv("admin_uid_1");
  const badUrl = new URL("https://example.com/api/v1/assistant/prompts/nonexistent_module");
  const badGet = await handlePublicPromptRequest(new Request(badUrl), env, badUrl.pathname, badUrl);
  assert.equal(badGet?.status, 404);
  const badText = await badGet!.text();
  assert.equal(badText.includes("PKD"), false);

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
