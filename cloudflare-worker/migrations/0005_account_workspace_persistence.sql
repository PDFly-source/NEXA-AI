-- NEXA ONE v1.1.5 — Persistent Account Workspace Collections (Todos, Notes, Expenses, Shopping, Learning, Automations)
-- Additive and idempotent: preserves all 0001..0004 tables and production data.
-- Storage invariants:
--   - Keyed strictly by verified Firebase/Google JWT sub (uid).
--   - Zero Firestore, zero Firebase Storage, zero Cloudflare R2.
--   - Supports per-record revisions, soft-delete tombstones, and conflict detection.

CREATE TABLE IF NOT EXISTS account_workspace_items (
  uid TEXT NOT NULL,
  collection TEXT NOT NULL CHECK (collection IN ('todo', 'note', 'expense', 'shopping', 'learning', 'automation_rule', 'plugin_config')),
  item_id TEXT NOT NULL,
  payload_json TEXT NOT NULL,
  revision INTEGER NOT NULL DEFAULT 1,
  deleted_at INTEGER,
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (uid, collection, item_id)
);

CREATE INDEX IF NOT EXISTS idx_account_workspace_uid_col_updated
  ON account_workspace_items (uid, collection, updated_at DESC);
