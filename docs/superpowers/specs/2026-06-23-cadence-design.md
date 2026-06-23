# Cadence Design Spec

Date: 2026-06-23

## 1. Decision Summary

Cadence is a personal, online-first task and cadence management app. Version 1 starts from a TickTick-like task workflow, then adds a daily cadence panel as the first differentiated feature.

Confirmed direction:

- Product mode: personal single-user app, but code and data model keep `userId` boundaries for a future multi-user version.
- Deployment target: Cloudflare.
- Frontend: React + Vite + Tailwind CSS + shadcn/ui, deployed to Cloudflare Pages.
- Backend: standalone Cloudflare Worker API.
- Database: Cloudflare D1 with Drizzle ORM migrations.
- Reminder job: Cloudflare Cron Triggers call the Worker's `scheduled()` handler.
- Notification channel: Telegram Bot first, behind a notifier interface.
- Default desktop UI: three-column task workspace.
- Mobile support: desktop-first, mobile usable with bottom navigation and single-column detail views.

## 2. Architecture

The project should use a small monorepo:

```text
apps/
  web/       React + Vite frontend for Cloudflare Pages
  api/       Cloudflare Worker API, D1 access, cron reminders
packages/
  shared/    Shared types, validation schemas, date/repeat helpers
```

Runtime components:

- `apps/web` serves the application shell and calls the Worker API.
- `apps/api` handles authentication, task data, list/section/tag/custom-field APIs, reminder scanning, Telegram delivery, and JSON import/export.
- D1 stores application data.
- Cron Triggers run reminder scans every 5 minutes.
- Telegram notification is implemented as `TelegramNotifier`, behind a `Notifier` interface so WeCom or email can be added later.

All business operations derive `userId` from the authenticated session. The API must not accept client-supplied `userId`.

## 3. Functional Scope

Version 1 includes:

- Fixed administrator login, logout, and session persistence.
- Inbox, Today, Upcoming 7 Days, list views, tag views, and monthly calendar.
- Hierarchy: list -> section -> task.
- Tasks with title, notes, due date, start time placeholder, priority, status, reminder time, tags, checklist items, repeat rule, and custom field values.
- Lightweight custom fields: text, date, single select, number, boolean.
- Restricted drag sorting:
  - tasks can be reordered inside the same list and section;
  - sections and checklist items can be locally reordered;
  - cross-list movement uses menu actions, not cross-list drag.
- Advanced repeating tasks:
  - daily, weekly, monthly, yearly;
  - every N days/weeks/months;
  - specific weekdays;
  - month-end;
  - repeat after completion;
  - repeat by schedule.
- Cloud reminder delivery through Telegram Bot.
- Daily cadence panel with focus text, energy, mood, and short review.
- JSON export/import for personal backup and migration.

Version 1 does not include:

- Public registration or team collaboration.
- Full RRULE editor.
- Full offline-first sync or conflict resolution.
- Native mobile apps.
- Email or WeCom notification implementation.
- File uploads or real attachments.
- Complex schedule timeline view.
- Full recycle bin UI.

## 4. Page Structure

Routes:

- `/login`: administrator login.
- `/app/inbox`: inbox.
- `/app/today`: today view with daily cadence panel.
- `/app/upcoming`: next 7 days.
- `/app/lists/:listId`: list task view with sections.
- `/app/calendar`: monthly calendar.
- `/app/tags/:tagId`: tag filter view.
- `/app/settings`: account, notification, custom field, import/export settings.

Desktop layout:

- Left sidebar: Cadence, quick add, system views, lists, tags, settings.
- Middle panel: task list, grouped by section/date/list depending on view.
- Right panel: selected task details; if nothing is selected, show today's cadence summary.

Mobile layout:

- Single-column screens.
- Bottom navigation: Inbox, Today, Lists, Calendar, Settings.
- Task detail opens as a drawer or dedicated detail screen.
- Quick add remains visible and easy to reach.

## 5. Data Model

All main tables include `userId` except pure join rows where ownership is implied by referenced records. Foreign key validation should still enforce ownership at the application layer.

### `users`

- `id`
- `email`
- `passwordHash`
- `displayName`
- `role`
- `createdAt`
- `updatedAt`

### `sessions`

- `id`
- `userId`
- `tokenHash`
- `expiresAt`
- `createdAt`

### `lists`

- `id`
- `userId`
- `name`
- `color`
- `sortOrder`
- `archivedAt`
- `createdAt`
- `updatedAt`

### `sections`

- `id`
- `userId`
- `listId`
- `name`
- `sortOrder`
- `createdAt`
- `updatedAt`

### `tasks`

- `id`
- `userId`
- `listId`
- `sectionId`
- `title`
- `notes`
- `status`
- `priority`
- `dueDate`
- `startAt`
- `reminderAt`
- `completedAt`
- `sortOrder`
- `repeatRuleId`
- `createdAt`
- `updatedAt`
- `deletedAt`

### `checklist_items`

- `id`
- `userId`
- `taskId`
- `title`
- `checked`
- `sortOrder`
- `createdAt`
- `updatedAt`

### `tags`

- `id`
- `userId`
- `name`
- `color`

### `task_tags`

- `taskId`
- `tagId`

### `custom_field_definitions`

- `id`
- `userId`
- `listId`
- `name`
- `type`
- `optionsJson`
- `sortOrder`
- `createdAt`
- `updatedAt`

Allowed `type` values:

- `text`
- `date`
- `single_select`
- `number`
- `boolean`

### `custom_field_values`

- `id`
- `userId`
- `taskId`
- `fieldId`
- `valueJson`
- `updatedAt`

### `repeat_rules`

- `id`
- `userId`
- `mode`
- `frequency`
- `interval`
- `daysOfWeekJson`
- `dayOfMonth`
- `isMonthEnd`
- `createdAt`
- `updatedAt`

Allowed `mode` values:

- `after_completion`
- `by_schedule`

Allowed `frequency` values:

- `daily`
- `weekly`
- `monthly`
- `yearly`

### `reminder_deliveries`

- `id`
- `userId`
- `taskId`
- `reminderAt`
- `channel`
- `status`
- `attemptCount`
- `lastError`
- `sentAt`
- `createdAt`

The implementation should enforce one successful delivery per `taskId + reminderAt + channel`.

### `daily_cadences`

- `id`
- `userId`
- `date`
- `focusText`
- `energyLevel`
- `mood`
- `reviewText`
- `createdAt`
- `updatedAt`

### `import_export_jobs`

- `id`
- `userId`
- `type`
- `status`
- `summaryJson`
- `createdAt`
- `finishedAt`

## 6. API Design

API prefix: `/api`.

### Authentication

- `POST /api/auth/login`
  - Input: `email`, `password`.
  - Sets an HttpOnly Secure SameSite cookie on success.
- `POST /api/auth/logout`
  - Deletes the current session.
- `GET /api/auth/me`
  - Returns the current user.

### Tasks

- `GET /api/tasks?view=inbox|today|upcoming&listId=&tagId=&date=`
- `POST /api/tasks`
- `GET /api/tasks/:id`
- `PATCH /api/tasks/:id`
- `POST /api/tasks/:id/complete`
- `POST /api/tasks/:id/reopen`
- `DELETE /api/tasks/:id`

Completion behavior:

- If the task has an `after_completion` repeat rule, generate the next task from the completion date.
- If the task has a `by_schedule` repeat rule, generate the next task from the previous scheduled date.

### Lists, Sections, and Sorting

- `GET /api/lists`
- `POST /api/lists`
- `PATCH /api/lists/:id`
- `DELETE /api/lists/:id`
- `POST /api/lists/reorder`
- `POST /api/sections/reorder`
- `POST /api/tasks/reorder`

`POST /api/tasks/reorder` only reorders tasks inside the same list and section.

### Tags and Custom Fields

- `GET /api/tags`
- `POST /api/tags`
- `PATCH /api/tags/:id`
- `DELETE /api/tags/:id`
- `GET /api/lists/:listId/custom-fields`
- `POST /api/lists/:listId/custom-fields`
- `PATCH /api/custom-fields/:id`
- `DELETE /api/custom-fields/:id`

### Cadence

- `GET /api/cadences/:date`
- `PUT /api/cadences/:date`

### Calendar

- `GET /api/calendar/month?month=YYYY-MM`
- `GET /api/tasks?date=YYYY-MM-DD`

### Import and Export

- `GET /api/export`
  - Exports current user's application data.
  - Must not include password hashes, sessions, secrets, or notification tokens.
- `POST /api/import`
  - Validates the JSON first.
  - First version supports checked overwrite import, not complex merge.

## 7. Reminder Flow

The Worker scheduled handler runs every 5 minutes.

Selection criteria:

- `reminderAt <= now`
- `completedAt IS NULL`
- `deletedAt IS NULL`
- no successful `reminder_deliveries` row for the same task, reminder time, and channel
- retry count below the configured maximum

Processing:

1. Load due reminders in a bounded batch.
2. Send through `Notifier`.
3. Insert or update `reminder_deliveries`.
4. Store failure message and increment attempt count on error.
5. Never auto-complete a task when a reminder is sent.

Time handling:

- Store timestamps in UTC.
- Render using the user's selected timezone, defaulting to Asia/Shanghai for the personal version.
- Cron schedules are treated as UTC-triggered backend jobs.

## 8. Security

Required security constraints:

- Store password hashes only, never plaintext passwords.
- Store session token hashes server-side.
- Use HttpOnly Secure SameSite cookies for browser sessions.
- Keep `SESSION_SECRET`, Telegram Bot Token, and Telegram Chat ID in Cloudflare secrets or environment bindings.
- Do not include secrets, password hashes, or sessions in JSON export.
- All API handlers must derive ownership from session context.
- Import must validate schema and require explicit overwrite confirmation.

## 9. Validation Plan

Local checks:

- Frontend lint.
- Frontend typecheck.
- Frontend production build.
- Worker unit tests.
- Repeat-rule calculation tests.
- Reminder de-duplication tests.
- D1 local migration test.

End-to-end flows:

- Login -> create list -> create section -> create task -> complete task.
- Create reminder -> run scheduled handler -> verify Telegram delivery record.
- Create repeating task -> complete -> verify next task generation.
- Export JSON -> import into clean test database -> verify counts and key records.
- Mobile viewport smoke test for Inbox, Today, task detail, and Calendar.

## 10. Deployment Plan

Cloudflare Pages:

- Build `apps/web`.
- Deploy `apps/web/dist`.
- Configure API base URL.

Cloudflare Worker:

- Configure `wrangler.toml`.
- Bind D1 database.
- Configure Cron Trigger every 5 minutes.
- Configure required secrets.

D1:

- Generate Drizzle migrations.
- Apply migrations locally first.
- Apply migrations to remote D1 after local validation.
- Seed one administrator account for version 1.

## 11. Risks and Tradeoffs

- D1 uses SQLite semantics. This is fine for personal use, but complex search and high-concurrency use may require later changes.
- Custom fields and advanced repeat rules add meaningful MVP complexity. They need focused tests.
- Telegram delivery depends on Telegram API availability and network reachability.
- Mobile layout is not just CSS shrinkage; task detail editing needs dedicated responsive handling.
- JSON import overwrite is destructive and must be guarded by validation plus confirmation.

## 12. References

- Cloudflare Workers Cron Triggers: https://developers.cloudflare.com/workers/configuration/cron-triggers/
- Cloudflare D1: https://developers.cloudflare.com/d1/
- Drizzle ORM Cloudflare D1: https://orm.drizzle.team/docs/connect-cloudflare-d1
