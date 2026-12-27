-- NEXA ONE v1.1.5 — Account-Bound Envelope Encryption Keys (Zero-Manual-Passphrase Recovery)
-- Additive and idempotent: preserves all 0001..0005 tables and existing encrypted records.
-- Security notes:
--   - Stores ONLY the per-account random 256-bit DEK wrapped (AES-256-GCM with AAD = "nexa-dek-v2:<uid>")
--     under the Cloudflare Worker secret NEXA_DATA_MASTER_KEY.
--   - Never stores plaintext DEKs, plaintext API keys, plaintext memories, or the master key in D1.
--   - Provides encryption at rest with strict JWT sub access control (NOT E2E against Worker operator).

CREATE TABLE IF NOT EXISTS account_encryption_keys (
  uid TEXT PRIMARY KEY,
  wrapped_dek_b64 TEXT NOT NULL,
  wrap_iv_b64 TEXT NOT NULL,
  key_version INTEGER NOT NULL DEFAULT 1,
  algo TEXT NOT NULL DEFAULT 'AES-256-GCM-ENV-V2',
  master_key_id TEXT NOT NULL DEFAULT 'v1',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  FOREIGN KEY (uid) REFERENCES account_state(uid) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_account_encryption_keys_updated
  ON account_encryption_keys (updated_at DESC);
