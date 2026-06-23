import { describe, expect, it, vi } from "vitest";
import { seed } from "../src/db/seed";
import { verifyPassword } from "../src/services/password";

describe("admin seed", () => {
  it("fails clearly when admin credentials are missing", async () => {
    const executeSql = vi.fn();

    await expect(seed({ env: {}, executeSql })).rejects.toThrow("ADMIN_EMAIL is required");
    await expect(seed({ env: { ADMIN_EMAIL: "admin@example.com" }, executeSql })).rejects.toThrow("ADMIN_PASSWORD is required");
    expect(executeSql).not.toHaveBeenCalled();
  });

  it("fails clearly when admin credentials are not usable", async () => {
    const executeSql = vi.fn();

    await expect(seed({ env: { ADMIN_EMAIL: "not-an-email", ADMIN_PASSWORD: "password" }, executeSql })).rejects.toThrow(
      "ADMIN_EMAIL must be a valid email address"
    );
    await expect(seed({ env: { ADMIN_EMAIL: "admin@example.com", ADMIN_PASSWORD: "   " }, executeSql })).rejects.toThrow(
      "ADMIN_PASSWORD must not be empty"
    );
    expect(executeSql).not.toHaveBeenCalled();
  });

  it("executes an idempotent admin upsert by normalized email", async () => {
    const executeSql = vi.fn();

    await seed({
      env: { ADMIN_EMAIL: " Admin@Example.COM ", ADMIN_PASSWORD: "correct horse battery staple" },
      executeSql,
      createUserId: () => "usr_admin",
      hashPassword: async () => "hash'value",
      now: () => new Date("2026-06-23T10:00:00.000Z")
    });

    expect(executeSql).toHaveBeenCalledTimes(1);
    expect(executeSql).toHaveBeenCalledWith(`INSERT INTO users (id, email, password_hash, display_name, role, created_at, updated_at)
VALUES ('usr_admin', 'admin@example.com', 'hash''value', 'Administrator', 'admin', '2026-06-23T10:00:00.000Z', '2026-06-23T10:00:00.000Z')
ON CONFLICT(email) DO UPDATE SET
  password_hash = excluded.password_hash,
  display_name = excluded.display_name,
  role = excluded.role,
  updated_at = excluded.updated_at;`);
  });

  it("uses the existing password hash implementation without leaking the plaintext password into SQL", async () => {
    let capturedSql = "";

    await seed({
      env: { ADMIN_EMAIL: "admin@example.com", ADMIN_PASSWORD: "correct horse battery staple" },
      executeSql: async (sql) => {
        capturedSql = sql;
      },
      createUserId: () => "usr_admin",
      now: () => new Date("2026-06-23T10:00:00.000Z")
    });

    expect(capturedSql).not.toContain("correct horse battery staple");
    const passwordHash = capturedSql.match(/'usr_admin', 'admin@example.com', '([^']+)'/)?.[1];
    expect(passwordHash).toBeDefined();
    await expect(verifyPassword("correct horse battery staple", passwordHash ?? "")).resolves.toBe(true);
  });
});
