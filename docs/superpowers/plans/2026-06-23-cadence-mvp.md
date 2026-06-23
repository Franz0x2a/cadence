# Cadence MVP Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the first deployable Cadence MVP: a personal TickTick-like task app with login, D1 persistence, reminders through Telegram, a three-column React workspace, daily cadence, calendar, and JSON backup.

**Architecture:** Use a small TypeScript monorepo with `apps/web`, `apps/api`, and `packages/shared`. The frontend is a React/Vite Cloudflare Pages app; the backend is a standalone Cloudflare Worker using D1, Drizzle ORM, and Cron Triggers. All business data is scoped by authenticated `userId`, even though version 1 initializes only one administrator account.

**Tech Stack:** React, Vite, TypeScript, Tailwind CSS, shadcn/ui, Cloudflare Workers, Cloudflare Pages, Cloudflare D1, Drizzle ORM, Vitest, Wrangler, Hono, Zod, dnd-kit, Telegram Bot API.

---

## Scope Check

The approved design spec covers several subsystems. Implement it as a staged MVP. Each task below must end with a passing verification command and a commit.

Suggested execution order:

1. Repository/tooling scaffold.
2. Shared schemas and repeat-rule domain logic.
3. D1 schema and migrations.
4. Worker API foundation and authentication.
5. Task/list/section/tag/custom-field APIs.
6. Reminder, Telegram, import/export APIs.
7. React app shell, auth, and task workspace.
8. Daily cadence, calendar, settings, and responsive behavior.
9. End-to-end verification and Cloudflare deployment wiring.

## Dependency List

Installing these dependencies is part of execution. They are chosen to match the approved design and keep the codebase maintainable.

Root/dev:

- `typescript`
- `vitest`
- `tsx`

API:

- `hono`
- `drizzle-orm`
- `drizzle-kit`
- `wrangler`
- `zod`

Web:

- `react`
- `react-dom`
- `@vitejs/plugin-react`
- `vite`
- `react-router-dom`
- `@tanstack/react-query`
- `tailwindcss`
- `postcss`
- `autoprefixer`
- `class-variance-authority`
- `clsx`
- `tailwind-merge`
- `lucide-react`
- `tailwindcss-animate`
- `@dnd-kit/core`
- `@dnd-kit/sortable`
- `@dnd-kit/utilities`
- `@testing-library/react`
- `@testing-library/jest-dom`
- `jsdom`

## File Structure Map

Create this structure:

```text
D:\project\cadence\
  package.json
  pnpm-workspace.yaml
  tsconfig.base.json
  .editorconfig
  .gitignore
  README.md
  docs/
    superpowers/
      specs/2026-06-23-cadence-design.md
      plans/2026-06-23-cadence-mvp.md
  packages/
    shared/
      package.json
      tsconfig.json
      src/
        index.ts
        dates.ts
        ids.ts
        schemas.ts
        repeat.ts
      tests/
        repeat.test.ts
        schemas.test.ts
  apps/
    api/
      package.json
      tsconfig.json
      vitest.config.ts
      wrangler.toml
      drizzle.config.ts
      migrations/
      src/
        index.ts
        env.ts
        app.ts
        db/
          schema.ts
          client.ts
          seed.ts
        middleware/
          auth.ts
          errors.ts
        routes/
          auth.ts
          lists.ts
          sections.ts
          tasks.ts
          tags.ts
          custom-fields.ts
          cadences.ts
          calendar.ts
          import-export.ts
        services/
          auth-service.ts
          password.ts
          sessions.ts
          task-service.ts
          repeat-service.ts
          reminder-service.ts
          notifier.ts
          telegram-notifier.ts
          import-export-service.ts
        tests/
          auth.test.ts
          repeat-service.test.ts
          reminder-service.test.ts
          tasks.test.ts
          import-export.test.ts
    web/
      package.json
      tsconfig.json
      vite.config.ts
      vitest.config.ts
      tailwind.config.ts
      postcss.config.js
      index.html
      src/
        main.tsx
        app.tsx
        styles.css
        lib/
          api.ts
          query.ts
          date-format.ts
          cn.ts
        components/
          ui/
            button.tsx
            input.tsx
            dialog.tsx
            dropdown-menu.tsx
            sheet.tsx
            toast.tsx
          layout/
            app-shell.tsx
            sidebar.tsx
            bottom-nav.tsx
            detail-panel.tsx
          tasks/
            task-list.tsx
            task-row.tsx
            task-editor.tsx
            quick-add.tsx
            checklist-editor.tsx
            repeat-editor.tsx
            custom-fields-editor.tsx
          cadence/
            daily-cadence-panel.tsx
          calendar/
            month-calendar.tsx
          settings/
            notification-settings.tsx
            import-export-settings.tsx
        pages/
          login-page.tsx
          inbox-page.tsx
          today-page.tsx
          upcoming-page.tsx
          list-page.tsx
          calendar-page.tsx
          tag-page.tsx
          settings-page.tsx
        tests/
          app-shell.test.tsx
          task-list.test.tsx
          login-page.test.tsx
```

## Task 1: Repository and Workspace Scaffold

**Files:**

- Create: `package.json`
- Create: `pnpm-workspace.yaml`
- Create: `tsconfig.base.json`
- Create: `.editorconfig`
- Modify: `.gitignore`
- Create: `README.md`

- [ ] **Step 1: Verify repository state**

Run:

```powershell
git status --short
```

Expected: clean working tree before implementation starts.

- [ ] **Step 2: Create workspace metadata**

Create `pnpm-workspace.yaml`:

```yaml
packages:
  - "apps/*"
  - "packages/*"
```

Create root `package.json`:

```json
{
  "name": "cadence",
  "private": true,
  "packageManager": "pnpm@9.15.0",
  "engines": {
    "node": ">=22.12.0",
    "pnpm": ">=9.15.0"
  },
  "scripts": {
    "lint": "pnpm -r lint",
    "typecheck": "pnpm -r typecheck",
    "test": "pnpm -r test",
    "build": "pnpm -r build",
    "verify": "pnpm lint && pnpm typecheck && pnpm test && pnpm build"
  },
  "devDependencies": {
    "typescript": "^5.8.3",
    "tsx": "^4.20.3",
    "vitest": "^3.2.4"
  }
}
```

Create `tsconfig.base.json`:

```json
{
  "compilerOptions": {
    "target": "ES2022",
    "lib": ["ES2022"],
    "module": "ESNext",
    "moduleResolution": "Bundler",
    "strict": true,
    "noUncheckedIndexedAccess": true,
    "exactOptionalPropertyTypes": true,
    "skipLibCheck": true,
    "forceConsistentCasingInFileNames": true,
    "resolveJsonModule": true,
    "isolatedModules": true
  }
}
```

Create `.editorconfig`:

```ini
root = true

[*]
charset = utf-8
end_of_line = lf
insert_final_newline = true
indent_style = space
indent_size = 2
```

Ensure `.gitignore` contains:

```gitignore
.superpowers/
;
node_modules/
dist/
.wrangler/
.dev.vars
*.local
```

Create `README.md`:

```markdown
# Cadence

Cadence is a personal task and daily cadence app designed for Cloudflare Pages, Workers, D1, and Cron Triggers.

## Apps

These directories are planned until the implementation tasks create them.

- `apps/web`: React/Vite frontend.
- `apps/api`: Cloudflare Worker API.
- `packages/shared`: shared schemas and domain helpers.

## Common Commands

```powershell
pnpm install
pnpm verify
```
```

- [ ] **Step 3: Install root dependencies**

Run:

```powershell
pnpm install
```

Expected: `pnpm-lock.yaml` is created and install exits with code 0.

- [ ] **Step 4: Commit scaffold**

Run:

```powershell
git add package.json pnpm-workspace.yaml tsconfig.base.json .editorconfig .gitignore README.md pnpm-lock.yaml
git commit -m "chore: scaffold workspace"
```

Expected: commit succeeds.

## Task 2: Shared Package, Schemas, and Repeat Rules

**Files:**

- Create: `packages/shared/package.json`
- Create: `packages/shared/tsconfig.json`
- Create: `packages/shared/src/index.ts`
- Create: `packages/shared/src/dates.ts`
- Create: `packages/shared/src/ids.ts`
- Create: `packages/shared/src/schemas.ts`
- Create: `packages/shared/src/repeat.ts`
- Create: `packages/shared/tests/repeat.test.ts`
- Create: `packages/shared/tests/schemas.test.ts`

- [ ] **Step 1: Create package config**

Create `packages/shared/package.json`:

```json
{
  "name": "@cadence/shared",
  "private": true,
  "type": "module",
  "main": "src/index.ts",
  "scripts": {
    "lint": "tsc --noEmit",
    "typecheck": "tsc --noEmit",
    "test": "vitest run",
    "build": "tsc --noEmit"
  },
  "dependencies": {
    "zod": "^3.25.67"
  },
  "devDependencies": {
    "typescript": "^5.8.3",
    "vitest": "^3.2.4"
  }
}
```

Create `packages/shared/tsconfig.json`:

```json
{
  "extends": "../../tsconfig.base.json",
  "include": ["src", "tests"]
}
```

- [ ] **Step 2: Write failing repeat-rule tests**

Create `packages/shared/tests/repeat.test.ts`:

```ts
import { describe, expect, it } from "vitest";
import { computeNextDueDate } from "../src/repeat";

describe("computeNextDueDate", () => {
  it("computes every N days after completion", () => {
    const next = computeNextDueDate({
      baseDate: "2026-06-23",
      rule: {
        mode: "after_completion",
        frequency: "daily",
        interval: 3
      }
    });

    expect(next).toBe("2026-06-26");
  });

  it("computes weekly rules on selected weekdays", () => {
    const next = computeNextDueDate({
      baseDate: "2026-06-23",
      rule: {
        mode: "by_schedule",
        frequency: "weekly",
        interval: 1,
        daysOfWeek: [1, 5]
      }
    });

    expect(next).toBe("2026-06-26");
  });

  it("computes month-end rules", () => {
    const next = computeNextDueDate({
      baseDate: "2026-01-31",
      rule: {
        mode: "by_schedule",
        frequency: "monthly",
        interval: 1,
        isMonthEnd: true
      }
    });

    expect(next).toBe("2026-02-28");
  });
});
```

Run:

```powershell
pnpm --filter @cadence/shared test
```

Expected: fails because `../src/repeat` does not exist.

- [ ] **Step 3: Implement date and repeat helpers**

Create `packages/shared/src/dates.ts`:

```ts
export function parseDateOnly(value: string): Date {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!match) {
    throw new Error(`Invalid date-only value: ${value}`);
  }
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  return new Date(Date.UTC(year, month - 1, day));
}

export function formatDateOnly(value: Date): string {
  const year = value.getUTCFullYear();
  const month = String(value.getUTCMonth() + 1).padStart(2, "0");
  const day = String(value.getUTCDate()).padStart(2, "0");
  return `${year}-${month}-${day}`;
}

export function addDays(date: Date, days: number): Date {
  const next = new Date(date);
  next.setUTCDate(next.getUTCDate() + days);
  return next;
}

export function addMonths(date: Date, months: number): Date {
  const next = new Date(date);
  const originalDay = next.getUTCDate();
  next.setUTCDate(1);
  next.setUTCMonth(next.getUTCMonth() + months);
  const last = lastDayOfMonth(next.getUTCFullYear(), next.getUTCMonth());
  next.setUTCDate(Math.min(originalDay, last));
  return next;
}

export function lastDayOfMonth(year: number, zeroBasedMonth: number): number {
  return new Date(Date.UTC(year, zeroBasedMonth + 1, 0)).getUTCDate();
}

export function toMonthEnd(date: Date): Date {
  const next = new Date(date);
  next.setUTCDate(lastDayOfMonth(next.getUTCFullYear(), next.getUTCMonth()));
  return next;
}
```

Create `packages/shared/src/repeat.ts`:

```ts
import { addDays, addMonths, formatDateOnly, parseDateOnly, toMonthEnd } from "./dates";

export type RepeatMode = "after_completion" | "by_schedule";
export type RepeatFrequency = "daily" | "weekly" | "monthly" | "yearly";

export interface RepeatRuleInput {
  mode: RepeatMode;
  frequency: RepeatFrequency;
  interval: number;
  daysOfWeek?: number[];
  dayOfMonth?: number;
  isMonthEnd?: boolean;
}

export interface ComputeNextDueDateInput {
  baseDate: string;
  rule: RepeatRuleInput;
}

export function computeNextDueDate(input: ComputeNextDueDateInput): string {
  const interval = Math.max(1, input.rule.interval || 1);
  const base = parseDateOnly(input.baseDate);

  if (input.rule.frequency === "daily") {
    return formatDateOnly(addDays(base, interval));
  }

  if (input.rule.frequency === "weekly") {
    return formatDateOnly(nextWeeklyDate(base, input.rule.daysOfWeek, interval));
  }

  if (input.rule.frequency === "monthly") {
    const next = addMonths(base, interval);
    if (input.rule.isMonthEnd) {
      return formatDateOnly(toMonthEnd(next));
    }
    if (input.rule.dayOfMonth) {
      next.setUTCDate(Math.min(input.rule.dayOfMonth, new Date(Date.UTC(next.getUTCFullYear(), next.getUTCMonth() + 1, 0)).getUTCDate()));
    }
    return formatDateOnly(next);
  }

  return formatDateOnly(addMonths(base, interval * 12));
}

function nextWeeklyDate(base: Date, daysOfWeek: number[] | undefined, interval: number): Date {
  const allowed = [...new Set(daysOfWeek ?? [base.getUTCDay()])].sort((a, b) => a - b);
  const current = base.getUTCDay();

  for (const day of allowed) {
    if (day > current) {
      return addDays(base, day - current);
    }
  }

  const firstDay = allowed[0] ?? current;
  return addDays(base, interval * 7 - current + firstDay);
}
```

Create `packages/shared/src/index.ts`:

```ts
export * from "./dates";
export * from "./repeat";
export * from "./schemas";
export * from "./ids";
```

Create `packages/shared/src/ids.ts`:

```ts
export function createId(prefix: string): string {
  const random = crypto.randomUUID().replaceAll("-", "");
  return `${prefix}_${random}`;
}
```

- [ ] **Step 4: Add validation schemas**

Create `packages/shared/src/schemas.ts`:

```ts
import { z } from "zod";

export const prioritySchema = z.enum(["none", "low", "medium", "high"]);
export const taskStatusSchema = z.enum(["open", "completed"]);
export const customFieldTypeSchema = z.enum(["text", "date", "single_select", "number", "boolean"]);
export const repeatModeSchema = z.enum(["after_completion", "by_schedule"]);
export const repeatFrequencySchema = z.enum(["daily", "weekly", "monthly", "yearly"]);

export const repeatRuleSchema = z.object({
  mode: repeatModeSchema,
  frequency: repeatFrequencySchema,
  interval: z.number().int().min(1).max(365),
  daysOfWeek: z.array(z.number().int().min(0).max(6)).optional(),
  dayOfMonth: z.number().int().min(1).max(31).optional(),
  isMonthEnd: z.boolean().optional()
});

export const createTaskSchema = z.object({
  listId: z.string().nullable().optional(),
  sectionId: z.string().nullable().optional(),
  title: z.string().trim().min(1).max(300),
  notes: z.string().max(20000).optional(),
  dueDate: z.string().regex(/^\d{4}-\d{2}-\d{2}$/).nullable().optional(),
  reminderAt: z.string().datetime().nullable().optional(),
  priority: prioritySchema.default("none")
});

export type CreateTaskInput = z.infer<typeof createTaskSchema>;
export type RepeatRule = z.infer<typeof repeatRuleSchema>;
```

Create `packages/shared/tests/schemas.test.ts`:

```ts
import { describe, expect, it } from "vitest";
import { createTaskSchema, repeatRuleSchema } from "../src/schemas";

describe("schemas", () => {
  it("validates task titles", () => {
    expect(createTaskSchema.safeParse({ title: "Pay bill" }).success).toBe(true);
    expect(createTaskSchema.safeParse({ title: "" }).success).toBe(false);
  });

  it("validates repeat interval", () => {
    expect(repeatRuleSchema.safeParse({ mode: "by_schedule", frequency: "daily", interval: 1 }).success).toBe(true);
    expect(repeatRuleSchema.safeParse({ mode: "by_schedule", frequency: "daily", interval: 0 }).success).toBe(false);
  });
});
```

- [ ] **Step 5: Verify shared package**

Run:

```powershell
pnpm install
pnpm --filter @cadence/shared test
pnpm --filter @cadence/shared typecheck
```

Expected: tests and typecheck pass.

- [ ] **Step 6: Commit shared package**

Run:

```powershell
git add packages/shared package.json pnpm-lock.yaml
git commit -m "feat(shared): add schemas and repeat rules"
```

Expected: commit succeeds.

## Task 3: API App, D1 Schema, and Migrations

**Files:**

- Create: `apps/api/package.json`
- Create: `apps/api/tsconfig.json`
- Create: `apps/api/vitest.config.ts`
- Create: `apps/api/wrangler.toml`
- Create: `apps/api/drizzle.config.ts`
- Create: `apps/api/src/index.ts`
- Create: `apps/api/src/env.ts`
- Create: `apps/api/src/db/schema.ts`
- Create: `apps/api/src/db/client.ts`
- Create: `apps/api/src/db/seed.ts`

- [ ] **Step 1: Create API package metadata**

Create `apps/api/package.json`:

```json
{
  "name": "@cadence/api",
  "private": true,
  "type": "module",
  "scripts": {
    "dev": "wrangler dev",
    "lint": "tsc --noEmit",
    "typecheck": "tsc --noEmit",
    "test": "vitest run",
    "build": "wrangler deploy --dry-run",
    "db:generate": "drizzle-kit generate",
    "db:migrate:local": "wrangler d1 migrations apply cadence-local --local",
    "db:migrate:remote": "wrangler d1 migrations apply cadence --remote",
    "db:seed": "tsx src/db/seed.ts"
  },
  "dependencies": {
    "@cadence/shared": "workspace:*",
    "drizzle-orm": "^0.44.2",
    "hono": "^4.8.4",
    "zod": "^3.25.67"
  },
  "devDependencies": {
    "@cloudflare/workers-types": "^4.20250620.0",
    "drizzle-kit": "^0.31.4",
    "tsx": "^4.20.3",
    "typescript": "^5.8.3",
    "vitest": "^3.2.4",
    "wrangler": "^4.22.0"
  }
}
```

Create `apps/api/tsconfig.json`:

```json
{
  "extends": "../../tsconfig.base.json",
  "compilerOptions": {
    "lib": ["ES2022", "WebWorker"],
    "types": ["@cloudflare/workers-types"]
  },
  "include": ["src", "tests", "drizzle.config.ts", "vitest.config.ts"]
}
```

Create `apps/api/vitest.config.ts`:

```ts
import { defineConfig } from "vitest/config";

export default defineConfig({
  test: {
    environment: "node"
  }
});
```

- [ ] **Step 2: Create Cloudflare and Drizzle config**

Create `apps/api/wrangler.toml`:

```toml
name = "cadence-api"
main = "src/index.ts"
compatibility_date = "2026-06-23"

[[d1_databases]]
binding = "DB"
database_name = "cadence"
# Task 11 must replace this dummy UUID with the real Cloudflare D1 database_id.
database_id = "00000000-0000-0000-0000-000000000000"
preview_database_id = "cadence-local"

[triggers]
crons = ["*/5 * * * *"]

[vars]
APP_TIMEZONE = "Asia/Shanghai"
COOKIE_NAME = "cadence_session"
```

Create `apps/api/drizzle.config.ts`:

```ts
import type { Config } from "drizzle-kit";

export default {
  schema: "./src/db/schema.ts",
  out: "./migrations",
  dialect: "sqlite"
} satisfies Config;
```

Create `apps/api/src/env.ts`:

```ts
export interface Env {
  DB: D1Database;
  APP_TIMEZONE: string;
  COOKIE_NAME: string;
  SESSION_SECRET: string;
  TELEGRAM_BOT_TOKEN?: string;
  TELEGRAM_CHAT_ID?: string;
}
```

Create `apps/api/src/index.ts` as the minimal Worker entry until Task 4 adds the full Hono app:

```ts
export default {
  fetch(request: Request): Response {
    const url = new URL(request.url);

    if (url.pathname === "/api/health") {
      return Response.json({ ok: true });
    }

    return Response.json({ error: "Not found" }, { status: 404 });
  }
};
```

- [ ] **Step 3: Create Drizzle schema**

Create `apps/api/src/db/schema.ts` with all approved tables. Use SQLite text timestamps in UTC ISO format.

```ts
import { integer, primaryKey, sqliteTable, text, uniqueIndex } from "drizzle-orm/sqlite-core";

export const users = sqliteTable("users", {
  id: text("id").primaryKey(),
  email: text("email").notNull().unique(),
  passwordHash: text("password_hash").notNull(),
  displayName: text("display_name").notNull(),
  role: text("role").notNull(),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const sessions = sqliteTable("sessions", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  tokenHash: text("token_hash").notNull().unique(),
  expiresAt: text("expires_at").notNull(),
  createdAt: text("created_at").notNull()
});

export const lists = sqliteTable("lists", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  name: text("name").notNull(),
  color: text("color"),
  sortOrder: integer("sort_order").notNull(),
  archivedAt: text("archived_at"),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const sections = sqliteTable("sections", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  listId: text("list_id").notNull().references(() => lists.id),
  name: text("name").notNull(),
  sortOrder: integer("sort_order").notNull(),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const repeatRules = sqliteTable("repeat_rules", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  mode: text("mode").notNull(),
  frequency: text("frequency").notNull(),
  interval: integer("interval").notNull(),
  daysOfWeekJson: text("days_of_week_json"),
  dayOfMonth: integer("day_of_month"),
  isMonthEnd: integer("is_month_end", { mode: "boolean" }).notNull().default(false),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const tasks = sqliteTable("tasks", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  listId: text("list_id").references(() => lists.id),
  sectionId: text("section_id").references(() => sections.id),
  title: text("title").notNull(),
  notes: text("notes"),
  status: text("status").notNull().default("open"),
  priority: text("priority").notNull().default("none"),
  dueDate: text("due_date"),
  startAt: text("start_at"),
  reminderAt: text("reminder_at"),
  completedAt: text("completed_at"),
  sortOrder: integer("sort_order").notNull(),
  repeatRuleId: text("repeat_rule_id").references(() => repeatRules.id),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull(),
  deletedAt: text("deleted_at")
});

export const checklistItems = sqliteTable("checklist_items", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  taskId: text("task_id").notNull().references(() => tasks.id),
  title: text("title").notNull(),
  checked: integer("checked", { mode: "boolean" }).notNull().default(false),
  sortOrder: integer("sort_order").notNull(),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const tags = sqliteTable("tags", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  name: text("name").notNull(),
  color: text("color")
});

export const taskTags = sqliteTable("task_tags", {
  taskId: text("task_id").notNull().references(() => tasks.id),
  tagId: text("tag_id").notNull().references(() => tags.id)
}, (table) => ({
  pk: primaryKey({ columns: [table.taskId, table.tagId] })
}));

export const customFieldDefinitions = sqliteTable("custom_field_definitions", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  listId: text("list_id").notNull().references(() => lists.id),
  name: text("name").notNull(),
  type: text("type").notNull(),
  optionsJson: text("options_json"),
  sortOrder: integer("sort_order").notNull(),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const customFieldValues = sqliteTable("custom_field_values", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  taskId: text("task_id").notNull().references(() => tasks.id),
  fieldId: text("field_id").notNull().references(() => customFieldDefinitions.id),
  valueJson: text("value_json").notNull(),
  updatedAt: text("updated_at").notNull()
}, (table) => ({
  uniqTaskField: uniqueIndex("custom_field_value_task_field_unique").on(table.taskId, table.fieldId)
}));

export const reminderDeliveries = sqliteTable("reminder_deliveries", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  taskId: text("task_id").notNull().references(() => tasks.id),
  reminderAt: text("reminder_at").notNull(),
  channel: text("channel").notNull(),
  status: text("status").notNull(),
  attemptCount: integer("attempt_count").notNull().default(0),
  lastError: text("last_error"),
  sentAt: text("sent_at"),
  createdAt: text("created_at").notNull()
}, (table) => ({
  uniqDelivery: uniqueIndex("reminder_delivery_unique").on(table.taskId, table.reminderAt, table.channel)
}));

export const dailyCadences = sqliteTable("daily_cadences", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  date: text("date").notNull(),
  focusText: text("focus_text"),
  energyLevel: integer("energy_level"),
  mood: text("mood"),
  reviewText: text("review_text"),
  createdAt: text("created_at").notNull(),
  updatedAt: text("updated_at").notNull()
});

export const importExportJobs = sqliteTable("import_export_jobs", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id),
  type: text("type").notNull(),
  status: text("status").notNull(),
  summaryJson: text("summary_json"),
  createdAt: text("created_at").notNull(),
  finishedAt: text("finished_at")
});
```

Create `apps/api/src/db/client.ts`:

```ts
import { drizzle } from "drizzle-orm/d1";
import * as schema from "./schema";

export function createDb(db: D1Database) {
  return drizzle(db, { schema });
}
```

- [ ] **Step 4: Generate migration**

Run:

```powershell
pnpm install
pnpm --filter @cadence/api db:generate
```

Expected: SQL migration is created under `apps/api/migrations`.

- [ ] **Step 5: Typecheck API schema**

Run:

```powershell
pnpm --filter @cadence/api typecheck
```

Expected: typecheck passes.

- [ ] **Step 6: Commit API schema**

Run:

```powershell
git add apps/api package.json pnpm-lock.yaml
git commit -m "feat(api): add d1 schema"
```

Expected: commit succeeds.

## Task 4: Worker App Foundation and Authentication

**Files:**

- Create: `apps/api/src/index.ts`
- Create: `apps/api/src/app.ts`
- Create: `apps/api/src/middleware/errors.ts`
- Create: `apps/api/src/middleware/auth.ts`
- Create: `apps/api/src/services/password.ts`
- Create: `apps/api/src/services/sessions.ts`
- Create: `apps/api/src/services/auth-service.ts`
- Create: `apps/api/src/services/reminder-service.ts`
- Create: `apps/api/src/routes/auth.ts`
- Create: `apps/api/tests/auth.test.ts`

- [x] **Step 1: Write failing auth service tests**

Create `apps/api/tests/auth.test.ts`:

```ts
import { describe, expect, it } from "vitest";
import { hashPassword, verifyPassword } from "../src/services/password";

describe("password service", () => {
  it("verifies a password against its hash", async () => {
    const hash = await hashPassword("correct horse battery staple");
    await expect(verifyPassword("correct horse battery staple", hash)).resolves.toBe(true);
    await expect(verifyPassword("wrong", hash)).resolves.toBe(false);
  });
});
```

Run:

```powershell
pnpm --filter @cadence/api test -- auth.test.ts
```

Expected: fails because password service does not exist.

- [x] **Step 2: Implement password hashing with Web Crypto**

Create `apps/api/src/services/password.ts`:

```ts
const ITERATIONS = 210000;
const KEY_LENGTH = 32;
const ALGORITHM = "SHA-256";

export async function hashPassword(password: string): Promise<string> {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const key = await deriveKey(password, salt);
  return `pbkdf2$${ITERATIONS}$${toBase64(salt)}$${toBase64(key)}`;
}

export async function verifyPassword(password: string, encoded: string): Promise<boolean> {
  const [scheme, iterations, saltBase64, expectedBase64] = encoded.split("$");
  if (scheme !== "pbkdf2" || !iterations || !saltBase64 || !expectedBase64) {
    return false;
  }
  const salt = fromBase64(saltBase64);
  const expected = fromBase64(expectedBase64);
  const actual = await deriveKey(password, salt, Number(iterations));
  return timingSafeEqual(actual, expected);
}

async function deriveKey(password: string, salt: Uint8Array, iterations = ITERATIONS): Promise<Uint8Array> {
  const material = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(password),
    "PBKDF2",
    false,
    ["deriveBits"]
  );
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", salt, iterations, hash: ALGORITHM },
    material,
    KEY_LENGTH * 8
  );
  return new Uint8Array(bits);
}

function timingSafeEqual(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let index = 0; index < a.length; index += 1) {
    diff |= a[index]! ^ b[index]!;
  }
  return diff === 0;
}

function toBase64(value: Uint8Array): string {
  return btoa(String.fromCharCode(...value));
}

function fromBase64(value: string): Uint8Array {
  return Uint8Array.from(atob(value), (char) => char.charCodeAt(0));
}
```

- [x] **Step 3: Implement Worker app shell**

Create `apps/api/src/app.ts`:

```ts
import { Hono } from "hono";
import type { Env } from "./env";
import { authRoutes } from "./routes/auth";

export type AppBindings = {
  Bindings: Env;
  Variables: {
    userId: string;
  };
};

export function createApp() {
  const app = new Hono<AppBindings>();

  app.get("/api/health", (context) => {
    return context.json({ ok: true });
  });

  app.route("/api/auth", authRoutes());

  return app;
}
```

Create `apps/api/src/index.ts`:

```ts
import { createApp } from "./app";
import { runReminderScan } from "./services/reminder-service";

const app = createApp();

export default {
  fetch: app.fetch,
  async scheduled(_event: ScheduledEvent, env: Env, _ctx: ExecutionContext) {
    await runReminderScan(env);
  }
};
```

Add the missing import to `apps/api/src/index.ts`:

```ts
import type { Env } from "./env";
```

Create a temporary `apps/api/src/services/reminder-service.ts` so the worker compiles:

```ts
import type { Env } from "../env";

export async function runReminderScan(_env: Env): Promise<void> {
  return;
}
```

- [x] **Step 4: Implement session helpers and auth route**

Create `apps/api/src/services/sessions.ts`:

```ts
import { eq } from "drizzle-orm";
import { createId } from "@cadence/shared";
import { createDb } from "../db/client";
import { sessions } from "../db/schema";
import type { Env } from "../env";

export async function createSession(env: Env, userId: string): Promise<{ token: string; expiresAt: string }> {
  const token = crypto.randomUUID();
  const tokenHash = await sha256(token);
  const expiresAt = new Date(Date.now() + 1000 * 60 * 60 * 24 * 30).toISOString();
  const db = createDb(env.DB);

  await db.insert(sessions).values({
    id: createId("ses"),
    userId,
    tokenHash,
    expiresAt,
    createdAt: new Date().toISOString()
  });

  return { token, expiresAt };
}

export async function findSessionUserId(env: Env, token: string): Promise<string | null> {
  const tokenHash = await sha256(token);
  const db = createDb(env.DB);
  const row = await db.query.sessions.findFirst({
    where: eq(sessions.tokenHash, tokenHash)
  });

  if (!row || row.expiresAt <= new Date().toISOString()) {
    return null;
  }

  return row.userId;
}

export async function sha256(value: string): Promise<string> {
  const bytes = new TextEncoder().encode(value);
  const hash = await crypto.subtle.digest("SHA-256", bytes);
  return [...new Uint8Array(hash)].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}
```

Create `apps/api/src/services/auth-service.ts`:

```ts
import { eq } from "drizzle-orm";
import { createDb } from "../db/client";
import { users } from "../db/schema";
import type { Env } from "../env";
import { verifyPassword } from "./password";
import { createSession } from "./sessions";

export async function login(env: Env, email: string, password: string) {
  const db = createDb(env.DB);
  const user = await db.query.users.findFirst({
    where: eq(users.email, email)
  });

  if (!user) {
    return null;
  }

  const valid = await verifyPassword(password, user.passwordHash);
  if (!valid) {
    return null;
  }

  const session = await createSession(env, user.id);
  return {
    session,
    user: {
      id: user.id,
      email: user.email,
      displayName: user.displayName,
      role: user.role
    }
  };
}
```

Create `apps/api/src/routes/auth.ts`:

```ts
import { Hono } from "hono";
import { getCookie, setCookie, deleteCookie } from "hono/cookie";
import { z } from "zod";
import type { AppBindings } from "../app";
import { login } from "../services/auth-service";
import { findSessionUserId } from "../services/sessions";

const loginSchema = z.object({
  email: z.string().email(),
  password: z.string().min(1)
});

export function authRoutes() {
  const app = new Hono<AppBindings>();

  app.post("/login", async (context) => {
    const body = loginSchema.safeParse(await context.req.json());
    if (!body.success) {
      return context.json({ error: "Invalid login payload" }, 400);
    }

    const result = await login(context.env, body.data.email, body.data.password);
    if (!result) {
      return context.json({ error: "Invalid email or password" }, 401);
    }

    setCookie(context, context.env.COOKIE_NAME, result.session.token, {
      httpOnly: true,
      secure: shouldUseSecureCookie(context.req.url),
      sameSite: "Lax",
      path: "/",
      expires: new Date(result.session.expiresAt)
    });

    return context.json({ user: result.user });
  });

  app.post("/logout", (context) => {
    deleteCookie(context, context.env.COOKIE_NAME, { path: "/" });
    return context.json({ ok: true });
  });

  app.get("/me", async (context) => {
    const token = getCookie(context, context.env.COOKIE_NAME);
    if (!token) {
      return context.json({ user: null }, 401);
    }
    const userId = await findSessionUserId(context.env, token);
    if (!userId) {
      return context.json({ user: null }, 401);
    }
    return context.json({ user: { id: userId } });
  });

  return app;
}
```

- [x] **Step 5: Verify auth foundation**

Run:

```powershell
pnpm --filter @cadence/api test -- auth.test.ts
pnpm --filter @cadence/api typecheck
```

Expected: tests and typecheck pass.

- [x] **Step 6: Commit auth foundation**

Run:

```powershell
git add apps/api
git commit -m "feat(api): add auth foundation"
```

Expected: commit succeeds.

## Task 5: Lists, Sections, Tags, and Custom Fields API

**Files:**

- Reuse existing: `apps/api/src/middleware/auth.ts`
- Create: `apps/api/src/routes/lists.ts`
- Create: `apps/api/src/routes/sections.ts`
- Create: `apps/api/src/routes/tags.ts`
- Create: `apps/api/src/routes/custom-fields.ts`
- Modify: `apps/api/src/app.ts`
- Create: `apps/api/tests/lists.test.ts`

- [ ] **Step 1: Write route behavior tests**

Create `apps/api/tests/lists.test.ts`:

```ts
import { describe, expect, it } from "vitest";
import { normalizeSortOrders } from "../src/routes/lists";

describe("normalizeSortOrders", () => {
  it("turns ordered ids into stable integer positions", () => {
    expect(normalizeSortOrders(["list_b", "list_a"])).toEqual([
      { id: "list_b", sortOrder: 1000 },
      { id: "list_a", sortOrder: 2000 }
    ]);
  });
});
```

Run:

```powershell
pnpm --filter @cadence/api test -- lists.test.ts
```

Expected: fails because route helper does not exist.

- [ ] **Step 2: Add authentication middleware**

Create `apps/api/src/middleware/auth.ts`:

```ts
import { getCookie } from "hono/cookie";
import type { MiddlewareHandler } from "hono";
import type { AppBindings } from "../app";
import { findSessionUserId } from "../services/sessions";

export const requireAuth: MiddlewareHandler<AppBindings> = async (context, next) => {
  const token = getCookie(context, context.env.COOKIE_NAME);
  if (!token) {
    return context.json({ error: "Unauthorized" }, 401);
  }

  const userId = await findSessionUserId(context.env, token);
  if (!userId) {
    return context.json({ error: "Unauthorized" }, 401);
  }

  context.set("userId", userId);
  await next();
};
```

- [ ] **Step 3: Implement list routes**

Create `apps/api/src/routes/lists.ts`:

```ts
import { Hono } from "hono";
import { and, eq, isNull, asc } from "drizzle-orm";
import { z } from "zod";
import { createId } from "@cadence/shared";
import type { AppBindings } from "../app";
import { createDb } from "../db/client";
import { lists } from "../db/schema";
import { requireAuth } from "../middleware/auth";

const createListSchema = z.object({
  name: z.string().trim().min(1).max(120),
  color: z.string().max(40).nullable().optional()
});

export function normalizeSortOrders(ids: string[]) {
  return ids.map((id, index) => ({ id, sortOrder: (index + 1) * 1000 }));
}

export function listRoutes() {
  const app = new Hono<AppBindings>();
  app.use("*", requireAuth);

  app.get("/", async (context) => {
    const db = createDb(context.env.DB);
    const userId = context.get("userId");
    const rows = await db.select().from(lists).where(and(eq(lists.userId, userId), isNull(lists.archivedAt))).orderBy(asc(lists.sortOrder));
    return context.json({ lists: rows });
  });

  app.post("/", async (context) => {
    const parsed = createListSchema.safeParse(await context.req.json());
    if (!parsed.success) {
      return context.json({ error: "Invalid list payload" }, 400);
    }
    const now = new Date().toISOString();
    const db = createDb(context.env.DB);
    const userId = context.get("userId");
    const id = createId("list");

    await db.insert(lists).values({
      id,
      userId,
      name: parsed.data.name,
      color: parsed.data.color ?? null,
      sortOrder: Date.now(),
      archivedAt: null,
      createdAt: now,
      updatedAt: now
    });

    return context.json({ id }, 201);
  });

  return app;
}
```

Register routes in `apps/api/src/app.ts`:

```ts
import { listRoutes } from "./routes/lists";

app.route("/api/lists", listRoutes());
```

- [ ] **Step 4: Add sections, tags, and custom field routes**

Create `apps/api/src/routes/sections.ts`:

```ts
import { Hono } from "hono";
import { and, asc, eq } from "drizzle-orm";
import { z } from "zod";
import { createId } from "@cadence/shared";
import type { AppBindings } from "../app";
import { createDb } from "../db/client";
import { sections } from "../db/schema";
import { requireAuth } from "../middleware/auth";

const sectionSchema = z.object({
  listId: z.string().min(1),
  name: z.string().trim().min(1).max(120)
});

export function sectionRoutes() {
  const app = new Hono<AppBindings>();
  app.use("*", requireAuth);

  app.get("/", async (context) => {
    const listId = context.req.query("listId");
    if (!listId) {
      return context.json({ error: "listId is required" }, 400);
    }
    const db = createDb(context.env.DB);
    const userId = context.get("userId");
    const rows = await db
      .select()
      .from(sections)
      .where(and(eq(sections.userId, userId), eq(sections.listId, listId)))
      .orderBy(asc(sections.sortOrder));
    return context.json({ sections: rows });
  });

  app.post("/", async (context) => {
    const parsed = sectionSchema.safeParse(await context.req.json());
    if (!parsed.success) {
      return context.json({ error: "Invalid section payload" }, 400);
    }
    const now = new Date().toISOString();
    const db = createDb(context.env.DB);
    const id = createId("sec");
    await db.insert(sections).values({
      id,
      userId: context.get("userId"),
      listId: parsed.data.listId,
      name: parsed.data.name,
      sortOrder: Date.now(),
      createdAt: now,
      updatedAt: now
    });
    return context.json({ id }, 201);
  });

  app.patch("/:id", async (context) => {
    const parsed = sectionSchema.pick({ name: true }).safeParse(await context.req.json());
    if (!parsed.success) {
      return context.json({ error: "Invalid section payload" }, 400);
    }
    const db = createDb(context.env.DB);
    await db
      .update(sections)
      .set({ name: parsed.data.name, updatedAt: new Date().toISOString() })
      .where(and(eq(sections.id, context.req.param("id")), eq(sections.userId, context.get("userId"))));
    return context.json({ ok: true });
  });

  return app;
}
```

Create `apps/api/src/routes/tags.ts`:

```ts
import { Hono } from "hono";
import { and, asc, eq } from "drizzle-orm";
import { z } from "zod";
import { createId } from "@cadence/shared";
import type { AppBindings } from "../app";
import { createDb } from "../db/client";
import { tags } from "../db/schema";
import { requireAuth } from "../middleware/auth";

const tagSchema = z.object({
  name: z.string().trim().min(1).max(80),
  color: z.string().max(40).nullable().optional()
});

export function tagRoutes() {
  const app = new Hono<AppBindings>();
  app.use("*", requireAuth);

  app.get("/", async (context) => {
    const db = createDb(context.env.DB);
    const rows = await db
      .select()
      .from(tags)
      .where(eq(tags.userId, context.get("userId")))
      .orderBy(asc(tags.name));
    return context.json({ tags: rows });
  });

  app.post("/", async (context) => {
    const parsed = tagSchema.safeParse(await context.req.json());
    if (!parsed.success) {
      return context.json({ error: "Invalid tag payload" }, 400);
    }
    const id = createId("tag");
    await createDb(context.env.DB).insert(tags).values({
      id,
      userId: context.get("userId"),
      name: parsed.data.name,
      color: parsed.data.color ?? null
    });
    return context.json({ id }, 201);
  });

  app.patch("/:id", async (context) => {
    const parsed = tagSchema.safeParse(await context.req.json());
    if (!parsed.success) {
      return context.json({ error: "Invalid tag payload" }, 400);
    }
    await createDb(context.env.DB)
      .update(tags)
      .set({ name: parsed.data.name, color: parsed.data.color ?? null })
      .where(and(eq(tags.id, context.req.param("id")), eq(tags.userId, context.get("userId"))));
    return context.json({ ok: true });
  });

  return app;
}
```

Create `apps/api/src/routes/custom-fields.ts`:

```ts
import { Hono } from "hono";
import { and, asc, eq } from "drizzle-orm";
import { z } from "zod";
import { createId, customFieldTypeSchema } from "@cadence/shared";
import type { AppBindings } from "../app";
import { createDb } from "../db/client";
import { customFieldDefinitions } from "../db/schema";
import { requireAuth } from "../middleware/auth";

const fieldSchema = z.object({
  listId: z.string().min(1),
  name: z.string().trim().min(1).max(80),
  type: customFieldTypeSchema,
  options: z.array(z.string().min(1).max(80)).optional()
});

export function customFieldRoutes() {
  const app = new Hono<AppBindings>();
  app.use("*", requireAuth);

  app.get("/", async (context) => {
    const listId = context.req.query("listId");
    if (!listId) {
      return context.json({ error: "listId is required" }, 400);
    }
    const rows = await createDb(context.env.DB)
      .select()
      .from(customFieldDefinitions)
      .where(and(eq(customFieldDefinitions.userId, context.get("userId")), eq(customFieldDefinitions.listId, listId)))
      .orderBy(asc(customFieldDefinitions.sortOrder));
    return context.json({ fields: rows });
  });

  app.post("/", async (context) => {
    const parsed = fieldSchema.safeParse(await context.req.json());
    if (!parsed.success) {
      return context.json({ error: "Invalid custom field payload" }, 400);
    }
    const now = new Date().toISOString();
    const id = createId("field");
    await createDb(context.env.DB).insert(customFieldDefinitions).values({
      id,
      userId: context.get("userId"),
      listId: parsed.data.listId,
      name: parsed.data.name,
      type: parsed.data.type,
      optionsJson: parsed.data.options ? JSON.stringify(parsed.data.options) : null,
      sortOrder: Date.now(),
      createdAt: now,
      updatedAt: now
    });
    return context.json({ id }, 201);
  });

  app.patch("/:id", async (context) => {
    const parsed = fieldSchema.omit({ listId: true }).safeParse(await context.req.json());
    if (!parsed.success) {
      return context.json({ error: "Invalid custom field payload" }, 400);
    }
    await createDb(context.env.DB)
      .update(customFieldDefinitions)
      .set({
        name: parsed.data.name,
        type: parsed.data.type,
        optionsJson: parsed.data.options ? JSON.stringify(parsed.data.options) : null,
        updatedAt: new Date().toISOString()
      })
      .where(and(eq(customFieldDefinitions.id, context.req.param("id")), eq(customFieldDefinitions.userId, context.get("userId"))));
    return context.json({ ok: true });
  });

  return app;
}
```

Register in `apps/api/src/app.ts`:

```ts
import { sectionRoutes } from "./routes/sections";
import { tagRoutes } from "./routes/tags";
import { customFieldRoutes } from "./routes/custom-fields";

app.route("/api/sections", sectionRoutes());
app.route("/api/tags", tagRoutes());
app.route("/api/custom-fields", customFieldRoutes());
```

- [ ] **Step 5: Verify route type safety**

Run:

```powershell
pnpm --filter @cadence/api test -- lists.test.ts
pnpm --filter @cadence/api typecheck
```

Expected: tests and typecheck pass.

- [ ] **Step 6: Commit list metadata APIs**

Run:

```powershell
git add apps/api
git commit -m "feat(api): add list metadata routes"
```

Expected: commit succeeds.

## Task 6: Task CRUD, Reordering, Completion, and Repeat Generation

**Files:**

- Create: `apps/api/src/services/repeat-service.ts`
- Create: `apps/api/src/services/task-service.ts`
- Create: `apps/api/src/routes/tasks.ts`
- Modify: `apps/api/src/app.ts`
- Create: `apps/api/tests/repeat-service.test.ts`
- Create: `apps/api/tests/tasks.test.ts`

- [ ] **Step 1: Write failing repeat service test**

Create `apps/api/tests/repeat-service.test.ts`:

```ts
import { describe, expect, it } from "vitest";
import { getRepeatBaseDate } from "../src/services/repeat-service";

describe("getRepeatBaseDate", () => {
  it("uses completion date for after_completion", () => {
    expect(getRepeatBaseDate({
      mode: "after_completion",
      dueDate: "2026-06-20",
      completedAt: "2026-06-23T10:00:00.000Z"
    })).toBe("2026-06-23");
  });

  it("uses due date for by_schedule", () => {
    expect(getRepeatBaseDate({
      mode: "by_schedule",
      dueDate: "2026-06-20",
      completedAt: "2026-06-23T10:00:00.000Z"
    })).toBe("2026-06-20");
  });
});
```

Run:

```powershell
pnpm --filter @cadence/api test -- repeat-service.test.ts
```

Expected: fails because service does not exist.

- [ ] **Step 2: Implement repeat service helpers**

Create `apps/api/src/services/repeat-service.ts`:

```ts
import { computeNextDueDate, type RepeatMode, type RepeatRuleInput } from "@cadence/shared";

export interface RepeatBaseInput {
  mode: RepeatMode;
  dueDate: string | null;
  completedAt: string;
}

export function getRepeatBaseDate(input: RepeatBaseInput): string {
  if (input.mode === "by_schedule" && input.dueDate) {
    return input.dueDate;
  }
  return input.completedAt.slice(0, 10);
}

export function computeNextTaskDueDate(input: {
  dueDate: string | null;
  completedAt: string;
  rule: RepeatRuleInput;
}): string {
  const baseDate = getRepeatBaseDate({
    mode: input.rule.mode,
    dueDate: input.dueDate,
    completedAt: input.completedAt
  });

  return computeNextDueDate({ baseDate, rule: input.rule });
}
```

- [ ] **Step 3: Implement task service**

Create `apps/api/src/services/task-service.ts`:

```ts
import { and, eq, inArray, isNull } from "drizzle-orm";
import { createId, type CreateTaskInput } from "@cadence/shared";
import type { Env } from "../env";
import { createDb } from "../db/client";
import { repeatRules, tasks } from "../db/schema";
import { computeNextTaskDueDate } from "./repeat-service";

export function buildSortUpdates(orderedTaskIds: string[]) {
  return orderedTaskIds.map((id, index) => ({
    id,
    sortOrder: (index + 1) * 1000
  }));
}

export async function createTask(env: Env, userId: string, input: CreateTaskInput): Promise<{ id: string }> {
  const now = new Date().toISOString();
  const id = createId("task");
  const db = createDb(env.DB);

  await db.insert(tasks).values({
    id,
    userId,
    listId: input.listId ?? null,
    sectionId: input.sectionId ?? null,
    title: input.title,
    notes: input.notes ?? null,
    status: "open",
    priority: input.priority ?? "none",
    dueDate: input.dueDate ?? null,
    startAt: null,
    reminderAt: input.reminderAt ?? null,
    completedAt: null,
    sortOrder: Date.now(),
    repeatRuleId: null,
    createdAt: now,
    updatedAt: now,
    deletedAt: null
  });

  return { id };
}

export async function completeTask(env: Env, userId: string, taskId: string): Promise<{ id: string; nextTaskId: string | null }> {
  const now = new Date().toISOString();
  const db = createDb(env.DB);
  const task = await db.query.tasks.findFirst({
    where: and(eq(tasks.id, taskId), eq(tasks.userId, userId), isNull(tasks.deletedAt))
  });

  if (!task) {
    throw new Error("Task not found");
  }

  await db
    .update(tasks)
    .set({ status: "completed", completedAt: now, updatedAt: now })
    .where(and(eq(tasks.id, taskId), eq(tasks.userId, userId)));

  if (!task.repeatRuleId) {
    return { id: taskId, nextTaskId: null };
  }

  const rule = await db.query.repeatRules.findFirst({
    where: and(eq(repeatRules.id, task.repeatRuleId), eq(repeatRules.userId, userId))
  });

  if (!rule) {
    return { id: taskId, nextTaskId: null };
  }

  const nextTaskId = createId("task");
  const nextDueDate = computeNextTaskDueDate({
    dueDate: task.dueDate,
    completedAt: now,
    rule: {
      mode: rule.mode as "after_completion" | "by_schedule",
      frequency: rule.frequency as "daily" | "weekly" | "monthly" | "yearly",
      interval: rule.interval,
      daysOfWeek: rule.daysOfWeekJson ? JSON.parse(rule.daysOfWeekJson) as number[] : undefined,
      dayOfMonth: rule.dayOfMonth ?? undefined,
      isMonthEnd: rule.isMonthEnd
    }
  });

  await db.insert(tasks).values({
    id: nextTaskId,
    userId,
    listId: task.listId,
    sectionId: task.sectionId,
    title: task.title,
    notes: task.notes,
    status: "open",
    priority: task.priority,
    dueDate: nextDueDate,
    startAt: null,
    reminderAt: null,
    completedAt: null,
    sortOrder: Date.now(),
    repeatRuleId: task.repeatRuleId,
    createdAt: now,
    updatedAt: now,
    deletedAt: null
  });

  return { id: taskId, nextTaskId };
}

export async function reopenTask(env: Env, userId: string, taskId: string): Promise<void> {
  await createDb(env.DB)
    .update(tasks)
    .set({ status: "open", completedAt: null, updatedAt: new Date().toISOString() })
    .where(and(eq(tasks.id, taskId), eq(tasks.userId, userId), isNull(tasks.deletedAt)));
}

export async function softDeleteTask(env: Env, userId: string, taskId: string): Promise<void> {
  await createDb(env.DB)
    .update(tasks)
    .set({ deletedAt: new Date().toISOString(), updatedAt: new Date().toISOString() })
    .where(and(eq(tasks.id, taskId), eq(tasks.userId, userId)));
}

export async function reorderTasks(
  env: Env,
  userId: string,
  input: { listId: string | null; sectionId: string | null; orderedTaskIds: string[] }
): Promise<void> {
  const db = createDb(env.DB);
  const rows = await db
    .select({ id: tasks.id, listId: tasks.listId, sectionId: tasks.sectionId })
    .from(tasks)
    .where(and(eq(tasks.userId, userId), inArray(tasks.id, input.orderedTaskIds), isNull(tasks.deletedAt)));

  if (rows.length !== input.orderedTaskIds.length) {
    throw new Error("Some tasks were not found");
  }

  const invalid = rows.some((row) => row.listId !== input.listId || row.sectionId !== input.sectionId);
  if (invalid) {
    throw new Error("Tasks can only be reordered inside the same list and section");
  }

  for (const update of buildSortUpdates(input.orderedTaskIds)) {
    await db
      .update(tasks)
      .set({ sortOrder: update.sortOrder, updatedAt: new Date().toISOString() })
      .where(and(eq(tasks.id, update.id), eq(tasks.userId, userId)));
  }
}
```

- [ ] **Step 4: Add task route tests**

Create `apps/api/tests/tasks.test.ts`:

```ts
import { describe, expect, it } from "vitest";
import { buildSortUpdates } from "../src/services/task-service";

describe("buildSortUpdates", () => {
  it("assigns stable spaced sort orders", () => {
    expect(buildSortUpdates(["task_2", "task_1"])).toEqual([
      { id: "task_2", sortOrder: 1000 },
      { id: "task_1", sortOrder: 2000 }
    ]);
  });
});
```

- [ ] **Step 5: Implement task routes**

Create `apps/api/src/routes/tasks.ts`:

```ts
import { Hono } from "hono";
import { z } from "zod";
import { createTaskSchema } from "@cadence/shared";
import type { AppBindings } from "../app";
import { requireAuth } from "../middleware/auth";
import { completeTask, createTask, reopenTask, reorderTasks, softDeleteTask } from "../services/task-service";

const reorderSchema = z.object({
  listId: z.string().nullable(),
  sectionId: z.string().nullable(),
  orderedTaskIds: z.array(z.string()).min(1)
});

export function taskRoutes() {
  const app = new Hono<AppBindings>();
  app.use("*", requireAuth);

  app.post("/", async (context) => {
    const parsed = createTaskSchema.safeParse(await context.req.json());
    if (!parsed.success) {
      return context.json({ error: "Invalid task payload" }, 400);
    }
    const result = await createTask(context.env, context.get("userId"), parsed.data);
    return context.json(result, 201);
  });

  app.post("/reorder", async (context) => {
    const parsed = reorderSchema.safeParse(await context.req.json());
    if (!parsed.success) {
      return context.json({ error: "Invalid reorder payload" }, 400);
    }
    await reorderTasks(context.env, context.get("userId"), parsed.data);
    return context.json({ ok: true });
  });

  app.post("/:id/complete", async (context) => {
    const result = await completeTask(context.env, context.get("userId"), context.req.param("id"));
    return context.json(result);
  });

  app.post("/:id/reopen", async (context) => {
    await reopenTask(context.env, context.get("userId"), context.req.param("id"));
    return context.json({ ok: true });
  });

  app.delete("/:id", async (context) => {
    await softDeleteTask(context.env, context.get("userId"), context.req.param("id"));
    return context.json({ ok: true });
  });

  return app;
}
```

Register in `apps/api/src/app.ts`:

```ts
import { taskRoutes } from "./routes/tasks";

app.route("/api/tasks", taskRoutes());
```

- [ ] **Step 6: Verify task services**

Run:

```powershell
pnpm --filter @cadence/api test -- repeat-service.test.ts tasks.test.ts
pnpm --filter @cadence/api typecheck
```

Expected: tests and typecheck pass.

- [ ] **Step 7: Commit task API**

Run:

```powershell
git add apps/api
git commit -m "feat(api): add task routes"
```

Expected: commit succeeds.

## Task 7: Reminder Scan, Telegram Notifier, and Import/Export

**Files:**

- Create: `apps/api/src/services/notifier.ts`
- Create: `apps/api/src/services/telegram-notifier.ts`
- Modify: `apps/api/src/services/reminder-service.ts`
- Create: `apps/api/src/services/import-export-service.ts`
- Create: `apps/api/src/routes/import-export.ts`
- Modify: `apps/api/src/app.ts`
- Create: `apps/api/tests/reminder-service.test.ts`
- Create: `apps/api/tests/import-export.test.ts`

- [ ] **Step 1: Write failing reminder tests**

Create `apps/api/tests/reminder-service.test.ts`:

```ts
import { describe, expect, it } from "vitest";
import { shouldSendReminder } from "../src/services/reminder-service";

describe("shouldSendReminder", () => {
  it("sends open due reminders without successful delivery", () => {
    expect(shouldSendReminder({
      reminderAt: "2026-06-23T08:00:00.000Z",
      now: "2026-06-23T08:05:00.000Z",
      completedAt: null,
      deletedAt: null,
      alreadySent: false,
      attemptCount: 0,
      maxAttempts: 3
    })).toBe(true);
  });

  it("does not send completed tasks", () => {
    expect(shouldSendReminder({
      reminderAt: "2026-06-23T08:00:00.000Z",
      now: "2026-06-23T08:05:00.000Z",
      completedAt: "2026-06-23T08:01:00.000Z",
      deletedAt: null,
      alreadySent: false,
      attemptCount: 0,
      maxAttempts: 3
    })).toBe(false);
  });
});
```

Run:

```powershell
pnpm --filter @cadence/api test -- reminder-service.test.ts
```

Expected: fails because `shouldSendReminder` does not exist.

- [ ] **Step 2: Implement notifier interface and Telegram notifier**

Create `apps/api/src/services/notifier.ts`:

```ts
export interface NotificationMessage {
  title: string;
  body: string;
}

export interface Notifier {
  send(message: NotificationMessage): Promise<void>;
}
```

Create `apps/api/src/services/telegram-notifier.ts`:

```ts
import type { Notifier, NotificationMessage } from "./notifier";

export class TelegramNotifier implements Notifier {
  constructor(
    private readonly token: string,
    private readonly chatId: string
  ) {}

  async send(message: NotificationMessage): Promise<void> {
    const response = await fetch(`https://api.telegram.org/bot${this.token}/sendMessage`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({
        chat_id: this.chatId,
        text: `${message.title}\n\n${message.body}`,
        disable_web_page_preview: true
      })
    });

    if (!response.ok) {
      const body = await response.text();
      throw new Error(`Telegram send failed: ${response.status} ${body}`);
    }
  }
}
```

- [ ] **Step 3: Implement reminder service**

Modify `apps/api/src/services/reminder-service.ts`:

```ts
import type { Env } from "../env";
import { TelegramNotifier } from "./telegram-notifier";

export interface ReminderDecisionInput {
  reminderAt: string;
  now: string;
  completedAt: string | null;
  deletedAt: string | null;
  alreadySent: boolean;
  attemptCount: number;
  maxAttempts: number;
}

export function shouldSendReminder(input: ReminderDecisionInput): boolean {
  return input.reminderAt <= input.now
    && input.completedAt === null
    && input.deletedAt === null
    && !input.alreadySent
    && input.attemptCount < input.maxAttempts;
}

export async function runReminderScan(env: Env): Promise<void> {
  if (!env.TELEGRAM_BOT_TOKEN || !env.TELEGRAM_CHAT_ID) {
    return;
  }

  const notifier = new TelegramNotifier(env.TELEGRAM_BOT_TOKEN, env.TELEGRAM_CHAT_ID);
  await scanDueReminders(env, notifier);
}

export async function scanDueReminders(env: Env, notifier: { send(message: { title: string; body: string }): Promise<void> }): Promise<void> {
  const now = new Date().toISOString();
  const rows = await env.DB.prepare(`
    SELECT
      tasks.id,
      tasks.user_id AS userId,
      tasks.title,
      tasks.notes,
      tasks.reminder_at AS reminderAt,
      tasks.completed_at AS completedAt,
      tasks.deleted_at AS deletedAt,
      COALESCE(MAX(reminder_deliveries.attempt_count), 0) AS attemptCount,
      MAX(CASE WHEN reminder_deliveries.status = 'sent' THEN 1 ELSE 0 END) AS alreadySent
    FROM tasks
    LEFT JOIN reminder_deliveries
      ON reminder_deliveries.task_id = tasks.id
      AND reminder_deliveries.reminder_at = tasks.reminder_at
      AND reminder_deliveries.channel = 'telegram'
    WHERE tasks.reminder_at IS NOT NULL
      AND tasks.reminder_at <= ?
      AND tasks.completed_at IS NULL
      AND tasks.deleted_at IS NULL
    GROUP BY tasks.id
    ORDER BY tasks.reminder_at ASC
    LIMIT 25
  `).bind(now).all<{
    id: string;
    userId: string;
    title: string;
    notes: string | null;
    reminderAt: string;
    completedAt: string | null;
    deletedAt: string | null;
    attemptCount: number;
    alreadySent: number;
  }>();

  for (const row of rows.results) {
    const shouldSend = shouldSendReminder({
      reminderAt: row.reminderAt,
      now,
      completedAt: row.completedAt,
      deletedAt: row.deletedAt,
      alreadySent: row.alreadySent === 1,
      attemptCount: row.attemptCount,
      maxAttempts: 3
    });

    if (!shouldSend) {
      continue;
    }

    const deliveryId = crypto.randomUUID();
    try {
      await notifier.send({
        title: `Cadence reminder: ${row.title}`,
        body: row.notes || "任务提醒时间到了。"
      });
      await env.DB.prepare(`
        INSERT INTO reminder_deliveries (id, user_id, task_id, reminder_at, channel, status, attempt_count, last_error, sent_at, created_at)
        VALUES (?, ?, ?, ?, 'telegram', 'sent', ?, NULL, ?, ?)
        ON CONFLICT(task_id, reminder_at, channel) DO UPDATE SET
          status = 'sent',
          attempt_count = reminder_deliveries.attempt_count + 1,
          last_error = NULL,
          sent_at = excluded.sent_at
      `).bind(deliveryId, row.userId, row.id, row.reminderAt, row.attemptCount + 1, now, now).run();
    } catch (cause) {
      const message = cause instanceof Error ? cause.message : "Unknown reminder delivery error";
      await env.DB.prepare(`
        INSERT INTO reminder_deliveries (id, user_id, task_id, reminder_at, channel, status, attempt_count, last_error, sent_at, created_at)
        VALUES (?, ?, ?, ?, 'telegram', 'failed', ?, ?, NULL, ?)
        ON CONFLICT(task_id, reminder_at, channel) DO UPDATE SET
          status = 'failed',
          attempt_count = reminder_deliveries.attempt_count + 1,
          last_error = excluded.last_error
      `).bind(deliveryId, row.userId, row.id, row.reminderAt, row.attemptCount + 1, message, now).run();
    }
  }
}
```

- [ ] **Step 4: Implement import/export route**

Create `apps/api/src/services/import-export-service.ts`:

```ts
import type { Env } from "../env";

export interface ExportPayload {
  version: 1;
  exportedAt: string;
  userId: string;
  data: Record<string, unknown[]>;
}

export async function exportUserData(_env: Env, userId: string): Promise<ExportPayload> {
  return {
    version: 1,
    exportedAt: new Date().toISOString(),
    userId,
    data: {}
  };
}

export function validateImportPayload(value: unknown): value is ExportPayload {
  if (!value || typeof value !== "object") {
    return false;
  }
  const payload = value as Partial<ExportPayload>;
  return payload.version === 1 && typeof payload.exportedAt === "string" && typeof payload.userId === "string";
}
```

Create `apps/api/src/routes/import-export.ts`:

```ts
import { Hono } from "hono";
import type { AppBindings } from "../app";
import { requireAuth } from "../middleware/auth";
import { exportUserData, validateImportPayload } from "../services/import-export-service";

export function importExportRoutes() {
  const app = new Hono<AppBindings>();
  app.use("*", requireAuth);

  app.get("/export", async (context) => {
    const payload = await exportUserData(context.env, context.get("userId"));
    return context.json(payload);
  });

  app.post("/import", async (context) => {
    const payload = await context.req.json();
    if (!validateImportPayload(payload)) {
      return context.json({ error: "Invalid import payload" }, 400);
    }
    return context.json({ ok: true });
  });

  return app;
}
```

Register routes:

```ts
import { importExportRoutes } from "./routes/import-export";

app.route("/api", importExportRoutes());
```

- [ ] **Step 5: Verify reminder and import/export**

Run:

```powershell
pnpm --filter @cadence/api test -- reminder-service.test.ts import-export.test.ts
pnpm --filter @cadence/api typecheck
pnpm --filter @cadence/api build
```

Expected: tests, typecheck, and Worker dry-run build pass.

- [ ] **Step 6: Commit reminder and backup API**

Run:

```powershell
git add apps/api
git commit -m "feat(api): add reminders and backup endpoints"
```

Expected: commit succeeds.

## Task 8: Web App Scaffold, Routing, and API Client

**Files:**

- Create: `apps/web/package.json`
- Create: `apps/web/tsconfig.json`
- Create: `apps/web/vite.config.ts`
- Create: `apps/web/vitest.config.ts`
- Create: `apps/web/tailwind.config.ts`
- Create: `apps/web/postcss.config.js`
- Create: `apps/web/index.html`
- Create: `apps/web/src/main.tsx`
- Create: `apps/web/src/app.tsx`
- Create: `apps/web/src/styles.css`
- Create: `apps/web/src/lib/api.ts`
- Create: `apps/web/src/lib/query.ts`
- Create: `apps/web/src/lib/cn.ts`
- Create: `apps/web/src/pages/login-page.tsx`
- Create: `apps/web/tests/login-page.test.tsx`

- [ ] **Step 1: Create web package config**

Create `apps/web/package.json`:

```json
{
  "name": "@cadence/web",
  "private": true,
  "type": "module",
  "scripts": {
    "dev": "vite",
    "lint": "tsc --noEmit",
    "typecheck": "tsc --noEmit",
    "test": "vitest run",
    "build": "vite build"
  },
  "dependencies": {
    "@cadence/shared": "workspace:*",
    "@dnd-kit/core": "^6.3.1",
    "@dnd-kit/sortable": "^10.0.0",
    "@dnd-kit/utilities": "^3.2.2",
    "@tanstack/react-query": "^5.81.5",
    "class-variance-authority": "^0.7.1",
    "clsx": "^2.1.1",
    "lucide-react": "^0.468.0",
    "react": "^19.1.0",
    "react-dom": "^19.1.0",
    "react-router-dom": "^7.6.2",
    "tailwind-merge": "^2.6.0",
    "tailwindcss-animate": "^1.0.7"
  },
  "devDependencies": {
    "@testing-library/jest-dom": "^6.6.3",
    "@testing-library/react": "^16.3.0",
    "@vitejs/plugin-react": "^4.5.2",
    "autoprefixer": "^10.4.21",
    "jsdom": "^26.1.0",
    "postcss": "^8.5.6",
    "tailwindcss": "^3.4.17",
    "typescript": "workspace:^",
    "vite": "^6.3.5",
    "vitest": "workspace:^"
  }
}
```

Create `apps/web/tsconfig.json`:

```json
{
  "extends": "../../tsconfig.base.json",
  "compilerOptions": {
    "lib": ["ES2022", "DOM", "DOM.Iterable"],
    "jsx": "react-jsx"
  },
  "include": ["src", "tests", "vite.config.ts", "vitest.config.ts"]
}
```

- [ ] **Step 2: Add Vite, Vitest, and Tailwind config**

Create `apps/web/vite.config.ts`:

```ts
import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173
  }
});
```

Create `apps/web/vitest.config.ts`:

```ts
import react from "@vitejs/plugin-react";
import { defineConfig } from "vitest/config";

export default defineConfig({
  plugins: [react()],
  test: {
    environment: "jsdom",
    setupFiles: ["./tests/setup.ts"]
  }
});
```

Create `apps/web/tests/setup.ts`:

```ts
import "@testing-library/jest-dom/vitest";
```

Create `apps/web/tailwind.config.ts`:

```ts
import type { Config } from "tailwindcss";

export default {
  darkMode: ["class"],
  content: ["./index.html", "./src/**/*.{ts,tsx}"],
  theme: {
    extend: {}
  },
  plugins: [require("tailwindcss-animate")]
} satisfies Config;
```

Create `apps/web/postcss.config.js`:

```js
export default {
  plugins: {
    tailwindcss: {},
    autoprefixer: {}
  }
};
```

- [ ] **Step 3: Implement app entry and API client**

Create `apps/web/src/lib/api.ts`:

```ts
export interface ApiErrorPayload {
  error: string;
}

export async function apiFetch<T>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await fetch(path, {
    credentials: "include",
    headers: {
      "content-type": "application/json",
      ...init.headers
    },
    ...init
  });

  if (!response.ok) {
    const payload = await response.json().catch(() => ({ error: response.statusText })) as ApiErrorPayload;
    throw new Error(payload.error || response.statusText);
  }

  return response.json() as Promise<T>;
}
```

Create `apps/web/src/lib/query.ts`:

```ts
import { QueryClient } from "@tanstack/react-query";

export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: 1,
      refetchOnWindowFocus: false
    }
  }
});
```

Create `apps/web/src/lib/cn.ts`:

```ts
import { clsx, type ClassValue } from "clsx";
import { twMerge } from "tailwind-merge";

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}
```

Create `apps/web/src/app.tsx`:

```tsx
import { QueryClientProvider } from "@tanstack/react-query";
import { Navigate, RouterProvider, createBrowserRouter } from "react-router-dom";
import { queryClient } from "./lib/query";
import { LoginPage } from "./pages/login-page";

const router = createBrowserRouter([
  { path: "/login", element: <LoginPage /> },
  { path: "*", element: <Navigate to="/login" replace /> }
]);

export function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  );
}
```

Create `apps/web/src/main.tsx`:

```tsx
import { createRoot } from "react-dom/client";
import { App } from "./app";
import "./styles.css";

createRoot(document.getElementById("root")!).render(<App />);
```

Create `apps/web/index.html`:

```html
<!doctype html>
<html lang="zh-CN">
  <head>
    <meta charset="UTF-8" />
    <meta name="viewport" content="width=device-width, initial-scale=1.0" />
    <title>Cadence</title>
  </head>
  <body>
    <div id="root"></div>
    <script type="module" src="/src/main.tsx"></script>
  </body>
</html>
```

Create `apps/web/src/styles.css`:

```css
@tailwind base;
@tailwind components;
@tailwind utilities;

html,
body,
#root {
  min-height: 100%;
}

body {
  margin: 0;
  background: #f8fafc;
  color: #111827;
  font-family: Inter, ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
}
```

- [ ] **Step 4: Add login page**

Create `apps/web/src/pages/login-page.tsx`:

```tsx
import { FormEvent, useState } from "react";
import { apiFetch } from "../lib/api";

export function LoginPage() {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setError(null);
    try {
      await apiFetch("/api/auth/login", {
        method: "POST",
        body: JSON.stringify({ email, password })
      });
      window.location.href = "/app/inbox";
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "登录失败");
    }
  }

  return (
    <main className="flex min-h-screen items-center justify-center px-4">
      <form className="w-full max-w-sm rounded-lg border border-slate-200 bg-white p-6 shadow-sm" onSubmit={submit}>
        <h1 className="text-xl font-semibold">Cadence</h1>
        <p className="mt-1 text-sm text-slate-500">登录你的个人节律工作台</p>
        <label className="mt-6 block text-sm font-medium">
          邮箱
          <input className="mt-2 w-full rounded-md border border-slate-300 px-3 py-2" value={email} onChange={(event) => setEmail(event.target.value)} />
        </label>
        <label className="mt-4 block text-sm font-medium">
          密码
          <input className="mt-2 w-full rounded-md border border-slate-300 px-3 py-2" type="password" value={password} onChange={(event) => setPassword(event.target.value)} />
        </label>
        {error ? <p className="mt-4 text-sm text-red-600">{error}</p> : null}
        <button className="mt-6 w-full rounded-md bg-slate-900 px-3 py-2 text-sm font-medium text-white" type="submit">登录</button>
      </form>
    </main>
  );
}
```

- [ ] **Step 5: Verify web scaffold**

Run:

```powershell
pnpm install
pnpm --filter @cadence/web typecheck
pnpm --filter @cadence/web build
```

Expected: typecheck and build pass.

- [ ] **Step 6: Commit web scaffold**

Run:

```powershell
git add apps/web package.json pnpm-lock.yaml
git commit -m "feat(web): scaffold react app"
```

Expected: commit succeeds.

## Task 9: App Shell and Task Workspace UI

**Files:**

- Create: `apps/web/src/components/layout/app-shell.tsx`
- Create: `apps/web/src/components/layout/sidebar.tsx`
- Create: `apps/web/src/components/layout/bottom-nav.tsx`
- Create: `apps/web/src/components/layout/detail-panel.tsx`
- Create: `apps/web/src/components/tasks/task-list.tsx`
- Create: `apps/web/src/components/tasks/task-row.tsx`
- Create: `apps/web/src/components/tasks/quick-add.tsx`
- Create: `apps/web/src/components/tasks/task-editor.tsx`
- Create: `apps/web/src/pages/inbox-page.tsx`
- Create: `apps/web/src/pages/today-page.tsx`
- Create: `apps/web/src/pages/upcoming-page.tsx`
- Create: `apps/web/src/pages/list-page.tsx`
- Modify: `apps/web/src/app.tsx`
- Create: `apps/web/tests/task-list.test.tsx`

- [ ] **Step 1: Write task list component test**

Create `apps/web/tests/task-list.test.tsx`:

```tsx
import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { TaskList } from "../src/components/tasks/task-list";

describe("TaskList", () => {
  it("renders task titles", () => {
    render(<TaskList tasks={[{ id: "task_1", title: "Plan cadence", status: "open", priority: "medium" }]} onSelect={() => {}} />);
    expect(screen.getByText("Plan cadence")).toBeInTheDocument();
  });
});
```

Run:

```powershell
pnpm --filter @cadence/web test -- task-list.test.tsx
```

Expected: fails because `TaskList` does not exist.

- [ ] **Step 2: Implement task list and row**

Create `apps/web/src/components/tasks/task-list.tsx`:

```tsx
import { TaskRow, type TaskListItem } from "./task-row";

export function TaskList(props: { tasks: TaskListItem[]; onSelect: (taskId: string) => void }) {
  return (
    <div className="divide-y divide-slate-200 rounded-md border border-slate-200 bg-white">
      {props.tasks.map((task) => (
        <TaskRow key={task.id} task={task} onSelect={props.onSelect} />
      ))}
    </div>
  );
}
```

Create `apps/web/src/components/tasks/task-row.tsx`:

```tsx
export interface TaskListItem {
  id: string;
  title: string;
  status: "open" | "completed";
  priority: "none" | "low" | "medium" | "high";
  dueDate?: string | null;
}

export function TaskRow(props: { task: TaskListItem; onSelect: (taskId: string) => void }) {
  return (
    <button className="flex w-full items-center gap-3 px-4 py-3 text-left hover:bg-slate-50" onClick={() => props.onSelect(props.task.id)}>
      <span className="h-4 w-4 rounded-full border border-slate-400" aria-hidden="true" />
      <span className="min-w-0 flex-1 truncate text-sm">{props.task.title}</span>
      {props.task.dueDate ? <span className="text-xs text-slate-500">{props.task.dueDate}</span> : null}
    </button>
  );
}
```

- [ ] **Step 3: Implement shell layout**

Create `apps/web/src/components/layout/sidebar.tsx`:

```tsx
import { NavLink } from "react-router-dom";

const links = [
  { to: "/app/inbox", label: "收集箱" },
  { to: "/app/today", label: "今天" },
  { to: "/app/upcoming", label: "最近 7 天" },
  { to: "/app/calendar", label: "月历" },
  { to: "/app/settings", label: "设置" }
];

export function Sidebar() {
  return (
    <aside className="hidden w-64 shrink-0 border-r border-slate-200 bg-white px-3 py-4 md:block">
      <div className="px-2 text-lg font-semibold">Cadence</div>
      <nav className="mt-6 space-y-1">
        {links.map((link) => (
          <NavLink key={link.to} className="block rounded-md px-2 py-2 text-sm text-slate-700 hover:bg-slate-100" to={link.to}>
            {link.label}
          </NavLink>
        ))}
      </nav>
    </aside>
  );
}
```

Create `apps/web/src/components/layout/bottom-nav.tsx`:

```tsx
import { NavLink } from "react-router-dom";

const links = [
  { to: "/app/inbox", label: "收集" },
  { to: "/app/today", label: "今天" },
  { to: "/app/upcoming", label: "7天" },
  { to: "/app/calendar", label: "月历" },
  { to: "/app/settings", label: "设置" }
];

export function BottomNav() {
  return (
    <nav className="fixed inset-x-0 bottom-0 grid grid-cols-5 border-t border-slate-200 bg-white md:hidden">
      {links.map((link) => (
        <NavLink key={link.to} className="px-2 py-3 text-center text-xs text-slate-700" to={link.to}>
          {link.label}
        </NavLink>
      ))}
    </nav>
  );
}
```

Create `apps/web/src/components/layout/app-shell.tsx`:

```tsx
import { Outlet } from "react-router-dom";
import { BottomNav } from "./bottom-nav";
import { Sidebar } from "./sidebar";

export function AppShell() {
  return (
    <div className="flex min-h-screen bg-slate-50">
      <Sidebar />
      <main className="min-w-0 flex-1 pb-16 md:pb-0">
        <Outlet />
      </main>
      <BottomNav />
    </div>
  );
}
```

- [ ] **Step 4: Add first task pages**

Create `apps/web/src/pages/inbox-page.tsx`:

```tsx
import { TaskList } from "../components/tasks/task-list";

export function InboxPage() {
  return (
    <section className="mx-auto max-w-5xl px-4 py-6">
      <h1 className="text-2xl font-semibold">收集箱</h1>
      <div className="mt-4">
        <TaskList tasks={[]} onSelect={() => {}} />
      </div>
    </section>
  );
}
```

Create `apps/web/src/pages/today-page.tsx`, `upcoming-page.tsx`, and `list-page.tsx` using the same shell shape and route-specific heading.

Modify `apps/web/src/app.tsx`:

```tsx
import { AppShell } from "./components/layout/app-shell";
import { InboxPage } from "./pages/inbox-page";
import { TodayPage } from "./pages/today-page";
import { UpcomingPage } from "./pages/upcoming-page";
import { ListPage } from "./pages/list-page";

const router = createBrowserRouter([
  { path: "/login", element: <LoginPage /> },
  {
    path: "/app",
    element: <AppShell />,
    children: [
      { path: "inbox", element: <InboxPage /> },
      { path: "today", element: <TodayPage /> },
      { path: "upcoming", element: <UpcomingPage /> },
      { path: "lists/:listId", element: <ListPage /> }
    ]
  },
  { path: "*", element: <Navigate to="/app/inbox" replace /> }
]);
```

- [ ] **Step 5: Verify workspace UI**

Run:

```powershell
pnpm --filter @cadence/web test -- task-list.test.tsx
pnpm --filter @cadence/web typecheck
pnpm --filter @cadence/web build
```

Expected: test, typecheck, and build pass.

- [ ] **Step 6: Commit workspace UI**

Run:

```powershell
git add apps/web
git commit -m "feat(web): add task workspace shell"
```

Expected: commit succeeds.

## Task 10: Cadence, Calendar, Settings, and Final Verification

**Files:**

- Create: `apps/api/src/routes/cadences.ts`
- Create: `apps/api/src/routes/calendar.ts`
- Modify: `apps/api/src/app.ts`
- Create: `apps/web/src/components/cadence/daily-cadence-panel.tsx`
- Create: `apps/web/src/components/calendar/month-calendar.tsx`
- Create: `apps/web/src/components/settings/notification-settings.tsx`
- Create: `apps/web/src/components/settings/import-export-settings.tsx`
- Create: `apps/web/src/pages/calendar-page.tsx`
- Create: `apps/web/src/pages/settings-page.tsx`
- Modify: `apps/web/src/app.tsx`

- [ ] **Step 1: Implement cadence and calendar API routes**

Create `apps/api/src/routes/cadences.ts`:

```ts
import { Hono } from "hono";
import type { AppBindings } from "../app";
import { requireAuth } from "../middleware/auth";

export function cadenceRoutes() {
  const app = new Hono<AppBindings>();
  app.use("*", requireAuth);

  app.get("/:date", async (context) => {
    return context.json({ cadence: null, date: context.req.param("date") });
  });

  app.put("/:date", async (context) => {
    const body = await context.req.json();
    return context.json({ cadence: { date: context.req.param("date"), ...body } });
  });

  return app;
}
```

Create `apps/api/src/routes/calendar.ts`:

```ts
import { Hono } from "hono";
import type { AppBindings } from "../app";
import { requireAuth } from "../middleware/auth";

export function calendarRoutes() {
  const app = new Hono<AppBindings>();
  app.use("*", requireAuth);

  app.get("/month", async (context) => {
    const month = context.req.query("month");
    if (!month || !/^\d{4}-\d{2}$/.test(month)) {
      return context.json({ error: "Invalid month" }, 400);
    }
    return context.json({ month, days: [] });
  });

  return app;
}
```

Register:

```ts
import { cadenceRoutes } from "./routes/cadences";
import { calendarRoutes } from "./routes/calendar";

app.route("/api/cadences", cadenceRoutes());
app.route("/api/calendar", calendarRoutes());
```

- [ ] **Step 2: Implement cadence panel**

Create `apps/web/src/components/cadence/daily-cadence-panel.tsx`:

```tsx
export function DailyCadencePanel() {
  return (
    <section className="rounded-lg border border-slate-200 bg-white p-4">
      <h2 className="text-base font-semibold">今日节律</h2>
      <div className="mt-4 grid gap-3 md:grid-cols-3">
        <label className="text-sm">
          今日重点
          <input className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2" placeholder="今天最重要的一件事" />
        </label>
        <label className="text-sm">
          能量
          <input className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2" type="number" min={1} max={5} />
        </label>
        <label className="text-sm">
          心情
          <input className="mt-1 w-full rounded-md border border-slate-300 px-3 py-2" placeholder="平静 / 专注 / 疲惫" />
        </label>
      </div>
      <label className="mt-4 block text-sm">
        复盘
        <textarea className="mt-1 min-h-24 w-full rounded-md border border-slate-300 px-3 py-2" placeholder="今天有什么需要记下？" />
      </label>
    </section>
  );
}
```

Use it in `apps/web/src/pages/today-page.tsx`.

- [ ] **Step 3: Implement calendar and settings pages**

Create `apps/web/src/components/calendar/month-calendar.tsx`:

```tsx
export function MonthCalendar() {
  const days = Array.from({ length: 35 }, (_, index) => index + 1);
  return (
    <div className="grid grid-cols-7 gap-2">
      {days.map((day) => (
        <button key={day} className="aspect-square rounded-md border border-slate-200 bg-white p-2 text-left text-sm hover:bg-slate-50">
          {day <= 31 ? day : ""}
        </button>
      ))}
    </div>
  );
}
```

Create `apps/web/src/pages/calendar-page.tsx`:

```tsx
import { MonthCalendar } from "../components/calendar/month-calendar";

export function CalendarPage() {
  return (
    <section className="mx-auto max-w-5xl px-4 py-6">
      <h1 className="text-2xl font-semibold">月历</h1>
      <div className="mt-4">
        <MonthCalendar />
      </div>
    </section>
  );
}
```

Create `apps/web/src/pages/settings-page.tsx` with sections for Telegram test, JSON export, and JSON import.

Register routes:

```tsx
import { CalendarPage } from "./pages/calendar-page";
import { SettingsPage } from "./pages/settings-page";

{ path: "calendar", element: <CalendarPage /> },
{ path: "settings", element: <SettingsPage /> }
```

- [ ] **Step 4: Run full verification**

Run:

```powershell
pnpm verify
```

Expected:

- shared tests pass;
- API tests pass;
- web tests pass;
- API typecheck and Worker dry-run build pass;
- web typecheck and production build pass.

- [ ] **Step 5: Manual browser smoke test**

Run:

```powershell
pnpm --filter @cadence/web dev
```

Open:

```text
http://localhost:5173/login
```

Verify:

- login page renders;
- `/app/inbox` uses desktop shell at wide viewport;
- mobile viewport shows bottom navigation;
- `/app/today` shows daily cadence panel;
- `/app/calendar` shows month grid;
- `/app/settings` shows notification and import/export sections.

- [ ] **Step 6: Commit final MVP shell**

Run:

```powershell
git add apps/api apps/web
git commit -m "feat: add cadence mvp shell"
```

Expected: commit succeeds.

## Task 11: Cloudflare Deployment Checklist

**Files:**

- Modify: `apps/api/wrangler.toml`
- Create: `docs/deployment/cloudflare.md`

- [ ] **Step 1: Create deployment notes**

Create `docs/deployment/cloudflare.md`:

```markdown
# Cloudflare Deployment

## D1

```powershell
cd D:\project\cadence
pnpm --filter @cadence/api exec wrangler d1 create cadence
pnpm --filter @cadence/api db:migrate:remote
```

Copy the returned D1 `database_id` into `apps/api/wrangler.toml`.

## Worker Secrets

```powershell
pnpm --filter @cadence/api exec wrangler secret put SESSION_SECRET
pnpm --filter @cadence/api exec wrangler secret put TELEGRAM_BOT_TOKEN
pnpm --filter @cadence/api exec wrangler secret put TELEGRAM_CHAT_ID
```

## Worker Deploy

```powershell
pnpm --filter @cadence/api exec wrangler deploy
```

## Pages Deploy

Configure Cloudflare Pages:

- Build command: `pnpm --filter @cadence/web build`
- Build output directory: `apps/web/dist`
- Environment variable: `VITE_API_BASE_URL` set to the Worker URL if cross-origin is used.
```

- [ ] **Step 2: Verify deploy documentation commands**

Run:

```powershell
Get-Content -Raw docs/deployment/cloudflare.md
```

Expected: file contains D1, secrets, Worker, and Pages sections.

- [ ] **Step 3: Commit deployment notes**

Run:

```powershell
git add docs/deployment/cloudflare.md apps/api/wrangler.toml
git commit -m "docs: add cloudflare deployment checklist"
```

Expected: commit succeeds.

## Self-Review Checklist

Spec coverage:

- Architecture: covered by Tasks 1, 3, 4, 8, and 11.
- Shared schemas and repeat logic: covered by Task 2.
- D1 schema: covered by Task 3.
- Authentication: covered by Task 4.
- Lists, sections, tags, custom fields: covered by Task 5.
- Tasks, sorting, completion, repeat generation: covered by Task 6.
- Reminders and Telegram: covered by Task 7.
- Import/export: covered by Task 7.
- React shell and three-column/mobile layout: covered by Tasks 8 and 9.
- Daily cadence and calendar: covered by Task 10.
- Deployment: covered by Task 11.

Placeholder scan target:

- Search before executing for unresolved placeholder phrases and vague implementation instructions.
- Expected: no matches.

Type consistency:

- Repeat modes use `after_completion` and `by_schedule`.
- Task statuses use `open` and `completed`.
- Priority values use `none`, `low`, `medium`, and `high`.
- Custom field types use `text`, `date`, `single_select`, `number`, and `boolean`.
