import type { Env } from "../env";
import type { Notifier } from "./notifier";
import { TelegramNotifier } from "./telegram-notifier";

const MAX_REMINDER_ATTEMPTS = 3;
const REMINDER_CHANNEL = "telegram";

export interface ReminderDecisionInput {
  status: string;
  reminderAt: string | null;
  deletedAt: string | null;
  successfulDeliveryId: string | null;
  attemptCount: number | null;
  now: string;
  maxAttempts: number;
}

interface ReminderRow {
  id: string;
  userId: string;
  title: string;
  notes: string | null;
  status: string;
  reminderAt: string | null;
  deletedAt: string | null;
  deliveryId: string | null;
  deliveryStatus: string | null;
  attemptCount: number | null;
}

export function shouldSendReminder(input: ReminderDecisionInput): boolean {
  if (input.status !== "open") {
    return false;
  }
  if (input.deletedAt !== null) {
    return false;
  }
  if (input.reminderAt === null || input.reminderAt > input.now) {
    return false;
  }
  if (input.successfulDeliveryId !== null) {
    return false;
  }

  return (input.attemptCount ?? 0) < input.maxAttempts;
}

export async function runReminderScan(env: Env): Promise<void> {
  if (!env.TELEGRAM_BOT_TOKEN || !env.TELEGRAM_CHAT_ID) {
    return;
  }

  await scanDueReminders(env, new TelegramNotifier(env.TELEGRAM_BOT_TOKEN, env.TELEGRAM_CHAT_ID));
}

export async function scanDueReminders(env: Env, notifier: Notifier, now = new Date().toISOString()): Promise<void> {
  const rows = await env.DB.prepare(
    `
      select
        tasks.id,
        tasks.user_id as userId,
        tasks.title,
        tasks.notes,
        tasks.status,
        tasks.reminder_at as reminderAt,
        tasks.deleted_at as deletedAt,
        reminder_deliveries.id as deliveryId,
        reminder_deliveries.status as deliveryStatus,
        reminder_deliveries.attempt_count as attemptCount
      from tasks
      left join reminder_deliveries
        on reminder_deliveries.task_id = tasks.id
        and reminder_deliveries.reminder_at = tasks.reminder_at
        and reminder_deliveries.channel = ?
      where tasks.reminder_at is not null
        and tasks.reminder_at <= ?
    `
  )
    .bind(REMINDER_CHANNEL, now)
    .all<ReminderRow>();

  for (const row of rows.results ?? []) {
    const successfulDeliveryId = row.deliveryStatus === "sent" ? row.deliveryId : null;
    if (
      !shouldSendReminder({
        status: row.status,
        reminderAt: row.reminderAt,
        deletedAt: row.deletedAt,
        successfulDeliveryId,
        attemptCount: row.attemptCount,
        now,
        maxAttempts: MAX_REMINDER_ATTEMPTS
      })
    ) {
      continue;
    }

    const reminderAt = row.reminderAt;
    if (reminderAt === null) {
      continue;
    }

    try {
      await notifier.send({
        title: row.title,
        body: row.notes ?? ""
      });
      await upsertReminderDelivery(env, {
        userId: row.userId,
        taskId: row.id,
        reminderAt,
        status: "sent",
        lastError: null,
        sentAt: now,
        now
      });
    } catch (error) {
      await upsertReminderDelivery(env, {
        userId: row.userId,
        taskId: row.id,
        reminderAt,
        status: "failed",
        lastError: error instanceof Error ? error.message : String(error),
        sentAt: null,
        now
      });
    }
  }
}

async function upsertReminderDelivery(
  env: Env,
  input: {
    userId: string;
    taskId: string;
    reminderAt: string;
    status: "sent" | "failed";
    lastError: string | null;
    sentAt: string | null;
    now: string;
  }
): Promise<void> {
  await env.DB.prepare(
    `
      insert into reminder_deliveries (
        id,
        user_id,
        task_id,
        reminder_at,
        channel,
        status,
        attempt_count,
        last_error,
        sent_at,
        created_at
      )
      values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      on conflict(task_id, reminder_at, channel) do update set
        status = excluded.status,
        attempt_count = reminder_deliveries.attempt_count + 1,
        last_error = excluded.last_error,
        sent_at = excluded.sent_at
    `
  )
    .bind(
      crypto.randomUUID(),
      input.userId,
      input.taskId,
      input.reminderAt,
      REMINDER_CHANNEL,
      input.status,
      1,
      input.lastError,
      input.sentAt,
      input.now
    )
    .run();
}
