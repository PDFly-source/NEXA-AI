import {
  NOTIFICATION_CHANNEL_MAP,
  type Env,
  type NotificationCategoryKey,
} from "./types.ts";

interface ServiceAccount {
  client_email: string;
  private_key: string;
  token_uri?: string;
}

function uint8ToBase64Url(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function pemToPkcs8Bytes(pem: string): Uint8Array {
  const clean = pem
    .replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "")
    .replace(/\s+/g, "");
  const binary = atob(clean);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

export async function createGoogleOAuthAssertion(
  serviceAccount: ServiceAccount,
  nowSec = Math.floor(Date.now() / 1000)
): Promise<string> {
  const header = uint8ToBase64Url(
    new TextEncoder().encode(JSON.stringify({ alg: "RS256", typ: "JWT" }))
  );
  const claim = uint8ToBase64Url(
    new TextEncoder().encode(
      JSON.stringify({
        iss: serviceAccount.client_email,
        scope: "https://www.googleapis.com/auth/firebase.messaging",
        aud: serviceAccount.token_uri || "https://oauth2.googleapis.com/token",
        iat: nowSec,
        exp: nowSec + 3600,
      })
    )
  );
  const signingInput = `${header}.${claim}`;
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToPkcs8Bytes(serviceAccount.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const sig = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    key,
    new TextEncoder().encode(signingInput)
  );
  return `${signingInput}.${uint8ToBase64Url(new Uint8Array(sig))}`;
}

export async function fetchFcmAccessToken(
  serviceAccountJson: string,
  fetchFn: typeof fetch = fetch
): Promise<string | null> {
  const sa = JSON.parse(serviceAccountJson) as ServiceAccount;
  if (!sa.client_email || !sa.private_key) return null;
  const assertion = await createGoogleOAuthAssertion(sa);
  const resp = await fetchFn(sa.token_uri || "https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  if (!resp.ok) return null;
  const body = (await resp.json()) as { access_token?: string };
  return body.access_token ?? null;
}

export function buildFcmV1Payload(params: {
  token: string;
  title: string;
  body: string;
  category: NotificationCategoryKey;
  data?: Record<string, string>;
  dataOnly?: boolean;
}): Record<string, unknown> {
  const channelId = NOTIFICATION_CHANNEL_MAP[params.category] ?? "nexa_system_notifications";
  const mergedData: Record<string, string> = {
    category: params.category,
    channel_id: channelId,
    title: params.title,
    body: params.body,
    ...(params.data ?? {}),
  };
  if (params.dataOnly) {
    return {
      message: {
        token: params.token,
        data: mergedData,
        android: { priority: "HIGH" },
      },
    };
  }
  return {
    message: {
      token: params.token,
      notification: { title: params.title, body: params.body },
      data: mergedData,
      android: {
        priority: "HIGH",
        notification: { channel_id: channelId },
      },
    },
  };
}

export function isCategoryAllowedByPrefs(prefsJson: string, category: NotificationCategoryKey): boolean {
  if (!prefsJson || prefsJson === "{}") return true;
  try {
    const parsed = JSON.parse(prefsJson) as Record<string, unknown>;
    return parsed[category] !== false;
  } catch {
    return true;
  }
}

export async function dispatchFcmForUser(
  env: Env,
  params: {
    uid: string;
    category: NotificationCategoryKey;
    title: string;
    body: string;
    deviceId?: string;
    data?: Record<string, string>;
    idempotencyKey?: string;
    fetchFn?: typeof fetch;
  }
): Promise<{ accepted: number; failed: number; suppressed: number; error?: string }> {
  const fetchFn = params.fetchFn ?? fetch;
  const now = Date.now();
  const projectId = env.FIREBASE_PROJECT_ID || "nexa-ai-c0954";
  const channelId = NOTIFICATION_CHANNEL_MAP[params.category] ?? "nexa_system_notifications";

  if (!env.NEXA_D1) {
    return { accepted: 0, failed: 0, suppressed: 0, error: "D1 database not bound" };
  }

  const query = params.deviceId
    ? env.NEXA_D1.prepare(
        "SELECT id, device_id, fcm_token, preferences_json FROM device_tokens WHERE uid = ? AND device_id = ? AND is_valid = 1"
      ).bind(params.uid, params.deviceId)
    : env.NEXA_D1.prepare(
        "SELECT id, device_id, fcm_token, preferences_json FROM device_tokens WHERE uid = ? AND is_valid = 1"
      ).bind(params.uid);

  const tokens = (await query.all<{
    id: string;
    device_id: string;
    fcm_token: string;
    preferences_json: string;
  }>()).results ?? [];

  if (tokens.length === 0) {
    return { accepted: 0, failed: 0, suppressed: 0, error: "No active device tokens for UID" };
  }

  let accessToken: string | null = null;
  if (env.FIREBASE_SERVICE_ACCOUNT_JSON) {
    accessToken = await fetchFcmAccessToken(env.FIREBASE_SERVICE_ACCOUNT_JSON, fetchFn);
  }

  let accepted = 0;
  let failed = 0;
  let suppressed = 0;

  for (const row of tokens) {
    if (!isCategoryAllowedByPrefs(row.preferences_json, params.category)) {
      suppressed++;
      continue;
    }

    if (params.idempotencyKey) {
      const prior = await env.NEXA_D1.prepare(
        "SELECT id FROM notification_jobs WHERE uid = ? AND device_id = ? AND idempotency_key = ? AND status = 'accepted' LIMIT 1"
      )
        .bind(params.uid, row.device_id, params.idempotencyKey)
        .first<{ id: string }>();
      if (prior) {
        suppressed++;
        continue;
      }
    }

    const jobId = crypto.randomUUID();
    if (!accessToken) {
      failed++;
      await env.NEXA_D1.prepare(
        `INSERT INTO notification_jobs (id, uid, device_id, category, title, body, data_json, status, attempts, last_error, idempotency_key, created_at, updated_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, 'failed', 1, ?, ?, ?, ?)`
      )
        .bind(
          jobId,
          params.uid,
          row.device_id,
          params.category,
          params.title,
          params.body,
          JSON.stringify(params.data ?? {}),
          "FIREBASE_SERVICE_ACCOUNT_JSON missing or OAuth token failed",
          params.idempotencyKey ?? "",
          now,
          now
        )
        .run();
      continue;
    }

    const payload = buildFcmV1Payload({
      token: row.fcm_token,
      title: params.title,
      body: params.body,
      category: params.category,
      data: params.data,
    });

    const resp = await fetchFn(
      `https://fcm.googleapis.com/v1/projects/${projectId}/messages:send`,
      {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify(payload),
      }
    );

    if (resp.ok) {
      accepted++;
      await env.NEXA_D1.prepare(
        `INSERT INTO notification_jobs (id, uid, device_id, category, title, body, data_json, status, attempts, last_error, idempotency_key, created_at, updated_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, 'accepted', 1, '', ?, ?, ?)`
      )
        .bind(
          jobId,
          params.uid,
          row.device_id,
          params.category,
          params.title,
          params.body,
          JSON.stringify(params.data ?? {}),
          params.idempotencyKey ?? "",
          now,
          now
        )
        .run();
      await env.NEXA_D1.prepare(
        `INSERT INTO notification_history (id, uid, device_id, category, channel_id, title, body, delivery_state, created_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, 'accepted', ?)`
      )
        .bind(crypto.randomUUID(), params.uid, row.device_id, params.category, channelId, params.title, params.body, now)
        .run();
    } else {
      failed++;
      const errText = await resp.text();
      if (resp.status === 404 || errText.includes("UNREGISTERED") || errText.includes("INVALID_ARGUMENT")) {
        await env.NEXA_D1.prepare("UPDATE device_tokens SET is_valid = 0, updated_at = ? WHERE id = ? AND uid = ?")
          .bind(now, row.id, params.uid)
          .run();
      }
      await env.NEXA_D1.prepare(
        `INSERT INTO notification_history (id, uid, device_id, category, channel_id, title, body, delivery_state, error_detail, created_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, 'failed', ?, ?)`
      )
        .bind(crypto.randomUUID(), params.uid, row.device_id, params.category, channelId, params.title, params.body, errText.slice(0, 300), now)
        .run();
    }
  }

  return { accepted, failed, suppressed };
}
