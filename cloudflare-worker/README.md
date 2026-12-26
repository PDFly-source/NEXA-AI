# NEXA ONE — Canonical Cloudflare Worker (`nexa-push-reminder`)

Single canonical Cloudflare Worker entry point (`src/index.ts`, `wrangler.toml`) for NEXA ONE v1.1.4.

## Post-Deploy Scheduler Bootstrap (One-Time)

If enabled automations already exist in D1 (`automations` table) before the Durable Object global alarm has been initialized, run an authenticated `POST` request once after deployment:

```bash
curl -sS -X POST https://nexa-push-reminder.sbn50088.workers.dev/api/v1/assistant/automations/bootstrap \
  -H "Authorization: Bearer $FIREBASE_ID_TOKEN"
```

This idempotently reconciles the global `REMINDER_DO` (`nexa-global-automation-scheduler`) alarm to the earliest due `enabled` automation and re-enqueues any stale `pending`/`failed` outbox tasks in `scheduled_tasks`.

## Scheduling & Execution Semantics

- **Supported `scheduleType` values:** `one_time`, `daily`, `weekly`, `monthly`, `custom`, `connectivity`.
- **Timezones:** Validated via `Intl.DateTimeFormat` (defaults to `Asia/Kolkata`). `daily`, `weekly`, and `monthly` schedules preserve local wall-clock time across DST transitions.
- **Custom schedules:** `scheduleType: "custom"` accepts an explicit `nextRunAt` epoch timestamp or `cronOrTime` formatted as `interval:<N>m` / `every:<N>h`. Arbitrary 5-field cron expressions are explicitly rejected with `HTTP 400`.
- **Queue Execution Scope:** Currently, `queue()` executes `execute_automation` tasks by dispatching an FCM `TASK_COMPLETION` notification (`NexaNotificationCategory`) and recording `task_execution_logs`. Arbitrary `prompt_or_action` instructions are executed on-device in NEXA, not interpreted in the Worker.
