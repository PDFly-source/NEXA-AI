-- NEXA ONE Cloud Intelligence Backend — D1 Schema v2
-- Preserves all 0001_init.sql tables and adds full UID-scoped automation,
-- device registration, FCM HTTP v1 job tracking, reminders, and diagnostics.

CREATE TABLE IF NOT EXISTS users (
  uid TEXT PRIMARY KEY,
  email TEXT NOT NULL DEFAULT '',
  display_name TEXT NOT NULL DEFAULT '',
  timezone TEXT NOT NULL DEFAULT 'Asia/Kolkata',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS devices (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  device_model TEXT NOT NULL DEFAULT '',
  android_version TEXT NOT NULL DEFAULT '',
  app_version TEXT NOT NULL DEFAULT '1.1.4',
  timezone TEXT NOT NULL DEFAULT 'Asia/Kolkata',
  status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'logged_out', 'revoked')),
  last_active_at INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  deleted_at INTEGER
);

CREATE INDEX IF NOT EXISTS idx_devices_uid_status ON devices (uid, status);

CREATE TABLE IF NOT EXISTS device_tokens (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  device_id TEXT NOT NULL,
  fcm_token TEXT NOT NULL,
  preferences_json TEXT NOT NULL DEFAULT '{}',
  is_valid INTEGER NOT NULL DEFAULT 1,
  token_updated_at INTEGER NOT NULL,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  UNIQUE (uid, fcm_token)
);

CREATE INDEX IF NOT EXISTS idx_device_tokens_uid_valid ON device_tokens (uid, is_valid);

CREATE TABLE IF NOT EXISTS automations (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  title TEXT NOT NULL,
  prompt_or_action TEXT NOT NULL,
  schedule_type TEXT NOT NULL CHECK (schedule_type IN ('one_time', 'daily', 'weekly', 'monthly', 'custom', 'connectivity')),
  cron_or_time TEXT NOT NULL DEFAULT '',
  timezone TEXT NOT NULL DEFAULT 'Asia/Kolkata',
  condition_json TEXT NOT NULL DEFAULT '{}',
  status TEXT NOT NULL DEFAULT 'enabled' CHECK (status IN ('enabled', 'disabled', 'paused', 'completed', 'failed')),
  next_run_at INTEGER NOT NULL DEFAULT 0,
  last_run_at INTEGER NOT NULL DEFAULT 0,
  retry_count INTEGER NOT NULL DEFAULT 0,
  idempotency_key TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  deleted_at INTEGER
);

CREATE INDEX IF NOT EXISTS idx_automations_uid_status_next ON automations (uid, status, next_run_at);
CREATE UNIQUE INDEX IF NOT EXISTS idx_automations_uid_idem ON automations (uid, idempotency_key) WHERE idempotency_key != '';

CREATE TABLE IF NOT EXISTS automation_steps (
  id TEXT PRIMARY KEY,
  automation_id TEXT NOT NULL,
  uid TEXT NOT NULL,
  step_order INTEGER NOT NULL,
  step_type TEXT NOT NULL,
  payload_json TEXT NOT NULL DEFAULT '{}',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_automation_steps_auto ON automation_steps (automation_id, step_order);

CREATE TABLE IF NOT EXISTS scheduled_tasks (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  automation_id TEXT,
  task_type TEXT NOT NULL,
  payload_json TEXT NOT NULL DEFAULT '{}',
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'running', 'succeeded', 'failed', 'dead_letter')),
  scheduled_for INTEGER NOT NULL,
  attempts INTEGER NOT NULL DEFAULT 0,
  max_attempts INTEGER NOT NULL DEFAULT 3,
  last_error TEXT NOT NULL DEFAULT '',
  idempotency_key TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_scheduled_tasks_due ON scheduled_tasks (status, scheduled_for);
CREATE UNIQUE INDEX IF NOT EXISTS idx_scheduled_tasks_idem ON scheduled_tasks (uid, idempotency_key) WHERE idempotency_key != '';

CREATE TABLE IF NOT EXISTS reminders (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  title TEXT NOT NULL,
  kind TEXT NOT NULL DEFAULT 'REMINDER' CHECK (kind IN ('ALARM', 'REMINDER')),
  trigger_at INTEGER NOT NULL,
  recurrence TEXT NOT NULL DEFAULT 'NONE' CHECK (recurrence IN ('NONE', 'DAILY', 'WEEKDAYS', 'WEEKLY', 'MONTHLY')),
  timezone TEXT NOT NULL DEFAULT 'Asia/Kolkata',
  status TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'paused', 'completed', 'snoozed', 'cancelled')),
  snooze_until INTEGER NOT NULL DEFAULT 0,
  idempotency_key TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  deleted_at INTEGER
);

CREATE INDEX IF NOT EXISTS idx_reminders_uid_status_trigger ON reminders (uid, status, trigger_at);
CREATE UNIQUE INDEX IF NOT EXISTS idx_reminders_uid_idem ON reminders (uid, idempotency_key) WHERE idempotency_key != '';

CREATE TABLE IF NOT EXISTS alarm_records (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  device_id TEXT NOT NULL DEFAULT '',
  reminder_id TEXT NOT NULL DEFAULT '',
  title TEXT NOT NULL,
  hour INTEGER NOT NULL,
  minute INTEGER NOT NULL,
  trigger_at INTEGER NOT NULL,
  recurrence TEXT NOT NULL DEFAULT 'NONE',
  enabled INTEGER NOT NULL DEFAULT 1,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  deleted_at INTEGER
);

CREATE INDEX IF NOT EXISTS idx_alarm_records_uid ON alarm_records (uid, enabled);

CREATE TABLE IF NOT EXISTS notification_jobs (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  device_id TEXT,
  category TEXT NOT NULL,
  title TEXT NOT NULL,
  body TEXT NOT NULL,
  data_json TEXT NOT NULL DEFAULT '{}',
  status TEXT NOT NULL DEFAULT 'queued' CHECK (status IN ('queued', 'accepted', 'failed', 'suppressed')),
  attempts INTEGER NOT NULL DEFAULT 0,
  last_error TEXT NOT NULL DEFAULT '',
  idempotency_key TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_notif_jobs_uid_status ON notification_jobs (uid, status, created_at);

CREATE TABLE IF NOT EXISTS notification_history (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  device_id TEXT,
  category TEXT NOT NULL,
  channel_id TEXT NOT NULL,
  title TEXT NOT NULL,
  body TEXT NOT NULL,
  delivery_state TEXT NOT NULL DEFAULT 'accepted',
  error_detail TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_notif_history_uid_time ON notification_history (uid, created_at DESC);

CREATE TABLE IF NOT EXISTS task_execution_logs (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  task_id TEXT NOT NULL,
  automation_id TEXT,
  status TEXT NOT NULL,
  message TEXT NOT NULL DEFAULT '',
  duration_ms INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_task_logs_uid_time ON task_execution_logs (uid, created_at DESC);

CREATE TABLE IF NOT EXISTS sync_metadata (
  uid TEXT NOT NULL,
  entity_type TEXT NOT NULL,
  last_synced_at INTEGER NOT NULL,
  etag TEXT NOT NULL DEFAULT '',
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (uid, entity_type)
);
