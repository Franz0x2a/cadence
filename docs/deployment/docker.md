# Docker Deployment

This deployment runs the React frontend, Quarkus API, reminder scheduler, and SQLite database from one application container. Run all commands from the repository root.

## Requirements

- Docker Engine with BuildKit enabled.
- One persistent Docker volume for `/data`.
- A TLS reverse proxy for any non-localhost deployment.
- Exactly one running Cadence application container per SQLite volume.

## Environment

Create a local `.env` file that is never committed:

```dotenv
CADENCE_ADMIN_EMAIL=admin@example.com
CADENCE_ADMIN_PASSWORD=replace-with-a-strong-password
CADENCE_ADMIN_RESET=false
CADENCE_APP_TIMEZONE=Asia/Shanghai
CADENCE_COOKIE_NAME=cadence_session
CADENCE_REMINDER_ENABLED=true
CADENCE_TELEGRAM_BOT_TOKEN=
CADENCE_TELEGRAM_CHAT_ID=
```

Configuration reference:

| Variable | Required | Default | Purpose |
| --- | --- | --- | --- |
| `CADENCE_DB_PATH` | No | `/data/cadence.db` | SQLite file inside the mounted volume. |
| `CADENCE_ADMIN_EMAIL` | On first empty database | Empty | Initial administrator email. |
| `CADENCE_ADMIN_PASSWORD` | On first empty database | Empty | Initial administrator password. |
| `CADENCE_ADMIN_RESET` | No | `false` | Set to `true` for one startup to replace the matching administrator password, then return it to `false`. |
| `CADENCE_APP_TIMEZONE` | No | `Asia/Shanghai` | Date and repeat-rule timezone. |
| `CADENCE_COOKIE_NAME` | No | `cadence_session` | Session cookie name. |
| `CADENCE_REMINDER_ENABLED` | No | `true` | Enables the five-minute reminder scan. |
| `CADENCE_TELEGRAM_BOT_TOKEN` | For Telegram reminders | Empty | Telegram bot token. |
| `CADENCE_TELEGRAM_CHAT_ID` | For Telegram reminders | Empty | Telegram destination chat. |

Do not put real passwords or tokens in the image, repository, command history, or deployment logs. Restrict access to `.env` on the host.

## Build And Run

```powershell
docker build -t cadence:quarkus .
docker volume create cadence-data
docker run -d --name cadence --restart unless-stopped -p 8080:8080 -v cadence-data:/data --env-file .env cadence:quarkus
```

Flyway creates the schema on the first startup. Check startup and migration logs:

```powershell
docker logs cadence
```

Verify health from the host:

```powershell
Invoke-RestMethod http://127.0.0.1:8080/api/health
```

Expected response:

```json
{"ok":true}
```

## TLS And Cookies

Plain HTTP is supported only for `localhost` and `127.0.0.1`. For a LAN address or public hostname, put Cadence behind a TLS reverse proxy and forward the original host and scheme. Session cookies are marked `Secure` outside local loopback HTTP; login over plain LAN HTTP will therefore not produce a usable browser session.

Expose only the reverse proxy publicly. Keep the application port and Docker socket private.

## Online Backup

The database uses WAL mode. Do not copy the database file directly while the app is running. Use SQLite's online `.backup` command from the same image:

```powershell
$stamp = Get-Date -Format yyyy-MM-dd-HHmmss
New-Item -ItemType Directory -Force backups | Out-Null
docker run --rm --entrypoint sh -v cadence-data:/data -v "${PWD}/backups:/backup" cadence:quarkus -c "sqlite3 /data/cadence.db '.backup /backup/cadence-$stamp.db'"
```

Verify the backup before relying on it:

```powershell
docker run --rm --entrypoint sh -v "${PWD}/backups:/backup" cadence:quarkus -c "sqlite3 /backup/cadence-$stamp.db 'pragma integrity_check;'"
```

The expected output is `ok`.

### Scheduled Backup And Retention

On a Linux Docker host, save this as `/usr/local/sbin/backup-cadence.sh` and make the backup directory writable by the container user:

```sh
#!/bin/sh
set -eu

backup_dir=/srv/cadence/backups
stamp=$(date +%Y-%m-%d-%H%M%S)
mkdir -p "$backup_dir"

docker run --rm --entrypoint sh \
  -v cadence-data:/data \
  -v "$backup_dir:/backup" \
  cadence:quarkus \
  -c "sqlite3 /data/cadence.db '.backup /backup/cadence-$stamp.db'"

find "$backup_dir" -type f -name 'cadence-*.db' -mtime +14 -delete
```

Example daily cron entry:

```cron
17 2 * * * /usr/local/sbin/backup-cadence.sh >>/var/log/cadence-backup.log 2>&1
```

This keeps 14 days of completed backups. Monitor the cron exit status and disk usage.

## Restore

Restoring overwrites the active database. Verify the selected backup with `pragma integrity_check`, take a fresh safety backup, and stop the application before continuing.

```powershell
$backup = "cadence-2026-07-16-020000.db"
docker stop cadence
docker run --rm --entrypoint sh -v cadence-data:/data -v "${PWD}/backups:/backup" cadence:quarkus -c "rm -f /data/cadence.db /data/cadence.db-wal /data/cadence.db-shm && sqlite3 /data/cadence.db '.restore /backup/$backup'"
docker start cadence
```

Then check `docker logs cadence`, call `/api/health`, and verify a known record through the application. If restore validation fails, stop the container and restore the safety backup.

## Upgrade And Rollback

Build a versioned image, take an online backup, then recreate the application container against the same volume. Never run old and new containers against the volume simultaneously.

```powershell
docker build -t cadence:2026-07-16 .
docker stop cadence
docker rm cadence
docker run -d --name cadence --restart unless-stopped -p 8080:8080 -v cadence-data:/data --env-file .env cadence:2026-07-16
```

To roll back application code, recreate the container with the previous image tag. If a future schema migration is not backward compatible, restore the pre-upgrade backup before starting the previous image.

## SQLite Operating Boundary

This version supports one application container and one scheduler against one SQLite file. Do not scale the service to multiple replicas and do not mount the same volume into multiple running Cadence containers. Use the online backup helper as a short-lived second container; it opens SQLite only for the backup operation.
