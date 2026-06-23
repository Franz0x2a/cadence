# Cloudflare Deployment

These commands are Windows/PowerShell oriented. Run them from the repo root. For the main checkout, that is `D:\project\cadence`; if you are working from a linked worktree such as `D:\project\cadence\.worktrees\feat-cadence-mvp`, run the same commands from that worktree root.

Do not commit real Worker secrets or tokens. Store secrets with `wrangler secret put`.

## D1

```powershell
cd D:\project\cadence
pnpm --filter @cadence/api exec wrangler d1 create cadence
```

Copy the returned D1 `database_id` into `apps/api/wrangler.toml`, replacing the placeholder:

```toml
database_id = "00000000-0000-0000-0000-000000000000"
```

The D1 `database_id` is not a secret and can be committed. Do not invent one; use the value returned by Cloudflare.

Then run the remote migration:

```powershell
pnpm --filter @cadence/api db:migrate:remote
```

## Administrator Seed

Version 1 uses a single administrator account. After migrations, run the seed script once before the first login. The script reads `ADMIN_EMAIL` and `ADMIN_PASSWORD`, hashes the password locally, and upserts the user by email so it is safe to rerun when rotating the initial password.

Do not commit these values to the repo and do not put them in `wrangler.toml`. Enter the password with `Read-Host -AsSecureString` so the plaintext password is not written to PowerShell history.

Rerunning the seed with the same `ADMIN_EMAIL` updates that administrator's password. Using a different email creates another administrator account.

Local D1:

```powershell
$env:ADMIN_EMAIL = Read-Host "Admin email"
$adminPassword = Read-Host "Admin password" -AsSecureString
$env:ADMIN_PASSWORD = [System.Net.NetworkCredential]::new("", $adminPassword).Password

try {
  pnpm --filter @cadence/api db:seed
} finally {
  Remove-Item Env:\ADMIN_EMAIL -ErrorAction SilentlyContinue
  Remove-Item Env:\ADMIN_PASSWORD -ErrorAction SilentlyContinue
  Remove-Variable adminPassword -ErrorAction SilentlyContinue
}
```

Remote D1:

```powershell
$env:ADMIN_EMAIL = Read-Host "Admin email"
$adminPassword = Read-Host "Admin password" -AsSecureString
$env:ADMIN_PASSWORD = [System.Net.NetworkCredential]::new("", $adminPassword).Password

try {
  pnpm --filter @cadence/api db:seed -- --remote
} finally {
  Remove-Item Env:\ADMIN_EMAIL -ErrorAction SilentlyContinue
  Remove-Item Env:\ADMIN_PASSWORD -ErrorAction SilentlyContinue
  Remove-Variable adminPassword -ErrorAction SilentlyContinue
}
```

The seed command writes only the hashed password to D1 and does not print the plaintext password or hash.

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

`apps/api/wrangler.toml` already includes the cron trigger:

```toml
[triggers]
crons = ["*/5 * * * *"]
```

After deploy, verify in the Cloudflare dashboard that the Worker has the expected cron trigger attached.

## Pages Deploy

Configure Cloudflare Pages:

- Build command: `pnpm --filter @cadence/web build`
- Build output directory: `apps/web/dist`
- The current web app calls same-origin `/api/*` routes, for example `/api/auth/login`.
- Configure a Cloudflare route, Pages Function proxy, reverse proxy, or equivalent routing so requests under the Pages domain at `/api/*` are forwarded to the Worker.
- If a future deployment should call a cross-origin Worker URL directly, first implement and test web support for a configurable API base URL such as `VITE_API_BASE_URL`.
