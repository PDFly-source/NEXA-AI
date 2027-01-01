-- Durable per-device FCM idempotency reservations.
-- A unique key is claimed before the external FCM request is sent.
-- 'uncertain' deliberately blocks automatic replay when delivery outcome is unknown.
CREATE TABLE IF NOT EXISTS fcm_delivery_claims (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  device_id TEXT NOT NULL,
  idempotency_key TEXT NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('sending', 'accepted', 'failed', 'uncertain')),
  attempts INTEGER NOT NULL DEFAULT 1,
  last_error TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  UNIQUE (uid, device_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_fcm_claims_status_updated
  ON fcm_delivery_claims (status, updated_at);
