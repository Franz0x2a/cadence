# Cadence Quarkus Docker Migration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the Cloudflare Worker/D1 runtime with a Java 21 Quarkus application that preserves all 33 existing `/api/*` routes, persists to SQLite, serves the React build from the same jar, runs reminders in-process, and ships as one Docker image.

**Architecture:** Keep the PNPM monorepo and React frontend. Convert `apps/api` into a Maven Quarkus project using Quarkus REST/Jackson, Agroal, direct JDBC repositories, Flyway, Scheduler, and Xerial SQLite JDBC. The backend owns transactions and API compatibility; Maven copies `apps/web/dist` into `target/classes/META-INF/resources` during packaging, while explicit `/login` and `/app/*` fallback routes serve `index.html` without intercepting `/api/*` or missing assets.

**Tech Stack:** Quarkus 3.37.2, Java 21 bytecode, Maven 3.9+, REST/Jackson, Agroal, Xerial SQLite JDBC, Flyway, JUnit 5, RestAssured, React 19, Vite 7, PNPM 9, Docker BuildKit.

---

## Implementation Decision Recorded During Planning

The design named `io.quarkiverse.jdbc:quarkus-jdbc-sqlite`. Its latest release is `3.0.11`, built against Quarkus `3.15.1`, while the current Quarkus platform is `3.37.2`. This plan uses `quarkus-agroal` plus a pinned `org.xerial:sqlite-jdbc` driver in JVM mode and sets `quarkus.datasource.db-kind=other`. The first task proves Flyway, pooled connection PRAGMAs, transactions, and `ON CONFLICT ... RETURNING` against the chosen versions before any route is ported. Native-image metadata is irrelevant because native mode is out of scope.

## File Structure

Create or replace these implementation units:

```text
apps/api/
  pom.xml
  package.json
  src/main/java/com/cadence/api/
    common/                 # IDs, date-only helpers, repeat calculation, clocks
    config/                 # typed runtime configuration
    db/                     # datasource/transaction helpers
    error/                  # JSON API exceptions and mappers
    health/                 # /api/health
    security/               # PBKDF2, sessions, request authentication, admin bootstrap
    metadata/               # lists, sections, tags, custom fields
    tasks/                  # task queries, CRUD actions, repeat completion
    cadence/                # daily cadence and calendar month summaries
    transfer/               # JSON export/import validation and overwrite transaction
    reminder/               # delivery claim, Telegram notifier, scheduler
    web/                    # SPA index fallback for /login and /app/*
  src/main/resources/
    application.properties
    db/migration/V1__initial_schema.sql
  src/test/java/com/cadence/api/
    support/                # database cleanup, login helpers, fixed clocks
    ... domain tests
  src/test/resources/META-INF/resources/index.html
parity/shared-logic-cases.json
packages/shared/tests/parity.test.ts
Dockerfile
.dockerignore
docs/deployment/docker.md
```

Keep source files focused. Resource classes translate HTTP only; services own behavior and transactions; repositories own SQL; common helpers are pure and unit-tested.

### Task 1: Prove the Quarkus, Flyway, Agroal, and SQLite Runtime

**Files:**
- Create: `apps/api/pom.xml`
- Create: `apps/api/src/main/resources/application.properties`
- Create: `apps/api/src/main/resources/db/migration/V1__initial_schema.sql`
- Create: `apps/api/src/main/java/com/cadence/api/db/Database.java`
- Create: `apps/api/src/main/java/com/cadence/api/error/ApiException.java`
- Create: `apps/api/src/main/java/com/cadence/api/error/ApiExceptionMapper.java`
- Create: `apps/api/src/main/java/com/cadence/api/error/UnhandledExceptionMapper.java`
- Create: `apps/api/src/main/java/com/cadence/api/health/HealthResource.java`
- Create: `apps/api/src/test/java/com/cadence/api/db/SqliteDriverContractTest.java`
- Create: `apps/api/src/test/java/com/cadence/api/health/HealthResourceTest.java`

- [ ] **Step 1: Write the failing SQLite driver contract test**

The test must use the real Quarkus datasource and assert all of the following on at least two acquired connections:

```java
assertEquals(1, pragmaInt(connection, "foreign_keys"));
assertEquals(5000, pragmaInt(connection, "busy_timeout"));
assertEquals("wal", pragmaText(connection, "journal_mode").toLowerCase(Locale.ROOT));
```

It must also insert a task and run the exact reminder claim shape:

```sql
INSERT INTO reminder_deliveries (...)
VALUES (...)
ON CONFLICT(task_id, reminder_at, channel) DO UPDATE SET
  status = excluded.status,
  attempt_count = reminder_deliveries.attempt_count + 1,
  created_at = excluded.created_at
WHERE reminder_deliveries.status != 'sent'
RETURNING id
```

Assert that the first claim returns one ID, a protected `sent` row returns no ID, foreign-key violations fail, and a thrown transaction rolls back every write.

- [ ] **Step 2: Run the test and verify RED**

Run with a Java 21 container so the target runtime is exercised:

```powershell
wsl.exe -d archlinux -- bash -lc 'cd /mnt/d/project/cadence/.worktrees/quarkus-docker-migration && docker run --rm -v "$PWD":/workspace -w /workspace/apps/api -v cadence-m2:/root/.m2 maven:3.9-eclipse-temurin-21 mvn -Dtest=SqliteDriverContractTest test'
```

Expected: FAIL because the Maven project, datasource, migration, and test do not exist yet.

- [ ] **Step 3: Create the minimal Maven project and runtime configuration**

Pin these versions/properties in `pom.xml`:

```xml
<quarkus.platform.version>3.37.2</quarkus.platform.version>
<maven.compiler.release>21</maven.compiler.release>
<sqlite.jdbc.version>3.53.2.0</sqlite.jdbc.version>
```

Use dependencies `quarkus-rest-jackson`, `quarkus-arc`, `quarkus-agroal`, `quarkus-flyway`, `quarkus-scheduler`, `sqlite-jdbc`, `quarkus-junit5`, and `rest-assured`. Configure Surefire for the Quarkus log manager.

Use these datasource properties:

```properties
cadence.db.path=${CADENCE_DB_PATH:/data/cadence.db}
cadence.app.timezone=${CADENCE_APP_TIMEZONE:Asia/Shanghai}
cadence.cookie.name=${CADENCE_COOKIE_NAME:cadence_session}

quarkus.datasource.db-kind=other
quarkus.datasource.jdbc.driver=org.sqlite.JDBC
quarkus.datasource.jdbc.url=jdbc:sqlite:${cadence.db.path}
quarkus.datasource.jdbc.min-size=1
quarkus.datasource.jdbc.max-size=4
quarkus.datasource.jdbc.additional-jdbc-properties.foreign_keys=true
quarkus.datasource.jdbc.additional-jdbc-properties.busy_timeout=5000
quarkus.datasource.jdbc.additional-jdbc-properties.journal_mode=WAL
quarkus.datasource.jdbc.additional-jdbc-properties.synchronous=NORMAL

quarkus.flyway.locations=db/migration
quarkus.flyway.migrate-at-start=true
quarkus.http.host=0.0.0.0
quarkus.http.port=8080

%test.cadence.db.path=target/cadence-test.db
%test.quarkus.datasource.jdbc.min-size=2
%test.quarkus.datasource.jdbc.max-size=4
```

Convert `apps/api/migrations/0000_awesome_morph.sql` to Flyway SQL by removing only `--> statement-breakpoint` markers. Preserve all 14 tables, foreign keys, unique indexes, text timestamps, and integer booleans.

- [ ] **Step 4: Add JSON error handling and health endpoint**

`GET /api/health` must return exactly:

```json
{"ok":true}
```

`ApiExceptionMapper` returns `{"error": message}` with the exception status. `UnhandledExceptionMapper` logs the exception without secrets and returns `500 {"error":"Internal server error"}`. Unknown `/api/*` paths must remain a real 404, never SPA HTML.

- [ ] **Step 5: Run focused and package verification**

```powershell
wsl.exe -d archlinux -- bash -lc 'cd /mnt/d/project/cadence/.worktrees/quarkus-docker-migration && docker run --rm -v "$PWD":/workspace -w /workspace/apps/api -v cadence-m2:/root/.m2 maven:3.9-eclipse-temurin-21 mvn -Dtest=SqliteDriverContractTest,HealthResourceTest test'
```

Expected: PASS, including real Flyway migration and SQLite assertions.

- [ ] **Step 6: Commit**

```powershell
git add apps/api/pom.xml apps/api/src/main
git add apps/api/src/test/java/com/cadence/api/db apps/api/src/test/java/com/cadence/api/health
git commit -m "feat(api): establish Quarkus SQLite runtime"
```

### Task 2: Port Shared IDs, Date-Only Rules, Validation, and Repeat Logic

**Files:**
- Create: `parity/shared-logic-cases.json`
- Create: `packages/shared/tests/parity.test.ts`
- Create: `apps/api/src/main/java/com/cadence/api/common/IdGenerator.java`
- Create: `apps/api/src/main/java/com/cadence/api/common/DateOnly.java`
- Create: `apps/api/src/main/java/com/cadence/api/common/RepeatCalculator.java`
- Create: `apps/api/src/main/java/com/cadence/api/tasks/CreateTaskInput.java`
- Create: `apps/api/src/main/java/com/cadence/api/tasks/TaskInputValidator.java`
- Create: `apps/api/src/test/java/com/cadence/api/common/SharedLogicParityTest.java`

- [ ] **Step 1: Add one shared JSON fixture and failing TS/Java tests**

The fixture must cover at least:

```json
{
  "dateOnly": [
    {"value":"2026-02-28","valid":true},
    {"value":"2026-02-31","valid":false},
    {"value":"0099-12-31","valid":false}
  ],
  "repeat": [
    {"baseDate":"2026-06-23","rule":{"mode":"after_completion","frequency":"daily","interval":3},"expected":"2026-06-26"},
    {"baseDate":"2026-06-23","rule":{"mode":"by_schedule","frequency":"weekly","interval":1,"daysOfWeek":[1,5]},"expected":"2026-06-26"},
    {"baseDate":"2026-01-31","rule":{"mode":"by_schedule","frequency":"monthly","interval":1,"isMonthEnd":true},"expected":"2026-02-28"}
  ]
}
```

Both Vitest and JUnit must load this exact fixture and assert normalized outputs. ID tests assert `^task_[0-9a-f]{32}$`. Validation cases assert title trimming, default priority, invalid dates, the exact five custom-field types, UTC `Z` reminder timestamps, and rejection of offset timestamps currently rejected by Zod.

- [ ] **Step 2: Verify RED**

```powershell
pnpm --filter @cadence/shared test -- parity.test.ts
mvn -f apps/api/pom.xml "-Dtest=SharedLogicParityTest" test
```

Expected: both fail because the fixture/test or Java helpers are incomplete.

- [ ] **Step 3: Implement the minimal Java compatibility layer**

Required behavior:

```java
public String create(String prefix) {
    return prefix + "_" + UUID.randomUUID().toString().replace("-", "");
}
```

`DateOnly` accepts exactly four-digit years `0100..9999`, verifies round-trip `yyyy-MM-dd`, performs UTC-style day/month arithmetic, and clamps month-end like JavaScript. `RepeatCalculator` uses JavaScript weekday numbering (`0=Sunday`) and preserves the existing daily/weekly/monthly/yearly algorithm. `TaskInputValidator` preserves Zod defaults and field limits without applying stricter import validation.

- [ ] **Step 4: Verify GREEN**

```powershell
pnpm --filter @cadence/shared test
mvn -f apps/api/pom.xml "-Dtest=SharedLogicParityTest" test
```

Expected: PASS in both languages against the same fixture.

- [ ] **Step 5: Commit**

```powershell
git add parity packages/shared/tests/parity.test.ts apps/api/src/main/java/com/cadence/api/common apps/api/src/main/java/com/cadence/api/tasks apps/api/src/test/java/com/cadence/api/common
git commit -m "feat(api): port shared domain rules to Java"
```

### Task 3: Implement Authentication, Sessions, Cookies, and Admin Bootstrap

**Files:**
- Create: `apps/api/src/main/java/com/cadence/api/config/CadenceConfig.java`
- Create: `apps/api/src/main/java/com/cadence/api/security/PasswordService.java`
- Create: `apps/api/src/main/java/com/cadence/api/security/SessionRepository.java`
- Create: `apps/api/src/main/java/com/cadence/api/security/SessionService.java`
- Create: `apps/api/src/main/java/com/cadence/api/security/CurrentUser.java`
- Create: `apps/api/src/main/java/com/cadence/api/security/Authenticated.java`
- Create: `apps/api/src/main/java/com/cadence/api/security/SessionAuthFilter.java`
- Create: `apps/api/src/main/java/com/cadence/api/security/UserRepository.java`
- Create: `apps/api/src/main/java/com/cadence/api/security/AuthService.java`
- Create: `apps/api/src/main/java/com/cadence/api/security/AuthResource.java`
- Create: `apps/api/src/main/java/com/cadence/api/security/AdminBootstrap.java`
- Create: `apps/api/src/test/java/com/cadence/api/security/PasswordServiceTest.java`
- Create: `apps/api/src/test/java/com/cadence/api/security/AuthResourceTest.java`
- Create: `apps/api/src/test/java/com/cadence/api/security/AdminBootstrapTest.java`

- [ ] **Step 1: Write failing PBKDF2 compatibility tests**

Use a fixed known hash generated by the TypeScript implementation. Assert correct password succeeds, wrong password fails, malformed scheme/base64/iteration count fails, new hashes use 210000 iterations, 16-byte salts, 32-byte keys, standard Base64, and comparison is constant-time with `MessageDigest.isEqual`.

- [ ] **Step 2: Write failing auth integration tests**

Cover:

```text
POST /api/auth/login   400 invalid body, 401 bad credentials, 200 user DTO + Set-Cookie
GET  /api/auth/me      401 without/expired cookie, 200 with valid cookie
POST /api/auth/logout  200 with or without cookie, deletes DB session, expires cookie
```

Assert Cookie attributes: configured name, HttpOnly, SameSite=Lax, Path=/, 30-day expiry. Preserve the legacy secure-cookie rule: only plain HTTP `localhost` and `127.0.0.1` omit `Secure`; document that LAN HTTP requires TLS/reverse proxy.

- [ ] **Step 3: Verify RED**

```powershell
mvn -f apps/api/pom.xml "-Dtest=PasswordServiceTest,AuthResourceTest,AdminBootstrapTest" test
```

Expected: FAIL because the security layer is missing.

- [ ] **Step 4: Implement sessions and request authentication**

Generate a random UUID token, store only lowercase SHA-256 hex, set a fixed 30-day expiry, and never slide expiry. `@Authenticated` resources use `SessionAuthFilter`; invalid sessions return exactly `401 {"error":"Unauthorized"}`. Do not add `CADENCE_SESSION_SECRET` because the legacy value is unused.

- [ ] **Step 5: Implement admin bootstrap semantics**

On startup:

```text
no users + both admin env vars -> create Administrator/admin
existing email + CADENCE_ADMIN_RESET=false -> leave hash unchanged
existing email + CADENCE_ADMIN_RESET=true -> replace hash
missing credentials -> do not crash when a user already exists; log only a safe warning when bootstrap cannot occur
```

Never log plaintext passwords, hashes, session tokens, or Telegram tokens.

- [ ] **Step 6: Verify GREEN and commit**

```powershell
mvn -f apps/api/pom.xml "-Dtest=PasswordServiceTest,AuthResourceTest,AdminBootstrapTest" test
git add apps/api/src/main/java/com/cadence/api/config apps/api/src/main/java/com/cadence/api/security apps/api/src/test/java/com/cadence/api/security
git commit -m "feat(api): add database-backed authentication"
```

### Task 4: Port Lists, Sections, Tags, and Custom Fields

**Files:**
- Create: `apps/api/src/main/java/com/cadence/api/metadata/ListRepository.java`
- Create: `apps/api/src/main/java/com/cadence/api/metadata/ListResource.java`
- Create: `apps/api/src/main/java/com/cadence/api/metadata/SectionRepository.java`
- Create: `apps/api/src/main/java/com/cadence/api/metadata/SectionResource.java`
- Create: `apps/api/src/main/java/com/cadence/api/metadata/TagRepository.java`
- Create: `apps/api/src/main/java/com/cadence/api/metadata/TagResource.java`
- Create: `apps/api/src/main/java/com/cadence/api/metadata/CustomFieldRepository.java`
- Create: `apps/api/src/main/java/com/cadence/api/metadata/CustomFieldResource.java`
- Create: `apps/api/src/test/java/com/cadence/api/metadata/MetadataResourceTest.java`

- [ ] **Step 1: Write failing real-database route tests**

Port the highest-risk scenarios from `apps/api/tests/lists.test.ts`: unauthorized access, create status 201, archived-list 404 boundaries, duplicate reorder 400, cross-user reorder 400, tag/custom-field reference protection 409, custom-field option normalization, and blocked type changes when values exist.

Also assert response field names remain camelCase through explicit row DTOs:

```json
{"lists":[{"id":"list_1","userId":"usr_1","name":"Personal","color":null,"sortOrder":1000,"archivedAt":null,"createdAt":"...","updatedAt":"..."}]}
```

- [ ] **Step 2: Verify RED**

```powershell
mvn -f apps/api/pom.xml "-Dtest=MetadataResourceTest" test
```

Expected: 404/missing-class failures.

- [ ] **Step 3: Implement repository SQL and resources**

Preserve all 17 metadata routes and exact status/error strings. Reorder operations use one short transaction. List reorder may reorder a subset; section reorder only validates the supplied IDs belong to the requested active list. PATCH semantics must match legacy behavior, including tag PATCH clearing omitted color to null and custom-field PATCH requiring full name/type.

- [ ] **Step 4: Verify GREEN and commit**

```powershell
mvn -f apps/api/pom.xml "-Dtest=MetadataResourceTest" test
git add apps/api/src/main/java/com/cadence/api/metadata apps/api/src/test/java/com/cadence/api/metadata
git commit -m "feat(api): port metadata endpoints to Quarkus"
```

### Task 5: Port Task Queries, Creation, Ordering, Completion, and Repeats

**Files:**
- Create: `apps/api/src/main/java/com/cadence/api/tasks/TaskRepository.java`
- Create: `apps/api/src/main/java/com/cadence/api/tasks/RepeatRuleRepository.java`
- Create: `apps/api/src/main/java/com/cadence/api/tasks/TaskService.java`
- Create: `apps/api/src/main/java/com/cadence/api/tasks/TaskResource.java`
- Create: `apps/api/src/main/java/com/cadence/api/tasks/TaskModels.java`
- Create: `apps/api/src/test/java/com/cadence/api/tasks/TaskResourceTest.java`

- [ ] **Step 1: Write failing task integration tests**

Port real behavior from `apps/api/tests/tasks.test.ts`:

```text
bare query -> all visible tasks
inbox -> list_id IS NULL
today/date -> exact due_date
upcoming -> base date through +6 days
list query -> active current-user list only
unknown query/inbox+list -> 400 Invalid task query
create -> 201 and list/section ownership checks
reorder -> duplicate, cross-container, partial-container rejection
complete -> conditional open-to-completed update and next repeating task
reopen -> reject completed repeating task
delete -> soft delete
```

Assert the read DTO has exactly `id,title,status,priority,dueDate,listId,sectionId,notes,reminderAt,completedAt,sortOrder`.

- [ ] **Step 2: Verify RED**

```powershell
mvn -f apps/api/pom.xml "-Dtest=TaskResourceTest" test
```

- [ ] **Step 3: Implement task SQL and transactions**

Ordering must match:

```sql
ORDER BY
  CASE WHEN status = 'open' THEN 0 ELSE 1 END,
  CASE WHEN due_date IS NULL THEN 1 ELSE 0 END,
  due_date,
  sort_order,
  title
```

Improve the legacy failure mode without changing the HTTP contract: complete the original repeating task and insert its next occurrence in the same short transaction. Use a conditional update so concurrent completion can create at most one next task.

- [ ] **Step 4: Verify GREEN and commit**

```powershell
mvn -f apps/api/pom.xml "-Dtest=TaskResourceTest" test
git add apps/api/src/main/java/com/cadence/api/tasks apps/api/src/test/java/com/cadence/api/tasks
git commit -m "feat(api): port task workflows to Quarkus"
```

### Task 6: Port Daily Cadence and Calendar Month Summaries

**Files:**
- Create: `apps/api/src/main/java/com/cadence/api/cadence/CadenceRepository.java`
- Create: `apps/api/src/main/java/com/cadence/api/cadence/CadenceResource.java`
- Create: `apps/api/src/main/java/com/cadence/api/cadence/CalendarRepository.java`
- Create: `apps/api/src/main/java/com/cadence/api/cadence/CalendarResource.java`
- Create: `apps/api/src/test/java/com/cadence/api/cadence/CadenceCalendarResourceTest.java`

- [ ] **Step 1: Write failing cadence/calendar tests**

Cover user scoping, invalid dates/months, null response, empty PUT, partial PUT preserving omitted fields, explicit null clearing, limits (`focusText 2000`, `energyLevel 1..5`, `mood 100`, `reviewText 10000`), leap-year February, full day arrays, task counts, and `hasCadence`.

- [ ] **Step 2: Verify RED**

```powershell
mvn -f apps/api/pom.xml "-Dtest=CadenceCalendarResourceTest" test
```

- [ ] **Step 3: Implement exact partial-update semantics**

Use Jackson presence tracking rather than a plain record whose nulls cannot distinguish omitted from explicit null. Reject unknown cadence fields, but allow `{}`. Return 200 for both insert and update.

- [ ] **Step 4: Verify GREEN and commit**

```powershell
mvn -f apps/api/pom.xml "-Dtest=CadenceCalendarResourceTest" test
git add apps/api/src/main/java/com/cadence/api/cadence apps/api/src/test/java/com/cadence/api/cadence
git commit -m "feat(api): port cadence and calendar endpoints"
```

### Task 7: Port Transactional JSON Export and Overwrite Import

**Files:**
- Create: `apps/api/src/main/java/com/cadence/api/transfer/ImportExportRepository.java`
- Create: `apps/api/src/main/java/com/cadence/api/transfer/ImportExportService.java`
- Create: `apps/api/src/main/java/com/cadence/api/transfer/ImportExportResource.java`
- Create: `apps/api/src/test/java/com/cadence/api/transfer/ImportExportResourceTest.java`

- [ ] **Step 1: Write failing import/export integration tests**

Port the contract from `apps/api/tests/import-export.test.ts`: export all 11 data arrays, exclude auth secrets, scope task-tag joins through both task and tag ownership, require `overwrite:true`, reject malformed JSON/rows/relationships, rewrite direct `userId` fields, preserve IDs/timestamps, reject section/list and field/task-list mismatches, and return exact summary counts.

Add real SQLite tests for:

```text
data:{} is valid and clears current-user business rows
insert failure rolls back all staged deletes and inserts
other users' rows remain untouched
foreign-key and unique-key failures return 400 Invalid import payload without partial mutation
```

- [ ] **Step 2: Verify RED**

```powershell
mvn -f apps/api/pom.xml "-Dtest=ImportExportResourceTest" test
```

- [ ] **Step 3: Implement whitelist validation and one overwrite transaction**

Do not apply stricter CRUD validation to imported enum/date/JSON fields; preserve the legacy row-type and relationship rules. Delete and insert in foreign-key-safe order inside `Database.transaction`. Keep `import_export_jobs` schema-only because the legacy runtime does not use it.

- [ ] **Step 4: Verify GREEN and commit**

```powershell
mvn -f apps/api/pom.xml "-Dtest=ImportExportResourceTest" test
git add apps/api/src/main/java/com/cadence/api/transfer apps/api/src/test/java/com/cadence/api/transfer
git commit -m "feat(api): port transactional import and export"
```

### Task 8: Port Reminder Claims, Telegram Delivery, and Scheduler

**Files:**
- Create: `apps/api/src/main/java/com/cadence/api/reminder/Notifier.java`
- Create: `apps/api/src/main/java/com/cadence/api/reminder/TelegramNotifier.java`
- Create: `apps/api/src/main/java/com/cadence/api/reminder/ReminderRepository.java`
- Create: `apps/api/src/main/java/com/cadence/api/reminder/ReminderService.java`
- Create: `apps/api/src/main/java/com/cadence/api/reminder/ReminderScheduler.java`
- Create: `apps/api/src/test/java/com/cadence/api/reminder/ReminderServiceTest.java`

- [ ] **Step 1: Write failing real-SQL reminder tests**

Cover open/due/deleted/completed filtering, sent suppression, three-attempt cap, fresh pending lease suppression, stale pending reclaim after 10 minutes, claim-before-send, notifier failure -> failed, later rows continue after any single-row failure, and sent-status write failure remaining at-least-once after the lease.

- [ ] **Step 2: Verify RED**

```powershell
mvn -f apps/api/pom.xml "-Dtest=ReminderServiceTest" test
```

- [ ] **Step 3: Implement the exact atomic claim**

Use the tested conditional SQLite UPSERT with `RETURNING id`. Scheduler defaults to every five minutes, is disabled by `CADENCE_REMINDER_ENABLED=false`, and returns quietly when Telegram token/chat ID are missing. Use `java.net.http.HttpClient`; send `title + "\n\n" + body`, disable previews, and redact the token from all errors/logs.

- [ ] **Step 4: Verify GREEN and commit**

```powershell
mvn -f apps/api/pom.xml "-Dtest=ReminderServiceTest" test
git add apps/api/src/main/java/com/cadence/api/reminder apps/api/src/test/java/com/cadence/api/reminder
git commit -m "feat(api): run reminder delivery in Quarkus"
```

### Task 9: Add Vite Proxy, Jar Static Packaging, and SPA Fallback

**Files:**
- Modify: `apps/web/vite.config.ts`
- Create: `apps/web/tests/vite-config.test.ts`
- Modify: `apps/api/pom.xml`
- Create: `apps/api/src/main/java/com/cadence/api/web/SpaFallbackResource.java`
- Create: `apps/api/src/test/resources/META-INF/resources/index.html`
- Create: `apps/api/src/test/java/com/cadence/api/web/SpaFallbackResourceTest.java`

- [ ] **Step 1: Write failing proxy and fallback tests**

Vite config must expose:

```ts
server: {
  port: 5173,
  proxy: {
    "/api": {
      target: "http://127.0.0.1:8080",
      changeOrigin: true
    }
  }
}
```

Quarkus tests assert `/login` and `/app/inbox` return the test `index.html`, while `/api/not-found`, `/assets/not-found.js`, and other file-extension paths return real 404 responses.

- [ ] **Step 2: Verify RED**

```powershell
pnpm --filter @cadence/web test -- vite-config.test.ts
mvn -f apps/api/pom.xml "-Dtest=SpaFallbackResourceTest" test
```

- [ ] **Step 3: Implement packaging without dirtying source resources**

Use `maven-resources-plugin` in `prepare-package` to copy `../web/dist` into `${project.build.outputDirectory}/META-INF/resources`. Do not copy generated frontend files into `src/main/resources`.

- [ ] **Step 4: Verify GREEN and packaged contents**

```powershell
pnpm --filter @cadence/web test
pnpm --filter @cadence/web build
mvn -f apps/api/pom.xml -DskipTests package
jar tf apps/api/target/cadence-api-*-runner.jar | Select-String 'META-INF/resources/index.html'
```

If Quarkus fast-jar does not produce a runner jar, inspect `apps/api/target/quarkus-app/app/*.jar` and verify the copied resource there.

- [ ] **Step 5: Commit**

```powershell
git add apps/web/vite.config.ts apps/web/tests/vite-config.test.ts apps/api/pom.xml apps/api/src/main/java/com/cadence/api/web apps/api/src/test
git commit -m "feat(web): package the SPA with Quarkus"
```

### Task 10: Remove the Active Cloudflare Runtime and Add Docker Deployment

**Files:**
- Replace: `apps/api/package.json`
- Delete: `apps/api/src/**/*.ts`
- Delete: `apps/api/tests/**/*.ts`
- Delete: `apps/api/migrations/**`
- Delete: `apps/api/drizzle.config.ts`
- Delete: `apps/api/tsconfig.json`
- Delete: `apps/api/vitest.config.ts`
- Delete: `apps/api/wrangler.toml`
- Modify: `package.json`
- Modify: `.gitignore`
- Create: `.dockerignore`
- Create: `Dockerfile`
- Modify: `README.md`
- Delete: `docs/deployment/cloudflare.md`
- Create: `docs/deployment/docker.md`

- [ ] **Step 1: Write failing build-script assertions**

Add a small Node/Vitest or PowerShell verification that rejects active references to `wrangler`, D1, Cloudflare Pages, Worker deploy, and Cron Triggers outside archived design/history docs. Assert root build order is shared -> web -> Maven API.

- [ ] **Step 2: Verify RED**

```powershell
rg -n "wrangler|Cloudflare Pages|Cron Triggers|D1Database" package.json apps/api README.md docs/deployment
```

Expected: matches in the active runtime and deployment docs.

- [ ] **Step 3: Replace scripts and remove legacy API files**

Keep `apps/api/package.json` as a workspace command wrapper only:

```json
{
  "name": "@cadence/api",
  "private": true,
  "scripts": {
    "dev": "mvn quarkus:dev",
    "lint": "mvn -DskipTests compile",
    "typecheck": "mvn -DskipTests compile",
    "test": "mvn test",
    "build": "mvn -DskipTests package"
  }
}
```

Root `build` must build the frontend before Maven packages static assets. Root `test` must run shared/web tests and Maven tests. Do not retain the user's real D1 ID in the feature branch; the whole Wrangler file is removed, while the main checkout remains untouched.

- [ ] **Step 4: Add production Dockerfile**

Use three stages with BuildKit caches:

```text
node:24-alpine              -> corepack/pnpm install + web build
maven:3.9-eclipse-temurin-21 -> Maven package using copied dist
eclipse-temurin:21-jre      -> quarkus-app + sqlite3 CLI, port 8080, /data
```

Use exec-form `CMD ["java","-jar","/app/quarkus-run.jar"]`. Add a non-root runtime user that can write `/data`. `.dockerignore` must exclude `.git`, `.worktrees`, `.superpowers`, `.playwright-mcp`, `.agents`, all `node_modules`, `dist`, `target`, local DBs, `.env`, and backups.

- [ ] **Step 5: Document run and safe SQLite backup**

Document:

```powershell
docker build -t cadence:quarkus .
docker run --name cadence -p 8080:8080 -v cadence-data:/data --env-file .env cadence:quarkus
$stamp = Get-Date -Format yyyy-MM-dd
docker run --rm --entrypoint sh -v cadence-data:/data -v "${PWD}/backups:/backup" cadence:quarkus -c "sqlite3 /data/cadence.db '.backup /backup/cadence-$stamp.db'"
```

Include a bounded-retention cron example, restore procedure, required environment variables, TLS/cookie note, health check, and one-container-only SQLite limitation. Never include real secrets.

- [ ] **Step 6: Verify and commit**

```powershell
pnpm install --frozen-lockfile --config.confirmModulesPurge=false
pnpm verify
rg -n "wrangler|D1Database|@cloudflare/workers-types" package.json pnpm-lock.yaml apps/api README.md docs/deployment
git diff --check
git add package.json pnpm-lock.yaml .gitignore .dockerignore Dockerfile README.md docs/deployment apps/api
git commit -m "build: replace Cloudflare deployment with Docker"
```

Expected: verification passes and the final `rg` has no active-runtime matches.

### Task 11: Run Full Java 21, Docker, API, and Browser Acceptance

**Files:**
- Create if needed: `apps/api/src/test/java/com/cadence/api/ApiAcceptanceTest.java`
- Modify only if a failing acceptance check exposes a real defect.

- [ ] **Step 1: Run the complete frontend and Java suites from a clean state**

```powershell
$env:Path='C:\nvm4w\nodejs;' + $env:Path
$env:CI='true'
pnpm install --frozen-lockfile --config.confirmModulesPurge=false
pnpm --filter @cadence/shared test
pnpm --filter @cadence/shared typecheck
pnpm --filter @cadence/web test
pnpm --filter @cadence/web typecheck
pnpm --filter @cadence/web build
wsl.exe -d archlinux -- bash -lc 'cd /mnt/d/project/cadence/.worktrees/quarkus-docker-migration && docker run --rm -v "$PWD":/workspace -w /workspace/apps/api -v cadence-m2:/root/.m2 maven:3.9-eclipse-temurin-21 mvn test package'
```

Expected: all commands exit 0 with zero test failures.

- [ ] **Step 2: Build the Docker image with BuildKit**

```powershell
wsl.exe -d archlinux -- bash -lc 'cd /mnt/d/project/cadence/.worktrees/quarkus-docker-migration && DOCKER_BUILDKIT=1 docker build --progress=plain -t cadence:quarkus .'
```

Expected: image builds successfully on Java 21 and contains `sqlite3`.

- [ ] **Step 3: Start with an empty volume and verify persistence/schema**

Create a temporary env file outside Git, start the container, wait for `/api/health`, inspect logs for Flyway success, and verify all 14 tables exist. Restart the same container/volume and confirm created data remains.

- [ ] **Step 4: Browser/API smoke the required workflow**

Verify:

```text
GET / and direct GET /login load React
GET /api/health returns JSON
admin login sets the session cookie
create list
create task
complete task
GET /api/export returns version 1 data
GET /api/not-found and /assets/not-found.js return real 404
```

Use Playwright for desktop and mobile screenshots only as a regression check; no UI redesign is part of this task.

- [ ] **Step 5: Run final repository checks**

```powershell
git status --short --branch
git diff --check develop...HEAD
git diff --stat develop...HEAD
rg -n "password|token|secret|7bf93fe3-29e0-467c-925c-da7f04a176ea" --glob '!docs/superpowers/**' --glob '!*.test.*'
```

Review every hit; no secret, password, session token, Telegram token, or obsolete D1 identifier may be committed.

- [ ] **Step 6: Request final code review and fix all Critical/Important findings**

Use the full design spec and this plan as review requirements. Re-run the complete verification after every review fix.

- [ ] **Step 7: Commit final acceptance fixes if any**

```powershell
git add <only-files-changed-by-acceptance-fixes>
git commit -m "fix(api): close migration acceptance gaps"
```

Do not push or merge unless the user explicitly requests it.
