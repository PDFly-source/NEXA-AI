-- NEXA ONE v1.1.5 — Account-Wise Cloudflare D1 Persistence Schema
-- Additive and idempotent: preserves all 0001/0002/0003 tables and production data.
-- Storage invariants:
--   - Firebase Authentication is used ONLY for identity (verified JWT sub = uid).
--   - No Firestore user-data storage, no Firebase Storage, no Cloudflare R2.
--   - Avatars up to 5 MiB are stored as 512 KiB binary BLOB chunks (NOT Base64).
--   - Private memories, notes, and API keys are stored as client-side AES-256-GCM ciphertext.

CREATE TABLE IF NOT EXISTS account_state (
  uid TEXT PRIMARY KEY,
  display_name TEXT NOT NULL DEFAULT '',
  first_name TEXT NOT NULL DEFAULT '',
  last_name TEXT NOT NULL DEFAULT '',
  email TEXT NOT NULL DEFAULT '',
  language TEXT NOT NULL DEFAULT 'en-IN',
  voice_gender TEXT NOT NULL DEFAULT 'female',
  voice_preset TEXT NOT NULL DEFAULT 'female_classic',
  timezone TEXT NOT NULL DEFAULT 'Asia/Kolkata',
  active_avatar_id TEXT NOT NULL DEFAULT '',
  preferences_json TEXT NOT NULL DEFAULT '{}',
  automation_settings_json TEXT NOT NULL DEFAULT '{}',
  local_brain_meta_json TEXT NOT NULL DEFAULT '{}',
  recovery_salt TEXT NOT NULL DEFAULT '',
  kdf_iterations INTEGER NOT NULL DEFAULT 120000,
  recovery_verifier TEXT NOT NULL DEFAULT '',
  recovery_iv TEXT NOT NULL DEFAULT '',
  schema_version INTEGER NOT NULL DEFAULT 5,
  sync_version INTEGER NOT NULL DEFAULT 1,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS user_avatars (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  mime_type TEXT NOT NULL CHECK (mime_type IN ('image/jpeg', 'image/png', 'image/webp')),
  byte_size INTEGER NOT NULL CHECK (byte_size > 0 AND byte_size <= 5242880),
  chunk_size INTEGER NOT NULL CHECK (chunk_size > 0 AND chunk_size <= 1048576),
  chunk_count INTEGER NOT NULL CHECK (chunk_count > 0),
  sha256_hex TEXT NOT NULL,
  width INTEGER NOT NULL DEFAULT 0,
  height INTEGER NOT NULL DEFAULT 0,
  status TEXT NOT NULL DEFAULT 'uploading' CHECK (status IN ('uploading', 'active', 'superseded', 'deleted')),
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  FOREIGN KEY (uid) REFERENCES account_state(uid) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_user_avatars_uid_status ON user_avatars (uid, status, updated_at DESC);

CREATE TABLE IF NOT EXISTS user_avatar_chunks (
  avatar_id TEXT NOT NULL,
  uid TEXT NOT NULL,
  chunk_index INTEGER NOT NULL CHECK (chunk_index >= 0),
  data BLOB NOT NULL,
  byte_size INTEGER NOT NULL CHECK (byte_size > 0 AND byte_size <= 1048576),
  sha256_hex TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (avatar_id, chunk_index),
  FOREIGN KEY (avatar_id) REFERENCES user_avatars(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_user_avatar_chunks_uid ON user_avatar_chunks (uid, avatar_id);

CREATE TABLE IF NOT EXISTS encrypted_memories (
  uid TEXT NOT NULL,
  source_key TEXT NOT NULL,
  kind TEXT NOT NULL DEFAULT 'fact',
  ciphertext_b64 TEXT NOT NULL,
  iv_b64 TEXT NOT NULL,
  algo TEXT NOT NULL DEFAULT 'AES-256-GCM',
  tags_json TEXT NOT NULL DEFAULT '[]',
  revision INTEGER NOT NULL DEFAULT 1,
  deleted_at INTEGER,
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (uid, source_key)
);

CREATE INDEX IF NOT EXISTS idx_encrypted_memories_uid_updated ON encrypted_memories (uid, updated_at DESC);

CREATE TABLE IF NOT EXISTS user_notes (
  id TEXT NOT NULL,
  uid TEXT NOT NULL,
  title_cipher_b64 TEXT NOT NULL,
  body_cipher_b64 TEXT NOT NULL,
  iv_b64 TEXT NOT NULL,
  algo TEXT NOT NULL DEFAULT 'AES-256-GCM',
  revision INTEGER NOT NULL DEFAULT 1,
  deleted_at INTEGER,
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (uid, id)
);

CREATE INDEX IF NOT EXISTS idx_user_notes_uid_updated ON user_notes (uid, updated_at DESC);

CREATE TABLE IF NOT EXISTS encrypted_api_keys (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  provider TEXT NOT NULL,
  key_label TEXT NOT NULL DEFAULT 'default',
  masked_hint TEXT NOT NULL DEFAULT '',
  ciphertext_b64 TEXT NOT NULL,
  iv_b64 TEXT NOT NULL,
  algo TEXT NOT NULL DEFAULT 'AES-256-GCM',
  selected_model TEXT NOT NULL DEFAULT '',
  status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'disabled', 'revoked')),
  revision INTEGER NOT NULL DEFAULT 1,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  deleted_at INTEGER,
  UNIQUE (uid, provider, key_label)
);

CREATE INDEX IF NOT EXISTS idx_encrypted_api_keys_uid ON encrypted_api_keys (uid, status);

CREATE TABLE IF NOT EXISTS plugin_states (
  uid TEXT NOT NULL,
  plugin_id TEXT NOT NULL,
  enabled INTEGER NOT NULL DEFAULT 0,
  config_json TEXT NOT NULL DEFAULT '{}',
  last_status TEXT NOT NULL DEFAULT 'ADD',
  last_result_summary TEXT NOT NULL DEFAULT '',
  last_executed_at INTEGER NOT NULL DEFAULT 0,
  revision INTEGER NOT NULL DEFAULT 1,
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (uid, plugin_id)
);

CREATE INDEX IF NOT EXISTS idx_plugin_states_uid ON plugin_states (uid, enabled);

CREATE TABLE IF NOT EXISTS reminder_backups (
  uid TEXT NOT NULL,
  reminder_id TEXT NOT NULL,
  payload_json TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'ACTIVE',
  revision INTEGER NOT NULL DEFAULT 1,
  deleted_at INTEGER,
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (uid, reminder_id)
);

CREATE INDEX IF NOT EXISTS idx_reminder_backups_uid_updated ON reminder_backups (uid, updated_at DESC);

CREATE TABLE IF NOT EXISTS account_sync_audit (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  entity_type TEXT NOT NULL,
  action TEXT NOT NULL,
  sync_version INTEGER NOT NULL,
  created_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_account_sync_audit_uid ON account_sync_audit (uid, created_at DESC);
