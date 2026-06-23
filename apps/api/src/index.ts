import type { Env } from "./env";
import { createApp } from "./app";
import { runReminderScan } from "./services/reminder-service";

const app = createApp();

export default {
  fetch: app.fetch,
  async scheduled(_event: ScheduledEvent, env: Env, _ctx: ExecutionContext) {
    await runReminderScan(env);
  }
};
