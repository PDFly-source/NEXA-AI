const allowedModels = new Set(["gemini-2.5-flash","gemini-2.0-flash","gemini-flash-latest"]);
const livePath = "/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";
const liveProxyPath = "/api/live/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";
const windows = new Map();

function json(data, status = 200, extra = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
      ...extra
    }
  });
}

function cors(request, env) {
  const origin = request.headers.get("Origin") || "";
  const allowed = (env.ALLOWED_ORIGINS || "").split(",").map(x => x.trim()).filter(Boolean);
  const headers = { "Vary": "Origin" };
  if (origin && (allowed.includes(origin) || allowed.includes("*"))) {
    headers["Access-Control-Allow-Origin"] = allowed.includes("*") ? "*" : origin;
    headers["Access-Control-Allow-Methods"] = "GET, POST, OPTIONS";
    headers["Access-Control-Allow-Headers"] = "Content-Type, x-nexa-gemini-key";
    headers["Access-Control-Max-Age"] = "600";
  }
  return headers;
}

function rateLimited(ip, limit = 60) {
  const now = Date.now();
  const slot = Math.floor(now / 60000);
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

function readUserKey(request) {
  const key = (request.headers.get("x-nexa-gemini-key") || "").trim();
  // Gemini AI Studio keys are expected to be non-empty and bounded.
  if (!key || key.length > 512 || /[\\r\\n]/.test(key)) return "";
  return key;
}

function googleHeaders(key, contentType) {
  const headers = new Headers({ "x-goog-api-key": key });
  if (contentType) headers.set("Content-Type", contentType);
  return headers;
}

function safeConfig(env) {
  return {
    service: "nexa-ai-gateway",
    apiVersion: 1,
    restModel: env.NEXA_REST_MODEL || "gemini-2.5-flash",
    liveModel: env.NEXA_LIVE_MODEL || "models/gemini-2.5-flash-native-audio-preview-09-2025",
    systemPrompt: env.NEXA_SYSTEM_PROMPT || "",
    voiceName: env.NEXA_VOICE_NAME || "Aoede",
    features: {
      liveVoiceProxy: true,
      apiKeySelfTest: true,
      remotePrompt: true,
      remoteModelConfig: true
    }
  };
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const headers = cors(request, env);

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers });
    }

    if (url.pathname === "/health" && request.method === "GET") {
      return json({ ok: true, service: "nexa-ai-gateway", providerKeyMode: "per-user-request", sharedGeminiSecretRequired: false }, 200, headers);
    }

    if (url.pathname === "/api/config" && request.method === "GET") {
      return json(safeConfig(env), 200, headers);
    }

    const ip = request.headers.get("CF-Connecting-IP") || "unknown";
    if (rateLimited(ip, 120)) return json({ error: "Rate limit exceeded. Retry later." }, 429, headers);

    if (url.pathname === "/api/self-test" && request.method === "POST") {
      const key = readUserKey(request);
      if (!key) return json({ ok: false, error: "Missing or invalid x-nexa-gemini-key header." }, 400, headers);
      try {
        const upstream = await fetch("https://generativelanguage.googleapis.com/v1beta/models", {
          method: "GET",
          headers: googleHeaders(key)
        });
        const payload = await upstream.text();
        let providerMessage = "";
        try { providerMessage = JSON.parse(payload)?.error?.message || ""; } catch {}
        return json({
          ok: upstream.ok,
          status: upstream.status,
          message: upstream.ok ? "Gemini API key validated." : (providerMessage || "Gemini rejected this API key."),
          provider: "Google AI Studio"
        }, upstream.ok ? 200 : 400, headers);
      } catch {
        return json({ ok: false, error: "Could not reach Gemini API. Retry later." }, 502, headers);
      }
    }

    if (url.pathname === liveProxyPath) {
      if (request.method !== "GET" || request.headers.get("Upgrade")?.toLowerCase() !== "websocket") {
        return json({ error: "WebSocket upgrade required." }, 426, headers);
      }
      const key = readUserKey(request);
      if (!key) return json({ error: "Missing or invalid x-nexa-gemini-key header." }, 401, headers);
      const upstreamHeaders = new Headers(request.headers);
      upstreamHeaders.delete("Host");
      upstreamHeaders.delete("Cookie");
      upstreamHeaders.delete("x-nexa-gemini-key");
      upstreamHeaders.set("x-goog-api-key", key);
      const upstreamUrl = "https://generativelanguage.googleapis.com" + livePath + "?key=" + encodeURIComponent(key);
      try {
        return await fetch(new Request(upstreamUrl, { method: "GET", headers: upstreamHeaders }));
      } catch {
        return json({ error: "Gemini Live connection failed." }, 502, headers);
      }
    }

    const match = url.pathname.match(/^\\/api\\/v1beta\\/models\\/([a-zA-Z0-9._-]+):generateContent$/);
    if (match && request.method === "POST") {
      const key = readUserKey(request);
      if (!key) return json({ error: "Missing or invalid x-nexa-gemini-key header." }, 401, headers);
      const model = match[1];
      if (!allowedModels.has(model)) return json({ error: "Model is not allowed." }, 400, headers);
      const raw = await request.text();
      if (raw.length > 1048576) return json({ error: "Request body too large." }, 413, headers);
      let body;
      try { body = JSON.parse(raw); } catch { return json({ error: "Invalid JSON." }, 400, headers); }
      if (!body || !Array.isArray(body.contents)) return json({ error: "Invalid Gemini request." }, 400, headers);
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
            "Cache-Control": "no-store",
            "X-Content-Type-Options": "nosniff",
            ...headers
          }
        });
      } catch {
        return json({ error: "Gemini request failed. Retry later." }, 502, headers);
      }
    }

    return json({ error: "Not found." }, 404, headers);
  }
};
