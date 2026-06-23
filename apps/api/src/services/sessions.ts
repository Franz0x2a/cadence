import { createId } from "@cadence/shared";
import { and, eq, gt } from "drizzle-orm";
import { createDb } from "../db/client";
import { sessions } from "../db/schema";
import type { Env } from "../env";

const SESSION_TTL_MS = 1000 * 60 * 60 * 24 * 30;

export interface CreatedSession {
  token: string;
  expiresAt: string;
}

export async function createSession(env: Env, userId: string): Promise<CreatedSession> {
  const now = new Date();
  const token = crypto.randomUUID();
  const tokenHash = await hashSessionToken(token);
  const expiresAt = new Date(now.getTime() + SESSION_TTL_MS).toISOString();

  await createDb(env.DB).insert(sessions).values({
    id: createId("ses"),
    userId,
    tokenHash,
    expiresAt,
    createdAt: now.toISOString()
  });

  return { token, expiresAt };
}

export async function findSessionUserId(env: Env, token: string): Promise<string | null> {
  const tokenHash = await hashSessionToken(token);
  const row = await createDb(env.DB).query.sessions.findFirst({
    columns: {
      userId: true
    },
    where: and(eq(sessions.tokenHash, tokenHash), gt(sessions.expiresAt, new Date().toISOString()))
  });

  return row?.userId ?? null;
}

export async function deleteSession(env: Env, token: string): Promise<void> {
  const tokenHash = await hashSessionToken(token);
  await createDb(env.DB).delete(sessions).where(eq(sessions.tokenHash, tokenHash));
}

async function hashSessionToken(token: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(token));
  return [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}
