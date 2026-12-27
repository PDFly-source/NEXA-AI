-- Additive migration 0007: Modular Remote Prompt Management for NEXA ONE
-- NOTE: Do NOT apply to production without explicit owner deployment approval.
-- Preserves all existing tables and records (0001..0006 untouched).

CREATE TABLE IF NOT EXISTS prompt_modules (
  module_key TEXT NOT NULL,
  version INTEGER NOT NULL,
  content TEXT NOT NULL,
  integrity_hash TEXT NOT NULL,
  min_app_version INTEGER NOT NULL DEFAULT 10100,
  knowledge_version TEXT NOT NULL DEFAULT '2026.12.27-v1',
  is_active INTEGER NOT NULL DEFAULT 1,
  change_note TEXT NOT NULL DEFAULT '',
  updated_by_uid TEXT NOT NULL DEFAULT 'system',
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (module_key, version)
);

CREATE INDEX IF NOT EXISTS idx_prompt_modules_active
  ON prompt_modules (module_key, is_active, version DESC);

CREATE TABLE IF NOT EXISTS prompt_admin_audit (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  actor_uid TEXT NOT NULL,
  action TEXT NOT NULL,
  module_key TEXT NOT NULL,
  version INTEGER NOT NULL,
  previous_version INTEGER,
  reason TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_prompt_admin_audit_time
  ON prompt_admin_audit (created_at DESC);
