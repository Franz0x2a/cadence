# Cloudflare Deployment

These commands are Windows/PowerShell oriented. Run them from the repo root. For the main checkout, that is `D:\project\cadence`; if you are working from a linked worktree such as `D:\project\cadence\.worktrees\feat-cadence-mvp`, run the same commands from that worktree root.

Do not commit real Worker secrets or tokens. Store secrets with `wrangler secret put`.

## D1

```powershell
cd D:\project\cadence
pnpm --filter @cadence/api exec wrangler d1 create cadence
pnpm --filter @cadence/api db:migrate:remote
```

Copy the returned D1 `database_id` into `apps/api/wrangler.toml`, replacing the placeholder:

```toml
database_id = "00000000-0000-0000-0000-000000000000"
```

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
- Environment variable: `VITE_API_BASE_URL` set to the Worker URL if cross-origin is used.
