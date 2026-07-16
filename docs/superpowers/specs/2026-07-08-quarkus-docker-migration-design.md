# Cadence Quarkus Docker Migration Design

Date: 2026-07-08

## 1. Decision Summary

Cadence will move away from the Cloudflare stack. The approved target is a single Docker image that runs a Quarkus JVM backend, stores data in SQLite, and serves the built React frontend from the same jar.

Confirmed decisions:

- Backend: Quarkus 3.x JVM application.
- Java baseline: Java 21 LTS.
- API compatibility: preserve the existing `/api/*` paths, request shapes, response shapes, cookie behavior, and error semantics for the current MVP surface.
- Database: SQLite file stored outside the jar, mounted into the container at `/data/cadence.db`.
- Migration tool: Flyway.
- Data access: direct JDBC repositories over Hibernate/Panache for the first migration.
- Frontend: keep the current React/Vite app, build it, and package `apps/web/dist` into Quarkus static resources.
- Deployment: one Docker image, one exposed HTTP port, one persistent data volume.
- Cloudflare: remove Worker, D1, Cron Trigger, Pages routing, Wrangler deployment, and Cloudflare-specific documentation/scripts from the active deployment path.

Native image is not part of the first migration. It can be added later after the JVM Docker path is stable.

## 2. Target Runtime Architecture

Runtime layout:

```text
Browser
  |
  | HTTP same origin
  v
Quarkus container :8080
  |-- serves React static assets from jar
  |-- handles /api/* REST requests
  |-- runs reminder scheduler every 5 minutes
  |
  v
SQLite file: /data/cadence.db
```

Production uses same-origin calls:

- `/` and frontend routes return the React application.
- `/assets/*` returns static Vite assets.
- `/api/*` returns JSON API responses.

There is no production reverse proxy requirement for version 1. A reverse proxy can still be placed in front for TLS, but the app does not depend on one.

## 3. Repository Shape

Keep the current monorepo:

```text
apps/
  web/       React + Vite frontend
  api/       Quarkus backend
packages/
  shared/    TypeScript helpers still used by the frontend (dates, ids, schemas, repeat rules)
```

`apps/api` changes from a TypeScript Worker package to a Maven Quarkus project:

```text
apps/api/
  pom.xml
  src/main/java/com/cadence/api/
    CadenceApplication.java
    config/
    resource/
    service/
    repository/
    model/
    security/
    scheduler/
  src/main/resources/
    application.properties
    db/migration/
      V1__initial_schema.sql
    META-INF/resources/
      index.html
      assets/...
  src/test/java/com/cadence/api/
```

The current TypeScript API implementation under `apps/api/src` is replaced by Java source. Existing TypeScript frontend files remain in `apps/web`.

`packages/shared` stays as the frontend's TypeScript helpers. The backend imports it uses today (`createId`, date-only helpers, `createTaskSchema`/`customFieldTypeSchema` validation, `computeNextDueDate` repeat rules) are re-implemented in Java inside the Quarkus app rather than shared across the language boundary. See section 12 for the required alignment tests.

## 4. Backend Stack

Use these Quarkus capabilities:

- REST API: RESTEasy Reactive with Jackson JSON.
- Dependency injection: Quarkus Arc.
- SQLite access: Agroal datasource pooling with the pinned Xerial `sqlite-jdbc` driver in JVM mode (`db-kind=other`).
- Migrations: Flyway.
- Scheduling: Quarkus Scheduler.
- Tests: JUnit 5, RestAssured, Quarkus test support.
- Password hashing: Java implementation compatible with the current `pbkdf2$210000$base64(salt)$base64(key)` hashes.

Direct JDBC is the first implementation choice because it:

- avoids ORM boot overhead;
- avoids SQLite dialect surprises;
- maps cleanly to the existing D1/SQLite schema;
- makes SQL behavior explicit for API compatibility;
- keeps the runtime smaller for a personal single-container app.

If later query complexity grows, the repository layer can adopt Jdbi, jOOQ, or Hibernate after the migration is stable.

## 5. Database Design

The SQLite schema preserves the existing tables:

- `users`
- `sessions`
- `lists`
- `sections`
- `repeat_rules`
- `tasks`
- `checklist_items`
- `tags`
- `task_tags`
- `custom_field_definitions`
- `custom_field_values`
- `reminder_deliveries`
- `daily_cadences`
- `import_export_jobs`

`V1__initial_schema.sql` is derived from the current D1 migration, with D1-only statement markers removed. The schema keeps text timestamps, text IDs, JSON-in-text fields, and existing unique indexes.

SQLite runtime assumptions:

- One app container writes to one SQLite file.
- The application is not horizontally scaled in version 1.
- The database file lives at `/data/cadence.db` by default.
- The datasource pool is intentionally small to reduce memory and avoid unnecessary SQLite write contention.
- WAL and busy timeout settings are applied during startup or migration if they are supported by the selected JDBC driver.
- Foreign keys are enforced by D1 today; plain SQLite disables them by default, so `PRAGMA foreign_keys = ON` must be enabled per pooled connection at datasource init (every table declares `ON DELETE no action`).

## 6. API Compatibility

The Java backend must preserve these existing API groups:

- `GET /api/health`
- `POST /api/auth/login`
- `POST /api/auth/logout`
- `GET /api/auth/me`
- `/api/lists`
- `/api/sections`
- `/api/tags`
- `/api/custom-fields`
- `/api/tasks`
- `/api/cadences`
- `/api/calendar`
- `GET /api/export` and `POST /api/import`, both mounted on `/api` today (single Java resource is fine).

Compatibility rules:

- Do not accept client-supplied `userId`; derive it from the session cookie.
- Preserve JSON field names used by the frontend.
- Preserve status codes where current tests define them.
- Preserve HttpOnly session-cookie behavior.
- Keep `/api/*` as the only backend prefix.
- Return JSON error payloads with the existing frontend-compatible `error` field.

The existing TypeScript API tests are used as behavior references. During implementation, equivalent Java integration tests should be added for the highest-risk flows before replacing each route group.

## 7. Authentication And Secrets

Runtime configuration uses environment variables mapped into Quarkus config:

- `CADENCE_DB_PATH`, default `/data/cadence.db`
- `CADENCE_APP_TIMEZONE`, default `Asia/Shanghai`
- `CADENCE_COOKIE_NAME`, default `cadence_session`
- `CADENCE_ADMIN_EMAIL`
- `CADENCE_ADMIN_PASSWORD`
- `CADENCE_ADMIN_RESET`, default `false`
- `CADENCE_TELEGRAM_BOT_TOKEN`
- `CADENCE_TELEGRAM_CHAT_ID`
- `CADENCE_REMINDER_ENABLED`, default `true`

Note: the existing `CADENCE_SESSION_SECRET` binding is dead in the current implementation — sessions are validated purely by an SHA-256 hash of a random UUID looked up in the `sessions` table; the cookie is not signed. It is intentionally dropped from the new config to avoid advertising a control that does nothing. If cookie signing is wanted later, add it as a deliberate change with its own migration.

Password compatibility:

- Existing hashes use PBKDF2-SHA256.
- Existing hashes use 210000 iterations.
- Existing hashes use 16-byte salts and 32-byte derived keys encoded with standard Base64.
- Java verification and hashing must preserve that exact format.

Initial administrator behavior:

- If no user exists and `CADENCE_ADMIN_EMAIL` plus `CADENCE_ADMIN_PASSWORD` are present, create the admin user on startup.
- If the admin email already exists, do not update the password unless `CADENCE_ADMIN_RESET=true`.
- Never log plaintext passwords, password hashes, session tokens, or Telegram tokens.

Session storage remains database-backed using the `sessions` table and hashed tokens.

## 8. Reminder Scheduler

Cloudflare Cron Triggers are replaced by Quarkus Scheduler.

Behavior:

- Run every 5 minutes by default.
- Scan tasks whose `reminder_at <= now`.
- Skip completed or deleted tasks.
- Preserve the one-delivery rule enforced by `task_id + reminder_at + channel`.
- Send Telegram notifications through a notifier interface.
- Record sent and failed attempts in `reminder_deliveries`.
- If Telegram config is missing, the scheduler should not crash the app.

Only Telegram is wired today; the notifier interface may be retained for future channels but version 1 ships Telegram only.

Only one container instance is supported for scheduler execution in version 1. Multi-instance locking is out of scope because SQLite is the target datastore.

## 9. Frontend Packaging

The React app remains in `apps/web`.

Production packaging flow:

1. Run frontend tests and build.
2. Copy `apps/web/dist` into `apps/api/src/main/resources/META-INF/resources`.
3. Package the Quarkus app.
4. Build the Docker image from the packaged Quarkus app.

Frontend API calls remain same-origin by default. The existing relative `/api/*` calls can stay for production.

Local development:

- Quarkus runs on `http://localhost:8080`.
- Vite runs on `http://localhost:5173`.
- The current `apps/web/vite.config.ts` has no `server.proxy`. Production works because the app and API share an origin, but in local dev the frontend's relative `/api/*` calls hit the Vite port (5173) and miss the backend. A `server.proxy` entry forwarding `/api` to `http://localhost:8080` must be added during this migration. `VITE_API_BASE_URL` may be supported additionally for split local testing, but the proxy is the default path that keeps frontend source unchanged.

SPA fallback:

- Direct visits to `/login`, `/app/inbox`, `/app/today`, and other non-`/api` frontend routes must return `index.html`.
- `/api/*` must never fall through to the frontend.

## 10. Docker Deployment

Target user command:

```powershell
docker build -t cadence:quarkus .
docker run --name cadence -p 8080:8080 -v cadence-data:/data --env-file .env cadence:quarkus
```

Expected `.env` keys:

```text
CADENCE_ADMIN_EMAIL=admin@example.com
CADENCE_ADMIN_PASSWORD=replace-before-first-run
CADENCE_TELEGRAM_BOT_TOKEN=
CADENCE_TELEGRAM_CHAT_ID=
```

Dockerfile shape:

- Stage 1: install PNPM dependencies and build `apps/web`.
- Stage 2: build `apps/api` with Maven and include the frontend dist.
- Stage 3: run the Quarkus JVM app on a small JRE runtime image.

All three stages use BuildKit cache mounts to keep iterative rebuilds fast:

- `/root/.local/share/pnpm/store` and `node_modules` caches for stages 1 and 2 via `--mount=type=cache,target=...` so `pnpm install` only refetches changed packages.
- `/root/.m2/repository` cache for the Maven stage to avoid re-resolving dependencies on every build; this must be a BuildKit cache mount, **not** a committed image layer.

The container exposes port `8080` and stores mutable data only under `/data`.

SQLite backup:

- Because version 1 runs against a single SQLite file on a Docker volume, an application-managed online backup is preferable to a raw file copy, which can capture a half-written WAL.
- Build the runtime image with the `sqlite3` CLI available, or document a sidecar workflow using `sqlite3` from the same image to run `VACUUM INTO` / `.backup`.
- Recommended one-shot: `docker run --rm -v cadence-data:/data -v "$PWD/backups:/backup" cadence:quarkus sh -c "sqlite3 /data/cadence.db '.backup /backup/cadence-$(date +%F).db'"`.
- Recommended recurring: a host cron / `docker run` on a schedule running the same `.backup`, retaining a bounded number of recent snapshots.
- The backup mechanism does not need to live inside the Quarkus app for version 1; documenting the sidecar flow is sufficient.

## 11. Documentation Changes

Replace Cloudflare deployment docs with Docker deployment docs:

- Add `docs/deployment/docker.md`.
- Update `README.md` to describe Quarkus, SQLite, and Docker.
- Keep any Cloudflare document only as archived history if useful, not as the active deploy path.
- Remove or stop advertising `wrangler` scripts.
- `docs/deployment/docker.md` should include the SQLite backup section from §10: a copyable one-shot `docker run ... sqlite3 ... '.backup ...'` command and a recommended recurring-cron variant with bounded retention, so backup is documented as part of the deploy path rather than discovered later.

## 12. Migration Scope

In scope:

- Replace Worker backend with Quarkus backend.
- Port the logic currently imported from `packages/shared` (`createId` prefixed-UUID generation, date-only parsing/formatting/offset, `createTaskSchema`/`customFieldTypeSchema` validation rules, and `computeNextDueDate` repeat scheduling) into Java. Add parity tests that run the TypeScript and Java implementations against identical inputs and assert matching outputs, so a future divergence is caught.
- Add a `server.proxy` entry to `apps/web/vite.config.ts` so local dev `/api/*` calls reach Quarkus.
- Preserve API behavior used by the frontend.
- Preserve current SQLite-compatible schema.
- Package frontend static assets into the backend jar.
- Add Docker build and run workflow.
- Add Flyway migration and startup admin initialization.
- Add Quarkus scheduler for reminders.
- Update frontend local dev config as needed.
- Update README and deployment docs.

Out of scope for this migration:

- Native image build.
- Multi-container frontend/backend deployment.
- Multi-user registration.
- Horizontal scaling.
- PostgreSQL/MySQL support.
- New product features.
- UI redesign.

## 13. Verification Plan

Minimum verification before completion:

- `pnpm --filter @cadence/web test`
- `pnpm --filter @cadence/web typecheck`
- `pnpm --filter @cadence/web build`
- Quarkus unit and integration tests for auth, tasks, lists, cadences, calendar, import/export, and reminder scan.
- Maven package succeeds for `apps/api`.
- Docker image builds successfully.
- Docker container starts with an empty `/data` volume and creates the SQLite schema.
- Browser smoke test:
  - `/` loads the frontend.
  - `/login` direct visit loads the frontend.
  - `/api/health` returns JSON.
  - admin login succeeds.
  - create list, create task, complete task.
  - export JSON works.

## 14. Risks And Mitigations

Risk: password hash compatibility is implemented incorrectly during the Java rewrite.

Mitigation: add Java unit tests with known PBKDF2-SHA256 vectors and compatibility tests for the existing `pbkdf2$210000$...` format before wiring login. Treat this as a blocking task: the current admin password hash must verify under Java before any login route is turned on, else the first admin login breaks post-migration.

Risk: SQLite write locks under concurrent requests.

Mitigation: keep a small datasource pool, use short transactions, enable busy timeout, and support only one running app instance for version 1.

Risk: the reminder service relies on `INSERT ... ON CONFLICT(task_id, reminder_at, channel) DO UPDATE SET ... WHERE <lease/status predicates> RETURNING id` to atomically claim one delivery per 5-minute run. Older SQLite JDBC drivers or native builds may not return results from a `RETURNING` clause over JDBC.

Mitigation: verify this exact upsert-with-lease against the chosen Xerial SQLite JDBC and Agroal stack in an integration test before porting the reminder service. If `RETURNING` is unavailable, fall back to a two-step `INSERT OR IGNORE` then `SELECT id` of the affected row, or an explicit `SELECT`-then-`INSERT` inside a short transaction guarded by the unique index.

Risk: D1 enforces foreign keys; plain SQLite does not unless explicitly enabled, and every table declares `ON DELETE no action`. Without enforcement, orphaned child rows can accumulate silently after deletes.

Mitigation: enable `PRAGMA foreign_keys = ON` per connection during datasource init (before any app query), and confirm the Quarkus/Agroal datasource applies it consistently across pooled connections, not only on the first connection.

Risk: shared-logic drift between the retained TypeScript `packages/shared` and the Java port.

Mitigation: the parity tests added under section 12 run both implementations over identical inputs and must be part of CI for the Java side; the repeat-rule and date-only helpers are the highest-value cases to cover.

Risk: frontend route refresh returns 404 after packaging into Quarkus.

Mitigation: implement an explicit SPA fallback for non-`/api` routes and verify direct route visits.

Risk: API behavior drifts while rewriting from TypeScript to Java.

Mitigation: port the existing API test scenarios group by group and use current frontend tests as a compatibility signal.

Risk: Docker image grows larger than expected.

Mitigation: first optimize dependency footprint and runtime image. Native image remains a later option only after JVM mode is working.

## 15. Acceptance Criteria

The migration is done when:

- Cloudflare is no longer required to run Cadence.
- One Docker image serves both frontend and backend.
- SQLite data persists across container restarts through a Docker volume.
- Existing frontend workflows work against the Quarkus backend without route changes.
- Existing `/api/*` contracts are preserved for implemented MVP functionality.
- Reminder scanning runs inside Quarkus, with the `(task_id, reminder_at, channel)` one-delivery and lease semantics matching the original D1 behavior under the target SQLite driver.
- The Java port of the shared date/id/repeat-rule/validation helpers passes its parity tests against the TypeScript implementation.
- Deployment documentation contains a copyable Docker build/run flow.
- No secrets are committed.

## 16. References

- Xerial SQLite JDBC driver: https://github.com/xerial/sqlite-jdbc
- Quarkus datasource guide: https://quarkus.io/guides/datasource
