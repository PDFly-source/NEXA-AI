const allowedModels = new Set(["gemini-2.5-flash","gemini-2.0-flash","gemini-flash-latest"]);
const LIVE_PATH = "/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";
const LIVE_PROXY_PATH = "/api/live/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";
const windows = new Map();

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store, no-cache, must-revalidate",
      "Pragma": "no-cache",
      "X-Content-Type-Options": "nosniff"
    }
  });
}

function rateLimited(ip, limit = 30) {
  const slot = Math.floor(Date.now() / 60000);
  const previous = windows.get(ip);
  const item = !previous || previous.slot !== slot
    ? { slot, count: 1 }
    : { slot, count: previous.count + 1 };
  windows.set(ip, item);
  if (windows.size > 5000) {
    for (const [key, value] of windows) if (value.slot < slot - 1) windows.delete(key);
  }
  return item.count > limit;
}

function safeEqual(a, b) {
  if (!a || !b || a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

function authorized(request) {
  const personal = request.headers.get("x-nexa-gemini-key") || "";
  return personal.length > 0 && personal.length <= 512 && !/[\r\n]/.test(personal);
}

function providerKey(request) {
  const personal = (request.headers.get("x-nexa-gemini-key") || "").trim();
  if (personal.length > 512 || /[\r\n]/.test(personal)) return "";
  return personal;
}

function googleHeaders(key, contentType) {
  const headers = new Headers({ "x-goog-api-key": key });
  if (contentType) headers.set("Content-Type", contentType);
  return headers;
}

function error(status, message) {
  return json({ error: message }, status);
}

async function readBodyLimited(request, maxBytes) {
  const declaredLength = Number(request.headers.get("Content-Length") || 0);
  if (declaredLength > maxBytes) {
    const err = new Error("BODY_TOO_LARGE");
    throw err;
  }
  if (!request.body) return "";
  const reader = request.body.getReader();
  const chunks = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > maxBytes) {
        await reader.cancel();
        const err = new Error("BODY_TOO_LARGE");
        throw err;
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }
  const bytes = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    bytes.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return new TextDecoder().decode(bytes);
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    if (request.method === "GET" && url.pathname === "/health") {
      return json({
        ok: true,
        service: "nexa-ai-gateway",
        gatewayAuthMode: "personal-key-only",
        providerSecretConfigured: Boolean(env.GEMINI_API_KEY)
      });
    }

    if (request.method === "OPTIONS") return new Response(null, { status: 204 });

    // Public, non-secret model metadata is available before key authentication.
    if (request.method === "GET" && url.pathname === "/api/config") {
      return json({
        service: "nexa-ai-gateway",
        apiVersion: 1,
        restModel: env.NEXA_REST_MODEL || "gemini-2.5-flash",
        liveModel: env.NEXA_LIVE_MODEL || "models/gemini-2.5-flash-native-audio-preview-09-2025",
        voiceName: env.NEXA_VOICE_NAME || "Aoede",
        features: { rest: true, liveVoice: true, personalKey: true, workerSecretFallback: false }
      });
    }

    // Non-secret model/feature configuration is public; never include provider credentials here.
    if (!authorized(request)) return error(401, "Add your personal Gemini key in NEXA settings.");

    const ip = request.headers.get("CF-Connecting-IP") || "unknown";
    if (rateLimited(ip)) return error(429, "Request limit reached. Retry in one minute.");

    const key = providerKey(request);
    if (!key) return error(401, "A personal Gemini key is required. Server-managed keys are disabled until authenticated accounts are implemented.");


    if (request.method === "POST" && url.pathname === "/api/self-test") {
      try {
        const upstream = await fetch("https://generativelanguage.googleapis.com/v1beta/models", {
          method: "GET",
          headers: googleHeaders(key)
        });
        if (upstream.ok) return json({ ok: true, message: "Gemini connection verified.", provider: "Google AI Studio" });
        const body = await upstream.json().catch(() => ({}));
        const message = body?.error?.message || "Gemini rejected the configured key.";
        return error(upstream.status, message);
      } catch {
        return error(502, "Gemini could not be reached. Retry later.");
      }
    }

    if (url.pathname === LIVE_PROXY_PATH) {
      if (request.method !== "GET" || request.headers.get("Upgrade")?.toLowerCase() !== "websocket") {
        return error(426, "WebSocket upgrade required.");
      }
      const upstreamUrl = "https://generativelanguage.googleapis.com" + LIVE_PATH;
      try {
        // Preserve the complete WebSocket handshake (Sec-WebSocket-Key/Version,
        // Connection, extensions and any negotiated protocol headers). Rebuilding
        // this request from only Upgrade breaks the RFC 6455 handshake on providers
        // that validate the client's handshake headers.
        const upstreamRequest = new Request(upstreamUrl, request);
        const upstreamHeaders = new Headers(upstreamRequest.headers);
        upstreamHeaders.delete("x-nexa-gemini-key");
        upstreamHeaders.set("x-goog-api-key", key);
        const proxiedRequest = new Request(upstreamRequest, { headers: upstreamHeaders });
        return await fetch(proxiedRequest);
      } catch {
        return error(502, "Gemini Live connection failed.");
      }
    }

    const match = url.pathname.match(/^\/api\/v1beta\/models\/([a-zA-Z0-9._-]+):generateContent$/);
    if (match && request.method === "POST") {
      const model = match[1];
      if (!allowedModels.has(model)) return error(400, "Model is not allowed.");
      let raw;
      try {
        raw = await readBodyLimited(request, 1048576);
      } catch (cause) {
        if (cause?.message === "BODY_TOO_LARGE") return error(413, "Request body too large.");
        return error(400, "Could not read request body.");
      }
      let body;
      try { body = JSON.parse(raw); } catch { return error(400, "Invalid JSON."); }
      if (!body || !Array.isArray(body.contents)) return error(400, "Invalid Gemini request.");
      try {
        const upstream = await fetch("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent", {
          method: "POST",
          headers: googleHeaders(key, "application/json"),
          body: JSON.stringify(body)
        });
        return new Response(upstream.body, {
          status: upstream.status,
          headers: {
            "Content-Type": upstream.headers.get("Content-Type") || "application/json",
            "Cache-Control": "no-store, no-cache, must-revalidate",
            "X-Content-Type-Options": "nosniff"
          }
        });
      } catch {
        return error(502, "Gemini request failed. Retry later.");
      }
    }

    return error(404, "Not found.");
  }
};
