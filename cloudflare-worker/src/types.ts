export interface Env {
  FIREBASE_PROJECT_ID: string;
  MIN_APP_VERSION: string;
  CONFIGURATION_VERSION: string;
  REMINDER_DO?: DurableObjectNamespace;
  NEXA_D1?: D1Database;
  NEXA_KV?: KVNamespace;
  NEXA_TASK_QUEUE?: Queue<QueuedTaskMessage>;
  FIREBASE_SERVICE_ACCOUNT_JSON?: string;
  NEXA_DATA_MASTER_KEY?: string;
  NEXA_DATA_MASTER_KEY_ID?: string;
  NEXA_ADMIN_UIDS?: string;
}

export interface FirebaseJwtPayload {
  iss: string;
  aud: string;
  sub: string;
  exp: number;
  iat: number;
  email?: string;
}

export type NotificationCategoryKey =
  | "REMINDERS"
  | "ALARMS"
  | "AUTOMATION"
  | "TASK_COMPLETION"
  | "TASK_FAILURE"
  | "AI_RESPONSE"
  | "MEMORY_SYNC"
  | "BACKUP_COMPLETION"
  | "ACCOUNT_SECURITY"
  | "DEVICE_SYNC"
  | "SCHEDULED_SUMMARY"
  | "SYSTEM_STATUS"
  | "WAKE_SERVICE"
  | "APP_UPDATES";

export const NOTIFICATION_CHANNEL_MAP: Record<NotificationCategoryKey, string> = {
  REMINDERS: "nexa_fcm_reminders",
  ALARMS: "nexa_alarms",
  AUTOMATION: "nexa_automation_alerts",
  TASK_COMPLETION: "nexa_automation_alerts",
  TASK_FAILURE: "nexa_automation_alerts",
  AI_RESPONSE: "nexa_updates",
  MEMORY_SYNC: "nexa_system_notifications",
  BACKUP_COMPLETION: "nexa_system_notifications",
  ACCOUNT_SECURITY: "nexa_security_alerts",
  DEVICE_SYNC: "nexa_system_notifications",
  SCHEDULED_SUMMARY: "nexa_updates",
  SYSTEM_STATUS: "nexa_system_notifications",
  WAKE_SERVICE: "nexa_system_notifications",
  APP_UPDATES: "nexa_updates",
};

export interface QueuedTaskMessage {
  jobType: "execute_automation" | "dispatch_notification" | "sync_reminder";
  uid: string;
  resourceId: string;
  attempt?: number;
  idempotencyKey?: string;
}

export interface AutomationRecord {
  id: string;
  uid: string;
  title: string;
  prompt_or_action: string;
  schedule_type: "one_time" | "daily" | "weekly" | "monthly" | "custom" | "connectivity";
  cron_or_time: string;
  timezone: string;
  condition_json: string;
  status: "enabled" | "disabled" | "paused" | "completed" | "failed";
  next_run_at: number;
  last_run_at: number;
  retry_count: number;
  idempotency_key: string;
  created_at: number;
  updated_at: number;
  deleted_at: number | null;
}

export interface ReminderRecord {
  id: string;
  uid: string;
  title: string;
  kind: "ALARM" | "REMINDER";
  trigger_at: number;
  recurrence: "NONE" | "DAILY" | "WEEKDAYS" | "WEEKLY" | "MONTHLY";
  timezone: string;
  status: "active" | "paused" | "completed" | "snoozed" | "cancelled";
  snooze_until: number;
  idempotency_key: string;
  created_at: number;
  updated_at: number;
  deleted_at: number | null;
}
