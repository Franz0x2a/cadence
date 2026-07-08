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
  shared/    TypeScript helpers still used by the frontend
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

## 4. Backend Stack

Use these Quarkus capabilities:

- REST API: RESTEasy Reactive with Jackson JSON.
- Dependency injection: Quarkus Arc.
- SQLite access: Quarkiverse SQLite JDBC extension with Agroal datasource pooling.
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
- `GET /api/export`
- `POST /api/import`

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
- `CADENCE_SESSION_SECRET`
- `CADENCE_ADMIN_EMAIL`
- `CADENCE_ADMIN_PASSWORD`
- `CADENCE_ADMIN_RESET`, default `false`
- `CADENCE_TELEGRAM_BOT_TOKEN`
- `CADENCE_TELEGRAM_CHAT_ID`
- `CADENCE_REMINDER_ENABLED`, default `true`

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
- Vite proxies `/api/*` to the Quarkus dev server, or `VITE_API_BASE_URL` is supported for split local testing.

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
CADENCE_SESSION_SECRET=replace-with-long-random-value
CADENCE_ADMIN_EMAIL=admin@example.com
CADENCE_ADMIN_PASSWORD=replace-before-first-run
CADENCE_TELEGRAM_BOT_TOKEN=
CADENCE_TELEGRAM_CHAT_ID=
```

Dockerfile shape:

- Stage 1: install PNPM dependencies and build `apps/web`.
- Stage 2: build `apps/api` with Maven and include the frontend dist.
- Stage 3: run the Quarkus JVM app on a small JRE runtime image.

The container exposes port `8080` and stores mutable data only under `/data`.

## 11. Documentation Changes

Replace Cloudflare deployment docs with Docker deployment docs:

- Add `docs/deployment/docker.md`.
- Update `README.md` to describe Quarkus, SQLite, and Docker.
- Keep any Cloudflare document only as archived history if useful, not as the active deploy path.
- Remove or stop advertising `wrangler` scripts.

## 12. Migration Scope

In scope:

- Replace Worker backend with Quarkus backend.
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

Mitigation: add Java unit tests with known PBKDF2-SHA256 vectors and compatibility tests for the existing `pbkdf2$210000$...` format before wiring login.

Risk: SQLite write locks under concurrent requests.

Mitigation: keep a small datasource pool, use short transactions, enable busy timeout, and support only one running app instance for version 1.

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
- Reminder scanning runs inside Quarkus.
- Deployment documentation contains a copyable Docker build/run flow.
- No secrets are committed.

## 16. References

- Quarkus SQLite JDBC extension: https://quarkus.io/extensions/io.quarkiverse.jdbc/quarkus-jdbc-sqlite/
- Quarkus datasource guide: https://quarkus.io/guides/datasource
