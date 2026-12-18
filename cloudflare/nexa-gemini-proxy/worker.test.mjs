import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";

const source = await readFile(new URL("./worker.js", import.meta.url), "utf8");
const workerModule = await import("data:text/javascript;base64," + Buffer.from(source).toString("base64"));
const worker = workerModule.default;

function request(path, { method = "GET", headers = {}, body } = {}) {
  return new Request("https://nexa-test.invalid" + path, { method, headers, body });
}

test("health exposes only non-secret gateway mode", async () => {
  const response = await worker.fetch(request("/health"), {});
  const body = await response.json();
  assert.equal(response.status, 200);
  assert.equal(body.ok, true);
  assert.equal(body.gatewayAuthMode, "personal-key-only");
  assert.equal(Object.hasOwn(body, "providerSecretConfigured"), false);
});

test("config is public and explicitly disables shared-key fallback", async () => {
  const response = await worker.fetch(request("/api/config"), {});
  const body = await response.json();
  assert.equal(response.status, 200);
  assert.equal(body.features.personalKey, true);
  assert.equal(body.features.workerSecretFallback, false);
});

test("REST generation rejects missing personal key before provider fetch", async () => {
  const response = await worker.fetch(request("/api/v1beta/models/gemini-2.5-flash:generateContent", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ contents: [{ parts: [{ text: "hello" }] }] })
  }), {});
  assert.equal(response.status, 401);
});

test("REST rejects unapproved model and malformed payload", async () => {
  const keyHeaders = { "x-nexa-gemini-key": "test-personal-key", "content-type": "application/json" };
  const badModel = await worker.fetch(request("/api/v1beta/models/gemini-1.5-pro:generateContent", {
    method: "POST", headers: keyHeaders, body: JSON.stringify({ contents: [] })
  }), {});
  assert.equal(badModel.status, 400);

  const badBody = await worker.fetch(request("/api/v1beta/models/gemini-2.5-flash:generateContent", {
    method: "POST", headers: keyHeaders, body: "{not-json"
  }), {});
  assert.equal(badBody.status, 400);
});

test("REST forwards personal key only as Google provider header", async (t) => {
  const originalFetch = globalThis.fetch;
  t.after(() => { globalThis.fetch = originalFetch; });
  let upstreamRequest;
  globalThis.fetch = async (url, init) => {
    upstreamRequest = { url: String(url), headers: new Headers(init.headers), body: init.body };
    return new Response(JSON.stringify({ candidates: [{ content: { parts: [{ text: "ok" }] } }] }), {
      status: 200, headers: { "content-type": "application/json" }
    });
  };

  const response = await worker.fetch(request("/api/v1beta/models/gemini-2.5-flash:generateContent", {
    method: "POST",
    headers: { "content-type": "application/json", "x-nexa-gemini-key": "unit-test-key" },
    body: JSON.stringify({ contents: [{ parts: [{ text: "hello" }] }] })
  }), {});
  assert.equal(response.status, 200);
  assert.match(upstreamRequest.url, /generativelanguage\.googleapis\.com/);
  assert.equal(upstreamRequest.headers.get("x-goog-api-key"), "unit-test-key");
  assert.equal(upstreamRequest.headers.has("x-nexa-gemini-key"), false);
  assert.equal(upstreamRequest.headers.get("cache-control"), null);
});

test("response headers prevent caching and MIME sniffing", async () => {
  const response = await worker.fetch(request("/health"), {});
  assert.match(response.headers.get("cache-control"), /no-store/);
  assert.equal(response.headers.get("x-content-type-options"), "nosniff");
});

test("oversized personal-key headers are rejected", async () => {
  const response = await worker.fetch(request("/api/self-test", {
    method: "POST",
    headers: { "x-nexa-gemini-key": "k".repeat(513), "content-type": "application/json" },
    body: "{}"
  }), {});
  assert.equal(response.status, 401);
});

test("REST request body is capped at one mebibyte", async () => {
  const payload = JSON.stringify({ contents: [{ parts: [{ text: "x".repeat(1048576) }] }] });
  const response = await worker.fetch(request("/api/v1beta/models/gemini-2.5-flash:generateContent", {
    method: "POST",
    headers: { "x-nexa-gemini-key": "unit-test-key", "content-type": "application/json" },
    body: payload
  }), {});
  assert.equal(response.status, 413);
});

test("Live WebSocket proxy replaces personal-key header and preserves handshake headers", async (t) => {
  const originalFetch = globalThis.fetch;
  t.after(() => { globalThis.fetch = originalFetch; });
  let upstreamRequest;
  globalThis.fetch = async (input) => {
    upstreamRequest = input instanceof Request ? input : new Request(input);
    return new Response("mock websocket upstream", { status: 200 });
  };

  const response = await worker.fetch(request("/api/live/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent", {
    method: "GET",
    headers: {
      "connection": "Upgrade",
      "upgrade": "websocket",
      "sec-websocket-version": "13",
      "sec-websocket-key": "dGhlIHNhbXBsZSBub25jZQ==",
      "x-nexa-gemini-key": "live-test-personal-key"
    }
  }), {});

  assert.equal(response.status, 200);
  assert.equal(upstreamRequest.url, "https://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent");
  assert.equal(upstreamRequest.headers.get("x-goog-api-key"), "live-test-personal-key");
  assert.equal(upstreamRequest.headers.has("x-nexa-gemini-key"), false);
  assert.equal(upstreamRequest.headers.get("upgrade"), "websocket");
  assert.equal(upstreamRequest.headers.get("connection"), "Upgrade");
  assert.equal(upstreamRequest.headers.get("sec-websocket-version"), "13");
  assert.equal(upstreamRequest.headers.get("sec-websocket-key"), "dGhlIHNhbXBsZSBub25jZQ==");
});


test("Live WebSocket rejects missing personal key before upstream fetch", async (t) => {
  const originalFetch = globalThis.fetch;
  t.after(() => { globalThis.fetch = originalFetch; });
  let upstreamCalled = false;
  globalThis.fetch = async () => {
    upstreamCalled = true;
    return new Response("unexpected", { status: 200 });
  };

  const response = await worker.fetch(request("/api/live/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent", {
    method: "GET",
    headers: { "connection": "Upgrade", "upgrade": "websocket" }
  }), {});

  assert.equal(response.status, 401);
  assert.equal(upstreamCalled, false);
});

test("Live endpoint rejects non-WebSocket requests", async () => {
  const response = await worker.fetch(request("/api/live/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent", {
    method: "POST",
    headers: { "x-nexa-gemini-key": "unit-test-key" },
    body: "{}"
  }), {});

  assert.equal(response.status, 426);
});
