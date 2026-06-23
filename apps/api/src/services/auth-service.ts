import { eq } from "drizzle-orm";
import { createDb } from "../db/client";
import { users } from "../db/schema";
import type { Env } from "../env";
import { verifyPassword } from "./password";
import { createSession, type CreatedSession } from "./sessions";

export interface AuthUserDto {
  id: string;
  email: string;
  displayName: string;
  role: string;
}

export interface LoginResult {
  user: AuthUserDto;
  session: CreatedSession;
}

export async function loginWithPassword(env: Env, email: string, password: string): Promise<LoginResult | null> {
  const normalizedEmail = email.trim().toLowerCase();
  const user = await createDb(env.DB).query.users.findFirst({
    where: eq(users.email, normalizedEmail)
  });

  if (!user) {
    return null;
  }

  const passwordMatches = await verifyPassword(password, user.passwordHash);
  if (!passwordMatches) {
    return null;
  }

  return {
    user: toAuthUserDto(user),
    session: await createSession(env, user.id)
  };
}

export async function getUserDtoById(env: Env, userId: string): Promise<AuthUserDto | null> {
  const user = await createDb(env.DB).query.users.findFirst({
    where: eq(users.id, userId)
  });

  return user ? toAuthUserDto(user) : null;
}

function toAuthUserDto(user: typeof users.$inferSelect): AuthUserDto {
  return {
    id: user.id,
    email: user.email,
    displayName: user.displayName,
    role: user.role
  };
}
