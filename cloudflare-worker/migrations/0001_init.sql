-- NEXA ONE v1.1.4 D1 Schema Migration
-- Local-first invariant: never store raw SQLCipher memories or private API keys.

CREATE TABLE IF NOT EXISTS users_profile (
  uid TEXT PRIMARY KEY,
  first_name TEXT NOT NULL DEFAULT '',
  last_name TEXT NOT NULL DEFAULT '',
  voice_gender TEXT NOT NULL DEFAULT 'female',
  voice_preset TEXT NOT NULL DEFAULT 'warm',
  photo_url TEXT NOT NULL DEFAULT '',
  updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS user_preferences (
  uid TEXT PRIMARY KEY,
  theme_id TEXT NOT NULL DEFAULT 'cosmic_cyan_violet',
  auto_cycle INTEGER NOT NULL DEFAULT 0,
  enabled_languages TEXT NOT NULL DEFAULT '["en"]',
  silence_timeout_ms INTEGER NOT NULL DEFAULT 3500,
  headset_auto_route INTEGER NOT NULL DEFAULT 1,
  offline_speech_only INTEGER NOT NULL DEFAULT 0,
  updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS scheduled_items (
  id TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('ALARM', 'REMINDER')),
  title TEXT NOT NULL,
  trigger_at INTEGER NOT NULL,
  recurrence TEXT NOT NULL DEFAULT 'NONE',
  enabled INTEGER NOT NULL DEFAULT 1,
  updated_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_scheduled_uid_trigger ON scheduled_items (uid, trigger_at);

CREATE TABLE IF NOT EXISTS fcm_tokens (
  uid TEXT NOT NULL,
  token TEXT NOT NULL,
  platform TEXT NOT NULL DEFAULT 'android',
  updated_at INTEGER NOT NULL,
  PRIMARY KEY (uid, token)
);

CREATE TABLE IF NOT EXISTS prompt_revisions (
  prompt_version TEXT PRIMARY KEY,
  minimum_app_version TEXT NOT NULL,
  system_prompt TEXT NOT NULL,
  integrity_hash TEXT NOT NULL,
  updated_at INTEGER NOT NULL
);
