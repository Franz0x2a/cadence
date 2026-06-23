import type { Env } from "../env";
import type { Notifier } from "./notifier";
import { TelegramNotifier } from "./telegram-notifier";

const MAX_REMINDER_ATTEMPTS = 3;
const REMINDER_CLAIM_LEASE_MS = 10 * 60 * 1000;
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

interface ClaimReminderInput {
  userId: string;
  taskId: string;
  reminderAt: string;
  now: string;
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

    let deliveryId: string | null = null;
    try {
      deliveryId = await claimReminderDelivery(env, {
        userId: row.userId,
        taskId: row.id,
        reminderAt,
        now
      });
    } catch (error) {
      continue;
    }

    if (deliveryId === null) {
      continue;
    }

    try {
      await notifier.send({
        title: row.title,
        body: row.notes ?? ""
      });
    } catch (error) {
      try {
        await markReminderFailed(env, deliveryId, error instanceof Error ? error.message : String(error));
      } catch {
        // Keep later reminders isolated from a failed final-status write.
      }
      continue;
    }

    try {
      await markReminderSent(env, deliveryId, now);
    } catch {
      // The notification was already sent. Do not convert this into a failed delivery.
    }
  }
}

async function claimReminderDelivery(env: Env, input: ClaimReminderInput): Promise<string | null> {
  const leaseCutoff = new Date(new Date(input.now).getTime() - REMINDER_CLAIM_LEASE_MS).toISOString();
  const result = await env.DB.prepare(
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
        last_error = null,
        sent_at = null,
        created_at = excluded.created_at
      where reminder_deliveries.status != ?
        and (reminder_deliveries.status != ? or reminder_deliveries.created_at < ?)
        and reminder_deliveries.attempt_count < ?
      returning id
    `
  )
    .bind(
      crypto.randomUUID(),
      input.userId,
      input.taskId,
      input.reminderAt,
      REMINDER_CHANNEL,
      "pending",
      1,
      null,
      null,
      input.now,
      "sent",
      "pending",
      leaseCutoff,
      MAX_REMINDER_ATTEMPTS
    )
    .all<{ id: string }>();

  return result.results?.[0]?.id ?? null;
}

async function markReminderSent(env: Env, deliveryId: string, now: string): Promise<void> {
  await env.DB.prepare(
    `
      update reminder_deliveries
      set status = ?,
        last_error = null,
        sent_at = ?
      where id = ?
    `
  )
    .bind("sent", now, deliveryId)
    .run();
}

async function markReminderFailed(env: Env, deliveryId: string, message: string): Promise<void> {
  await env.DB.prepare(
    `
      update reminder_deliveries
      set status = ?,
        last_error = ?,
        sent_at = null
      where id = ?
    `
  )
    .bind("failed", message, deliveryId)
    .run();
}
