# Cadence

Cadence is a personal task and daily cadence application. A React/Vite frontend and a Java 21 Quarkus API are packaged into one Docker image, with application data stored in SQLite.

## Repository Layout

- `apps/web`: React frontend and browser-facing tests.
- `apps/api`: Quarkus REST API, Flyway schema, and Java tests.
- `packages/shared`: frontend domain schemas and date/repeat helpers.
- `Dockerfile`: production build for the web app, Quarkus fast-jar, and SQLite runtime.

## Prerequisites

- Node.js 24 and pnpm 9.15+
- Java 21 and Maven 3.9+
- Docker with BuildKit for the production image

## Local Development

Install workspace dependencies from the repository root:

```powershell
corepack enable
pnpm install --frozen-lockfile
```

Run the API and frontend in separate terminals:

```powershell
pnpm --filter @cadence/api dev
```

```powershell
pnpm --filter @cadence/web dev
```

Quarkus listens on `http://127.0.0.1:8080`. Vite listens on `http://127.0.0.1:5173` and proxies `/api/*` to Quarkus.

## Verification

```powershell
pnpm verify
```

The API scripts require `JAVA_HOME` to point to Java 21. The repository verification runs shared and web checks before Maven API checks.

## Docker

```powershell
docker build -t cadence:quarkus .
docker run --name cadence -p 8080:8080 -v cadence-data:/data --env-file .env cadence:quarkus
```

See [Docker deployment](docs/deployment/docker.md) for environment variables, TLS requirements, health checks, backups, restore steps, and the single-container SQLite constraint.
